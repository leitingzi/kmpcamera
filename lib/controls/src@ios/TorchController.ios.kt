@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.*
import type.FlashMode
import type.FlashState
import type.TorchState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    actual val flashState: StateFlow<FlashState>
        field = MutableStateFlow(FlashState.Unavailable)

    private var device: AVCaptureDevice? = null
    private var photoOutput: AVCapturePhotoOutput? = null

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        state.value = when {
            device == null || !device.hasTorch() -> TorchState.Unavailable
            device.torchMode() == AVCaptureTorchModeOn -> TorchState.On
            else -> TorchState.Off
        }

        if (state.value == TorchState.Unavailable) {
            CameraLogger.warn("Torch unavailable: no device with a torch")
        } else {
            CameraLogger.info("Torch controller attached")
        }
        refreshFlashState()

        // A configuration change rebuilds the session with the torch off; replay the user's choice.
        if (intent.enabled && state.value == TorchState.Off) {
            setTorch(true)
        }
    }

    /** Binds to the photo output whose supportedFlashModes defines the available flash modes. */
    fun attachPhotoOutput(output: AVCapturePhotoOutput?) {
        photoOutput = output
        refreshFlashState()
    }

    actual fun setTorch(enabled: Boolean) {
        val device = device
        if (device == null || state.value == TorchState.Unavailable) {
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
            state.value = if (enabled) TorchState.On else TorchState.Off
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setFlashMode(mode: FlashMode) {
        val current = flashState.value
        if (!current.isAvailable || mode !in current.supportedModes) {
            CameraLogger.warn("Cannot set flash mode: flash mode is not supported")
            return
        }

        CameraLogger.info("Setting flash mode: $mode")
        CameraFlashModeStore.flashMode = when (mode) {
            FlashMode.Off -> AVCaptureFlashModeOff
            FlashMode.On -> AVCaptureFlashModeOn
            FlashMode.Auto -> AVCaptureFlashModeAuto
        }
        intent.flashMode = mode
        flashState.value = current.copy(mode = mode)
    }

    actual fun release() {
        device = null
        photoOutput = null
        CameraFlashModeStore.flashMode = AVCaptureFlashModeOff
        state.value = TorchState.Unavailable
        flashState.value = FlashState.Unavailable
    }

    private fun refreshFlashState() {
        val output = photoOutput
        if (device?.hasFlash() != true || output == null) {
            flashState.value = FlashState.Unavailable
            return
        }

        val reported = output.supportedFlashModes.mapNotNull { it.toString().toLongOrNull() }.toSet()
        val modes = listOf(
            AVCaptureFlashModeOff to FlashMode.Off,
            AVCaptureFlashModeOn to FlashMode.On,
            AVCaptureFlashModeAuto to FlashMode.Auto,
        ).filter { it.first in reported }.map { it.second }.toSet()
        val current = when (CameraFlashModeStore.flashMode) {
            AVCaptureFlashModeOn -> FlashMode.On
            AVCaptureFlashModeAuto -> FlashMode.Auto
            else -> FlashMode.Off
        }
        flashState.value = FlashState(mode = current, supportedModes = modes)
        // A rebind creates a new photo output; replay the user's flash choice.
        if (intent.flashMode != current && intent.flashMode in modes) {
            setFlashMode(intent.flashMode)
        }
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

    LaunchedEffect(previewController, controller) {
        previewController.photoOutput.collect { output ->
            controller.attachPhotoOutput(output)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
