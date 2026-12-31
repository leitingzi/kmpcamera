import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.ZoomState

/**
 * Controls the zoom of the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [type.ZoomState.Unavailable] whenever the camera is stopped or cannot zoom.
 * [setZoomRatio]/[setLinearZoom] are no-ops in that case.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class ZoomController {
    val state: StateFlow<ZoomState>

    /** Sets the zoom ratio (e.g. 1.0 for 1x), clamped to the supported range. */
    fun setZoomRatio(ratio: Float)

    /** Sets the zoom by a normalized `0f..1f` value, where `0f` is min and `1f` is max zoom. */
    fun setLinearZoom(linearZoom: Float)

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/**
 * Holds the user's zoom choice across configuration changes, when the camera is rebound
 * and the platform zoom resets.
 */
internal class ZoomIntentHolder : ViewModel() {
    var zoomRatio: Float? = null
}

/** Creates a zoom controller bound to [previewController]'s camera session. */
@Composable
fun rememberZoomController(previewController: CameraPreviewController): ZoomController {
    val intent: ZoomIntentHolder = viewModel { ZoomIntentHolder() }
    return rememberPlatformZoomController(previewController, intent)
}

/** Platform-specific creation, with the [intent] to restore after the camera rebinds. */
@Composable
internal expect fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController

/** Resets to the widest supported zoom, ignoring the request when zoom is unavailable. */
fun ZoomController.resetZoom() {
    val current = state.value
    if (current.isAvailable) setZoomRatio(current.minZoomRatio)
}

/** Observes the zoom state from a composition. */
@Composable
fun rememberZoomState(controller: ZoomController): ZoomState {
    return controller.state.collectAsStateWithLifecycle().value
}
