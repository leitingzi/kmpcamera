import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Webcam Capture API does not expose flash/torch control, so the state stays
 * [TorchState.Unavailable] on the JVM target.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController {

    private val mutableState = MutableStateFlow(TorchState.Unavailable)
    actual val state: StateFlow<TorchState> = mutableState

    actual fun setTorch(enabled: Boolean) {
        CameraLogger.warn("Setting torch is not supported on JVM")
    }

    actual fun release() {
        mutableState.value = TorchState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController = remember { TorchController() }
