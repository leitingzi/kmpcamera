import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CaptureController internal constructor(
    private val context: Context,
) {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)
    private val captureExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kmp-camera-capture").apply { isDaemon = true }
    }

    private var imageCapture: ImageCapture? = null
    private var callback: PhotoCaptureCallback? = null
    private var released = false
    private var executorShutdown = false

    /** Binds to the CameraX image capture use case currently held by the preview controller. */
    fun attach(imageCapture: ImageCapture?) {
        if (this.imageCapture === imageCapture) {
            return
        }

        this.imageCapture = imageCapture
        state.value = state.value.copy(
            isAvailable = imageCapture != null,
            isCapturing = if (imageCapture == null) false else state.value.isCapturing,
        )

        if (imageCapture == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
        } else {
            CameraLogger.info("Capture controller attached")
        }
    }

    actual fun capture() {
        val imageCapture = imageCapture
        val current = state.value
        if (imageCapture == null || !current.isAvailable) {
            CameraLogger.warn("Cannot capture: camera unavailable")
            return
        }
        if (current.isCapturing) {
            CameraLogger.debug("Capture already in progress")
            return
        }

        CameraLogger.info("Capturing photo")
        state.value = current.copy(isCapturing = true)

        try {
            imageCapture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val photo = try {
                            image.toCapturedPhoto()
                        } catch (throwable: Throwable) {
                            CameraLogger.error("Failed to process captured photo: ${throwable.message}", throwable)
                            null
                        } finally {
                            image.close()
                        }
                        finishCapture(photo)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        CameraLogger.error("Photo capture failed: ${exception.message}", exception)
                        finishCapture(null)
                    }
                },
            )
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to start capture: ${throwable.message}", throwable)
            finishCapture(null)
        }
    }

    actual fun setCallback(callback: PhotoCaptureCallback?) {
        this.callback = callback
    }

    actual fun release() {
        released = true
        imageCapture = null
        callback = null
        val wasCapturing = state.value.isCapturing
        state.value = CaptureState()
        if (!wasCapturing) {
            shutdownExecutor()
        }
    }

    private fun finishCapture(photo: CapturedPhoto?) {
        mainExecutor.execute {
            if (released) {
                shutdownExecutor()
                return@execute
            }

            state.value = state.value.copy(
                isCapturing = false,
                lastPhoto = photo ?: state.value.lastPhoto,
            )
            if (photo != null) {
                callback?.onPhotoCaptured(photo)
            }
        }
    }

    private fun shutdownExecutor() {
        if (executorShutdown) return
        executorShutdown = true
        captureExecutor.shutdown()
    }
}

private fun ImageProxy.toCapturedPhoto(): CapturedPhoto {
    val bitmap = toBitmap()
    val rotation = imageInfo.rotationDegrees
    val rotated = if (rotation != 0) {
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { result ->
            if (result !== bitmap) {
                bitmap.recycle()
            }
        }
    } else {
        bitmap
    }

    val bytes = ByteArrayOutputStream().use { output ->
        if (!rotated.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
            throw IllegalStateException("Failed to encode captured photo")
        }
        output.toByteArray()
    }

    return CapturedPhoto(
        image = rotated.asImageBitmap(),
        bytes = bytes,
        width = rotated.width,
        height = rotated.height,
    )
}

@Composable
internal actual fun rememberPlatformCaptureController(
    previewController: CameraPreviewController,
): CaptureController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { CaptureController(context) }

    LaunchedEffect(previewController, controller) {
        previewController.imageCapture.collect { imageCapture ->
            controller.attach(imageCapture)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
