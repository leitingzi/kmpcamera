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
import platform.CoreGraphics.CGPoint
import type.FocusMeteringPoint
import type.FocusMeteringState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FocusMeteringController internal constructor(
    private val intent: FocusMeteringIntentHolder,
) {
    actual val state: StateFlow<FocusMeteringState>
        field = MutableStateFlow(FocusMeteringState.Unavailable)

    private var device: AVCaptureDevice? = null
    private var focusSupported: Boolean = false
    private var meteringSupported: Boolean = false
    private var manualFocusSupported: Boolean = false

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        if (device == null) {
            focusSupported = false
            meteringSupported = false
            manualFocusSupported = false
            state.value = FocusMeteringState.Unavailable
            CameraLogger.warn("Focus and metering unavailable: no bound camera")
            return
        }

        focusSupported = device.isFocusPointOfInterestSupported() &&
            (device.isFocusModeSupported(AVCaptureFocusModeAutoFocus) ||
                device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus))
        meteringSupported = device.isExposurePointOfInterestSupported() &&
            (device.isExposureModeSupported(AVCaptureExposureModeAutoExpose) ||
                device.isExposureModeSupported(AVCaptureExposureModeContinuousAutoExposure))
        // lensPosition is 0 (closest) .. 1 (farthest), set via setFocusModeLockedWithLensPosition.
        manualFocusSupported = device.isLockingFocusWithCustomLensPositionSupported() &&
            device.isFocusModeSupported(AVCaptureFocusModeLocked)

        state.value = FocusMeteringState(
            focusSupported = focusSupported,
            meteringSupported = meteringSupported,
            point = null,
            manualFocusSupported = manualFocusSupported,
            isManualFocus = device.focusMode() == AVCaptureFocusModeLocked,
            linearFocus = device.lensPosition,
        )

        if (state.value.isAvailable || manualFocusSupported) {
            CameraLogger.info("Focus and metering controller attached")
        } else {
            CameraLogger.warn(
                "Focus and metering unavailable: device does not support focus/metering points"
            )
            return
        }

        // A configuration change rebuilds the session with focus/metering reset; replay the user's choice.
        intent.point?.let { point ->
            focusAndMeterAt(point.x, point.y)
        }
        intent.linearFocus?.let { linearFocus ->
            setLinearManualFocus(linearFocus)
        }
    }

    actual fun focusAndMeterAt(x: Float, y: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot focus and meter: device does not support focus/metering points")
            return
        }

        val normalizedX = if (x.isNaN()) 0.5f else x.coerceIn(0f, 1f)
        val normalizedY = if (y.isNaN()) 0.5f else y.coerceIn(0f, 1f)
        val devicePoint = toDevicePoint(normalizedX, normalizedY)

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot focus and meter: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting focus and metering point: ($normalizedX, $normalizedY)")

        try {
            if (focusSupported) {
                device.setFocusPointOfInterest(devicePoint)
                val focusMode = if (device.isFocusModeSupported(AVCaptureFocusModeAutoFocus)) {
                    AVCaptureFocusModeAutoFocus
                } else {
                    AVCaptureFocusModeContinuousAutoFocus
                }
                device.setFocusMode(focusMode)
            }
            if (meteringSupported) {
                device.setExposurePointOfInterest(devicePoint)
                val exposureMode = if (device.isExposureModeSupported(AVCaptureExposureModeAutoExpose)) {
                    AVCaptureExposureModeAutoExpose
                } else {
                    AVCaptureExposureModeContinuousAutoExposure
                }
                device.setExposureMode(exposureMode)
            }

            val requested = FocusMeteringPoint(normalizedX, normalizedY)
            intent.point = requested
            state.value = current.copy(point = requested)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to focus and meter: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun resetFocusAndMetering() {
        intent.point = null

        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot reset focus and metering: device does not support focus/metering points")
            return
        }

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot reset focus and metering: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Resetting focus and metering")

        try {
            val center = toDevicePoint(0.5f, 0.5f)
            if (focusSupported) {
                device.setFocusPointOfInterest(center)
                val focusMode = if (device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus)) {
                    AVCaptureFocusModeContinuousAutoFocus
                } else {
                    AVCaptureFocusModeAutoFocus
                }
                device.setFocusMode(focusMode)
            }
            if (meteringSupported) {
                device.setExposurePointOfInterest(center)
                val exposureMode = if (
                    device.isExposureModeSupported(AVCaptureExposureModeContinuousAutoExposure)
                ) {
                    AVCaptureExposureModeContinuousAutoExposure
                } else {
                    AVCaptureExposureModeAutoExpose
                }
                device.setExposureMode(exposureMode)
            }
            state.value = current.copy(point = null)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to reset focus and metering: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setLinearManualFocus(linearFocus: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot set manual focus: device does not support a locked lens position")
            return
        }

        val clamped = if (linearFocus.isNaN()) 1f else linearFocus.coerceIn(0f, 1f)
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set manual focus: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting manual focus: $clamped")

        try {
            device.setFocusModeLockedWithLensPosition(clamped, null)
            intent.linearFocus = clamped
            state.value = current.copy(isManualFocus = true, linearFocus = clamped)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set manual focus: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun resetManualFocus() {
        intent.linearFocus = null

        val device = device
        val current = state.value
        if (device == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot reset manual focus: device does not support a locked lens position")
            return
        }

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot reset manual focus: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Resetting manual focus")

        try {
            val mode = if (device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus)) {
                AVCaptureFocusModeContinuousAutoFocus
            } else {
                AVCaptureFocusModeAutoFocus
            }
            device.setFocusMode(mode)
            state.value = current.copy(isManualFocus = false, linearFocus = device.lensPosition)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to reset manual focus: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun release() {
        device = null
        focusSupported = false
        meteringSupported = false
        manualFocusSupported = false
        state.value = FocusMeteringState.Unavailable
    }

    /**
     * AVFoundation points of interest are expressed in a landscape coordinate system with the
     * home button on the right; the preview is rendered upright in portrait orientation, so
     * rotate the normalized preview point into that device space.
     */
    private fun toDevicePoint(x: Float, y: Float) = cValue<CGPoint> {
        this.x = y.toDouble()
        this.y = (1f - x).toDouble()
    }
}

@Composable
internal actual fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController {
    val controller = remember { FocusMeteringController(intent) }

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
