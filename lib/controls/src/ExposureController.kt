import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.ExposureState

/**
 * Controls the exposure compensation of the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [type.ExposureState.Unavailable] whenever the camera is stopped or cannot control exposure.
 * [setExposureCompensation]/[setLinearExposure] are no-ops in that case.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class ExposureController {
    val state: StateFlow<ExposureState>

    /** Sets the exposure compensation in EV (e.g. `0f` for neutral), clamped to the supported range. */
    fun setExposureCompensation(ev: Float)

    /** Sets exposure compensation by a normalized `0f..1f` value, where `0f` is min and `1f` is max. */
    fun setLinearExposure(linearExposure: Float)

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/**
 * Holds the user's exposure choice across configuration changes, when the camera is rebound
 * and the platform exposure resets.
 */
internal class ExposureIntentHolder : ViewModel() {
    var exposureCompensation: Float? = null
}

/** Creates an exposure controller bound to [previewController]'s camera session. */
@Composable
fun rememberExposureController(previewController: CameraPreviewController): ExposureController {
    val intent: ExposureIntentHolder = viewModel { ExposureIntentHolder() }
    return rememberPlatformExposureController(previewController, intent)
}

/** Platform-specific creation, with the [intent] to restore after the camera rebinds. */
@Composable
internal expect fun rememberPlatformExposureController(
    previewController: CameraPreviewController,
    intent: ExposureIntentHolder,
): ExposureController

/** Resets exposure compensation to `0f` EV, ignoring the request when exposure is unavailable. */
fun ExposureController.resetExposure() {
    if (state.value.isAvailable) setExposureCompensation(0f)
}

/** Observes the exposure state from a composition. */
@Composable
fun rememberExposureState(controller: ExposureController): ExposureState {
    return controller.state.collectAsStateWithLifecycle().value
}
