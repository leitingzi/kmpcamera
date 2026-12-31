import android.content.Context
import androidx.camera.core.Camera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ZoomState
import androidx.camera.core.ZoomState as CameraXZoomState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController internal constructor(
    private val context: Context,
    private val intent: ZoomIntentHolder,
) {
    actual val state: StateFlow<ZoomState>
        field = MutableStateFlow(ZoomState.Unavailable)

    private var camera: Camera? = null
    private var zoomObserver: Observer<CameraXZoomState>? = null

    /** Binds to the CameraX camera currently held by the preview controller. */
    fun attach(camera: Camera?) {
        if (this.camera === camera) {
            return
        }

        release()
        this.camera = camera

        if (camera == null) {
            CameraLogger.warn("Zoom unavailable: no bound camera")
            state.value = ZoomState.Unavailable
            return
        }

        val observer = Observer<CameraXZoomState> { zoomState ->
            state.value = ZoomState(
                zoomRatio = zoomState.zoomRatio,
                minZoomRatio = zoomState.minZoomRatio,
                maxZoomRatio = zoomState.maxZoomRatio,
            )
        }

        zoomObserver = observer
        camera.cameraInfo.zoomState.observeForever(observer)

        if (state.value.isAvailable) {
            CameraLogger.info("Zoom controller attached")
        } else {
            CameraLogger.warn("Zoom unavailable: camera does not support zoom")
        }

        // A configuration change rebinds CameraX with the zoom reset; replay the user's choice.
        intent.zoomRatio?.let { ratio ->
            setZoomRatio(ratio)
        }
    }

    actual fun setZoomRatio(ratio: Float) {
        val camera = camera
        val current = state.value
        if (camera == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: camera does not support zoom")
            return
        }

        val clamped = ratio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        CameraLogger.info("Setting zoom ratio: $clamped")
        intent.zoomRatio = clamped

        try {
            val future = camera.cameraControl.setZoomRatio(clamped)
            val listener: Runnable = {
                try {
                    future.get()
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to set zoom ratio: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set zoom ratio: ${throwable.message}", throwable)
        }
    }

    actual fun setLinearZoom(linearZoom: Float) {
        val camera = camera
        val current = state.value
        if (camera == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: camera does not support zoom")
            return
        }

        val clamped = linearZoom.coerceIn(0f, 1f)
        val ratio = current.minZoomRatio + clamped * (current.maxZoomRatio - current.minZoomRatio)
        CameraLogger.info("Setting linear zoom: $clamped (ratio $ratio)")
        intent.zoomRatio = ratio

        try {
            val future = camera.cameraControl.setLinearZoom(clamped)
            val listener: Runnable = {
                try {
                    future.get()
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to set linear zoom: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set linear zoom: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        zoomObserver?.let { observer ->
            camera?.cameraInfo?.zoomState?.removeObserver(observer)
            zoomObserver = null
        }

        camera = null
        state.value = ZoomState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { ZoomController(context, intent) }

    LaunchedEffect(previewController, controller) {
        previewController.camera.collect { camera ->
            controller.attach(camera)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
