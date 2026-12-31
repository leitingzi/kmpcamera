import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.TorchState

/**
 * Controls the flash unit (torch) of the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes [type.TorchState.Unavailable]
 * whenever the camera is stopped or has no flash unit. [setTorch] is a no-op in that case.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class TorchController {
    val state: StateFlow<TorchState>

    /** Turns the torch on/off. The result is reflected by [state]. */
    fun setTorch(enabled: Boolean)

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/**
 * Holds the user's on/off choice across configuration changes, when the camera is rebound
 * and the platform flash unit resets to off.
 */
internal class TorchIntentHolder : ViewModel() {
    var enabled: Boolean = false
}

/** Creates a torch controller bound to [previewController]'s camera session. */
@Composable
fun rememberTorchController(previewController: CameraPreviewController): TorchController {
    val intent: TorchIntentHolder = viewModel { TorchIntentHolder() }
    return rememberPlatformTorchController(previewController, intent)
}

/** Platform-specific creation, with the [intent] to restore after the camera rebinds. */
@Composable
internal expect fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController

/** Toggles the torch, ignoring the request when no flash unit is available. */
fun TorchController.toggle() {
    when (state.value) {
        TorchState.On -> setTorch(false)
        TorchState.Off -> setTorch(true)
        TorchState.Unavailable -> Unit
    }
}

/** Observes the torch state from a composition. */
@Composable
fun rememberTorchState(controller: TorchController): TorchState {
    return controller.state.collectAsStateWithLifecycle().value
}

