import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.TorchState as CameraXTorchState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(
    private val context: Context,
    private val intent: TorchIntentHolder,
) {

    private val mutableState = MutableStateFlow(TorchState.Unavailable)
    actual val state: StateFlow<TorchState> = mutableState

    private var camera: Camera? = null
    private var torchObserver: Observer<Int>? = null

    /** Binds to the CameraX camera currently held by the preview controller. */
    fun attach(camera: Camera?) {
        if (this.camera === camera) {
            return
        }

        release()
        this.camera = camera

        if (camera == null || !camera.cameraInfo.hasFlashUnit()) {
            CameraLogger.warn("Torch unavailable: no camera with a flash unit")
            mutableState.value = TorchState.Unavailable
            return
        }

        val observer = Observer<Int> { value ->
            mutableState.value = if (value == CameraXTorchState.ON) {
                TorchState.On
            } else {
                TorchState.Off
            }
        }

        torchObserver = observer
        camera.cameraInfo.torchState.observeForever(observer)

        CameraLogger.info("Torch controller attached")

        // A configuration change rebinds CameraX with the torch off; replay the user's choice.
        if (intent.enabled) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val camera = camera
        if (camera == null || mutableState.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")
        intent.enabled = enabled

        try {
            val future = camera.cameraControl.enableTorch(enabled)
            future.addListener(
                Runnable {
                    try {
                        future.get()
                    } catch (throwable: Throwable) {
                        CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        torchObserver?.let { observer ->
            camera?.cameraInfo?.torchState?.removeObserver(observer)
            torchObserver = null
        }

        camera = null
        mutableState.value = TorchState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { TorchController(context, intent) }

    LaunchedEffect(previewController, controller) {
        previewController.cameras.collect { camera ->
            controller.attach(camera)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
