import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        field = MutableStateFlow(FrameAnalysisState.Unavailable)

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kmp-camera-analysis").apply { isDaemon = true }
    }
    private val tracker = FrameAnalysisTracker()

    private var imageAnalysis: ImageAnalysis? = null
    @Volatile
    private var analyzer: FrameAnalyzer? = null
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
        tracker.reset()
        state.value = FrameAnalysisState(isAvailable = true)

        try {
            imageAnalysis.setAnalyzer(executor) { image ->
                analyzeImage(imageAnalysis, image)
            }
            CameraLogger.info("Frame analysis controller attached")
        } catch (throwable: Throwable) {
            this.imageAnalysis = null
            state.value = FrameAnalysisState.Unavailable
            CameraLogger.error("Failed to start frame analysis: ${throwable.message}", throwable)
        }
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        this.analyzer = analyzer
    }

    actual fun release() {
        released = true
        detach()
        analyzer = null
        executor.shutdown()
        state.value = FrameAnalysisState.Unavailable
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
        tracker.reset()
        state.value = FrameAnalysisState.Unavailable
    }

    private fun analyzeImage(analysis: ImageAnalysis, image: ImageProxy) {
        try {
            if (released || imageAnalysis !== analysis) return

            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0) return

            val luminance = extractLuminance(image)
            val frame = CameraFrame(
                width = width,
                height = height,
                rotationDegrees = image.imageInfo.rotationDegrees,
                timestampMillis = image.imageInfo.timestamp / 1_000_000L,
                luminance = luminance,
            )

            state.value = tracker.snapshot(frame)
            val currentAnalyzer = analyzer
            if (currentAnalyzer != null) {
                try {
                    currentAnalyzer.onFrame(frame)
                } catch (throwable: Throwable) {
                    CameraLogger.error("Frame analyzer failed: ${throwable.message}", throwable)
                }
            }
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to analyze camera frame: ${throwable.message}", throwable)
        } finally {
            image.close()
        }
    }
}

private fun extractLuminance(image: ImageProxy): ByteArray {
    val width = image.width
    val height = image.height
    val result = ByteArray(width * height)
    val plane = image.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val limit = buffer.limit()

    var index = 0
    for (y in 0 until height) {
        val rowStart = y * rowStride
        for (x in 0 until width) {
            val position = rowStart + x * pixelStride
            result[index++] = if (position < limit) buffer.get(position) else 0
        }
    }
    return result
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
