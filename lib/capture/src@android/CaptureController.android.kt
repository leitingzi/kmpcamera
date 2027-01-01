import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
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
import kotlinx.coroutines.flow.combine
import type.CaptureQuality
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import type.PhotoResolution
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor(
    private val context: Context,
    private val previewController: CameraPreviewController,
) {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)
    private val captureExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "kmp-camera-capture").apply { isDaemon = true }
    }

    private var imageCapture: ImageCapture? = null
    private var mirrorPreview: Boolean = false
    private var frontFacing: Boolean = false
    private var callback: PhotoCaptureCallback? = null
    private var captureQuality: CaptureQuality = CaptureQuality.Standard
    private var released = false
    private var executorShutdown = false

    /** Binds to the CameraX image capture use case currently held by the preview controller. */
    fun attach(imageCapture: ImageCapture?, mirrorPreview: Boolean, frontFacing: Boolean) {
        this.mirrorPreview = mirrorPreview
        this.frontFacing = frontFacing
        if (this.imageCapture === imageCapture) {
            return
        }

        this.imageCapture = imageCapture
        if (imageCapture != null) {
            // A camera rebind resets the use case; replay the requested still resolution.
            previewController.setHighResCaptureEnabled(captureQuality == CaptureQuality.HighResolution)
        }
        state.value = state.value.copy(
            isAvailable = imageCapture != null,
            isCapturing = if (imageCapture == null) false else state.value.isCapturing,
            isHighResSupported = imageCapture != null,
            captureQuality = captureQuality,
            targetResolution = imageCapture?.captureResolution(),
        )

        if (imageCapture == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
        } else {
            CameraLogger.info("Capture controller attached: ${state.value.targetResolution?.displayName ?: "unknown size"}")
        }
    }

    /**
     * CameraX accepts the capture mode and resolution selector only when building the use case,
     * so switching quality rebinds the camera session. [attach] is invoked again with the new
     * [ImageCapture], which refreshes [CaptureState.targetResolution].
     */
    actual fun setCaptureQuality(quality: CaptureQuality) {
        if (quality == captureQuality && state.value.captureQuality == quality) return
        captureQuality = quality
        state.value = state.value.copy(captureQuality = quality)
        try {
            previewController.setHighResCaptureEnabled(quality == CaptureQuality.HighResolution)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set capture quality: ${throwable.message}", throwable)
        }
    }

    /**
     * Whether a captured photo must be flipped horizontally to look like the preview.
     *
     * CameraX leaves [ImageCapture] output unmirrored (its default mirror mode is
     * `MIRROR_MODE_OFF`), so the raw photo has to be flipped whenever the displayed
     * preview is mirrored. On Android 13+ the preview mirror mode is set explicitly from
     * `mirrorPreview`; below Android 13 CameraX keeps its default front-only mirroring.
     */
    private fun isPhotoMirrored(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            mirrorPreview
        } else {
            frontFacing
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

        CameraLogger.info("Capturing photo${if (current.isHighResEnabled) " (high resolution)" else ""}")
        state.value = current.copy(isCapturing = true)

        try {
            val mirrored = isPhotoMirrored()
            val jpegQuality = if (current.isHighResEnabled) 100 else 95
            val callback = object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val photo = try {
                        image.toCapturedPhoto(mirrored, jpegQuality)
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
            }

            imageCapture.takePicture(captureExecutor, callback)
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

/** Resolution CameraX selected for the bound still-capture use case, when it is known. */
private fun ImageCapture.captureResolution(): PhotoResolution? {
    val size = resolutionInfo?.resolution ?: return null
    return if (size.width > 0 && size.height > 0) PhotoResolution(size.width, size.height) else null
}

private fun ImageProxy.toCapturedPhoto(mirrored: Boolean, jpegQuality: Int): CapturedPhoto {
    val bitmap = toBitmap()
    val rotation = imageInfo.rotationDegrees

    val transformed = if (rotation != 0 || mirrored) {
        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
            if (mirrored) {
                postScale(-1f, 1f)
            }
        }

        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { result ->
            if (result !== bitmap) {
                bitmap.recycle()
            }
        }
    } else {
        bitmap
    }

    val bytes = ByteArrayOutputStream().use { output ->
        if (!transformed.compress(Bitmap.CompressFormat.JPEG, jpegQuality, output)) {
            throw IllegalStateException("Failed to encode captured photo")
        }
        output.toByteArray()
    }

    return CapturedPhoto(
        image = transformed.asImageBitmap(),
        bytes = bytes,
        width = transformed.width,
        height = transformed.height,
    )
}

@Composable
internal actual fun rememberPlatformCaptureController(
    previewController: CameraPreviewController,
): PlatformCaptureController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context, previewController) {
        PlatformCaptureController(context, previewController)
    }

    LaunchedEffect(previewController, controller) {
        combine(
            previewController.imageCapture,
            previewController.mirrorPreview,
            previewController.lens,
        ) { imageCapture, mirrorPreview, lens ->
            Triple(imageCapture, mirrorPreview, lens == types.CameraLens.FRONT)
        }.collect { [imageCapture, mirrorPreview, frontFacing] ->
            controller.attach(imageCapture, mirrorPreview, frontFacing)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
