import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawFrameAnalyzer

/**
 * Analyzes preview frames of the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [FrameAnalysisState.Unavailable] whenever the camera is stopped.
 *
 * Frames are converted to a grayscale luminance buffer and delivered to the luminance analyzers
 * registered via [setAnalyzer], [addAnalyzer] and [removeAnalyzer]. When at least one raw
 * analyzer is registered via [addRawFrameAnalyzer], each frame is also delivered as packed
 * RGBA_8888 pixels (see [type.RawCameraFrame]). Callbacks run on a platform analysis thread (on
 * Web, the main thread), so callers should keep the work short and post UI updates back to their
 * own dispatcher.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class FrameAnalysisController {
    /** Current analysis state, including frame count, measured FPS and last frame metadata. */
    val state: StateFlow<FrameAnalysisState>

    /**
     * Sets a single luminance analyzer, replacing any previously registered luminance
     * analyzers; `null` clears them.
     */
    fun setAnalyzer(analyzer: FrameAnalyzer?)

    /** Adds [analyzer] to the luminance analyzers; adding the same instance twice is a no-op. */
    fun addAnalyzer(analyzer: FrameAnalyzer)

    /** Removes a previously added luminance [analyzer]. */
    fun removeAnalyzer(analyzer: FrameAnalyzer)

    /**
     * Adds a raw-frame analyzer receiving packed RGBA_8888 frames.
     *
     * Raw pixel extraction is enabled only while at least one raw analyzer is registered;
     * adding the same instance twice is a no-op.
     */
    fun addRawFrameAnalyzer(analyzer: RawFrameAnalyzer)

    /** Removes a previously added raw-frame [analyzer]. */
    fun removeRawFrameAnalyzer(analyzer: RawFrameAnalyzer)

    /** Detaches from the camera and releases platform analysis resources. */
    fun release()
}

/**
 * Creates a frame analysis controller bound to [previewController]'s camera session.
 *
 * [analyzer] is invoked for every analyzed frame. Passing `null` still keeps [state] updated with
 * frame metadata and luminance statistics, and allows setting an analyzer later with
 * [FrameAnalysisController.setAnalyzer], [FrameAnalysisController.addAnalyzer] or
 * [FrameAnalysisController.addRawFrameAnalyzer].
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

/**
 * Creates a frame analysis controller bound to [previewController]'s camera session and
 * registers multiple luminance and raw-frame analyzers.
 *
 * The lists are read through updated state, so changing their contents does not re-register
 * callbacks; a failing analyzer does not prevent the remaining analyzers from receiving frames.
 */
@Composable
fun rememberFrameAnalysisController(
    previewController: CameraPreviewController,
    analyzers: List<FrameAnalyzer>,
    rawFrameAnalyzers: List<RawFrameAnalyzer> = emptyList(),
): FrameAnalysisController {
    val controller = rememberPlatformFrameAnalysisController(previewController)
    val latestAnalyzers = rememberUpdatedState(analyzers)
    val latestRawAnalyzers = rememberUpdatedState(rawFrameAnalyzers)
    val analyzerBridge = remember {
        FrameAnalyzer { frame ->
            latestAnalyzers.value.forEach { analyzer ->
                try {
                    analyzer.onFrame(frame)
                } catch (throwable: Throwable) {
                    CameraLogger.error("Frame analyzer failed: ${throwable.message}", throwable)
                }
            }
        }
    }
    val rawAnalyzerBridge = remember {
        RawFrameAnalyzer { frame ->
            latestRawAnalyzers.value.forEach { analyzer ->
                try {
                    analyzer.onFrame(frame)
                } catch (throwable: Throwable) {
                    CameraLogger.error("Raw frame analyzer failed: ${throwable.message}", throwable)
                }
            }
        }
    }
    val hasAnalyzers = analyzers.isNotEmpty()
    val hasRawAnalyzers = rawFrameAnalyzers.isNotEmpty()

    DisposableEffect(controller, hasAnalyzers) {
        if (hasAnalyzers) {
            controller.addAnalyzer(analyzerBridge)
            onDispose { controller.removeAnalyzer(analyzerBridge) }
        } else {
            onDispose {}
        }
    }

    DisposableEffect(controller, hasRawAnalyzers) {
        if (hasRawAnalyzers) {
            controller.addRawFrameAnalyzer(rawAnalyzerBridge)
            onDispose { controller.removeRawFrameAnalyzer(rawAnalyzerBridge) }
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
