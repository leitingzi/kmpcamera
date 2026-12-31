import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback

/**
 * Captures still photos from the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes unavailable whenever
 * the camera is stopped, and [capture] is a no-op in that case or while a capture is already
 * running. Captured photos are kept in memory only ([CaptureState.lastPhoto]) and are also
 * forwarded to the registered [PhotoCaptureCallback].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class CaptureController {
    val state: StateFlow<CaptureState>

    /** Takes a single still photo using the bound camera session. */
    fun capture()

    /** Registers the callback invoked after each successful capture. */
    fun setCallback(callback: PhotoCaptureCallback?)

    /** Detaches from the camera and releases platform resources. */
    fun release()
}

/** Creates a capture controller bound to [previewController]'s camera session. */
@Composable
fun rememberCaptureController(
    previewController: CameraPreviewController,
    callback: PhotoCaptureCallback? = null,
): CaptureController {
    val controller = rememberPlatformCaptureController(previewController)
    val latestCallback = rememberUpdatedState(callback)

    DisposableEffect(controller) {
        val callBack = object : PhotoCaptureCallback {
            override fun onPhotoCaptured(photo: CapturedPhoto) {
                latestCallback.value?.onPhotoCaptured(photo)
            }
        }
        controller.setCallback(callBack)

        onDispose {
            controller.setCallback(null)
        }
    }

    return controller
}

/** Platform-specific creation. */
@Composable
internal expect fun rememberPlatformCaptureController(previewController: CameraPreviewController): CaptureController

/** Observes the capture state from a composition. */
@Composable
fun rememberCaptureState(controller: CaptureController): CaptureState {
    return controller.state.collectAsStateWithLifecycle().value
}
