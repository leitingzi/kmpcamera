import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.TorchState

/**
 * Browser torch support (MediaStreamTrack `torch` constraint) is not broadly available,
 * so the state stays [type.TorchState.Unavailable] on wasmJs.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    actual fun setTorch(enabled: Boolean) {
        CameraLogger.warn("Setting torch is not supported on wasmJs")
    }

    actual fun release() {
        state.value = TorchState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    return remember { TorchController() }
}
