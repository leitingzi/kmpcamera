import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ZoomState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController internal constructor(private val intent: ZoomIntentHolder) {
    actual val state: StateFlow<ZoomState>
        field = MutableStateFlow(ZoomState.Unavailable)

    private var device: JvmCameraDevice? = null

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        this.device = device

        state.value = if (device == null) {
            ZoomState.Unavailable
        } else {
            val zoomState = ZoomState(
                zoomRatio = device.zoomRatio,
                minZoomRatio = device.minZoomRatio,
                maxZoomRatio = device.maxZoomRatio,
            )
            if (zoomState.isAvailable) zoomState else ZoomState.Unavailable
        }

        if (state.value.isAvailable) {
            CameraLogger.info("Zoom controller attached")
        } else {
            CameraLogger.warn("Zoom unavailable: device does not support zoom")
        }

        // The camera resets its zoom when it restarts; replay the user's choice.
        intent.zoomRatio?.let { ratio ->
            setZoomRatio(ratio)
        }
    }

    actual fun setZoomRatio(ratio: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: device does not support zoom")
            return
        }

        val clamped = if (ratio.isNaN()) {
            current.minZoomRatio
        } else {
            ratio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        }
        CameraLogger.info("Setting zoom ratio: $clamped")

        try {
            val applied = device.setZoomRatio(clamped)
            intent.zoomRatio = applied
            state.value = current.copy(zoomRatio = applied)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set zoom ratio: ${throwable.message}", throwable)
        }
    }

    actual fun setLinearZoom(linearZoom: Float) {
        val current = state.value
        if (!current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: device does not support zoom")
            return
        }

        val clamped = if (linearZoom.isNaN()) 0f else linearZoom.coerceIn(0f, 1f)
        val ratio = current.minZoomRatio + clamped * (current.maxZoomRatio - current.minZoomRatio)
        setZoomRatio(ratio)
    }

    actual fun release() {
        device = null
        state.value = ZoomState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController {
    val controller = remember { ZoomController(intent) }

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
