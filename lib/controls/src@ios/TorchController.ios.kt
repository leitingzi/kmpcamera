@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureTorchModeOff
import platform.AVFoundation.AVCaptureTorchModeOn
import platform.AVFoundation.hasTorch
import platform.AVFoundation.isTorchModeSupported
import platform.AVFoundation.setTorchMode
import platform.AVFoundation.torchMode

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {

    private val mutableState = MutableStateFlow(TorchState.Unavailable)
    actual val state: StateFlow<TorchState> = mutableState

    private var device: AVCaptureDevice? = null

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        mutableState.value = when {
            device == null || !device.hasTorch() -> TorchState.Unavailable
            device.torchMode() == AVCaptureTorchModeOn -> TorchState.On
            else -> TorchState.Off
        }

        if (mutableState.value == TorchState.Unavailable) {
            CameraLogger.warn("Torch unavailable: no device with a torch")
        } else {
            CameraLogger.info("Torch controller attached")
        }

        // A configuration change rebuilds the session with the torch off; replay the user's choice.
        if (intent.enabled && mutableState.value == TorchState.Off) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val device = device
        if (device == null || mutableState.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        val mode = if (enabled) AVCaptureTorchModeOn else AVCaptureTorchModeOff
        if (!device.isTorchModeSupported(mode)) {
            CameraLogger.warn("Cannot set torch: mode is not supported")
            return
        }

        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set torch: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting torch: $enabled")

        try {
            device.setTorchMode(mode)
            intent.enabled = enabled
            mutableState.value = if (enabled) TorchState.On else TorchState.Off
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun release() {
        device = null
        mutableState.value = TorchState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    val controller = remember { TorchController(intent) }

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
