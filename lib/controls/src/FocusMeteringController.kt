import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.FocusMeteringPoint
import type.FocusMeteringState

/**
 * Controls focus and metering (AF/AE/AWB point of interest) of the camera bound by
 * [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [type.FocusMeteringState.Unavailable] whenever the camera is stopped or cannot focus or meter
 * at a point. [focusAndMeterAt] and [resetFocusAndMetering] are no-ops in that case.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class FocusMeteringController {
    val state: StateFlow<FocusMeteringState>

    /**
     * Points focus and metering at the normalized preview coordinate, where `(0f, 0f)` is the
     * top-left and `(1f, 1f)` the bottom-right of the preview. Values are clamped to `0f..1f`.
     */
    fun focusAndMeterAt(x: Float, y: Float)

    /** Restores the default continuous auto focus/exposure and clears the metered point. */
    fun resetFocusAndMetering()

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/**
 * Holds the user's focus/metering point across configuration changes, when the camera is rebound
 * and the platform resets its focus/metering configuration.
 */
internal class FocusMeteringIntentHolder : ViewModel() {
    var point: FocusMeteringPoint? = null
}

/** Creates a focus & metering controller bound to [previewController]'s camera session. */
@Composable
fun rememberFocusMeteringController(previewController: CameraPreviewController): FocusMeteringController {
    val intent: FocusMeteringIntentHolder = viewModel { FocusMeteringIntentHolder() }
    return rememberPlatformFocusMeteringController(previewController, intent)
}

/** Platform-specific creation, with the [intent] to restore after the camera rebinds. */
@Composable
internal expect fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController

/** Observes the focus & metering state from a composition. */
@Composable
fun rememberFocusMeteringState(controller: FocusMeteringController): FocusMeteringState {
    return controller.state.collectAsStateWithLifecycle().value
}
