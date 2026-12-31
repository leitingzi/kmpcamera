import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ExposureState

/**
 * Desktop exposure compensation is currently unavailable: the JavaCV/OpenCV frame grabbers only
 * expose manual exposure controls in backend-specific units instead of EV compensation. The state
 * stays [ExposureState.Unavailable] and set calls are ignored.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        state.value = ExposureState.Unavailable
        if (device != null) {
            CameraLogger.warn("Exposure unavailable: desktop camera does not support exposure compensation")
        }
    }

    actual fun setExposureCompensation(ev: Float) {
        CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
    }

    actual fun setLinearExposure(linearExposure: Float) {
        CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
    }

    actual fun release() {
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
        previewController.camera.collect { device ->
            controller.attach(device)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
