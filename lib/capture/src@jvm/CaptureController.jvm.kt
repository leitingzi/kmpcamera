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
import type.CaptureQuality
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import type.PhotoResolution
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.swing.SwingUtilities

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor() {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var device: JvmCameraDevice? = null
    private var mirrorPreview: Boolean = false
    private var callback: PhotoCaptureCallback? = null
    private var captureQuality: CaptureQuality = CaptureQuality.Standard
    private var originalResolution: PhotoResolution? = null
    private var highResApplied = false
    private var released = false

    /** Binds to the camera device currently used by the preview session. */
    fun attach(device: JvmCameraDevice?, mirrorPreview: Boolean) {
        this.mirrorPreview = mirrorPreview
        if (this.device === device) {
            return
        }

        this.device = device
        originalResolution = device?.resolutionOrNull()
        highResApplied = false
        applyQuality()
        refreshState()

        if (device == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
        } else {
            CameraLogger.info("Capture controller attached: ${state.value.targetResolution?.displayName ?: "unknown size"}")
        }
    }

    /**
     * The desktop backend has no separate still-capture stream: stills are grabbed from the
     * same OpenCV grabber as the preview. High-res mode asks the driver for the largest frame
     * size it accepts (from [HIGH_RES_CANDIDATES]) and restores the original size when leaving
     * the mode. Driver support varies, so this path is best-effort and also enlarges preview
     * and analysis frames.
     */
    actual fun setCaptureQuality(quality: CaptureQuality) {
        if (quality == captureQuality && state.value.captureQuality == quality) return
        captureQuality = quality
        state.value = state.value.copy(captureQuality = quality)
        applyQuality()
        refreshState()
    }

    private fun applyQuality() {
        val device = device ?: return
        when (captureQuality) {
            CaptureQuality.Standard -> {
                originalResolution?.let { device.setCaptureResolution(it.width, it.height) }
                originalResolution = null
                highResApplied = false
            }

            CaptureQuality.HighResolution -> {
                val base = originalResolution ?: device.resolutionOrNull()
                originalResolution = base
                val applied = HIGH_RES_CANDIDATES
                    .filter { (width, height) -> base == null || width.toLong() * height > base.pixelCount }
                    .firstOrNull { (width, height) -> device.setCaptureResolution(width, height) }
                highResApplied = applied != null
                if (applied == null) {
                    CameraLogger.warn("High-res capture unavailable: driver rejected larger frame sizes")
                    // A candidate may have applied its width before the height was rejected.
                    base?.let { device.setCaptureResolution(it.width, it.height) }
                } else {
                    CameraLogger.info("High-res capture enabled: ${applied.first}x${applied.second}")
                }
            }
        }
    }

    private fun refreshState() {
        state.value = state.value.copy(
            isAvailable = device != null,
            isCapturing = if (device == null) false else state.value.isCapturing,
            isHighResSupported = device != null,
            captureQuality = captureQuality,
            targetResolution = device?.resolutionOrNull(),
        )
    }

    private fun JvmCameraDevice.resolutionOrNull(): PhotoResolution? {
        val width = captureWidth
        val height = captureHeight
        return if (width > 0 && height > 0) PhotoResolution(width, height) else null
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

        val jpegQuality = if (current.isHighResEnabled && highResApplied) 0.95f else 0.75f
        CameraLogger.info("Capturing photo${if (current.isHighResEnabled) " (high resolution)" else ""}")
        state.value = current.copy(isCapturing = true)
        val mirrored = mirrorPreview

        scope.launch {
            val photo = try {
                device.captureImage()?.toCapturedPhoto(mirrored, jpegQuality)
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

/** Frame sizes tried when requesting a high-resolution still, largest first. */
private val HIGH_RES_CANDIDATES = listOf(
    3840 to 2160,
    2560 to 1440,
    1920 to 1080,
    1280 to 720,
)

/**
 * Flips the frame horizontally when [mirrored] is set so the photo looks like the mirrored
 * preview (the JVM preview renders mirrored exactly when the mirror setting is on).
 */
private fun BufferedImage.toCapturedPhoto(mirrored: Boolean, jpegQuality: Float): CapturedPhoto {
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

    val bytes = finalImage.encodeJpeg(jpegQuality)

    return CapturedPhoto(
        image = finalImage.toComposeImageBitmap(),
        bytes = bytes,
        width = finalImage.width,
        height = finalImage.height,
    )
}

/** Encodes the still photo as JPEG with an explicit quality (0.75f matches ImageIO's default). */
private fun BufferedImage.encodeJpeg(quality: Float): ByteArray {
    val writer = ImageIO.getImageWritersByFormatName("jpg").next()
    return ByteArrayOutputStream().use { output ->
        try {
            ImageIO.createImageOutputStream(output).use { stream ->
                writer.output = stream
                val param = writer.defaultWriteParam
                if (param.canWriteCompressed()) {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = quality
                }
                writer.write(null, IIOImage(this, null, null), param)
            }
        } finally {
            writer.dispose()
        }
        output.toByteArray()
    }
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
