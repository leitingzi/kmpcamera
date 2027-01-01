@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.*
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import type.ExposureState
import type.WhiteBalanceMode

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private var device: AVCaptureDevice? = null
    private var currentColorTemperature: Int = DEFAULT_COLOR_TEMPERATURE

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        state.value = if (device == null) {
            ExposureState.Unavailable
        } else {
            val min = device.minExposureTargetBias
            val max = device.maxExposureTargetBias
            val base = if (max > min) {
                ExposureState(
                    exposureCompensation = device.exposureTargetBias.coerceIn(min, max),
                    minExposureCompensation = min,
                    maxExposureCompensation = max,
                )
            } else {
                ExposureState.Unavailable
            }
            val customExposure = device.isExposureModeSupported(AVCaptureExposureModeCustom)
            val format = device.activeFormat
            val manualWhiteBalance = device.lockingWhiteBalanceWithCustomDeviceGainsSupported &&
                device.isWhiteBalanceModeSupported(AVCaptureWhiteBalanceModeLocked)
            base.copy(
                isManualExposure = device.exposureMode() == AVCaptureExposureModeCustom,
                minExposureTimeMs = if (customExposure) cmTimeMs(format.minExposureDuration) else 0f,
                maxExposureTimeMs = if (customExposure) cmTimeMs(format.maxExposureDuration) else 0f,
                exposureTimeMs = cmTimeMs(device.exposureDuration),
                minIso = if (customExposure) format.minISO.toInt() else 0,
                maxIso = if (customExposure) format.maxISO.toInt() else 0,
                iso = device.ISO.toInt(),
                whiteBalanceMode = if (device.whiteBalanceMode() == AVCaptureWhiteBalanceModeLocked) {
                    WhiteBalanceMode.Manual
                } else {
                    WhiteBalanceMode.Auto
                },
                minColorTemperature = if (manualWhiteBalance) MIN_COLOR_TEMPERATURE else 0,
                maxColorTemperature = if (manualWhiteBalance) MAX_COLOR_TEMPERATURE else 0,
                colorTemperature = if (manualWhiteBalance) currentColorTemperature else 0,
            )
        }

        if (state.value.isAvailable) {
            CameraLogger.info("Exposure controller attached")
        } else {
            CameraLogger.warn("Exposure unavailable: device does not support exposure compensation")
        }

        // A configuration change rebuilds the session with the exposure reset; replay the user's choice.
        intent.exposureCompensation?.let { ev ->
            setExposureCompensation(ev)
        }
        intent.exposureTimeMs?.let { ms ->
            setExposureTime(ms)
        }
        intent.iso?.let { iso ->
            setIso(iso)
        }
        intent.colorTemperature?.let { kelvin ->
            setColorTemperature(kelvin)
        }
    }

    actual fun setExposureCompensation(ev: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
            return
        }

        val clamped = if (ev.isNaN()) {
            0f
        } else {
            ev.coerceIn(current.minExposureCompensation, current.maxExposureCompensation)
        }
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set exposure compensation: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting exposure compensation: $clamped")

        try {
            device.setExposureTargetBias(clamped, null)
            intent.exposureCompensation = clamped
            state.value = current.copy(exposureCompensation = clamped)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set exposure compensation: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setLinearExposure(linearExposure: Float) {
        val current = state.value
        if (!current.isAvailable) {
            CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
            return
        }

        val clamped = if (linearExposure.isNaN()) 0.5f else linearExposure.coerceIn(0f, 1f)
        val ev = current.minExposureCompensation +
            clamped * (current.maxExposureCompensation - current.minExposureCompensation)
        setExposureCompensation(ev)
    }

    actual fun setExposureTime(timeMs: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.manualExposureSupported) {
            CameraLogger.warn("Cannot set exposure time: camera does not support custom exposure")
            return
        }

        val clamped = if (timeMs.isNaN()) {
            current.minExposureTimeMs
        } else {
            timeMs.coerceIn(current.minExposureTimeMs, current.maxExposureTimeMs)
        }
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set exposure time: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting exposure time: $clamped ms")

        try {
            // AVFoundation locks duration and ISO together; keep the current ISO unchanged.
            val duration = CMTimeMakeWithSeconds(clamped / 1000.0, 1_000_000)
            device.setExposureModeCustomWithDuration(duration, device.ISO, null)
            intent.exposureTimeMs = clamped
            state.value = current.copy(isManualExposure = true, exposureTimeMs = clamped)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set exposure time: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setIso(iso: Int) {
        val device = device
        val current = state.value
        if (device == null || !current.isoSupported) {
            CameraLogger.warn("Cannot set ISO: camera does not support custom ISO")
            return
        }

        val clamped = iso.coerceIn(current.minIso, current.maxIso)
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set ISO: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting ISO: $clamped")

        try {
            // AVFoundation locks ISO and duration together; keep the current duration unchanged.
            device.setExposureModeCustomWithDuration(device.exposureDuration, clamped.toFloat(), null)
            intent.iso = clamped
            state.value = current.copy(isManualExposure = true, iso = clamped)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set ISO: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setAutoExposure() {
        val device = device
        val current = state.value
        if (device == null || (!current.manualExposureSupported && !current.isoSupported)) {
            CameraLogger.warn("Cannot restore auto exposure: camera does not support custom exposure")
            return
        }

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot restore auto exposure: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Restoring auto exposure")

        try {
            val mode = if (device.isExposureModeSupported(AVCaptureExposureModeContinuousAutoExposure)) {
                AVCaptureExposureModeContinuousAutoExposure
            } else {
                AVCaptureExposureModeAutoExpose
            }
            device.setExposureMode(mode)
            intent.exposureTimeMs = null
            intent.iso = null
            state.value = current.copy(isManualExposure = false)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to restore auto exposure: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setColorTemperature(kelvin: Int) {
        val device = device
        val current = state.value
        if (device == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot set color temperature: camera does not support locked white balance")
            return
        }

        val clamped = kelvin.coerceIn(current.minColorTemperature, current.maxColorTemperature)
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set color temperature: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting white balance temperature: $clamped K")

        try {
            val values = cValue<AVCaptureWhiteBalanceTemperatureAndTintValues> {
                temperature = clamped.toFloat()
                tint = 0f
            }
            device.setWhiteBalanceModeLockedWithDeviceWhiteBalanceTemperatureAndTintValues(values, null)
            currentColorTemperature = clamped
            intent.colorTemperature = clamped
            state.value = current.copy(
                whiteBalanceMode = WhiteBalanceMode.Manual,
                colorTemperature = clamped,
            )
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set color temperature: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setAutoWhiteBalance() {
        val device = device
        val current = state.value
        if (device == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot restore auto white balance: camera does not support locked white balance")
            return
        }

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot restore auto white balance: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Restoring auto white balance")

        try {
            val mode = if (device.isWhiteBalanceModeSupported(AVCaptureWhiteBalanceModeContinuousAutoWhiteBalance)) {
                AVCaptureWhiteBalanceModeContinuousAutoWhiteBalance
            } else {
                AVCaptureWhiteBalanceModeAutoWhiteBalance
            }
            device.setWhiteBalanceMode(mode)
            intent.colorTemperature = null
            state.value = current.copy(whiteBalanceMode = WhiteBalanceMode.Auto)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to restore auto white balance: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun release() {
        device = null
        state.value = ExposureState.Unavailable
    }

    private companion object {
        // AVFoundation does not expose a temperature range; this is the practical WB range.
        const val MIN_COLOR_TEMPERATURE = 2000
        const val MAX_COLOR_TEMPERATURE = 10000
        const val DEFAULT_COLOR_TEMPERATURE = 6500
    }
}

private fun cmTimeMs(time: kotlinx.cinterop.CValue<platform.CoreMedia.CMTime>): Float =
    (CMTimeGetSeconds(time) * 1000.0).toFloat()

@Composable
internal actual fun rememberPlatformExposureController(
    previewController: CameraPreviewController,
    intent: ExposureIntentHolder,
): ExposureController {
    val controller = remember { ExposureController(intent) }

    LaunchedEffect(previewController, controller) {
        previewController.devices.collect { device ->
            controller.attach(device)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
