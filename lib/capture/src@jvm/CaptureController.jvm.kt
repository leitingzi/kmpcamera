import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor() {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var device: JvmCameraDevice? = null
    private var mirrorPreview: Boolean = false
    private var callback: PhotoCaptureCallback? = null
    private var released = false

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?, mirrorPreview: Boolean) {
        this.mirrorPreview = mirrorPreview
        if (this.device === device) {
            return
        }

        this.device = device
        state.value = state.value.copy(
            isAvailable = device != null,
            isCapturing = if (device == null) false else state.value.isCapturing,
        )

        if (device == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
        } else {
            CameraLogger.info("Capture controller attached")
        }
    }

    actual fun capture() {
        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot capture: camera unavailable")
            return
        }
        if (current.isCapturing) {
            CameraLogger.debug("Capture already in progress")
            return
        }

        CameraLogger.info("Capturing photo")
        state.value = current.copy(isCapturing = true)
        val mirrored = mirrorPreview

        scope.launch {
            val photo = try {
                device.captureImage()?.toCapturedPhoto(mirrored)
            } catch (throwable: Throwable) {
                CameraLogger.error("Photo capture failed: ${throwable.message}", throwable)
                null
            }

            SwingUtilities.invokeLater {
                finishCapture(photo)
            }
        }
    }

    actual fun setCallback(callback: PhotoCaptureCallback?) {
        this.callback = callback
    }

    actual fun release() {
        released = true
        device = null
        callback = null
        scope.cancel()
        state.value = CaptureState()
    }

    private fun finishCapture(photo: CapturedPhoto?) {
        if (released) return
        state.value = state.value.copy(
            isCapturing = false,
            lastPhoto = photo ?: state.value.lastPhoto,
        )
        if (photo != null) {
            callback?.onPhotoCaptured(photo)
        }
    }
}

/**
 * Flips the frame horizontally when [mirrored] is set so the photo looks like the mirrored
 * preview (the JVM preview renders mirrored exactly when the mirror setting is on).
 */
private fun BufferedImage.toCapturedPhoto(mirrored: Boolean): CapturedPhoto {
    val encoded = if (colorModel.hasAlpha()) {
        val rgb = BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR)
        val graphics = rgb.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            graphics.drawImage(this, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        rgb
    } else {
        this
    }

    val finalImage = if (mirrored) encoded.mirrored() else encoded

    val bytes = ByteArrayOutputStream().use { output ->
        if (!ImageIO.write(finalImage, "jpg", output)) {
            throw IllegalStateException("Failed to encode captured photo")
        }
        output.toByteArray()
    }

    return CapturedPhoto(
        image = finalImage.toComposeImageBitmap(),
        bytes = bytes,
        width = finalImage.width,
        height = finalImage.height,
    )
}

private fun BufferedImage.mirrored(): BufferedImage {
    val result = BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR)
    val graphics = result.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.scale(-1.0, 1.0)
        graphics.drawImage(this, -width, 0, null)
    } finally {
        graphics.dispose()
    }
    return result
}

@Composable
internal actual fun rememberPlatformCaptureController(
    previewController: CameraPreviewController,
): PlatformCaptureController {
    val controller = remember { PlatformCaptureController() }

    LaunchedEffect(previewController, controller) {
        combine(previewController.camera, previewController.mirrorPreview) { device, mirror ->
            device to mirror
        }.collect { [device, mirror] ->
            controller.attach(device, mirror)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
