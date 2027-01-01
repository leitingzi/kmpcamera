import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.FlashMode
import type.FlashState
import type.TorchState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    // JavaCV/OpenCV has no photo flash property; only the torch may be available on some backends.
    actual val flashState: StateFlow<FlashState>
        field = MutableStateFlow(FlashState.Unavailable)

    private var device: JvmCameraDevice? = null

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        this.device = device

        state.value = when {
            device == null || !device.hasTorch -> TorchState.Unavailable
            device.isTorchEnabled -> TorchState.On
            else -> TorchState.Off
        }

        if (state.value == TorchState.Unavailable) {
            CameraLogger.warn("Torch unavailable: no device with a torch")
        } else {
            CameraLogger.info("Torch controller attached")
        }

        // The camera resets its torch when it restarts; replay the user's choice.
        if (intent.enabled && state.value == TorchState.Off) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val device = device
        if (device == null || state.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")
        val applied = try {
            device.setTorch(enabled)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
            false
        }

        if (applied) {
            intent.enabled = enabled
            state.value = if (enabled) TorchState.On else TorchState.Off
        } else {
            CameraLogger.error("Failed to set torch: device rejected the request")
        }
    }

    actual fun setFlashMode(mode: FlashMode) {
        CameraLogger.warn("Cannot set flash mode: desktop camera has no photo flash")
    }

    actual fun release() {
        device = null
        state.value = TorchState.Unavailable
        flashState.value = FlashState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    val controller = remember { TorchController(intent) }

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
