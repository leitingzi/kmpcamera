import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawCameraFrame
import type.RawFrameAnalyzer
import java.awt.image.BufferedImage

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        get() = pipeline.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pipeline = FrameAnalysisPipeline()

    private var framesJob: Job? = null
    @Volatile
    private var released = false

    /** Binds to the preview frames currently produced by the preview controller. */
    fun attach(previewController: CameraPreviewController) {
        detach()
        if (released) return

        CameraLogger.info("Frame analysis controller attached")
        framesJob = scope.launch {
            previewController.frames.collect { image ->
                if (image == null) {
                    pipeline.markDetached()
                } else {
                    analyzeImage(image)
                }
            }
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
        scope.cancel()
    }

    private fun detach() {
        framesJob?.cancel()
        framesJob = null
        pipeline.markDetached()
    }

    private fun analyzeImage(image: BufferedImage) {
        if (released) return

        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return

        val argb = IntArray(width * height)
        try {
            image.getRGB(0, 0, width, height, argb, 0, width)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to read preview frame: ${throwable.message}", throwable)
            return
        }

        val luminance = ByteArray(width * height)
        val rgba = if (pipeline.hasRawAnalyzers) ByteArray(width * height * 4) else null
        for (index in argb.indices) {
            val pixel = argb[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            luminance[index] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
            if (rgba != null) {
                val offset = index * 4
                rgba[offset] = red.toByte()
                rgba[offset + 1] = green.toByte()
                rgba[offset + 2] = blue.toByte()
                rgba[offset + 3] = ((pixel shr 24) and 0xFF).toByte()
            }
        }

        val timestamp = System.nanoTime() / 1_000_000L
        val frame = CameraFrame(
            width = width,
            height = height,
            rotationDegrees = 0,
            timestampMillis = timestamp,
            luminance = luminance,
        )
        val rawFrame = rgba?.let {
            RawCameraFrame(
                width = width,
                height = height,
                rotationDegrees = 0,
                timestampMillis = timestamp,
                rgba = it,
            )
        }
        pipeline.process(frame, rawFrame)
    }
}

@Composable
internal actual fun rememberPlatformFrameAnalysisController(
    previewController: CameraPreviewController,
): FrameAnalysisController {
    val controller = remember { FrameAnalysisController() }

    LaunchedEffect(previewController, controller) {
        controller.attach(previewController)
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
