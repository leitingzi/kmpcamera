import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import org.bytedeco.javacv.OpenCVFrameGrabber
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_IOS_DEVICE_TORCH
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * JVM-side handle of a camera opened through JavaCV.
 *
 * Preview frames are grabbed by [OpenCVFrameGrabber] and converted to [BufferedImage]. Zoom is
 * applied digitally by cropping and scaling the preview frames, so it works with every desktop
 * camera. Torch control uses the OpenCV backend torch property on backends that expose it (for
 * example AVFoundation); [hasTorch] reports whether the current backend provides it.
 */
class JvmCameraDevice internal constructor(
    val index: Int,
    private val grabber: OpenCVFrameGrabber,
) {
    private val lock = Any()

    val minZoomRatio: Float = MIN_ZOOM_RATIO
    val maxZoomRatio: Float = MAX_ZOOM_RATIO

    @Volatile
    var zoomRatio: Float = MIN_ZOOM_RATIO
        private set

    @Volatile
    var isTorchEnabled: Boolean = false
        private set

    val hasTorch: Boolean = runCatching {
        grabber.getOption(TORCH_PROPERTY) >= 0.0
    }.getOrDefault(false)

    fun setZoomRatio(ratio: Float): Float {
        val clamped = if (ratio.isNaN()) {
            minZoomRatio
        } else {
            ratio.coerceIn(minZoomRatio, maxZoomRatio)
        }
        zoomRatio = clamped
        return clamped
    }

    fun setTorch(enabled: Boolean): Boolean {
        if (!hasTorch) {
            return false
        }

        synchronized(lock) {
            return try {
                grabber.setOption(TORCH_PROPERTY, if (enabled) 1.0 else 0.0)
                val actual = grabber.getOption(TORCH_PROPERTY)
                val applied = if (enabled) actual >= 0.5 else actual >= 0.0
                if (applied) {
                    isTorchEnabled = enabled
                } else {
                    CameraLogger.warn("Torch state was not applied: requested=$enabled, actual=$actual")
                }
                applied
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to set torch: ${throwable.message}", throwable)
                false
            }
        }
    }

    internal fun grabImage(): BufferedImage? = synchronized(lock) {
        val frame: Frame = runCatching { grabber.grab() }
            .onFailure { CameraLogger.debug("Failed to grab frame: ${it.message}", it) }
            .getOrNull() ?: return null

        // A fresh converter allocates a new BufferedImage; reusing one would return the same
        // instance every frame and StateFlow would conflate subsequent preview frames.
        val image = Java2DFrameConverter().getBufferedImage(frame) ?: return null
        // Desktop cameras are delivered horizontally mirrored by the OpenCV backend; un-mirror
        // frames so preview, capture and analysis all work on forward images like other platforms.
        val forward = unmirrorHorizontally(image)
        val ratio = zoomRatio
        if (ratio <= minZoomRatio) {
            forward
        } else {
            zoom(forward, ratio)
        }
    }

    /**
     * Grabs the next frame as a still photo, with the current digital zoom applied.
     * Exposed so capture modules can take photos on the desktop backend.
     */
    fun captureImage(): BufferedImage? = grabImage()

    internal fun release() {
        synchronized(lock) {
            runCatching {
                grabber.stop()
            }.onFailure {
                CameraLogger.debug("Ignoring camera stop error: ${it.message}", it)
            }

            runCatching {
                grabber.release()
            }.onFailure {
                CameraLogger.debug("Ignoring camera release error: ${it.message}", it)
            }
        }
    }

    private fun unmirrorHorizontally(source: BufferedImage): BufferedImage {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) {
            return source
        }

        val type = if (source.type == BufferedImage.TYPE_CUSTOM) {
            BufferedImage.TYPE_INT_ARGB
        } else {
            source.type
        }
        val output = BufferedImage(width, height, type)
        val graphics = output.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR,
            )
            graphics.drawImage(source, 0, 0, width, height, width, 0, 0, height, null)
        } finally {
            graphics.dispose()
        }
        return output
    }

    private fun zoom(source: BufferedImage, ratio: Float): BufferedImage {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) {
            return source
        }

        val cropWidth = (width / ratio).roundToInt().coerceIn(1, width)
        val cropHeight = (height / ratio).roundToInt().coerceIn(1, height)
        val x = (width - cropWidth) / 2
        val y = (height - cropHeight) / 2

        val type = if (source.type == BufferedImage.TYPE_CUSTOM) {
            BufferedImage.TYPE_INT_ARGB
        } else {
            source.type
        }
        val output = BufferedImage(width, height, type)
        val graphics = output.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR,
            )
            graphics.drawImage(source, 0, 0, width, height, x, y, x + cropWidth, y + cropHeight, null)
        } finally {
            graphics.dispose()
        }
        return output
    }

    companion object {
        const val MIN_ZOOM_RATIO = 1f
        const val MAX_ZOOM_RATIO = 4f

        // OpenCV exposes torch through this backend property (AVFoundation on Apple platforms).
        private const val TORCH_PROPERTY = CAP_PROP_IOS_DEVICE_TORCH
    }
}
