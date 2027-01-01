import android.content.Context
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.FlashMode
import type.FlashState
import type.TorchState
import androidx.camera.core.TorchState as CameraXTorchState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(
    private val context: Context,
    private val intent: TorchIntentHolder,
) {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    actual val flashState: StateFlow<FlashState>
        field = MutableStateFlow(FlashState.Unavailable)

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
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
            state.value = TorchState.Unavailable
            refreshFlashState()
            return
        }

        val observer = Observer<Int> { value ->
            state.value = if (value == CameraXTorchState.ON) {
                TorchState.On
            } else {
                TorchState.Off
            }
        }

        torchObserver = observer
        camera.cameraInfo.torchState.observeForever(observer)

        CameraLogger.info("Torch controller attached")
        refreshFlashState()

        // A configuration change rebinds CameraX with the torch off; replay the user's choice.
        if (intent.enabled) {
            setTorch(true)
        }
    }

    /** Binds to the image capture use case that owns the photo flash mode. */
    fun attachImageCapture(imageCapture: ImageCapture?) {
        this.imageCapture = imageCapture
        refreshFlashState()
    }

    actual fun setTorch(enabled: Boolean) {
        val camera = camera
        if (camera == null || state.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")
        intent.enabled = enabled

        try {
            val future = camera.cameraControl.enableTorch(enabled)
            val listener: Runnable = {
                try {
                    future.get()
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
        }
    }

    actual fun setFlashMode(mode: FlashMode) {
        val imageCapture = imageCapture
        if (imageCapture == null || !flashState.value.isAvailable) {
            CameraLogger.warn("Cannot set flash mode: flash unit unavailable")
            return
        }

        val cameraXMode = when (mode) {
            FlashMode.Off -> ImageCapture.FLASH_MODE_OFF
            FlashMode.On -> ImageCapture.FLASH_MODE_ON
            FlashMode.Auto -> ImageCapture.FLASH_MODE_AUTO
        }
        CameraLogger.info("Setting flash mode: $mode")
        try {
            imageCapture.flashMode = cameraXMode
            intent.flashMode = mode
            flashState.value = flashState.value.copy(mode = mode)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set flash mode: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        torchObserver?.let { observer ->
            camera?.cameraInfo?.torchState?.removeObserver(observer)
            torchObserver = null
        }

        camera = null
        imageCapture = null
        state.value = TorchState.Unavailable
        flashState.value = FlashState.Unavailable
    }

    private fun refreshFlashState() {
        if (imageCapture == null || camera?.cameraInfo?.hasFlashUnit() != true) {
            flashState.value = FlashState.Unavailable
            return
        }

        val supported = setOf(FlashMode.Off, FlashMode.On, FlashMode.Auto)
        val current = when (imageCapture?.flashMode) {
            ImageCapture.FLASH_MODE_ON -> FlashMode.On
            ImageCapture.FLASH_MODE_AUTO -> FlashMode.Auto
            else -> FlashMode.Off
        }
        flashState.value = FlashState(mode = current, supportedModes = supported)
        if (intent.flashMode != current) setFlashMode(intent.flashMode)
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
        previewController.camera.collect { camera ->
            controller.attach(camera)
        }
    }

    LaunchedEffect(previewController, controller) {
        previewController.imageCapture.collect { imageCapture ->
            controller.attachImageCapture(imageCapture)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
