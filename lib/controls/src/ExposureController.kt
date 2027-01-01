import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import type.ExposureState

/**
 * Controls exposure compensation, manual exposure duration, ISO and white balance of the camera
 * bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes
 * [type.ExposureState.Unavailable] whenever the camera is stopped or cannot control exposure.
 * Requesting a control that the bound camera does not support is a no-op.
 *
 * ISO and white balance live here because they are part of the same capture pipeline: on iOS the
 * exposure duration and ISO are locked with one call, and white balance is the third 3A control.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class ExposureController {
    val state: StateFlow<ExposureState>

    /** Sets the exposure compensation in EV (e.g. `0f` for neutral), clamped to the supported range. */
    fun setExposureCompensation(ev: Float)

    /** Sets exposure compensation by a normalized `0f..1f` value, where `0f` is min and `1f` is max. */
    fun setLinearExposure(linearExposure: Float)

    /** Locks the exposure duration in milliseconds, clamped to the supported range. */
    fun setExposureTime(timeMs: Float)

    /** Locks the ISO sensitivity, clamped to the supported range. */
    fun setIso(iso: Int)

    /** Restores automatic exposure duration and ISO. */
    fun setAutoExposure()

    /** Locks white balance at [kelvin], clamped to the supported temperature range. */
    fun setColorTemperature(kelvin: Int)

    /** Restores automatic white balance. */
    fun setAutoWhiteBalance()

    /** Detaches from the camera and releases platform observers. */
    fun release()
}

/** Sets exposure duration by a normalized `0f..1f` value over the supported duration range. */
fun ExposureController.setLinearExposureTime(linear: Float) {
    val current = state.value
    if (!current.manualExposureSupported) return
    val clamped = if (linear.isNaN()) 0.5f else linear.coerceIn(0f, 1f)
    setExposureTime(current.minExposureTimeMs + clamped * (current.maxExposureTimeMs - current.minExposureTimeMs))
}

/** Sets ISO by a normalized `0f..1f` value over the supported ISO range. */
fun ExposureController.setLinearIso(linear: Float) {
    val current = state.value
    if (!current.isoSupported) return
    val clamped = if (linear.isNaN()) 0.5f else linear.coerceIn(0f, 1f)
    setIso((current.minIso + clamped * (current.maxIso - current.minIso)).toInt())
}

/** Sets white balance temperature by a normalized `0f..1f` value over the supported Kelvin range. */
fun ExposureController.setLinearWhiteBalance(linear: Float) {
    val current = state.value
    if (!current.whiteBalanceSupported) return
    val clamped = if (linear.isNaN()) 0.5f else linear.coerceIn(0f, 1f)
    setColorTemperature(
        (current.minColorTemperature + clamped * (current.maxColorTemperature - current.minColorTemperature)).toInt()
    )
}

/**
 * Holds the user's exposure, ISO and white balance choices across configuration changes, when
 * the camera is rebound and the platform resets its 3A configuration.
 */
internal class ExposureIntentHolder : ViewModel() {
    var exposureCompensation: Float? = null
    var exposureTimeMs: Float? = null
    var iso: Int? = null
    var colorTemperature: Int? = null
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
