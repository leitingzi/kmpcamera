import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import java.awt.image.BufferedImage

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        field = MutableStateFlow(FrameAnalysisState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tracker = FrameAnalysisTracker()

    private var framesJob: Job? = null
    @Volatile
    private var analyzer: FrameAnalyzer? = null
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
                    tracker.reset()
                    state.value = FrameAnalysisState.Unavailable
                } else {
                    analyzeImage(image)
                }
            }
        }
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        this.analyzer = analyzer
    }

    actual fun release() {
        released = true
        detach()
        analyzer = null
        scope.cancel()
        state.value = FrameAnalysisState.Unavailable
    }

    private fun detach() {
        framesJob?.cancel()
        framesJob = null
        tracker.reset()
        state.value = FrameAnalysisState.Unavailable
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
        for (index in argb.indices) {
            val pixel = argb[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            luminance[index] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
        }

        val frame = CameraFrame(
            width = width,
            height = height,
            rotationDegrees = 0,
            timestampMillis = System.nanoTime() / 1_000_000L,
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
