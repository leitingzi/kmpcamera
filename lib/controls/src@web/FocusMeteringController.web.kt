import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.FocusMeteringState

/**
 * Browser focus and metering points are currently unavailable: although Image Capture exposes
 * `focusMode`/`exposureMode` constraints, browsers do not expose point-of-interest targeting, so
 * tap-to-focus/metering cannot be applied to a `MediaStreamTrack`. The state stays
 * [FocusMeteringState.Unavailable] and set calls are ignored.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FocusMeteringController internal constructor(
    private val intent: FocusMeteringIntentHolder,
) {
    actual val state: StateFlow<FocusMeteringState>
        field = MutableStateFlow(FocusMeteringState.Unavailable)

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (track != null) {
            CameraLogger.warn(
                "Focus and metering unavailable: browser does not support focus/metering points"
            )
        }
        state.value = FocusMeteringState.Unavailable
    }

    actual fun focusAndMeterAt(x: Float, y: Float) {
        CameraLogger.warn("Cannot focus and meter: browser does not support focus/metering points")
    }

    actual fun resetFocusAndMetering() {
        CameraLogger.warn("Cannot reset focus and metering: browser does not support focus/metering points")
    }

    actual fun release() {
        state.value = FocusMeteringState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController {
    val controller = remember { FocusMeteringController(intent) }

    LaunchedEffect(previewController, controller) {
        previewController.videoTrack.collect { track ->
            controller.attach(track)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
