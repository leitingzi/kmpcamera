import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.StateFlow
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawCameraFrame
import type.RawFrameAnalyzer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        get() = pipeline.state

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kmp-camera-analysis").apply { isDaemon = true }
    }
    private val pipeline = FrameAnalysisPipeline()

    private var imageAnalysis: ImageAnalysis? = null
    @Volatile
    private var released = false

    /** Binds to the CameraX analysis use case currently held by the preview controller. */
    fun attach(imageAnalysis: ImageAnalysis?) {
        if (this.imageAnalysis === imageAnalysis) {
            return
        }

        detach()
        if (released) return

        if (imageAnalysis == null) {
            CameraLogger.warn("Frame analysis unavailable: no bound camera")
            return
        }

        this.imageAnalysis = imageAnalysis
        pipeline.markAttached()

        try {
            imageAnalysis.setAnalyzer(executor) { image ->
                analyzeImage(imageAnalysis, image)
            }
            CameraLogger.info("Frame analysis controller attached")
        } catch (throwable: Throwable) {
            this.imageAnalysis = null
            pipeline.markDetached()
            CameraLogger.error("Failed to start frame analysis: ${throwable.message}", throwable)
        }
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        pipeline.setAnalyzer(analyzer)
    }

    actual fun addAnalyzer(analyzer: FrameAnalyzer) {
        pipeline.addAnalyzer(analyzer)
    }

    actual fun removeAnalyzer(analyzer: FrameAnalyzer) {
        pipeline.removeAnalyzer(analyzer)
    }

    actual fun addRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        pipeline.addRawFrameAnalyzer(analyzer)
    }

    actual fun removeRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        pipeline.removeRawFrameAnalyzer(analyzer)
    }

    actual fun release() {
        released = true
        detach()
        pipeline.clearAnalyzers()
        executor.shutdown()
    }

    private fun detach() {
        val current = imageAnalysis
        imageAnalysis = null
        if (current != null) {
            try {
                current.clearAnalyzer()
            } catch (throwable: Throwable) {
                CameraLogger.debug("Ignoring frame analysis clear error: ${throwable.message}", throwable)
            }
        }
        pipeline.markDetached()
    }

    private fun analyzeImage(analysis: ImageAnalysis, image: ImageProxy) {
        try {
            if (released || imageAnalysis !== analysis) return

            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return

            val samples = extractSamples(image, includeRaw = pipeline.hasRawAnalyzers)
            val rotation = image.imageInfo.rotationDegrees
            val timestamp = image.imageInfo.timestamp / 1_000_000L
            val frame = CameraFrame(
                width = width,
                height = height,
                rotationDegrees = rotation,
                timestampMillis = timestamp,
                luminance = samples.luminance,
            )
            val rawFrame = samples.rgba?.let { rgba ->
                RawCameraFrame(
                    width = width,
                    height = height,
                    rotationDegrees = rotation,
                    timestampMillis = timestamp,
                    rgba = rgba,
                )
            }

            pipeline.process(frame, rawFrame)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to analyze camera frame: ${throwable.message}", throwable)
        } finally {
            image.close()
        }
    }
}

private class ExtractedSamples(
    val luminance: ByteArray,
    val rgba: ByteArray?,
)

/**
 * Reads the RGBA_8888 plane of [image] (CameraPreviewController requests
 * [ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888]), removing row padding and optionally keeping
 * the packed color pixels while computing luminance.
 */
private fun extractSamples(image: ImageProxy, includeRaw: Boolean): ExtractedSamples {
    val width = image.width
    val height = image.height
    val luminance = ByteArray(width * height)
    val rgba = if (includeRaw) ByteArray(width * height * 4) else null

    val plane = image.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val limit = buffer.limit()
    if (pixelStride < 4 || rowStride <= 0 || limit <= 0) {
        return ExtractedSamples(luminance, rgba)
    }

    val rowBytes = width * pixelStride
    val rowBuffer = ByteArray(rowBytes)
    val source = buffer.duplicate()
    for (y in 0 until height) {
        val rowStart = y * rowStride
        if (rowStart >= limit) break
        val bytesToRead = minOf(rowBytes, limit - rowStart)
        source.position(rowStart)
        source.get(rowBuffer, 0, bytesToRead)
        if (bytesToRead < rowBytes) {
            rowBuffer.fill(0, bytesToRead, rowBytes)
        }

        var offset = 0
        var index = y * width
        for (x in 0 until width) {
            val red = rowBuffer[offset].toInt() and 0xFF
            val green = rowBuffer[offset + 1].toInt() and 0xFF
            val blue = rowBuffer[offset + 2].toInt() and 0xFF
            luminance[index] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
            if (rgba != null) {
                val pixel = index * 4
                rgba[pixel] = red.toByte()
                rgba[pixel + 1] = green.toByte()
                rgba[pixel + 2] = blue.toByte()
                rgba[pixel + 3] = rowBuffer[offset + 3]
            }
            offset += pixelStride
            index++
        }
    }
    return ExtractedSamples(luminance, rgba)
}

@Composable
internal actual fun rememberPlatformFrameAnalysisController(
    previewController: CameraPreviewController,
): FrameAnalysisController {
    val controller = remember { FrameAnalysisController() }

    LaunchedEffect(previewController, controller) {
        previewController.imageAnalysis.collect { imageAnalysis ->
            controller.attach(imageAnalysis)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
