@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.*
import type.ExposureState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private var device: AVCaptureDevice? = null

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        state.value = if (device == null) {
            ExposureState.Unavailable
        } else {
            val min = device.minExposureTargetBias
            val max = device.maxExposureTargetBias
            if (max > min) {
                ExposureState(
                    exposureCompensation = device.exposureTargetBias.coerceIn(min, max),
                    minExposureCompensation = min,
                    maxExposureCompensation = max,
                )
            } else {
                ExposureState.Unavailable
            }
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
        previewController.devices.collect { device ->
            controller.attach(device)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
