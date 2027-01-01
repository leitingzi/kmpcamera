import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.FocusMeteringState

/**
 * Desktop focus and metering points are unavailable: JavaCV/OpenCV frame grabbers do not expose
 * points of interest. Manual focus is available on backends that expose `CAP_PROP_FOCUS` and
 * `CAP_PROP_AUTOFOCUS`; the raw property has backend-specific units, so the public normalized
 * value is mapped over a typical `0..255` UVC range.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FocusMeteringController internal constructor(
    private val intent: FocusMeteringIntentHolder,
) {
    actual val state: StateFlow<FocusMeteringState>
        field = MutableStateFlow(FocusMeteringState.Unavailable)

    private var device: JvmCameraDevice? = null

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        this.device = device
        state.value = if (device == null || !device.hasManualFocus) {
            FocusMeteringState.Unavailable
        } else {
            FocusMeteringState(
                manualFocusSupported = true,
                isManualFocus = !device.isAutoFocusEnabled,
                linearFocus = 1f - (device.focus / JvmCameraDevice.MAX_FOCUS_RAW).coerceIn(0f, 1f),
            )
        }

        if (device != null && !state.value.manualFocusSupported) {
            CameraLogger.warn("Manual focus unavailable: desktop backend does not expose CAP_PROP_FOCUS")
        }
        intent.linearFocus?.let { linearFocus ->
            setLinearManualFocus(linearFocus)
        }
    }

    actual fun focusAndMeterAt(x: Float, y: Float) {
        CameraLogger.warn("Cannot focus and meter: camera does not support focus/metering points")
    }

    actual fun resetFocusAndMetering() {
        CameraLogger.warn("Cannot reset focus and metering: camera does not support focus/metering points")
    }

    actual fun setLinearManualFocus(linearFocus: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot set manual focus: camera does not support CAP_PROP_FOCUS")
            return
        }

        val clamped = if (linearFocus.isNaN()) 1f else linearFocus.coerceIn(0f, 1f)
        // UVC focus properties usually grow towards the closest focus, while the public value
        // grows towards infinity, hence the inversion.
        val raw = (1f - clamped) * JvmCameraDevice.MAX_FOCUS_RAW
        CameraLogger.info("Setting manual focus: $clamped (raw=$raw)")
        try {
            if (!device.setAutoFocus(false)) {
                CameraLogger.error("Failed to set manual focus: backend rejected CAP_PROP_AUTOFOCUS")
                return
            }
            val applied = device.setFocus(raw)
            val reported = 1f - (applied / JvmCameraDevice.MAX_FOCUS_RAW).coerceIn(0f, 1f)
            intent.linearFocus = reported
            state.value = current.copy(isManualFocus = true, linearFocus = reported)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set manual focus: ${throwable.message}", throwable)
        }
    }

    actual fun resetManualFocus() {
        intent.linearFocus = null

        val device = device
        val current = state.value
        if (device == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot reset manual focus: camera does not support CAP_PROP_FOCUS")
            return
        }

        CameraLogger.info("Resetting manual focus")
        try {
            if (device.setAutoFocus(true)) {
                state.value = current.copy(isManualFocus = false, linearFocus = 1f)
            } else {
                CameraLogger.error("Failed to reset manual focus: backend rejected CAP_PROP_AUTOFOCUS")
            }
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to reset manual focus: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        device = null
        state.value = FocusMeteringState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController {
    val controller = remember { FocusMeteringController(intent) }

    LaunchedEffect(previewController, controller) {
        previewController.camera.collect { device ->
            controller.attach(device)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
