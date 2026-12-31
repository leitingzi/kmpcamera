import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ZoomState

/**
 * Webcam Capture API does not expose zoom control, so the state stays
 * [type.ZoomState.Unavailable] on the JVM target.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController {
    actual val state: StateFlow<ZoomState>
        field = MutableStateFlow(ZoomState.Unavailable)

    actual fun setZoomRatio(ratio: Float) {
        CameraLogger.warn("Setting zoom is not supported on JVM")
    }

    actual fun setLinearZoom(linearZoom: Float) {
        CameraLogger.warn("Setting zoom is not supported on JVM")
    }

    actual fun release() {
        state.value = ZoomState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController {
    return remember { ZoomController() }
}
