import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.FlashMode
import type.FlashState
import type.TorchState

/**
 * Controls the flash unit (torch and photo flash) of the camera bound by
 * [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes [type.TorchState.Unavailable]
 * whenever the camera is stopped or has no flash unit, and [flashState] becomes
 * [type.FlashState.Unavailable]. [setTorch]/[setFlashMode] are no-ops in that case.
 *
 * [setTorch] drives the continuous light; [setFlashMode] configures the flash used by the next
 * still photo capture.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class TorchController {
    val state: StateFlow<TorchState>

    /** State of the photo flash modes. */
    val flashState: StateFlow<FlashState>

    /** Turns the torch on/off. The result is reflected by [state]. */
    fun setTorch(enabled: Boolean)

    /** Selects the flash mode used by the next photo capture. */
    fun setFlashMode(mode: FlashMode)

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/**
 * Holds the user's torch and flash choices across configuration changes, when the camera is
 * rebound and the platform flash unit resets to off.
 */
internal class TorchIntentHolder : ViewModel() {
    var enabled: Boolean = false
    var flashMode: FlashMode = FlashMode.Off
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

/** Cycles through the supported photo flash modes, ignoring the request when unavailable. */
fun TorchController.toggleFlash() {
    val current = flashState.value
    if (!current.isAvailable) return
    val modes = listOf(FlashMode.Off, FlashMode.On, FlashMode.Auto).filter { it in current.supportedModes }
    val next = modes.indexOf(current.mode).let { if (it < 0) 0 else (it + 1) % modes.size }
    setFlashMode(modes[next])
}

/** Observes the torch state from a composition. */
@Composable
fun rememberTorchState(controller: TorchController): TorchState {
    return controller.state.collectAsStateWithLifecycle().value
}

/** Observes the photo flash state from a composition. */
@Composable
fun rememberFlashState(controller: TorchController): FlashState {
    return controller.flashState.collectAsStateWithLifecycle().value
}
