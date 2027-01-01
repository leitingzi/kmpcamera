import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import type.FrameAnalysisState
import type.FrameAnalyzer

/**
 * Analyzes preview frames of the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [FrameAnalysisState.Unavailable] whenever the camera is stopped.
 *
 * Frames are converted to a grayscale luminance buffer and delivered to the analyzer set via
 * [setAnalyzer]. The callback runs on a platform analysis thread (on Web, the main thread), so
 * callers should keep the work short and post UI updates back to their own dispatcher.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class FrameAnalysisController {
    /** Current analysis state, including frame count, measured FPS and last frame metadata. */
    val state: StateFlow<FrameAnalysisState>

    /** Sets the analyzer invoked for every analyzed frame; `null` disables the callback. */
    fun setAnalyzer(analyzer: FrameAnalyzer?)

    /** Detaches from the camera and releases platform analysis resources. */
    fun release()
}

/**
 * Creates a frame analysis controller bound to [previewController]'s camera session.
 *
 * [analyzer] is invoked for every analyzed frame. Passing `null` still keeps [state] updated with
 * frame metadata and luminance statistics, and allows setting an analyzer later with
 * [FrameAnalysisController.setAnalyzer].
 */
@Composable
fun rememberFrameAnalysisController(
    previewController: CameraPreviewController,
    analyzer: FrameAnalyzer? = null,
): FrameAnalysisController {
    val controller = rememberPlatformFrameAnalysisController(previewController)
    val latestAnalyzer = rememberUpdatedState(analyzer)

    DisposableEffect(controller, analyzer != null) {
        if (analyzer != null) {
            controller.setAnalyzer(FrameAnalyzer { frame ->
                latestAnalyzer.value?.onFrame(frame)
            })
            onDispose { controller.setAnalyzer(null) }
        } else {
            onDispose {}
        }
    }

    return controller
}

/** Observes the frame analysis state from a composition. */
@Composable
fun rememberFrameAnalysisState(controller: FrameAnalysisController): FrameAnalysisState {
    return controller.state.collectAsStateWithLifecycle().value
}

/** Platform-specific creation. */
@Composable
internal expect fun rememberPlatformFrameAnalysisController(
    previewController: CameraPreviewController,
): FrameAnalysisController
