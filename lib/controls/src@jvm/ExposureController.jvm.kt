import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ExposureState
import type.WhiteBalanceMode

/**
 * Desktop exposure compensation and ISO are unavailable: JavaCV/OpenCV frame grabbers expose
 * neither EV compensation nor a working ISO property (`CAP_PROP_ISO_SPEED` is reserved but not
 * implemented by any backend). Manual exposure duration and white balance temperature are
 * available on backends that expose `CAP_PROP_EXPOSURE`/`CAP_PROP_AUTO_EXPOSURE` and
 * `CAP_PROP_WB_TEMPERATURE`/`CAP_PROP_AUTO_WB`; their raw units are backend-specific, so values
 * are converted using the detected OpenCV backend (V4L2 100 µs units, DirectShow/MSMF log2
 * seconds, Kelvin for white balance).
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private var device: JvmCameraDevice? = null

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        this.device = device
        state.value = if (device == null) {
            ExposureState.Unavailable
        } else {
            ExposureState.Unavailable.copy(
                isManualExposure = device.hasManualExposure && !device.isAutoExposureEnabled,
                minExposureTimeMs = if (device.hasManualExposure) device.minExposureTimeMs else 0f,
                maxExposureTimeMs = if (device.hasManualExposure) device.maxExposureTimeMs else 0f,
                exposureTimeMs = if (device.hasManualExposure) {
                    device.exposureMsForRaw(device.exposure)
                        .coerceIn(device.minExposureTimeMs, device.maxExposureTimeMs)
                } else {
                    0f
                },
                whiteBalanceMode = if (device.hasWhiteBalance && !device.isAutoWhiteBalanceEnabled) {
                    WhiteBalanceMode.Manual
                } else {
                    WhiteBalanceMode.Auto
                },
                minColorTemperature = if (device.hasWhiteBalance) {
                    JvmCameraDevice.MIN_COLOR_TEMPERATURE
                } else {
                    0
                },
                maxColorTemperature = if (device.hasWhiteBalance) {
                    JvmCameraDevice.MAX_COLOR_TEMPERATURE
                } else {
                    0
                },
                colorTemperature = if (device.hasWhiteBalance) {
                    device.colorTemperature.toInt().coerceIn(
                        JvmCameraDevice.MIN_COLOR_TEMPERATURE,
                        JvmCameraDevice.MAX_COLOR_TEMPERATURE,
                    )
                } else {
                    0
                },
            )
        }

        if (device != null && !state.value.manualExposureSupported && !state.value.whiteBalanceSupported) {
            CameraLogger.warn("Manual exposure unavailable: desktop backend exposes no exposure controls")
        }

        // The camera resets its 3A controls when it restarts; replay the user's choices.
        intent.exposureTimeMs?.let { ms -> setExposureTime(ms) }
        intent.colorTemperature?.let { kelvin -> setColorTemperature(kelvin) }
    }

    actual fun setExposureCompensation(ev: Float) {
        CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
    }

    actual fun setLinearExposure(linearExposure: Float) {
        CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
    }

    actual fun setExposureTime(timeMs: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.manualExposureSupported) {
            CameraLogger.warn("Cannot set exposure time: camera does not support manual exposure")
            return
        }

        val clamped = if (timeMs.isNaN()) {
            current.minExposureTimeMs
        } else {
            timeMs.coerceIn(current.minExposureTimeMs, current.maxExposureTimeMs)
        }
        CameraLogger.info("Setting exposure time: $clamped ms")
        try {
            if (!device.setAutoExposure(false)) {
                CameraLogger.error("Failed to set exposure time: backend rejected CAP_PROP_AUTO_EXPOSURE")
                return
            }
            val raw = device.exposureRawForMs(clamped)
            val applied = device.exposureMsForRaw(device.setExposure(raw))
                .coerceIn(current.minExposureTimeMs, current.maxExposureTimeMs)
            intent.exposureTimeMs = applied
            state.value = current.copy(isManualExposure = true, exposureTimeMs = applied)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set exposure time: ${throwable.message}", throwable)
        }
    }

    actual fun setIso(iso: Int) {
        CameraLogger.warn("Cannot set ISO: OpenCV desktop backends do not implement CAP_PROP_ISO_SPEED")
    }

    actual fun setAutoExposure() {
        val device = device
        val current = state.value
        if (device == null || !current.manualExposureSupported) {
            CameraLogger.warn("Cannot restore auto exposure: camera does not support manual exposure")
            return
        }

        CameraLogger.info("Restoring auto exposure")
        try {
            if (device.setAutoExposure(true)) {
                intent.exposureTimeMs = null
                state.value = current.copy(isManualExposure = false)
            } else {
                CameraLogger.error("Failed to restore auto exposure: backend rejected CAP_PROP_AUTO_EXPOSURE")
            }
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to restore auto exposure: ${throwable.message}", throwable)
        }
    }

    actual fun setColorTemperature(kelvin: Int) {
        val device = device
        val current = state.value
        if (device == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot set color temperature: camera does not support manual white balance")
            return
        }

        val clamped = kelvin.coerceIn(current.minColorTemperature, current.maxColorTemperature)
        CameraLogger.info("Setting white balance temperature: $clamped K")
        try {
            if (!device.setAutoWhiteBalance(false)) {
                CameraLogger.error("Failed to set color temperature: backend rejected CAP_PROP_AUTO_WB")
                return
            }
            val applied = device.setColorTemperature(clamped.toFloat()).toInt()
                .coerceIn(current.minColorTemperature, current.maxColorTemperature)
            intent.colorTemperature = applied
            state.value = current.copy(
                whiteBalanceMode = WhiteBalanceMode.Manual,
                colorTemperature = applied,
            )
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set color temperature: ${throwable.message}", throwable)
        }
    }

    actual fun setAutoWhiteBalance() {
        val device = device
        val current = state.value
        if (device == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot restore auto white balance: camera does not support manual white balance")
            return
        }

        CameraLogger.info("Restoring auto white balance")
        try {
            if (device.setAutoWhiteBalance(true)) {
                intent.colorTemperature = null
                state.value = current.copy(whiteBalanceMode = WhiteBalanceMode.Auto)
            } else {
                CameraLogger.error("Failed to restore auto white balance: backend rejected CAP_PROP_AUTO_WB")
            }
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to restore auto white balance: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        device = null
        state.value = ExposureState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformExposureController(
    previewController: CameraPreviewController,
    intent: ExposureIntentHolder,
): ExposureController {
    val controller = remember { ExposureController(intent) }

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
