import org.bytedeco.javacv.Frame
import org.bytedeco.javacv.Java2DFrameConverter
import org.bytedeco.javacv.OpenCVFrameGrabber
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_AUTO_EXPOSURE
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_AUTO_WB
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_AUTOFOCUS
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_BACKEND
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_EXPOSURE
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_FRAME_HEIGHT
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_FRAME_WIDTH
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_FOCUS
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_IOS_DEVICE_TORCH
import org.bytedeco.opencv.global.opencv_videoio.CAP_PROP_WB_TEMPERATURE
import org.bytedeco.opencv.global.opencv_videoio.CAP_V4L2
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.ln
import kotlin.math.pow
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

    private val backend: Int = runCatching {
        grabber.getOption(CAP_PROP_BACKEND).toInt()
    }.getOrDefault(0)

    /** OpenCV exposes manual focus through CAP_PROP_FOCUS on backends that support the control. */
    val hasManualFocus: Boolean = supports(CAP_PROP_FOCUS)

    /** OpenCV exposes manual exposure through CAP_PROP_EXPOSURE + CAP_PROP_AUTO_EXPOSURE. */
    val hasManualExposure: Boolean = supports(CAP_PROP_EXPOSURE) && supports(CAP_PROP_AUTO_EXPOSURE)

    /** CAP_PROP_WB_TEMPERATURE is in Kelvin; only usable after disabling CAP_PROP_AUTO_WB. */
    val hasWhiteBalance: Boolean = supports(CAP_PROP_WB_TEMPERATURE) && supports(CAP_PROP_AUTO_WB)

    /** Raw backend-specific focus property value. */
    val focus: Float get() = option(CAP_PROP_FOCUS)

    /** Raw backend-specific exposure property value. */
    val exposure: Float get() = option(CAP_PROP_EXPOSURE)

    /** Current white balance color temperature in Kelvin. */
    val colorTemperature: Float get() = option(CAP_PROP_WB_TEMPERATURE)

    /** Width of the frames delivered by the grabber, or -1 when the backend does not report it. */
    val captureWidth: Int get() = option(CAP_PROP_FRAME_WIDTH).toInt()

    /** Height of the frames delivered by the grabber, or -1 when the backend does not report it. */
    val captureHeight: Int get() = option(CAP_PROP_FRAME_HEIGHT).toInt()

    val isAutoFocusEnabled: Boolean get() = option(CAP_PROP_AUTOFOCUS) >= 0.5

    val isAutoWhiteBalanceEnabled: Boolean get() = option(CAP_PROP_AUTO_WB) >= 0.5

    val isAutoExposureEnabled: Boolean
        get() = if (backend == CAP_V4L2) {
            option(CAP_PROP_AUTO_EXPOSURE) >= 2.5
        } else {
            option(CAP_PROP_AUTO_EXPOSURE) >= 0.5
        }

    /** Approximate exposure duration range in milliseconds for the active backend. */
    val minExposureTimeMs: Float
        get() = if (backend == CAP_V4L2) 0.1f else (1000f * 2f.pow(EXPOSURE_LOG_MIN))
    val maxExposureTimeMs: Float
        get() = if (backend == CAP_V4L2) 1000f else (1000f * 2f.pow(EXPOSURE_LOG_MAX))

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

    /** Switches CAP_PROP_AUTOFOCUS; returns `false` when the backend rejected the change. */
    fun setAutoFocus(enabled: Boolean): Boolean = write(CAP_PROP_AUTOFOCUS, if (enabled) 1.0 else 0.0)

    /**
     * Requests a different grabber frame size for still captures. OpenCV backends expose this
     * through `CAP_PROP_FRAME_WIDTH`/`CAP_PROP_FRAME_HEIGHT`; support and the accepted sizes
     * vary by driver, and changing them also affects preview and analysis frames.
     * Returns `true` only when the backend reads back both requested dimensions.
     */
    fun setCaptureResolution(width: Int, height: Int): Boolean =
        write(CAP_PROP_FRAME_WIDTH, width.toDouble()) &&
            write(CAP_PROP_FRAME_HEIGHT, height.toDouble())

    /** Sets the raw CAP_PROP_FOCUS value; returns the value read back from the backend. */
    fun setFocus(value: Float): Float {
        write(CAP_PROP_FOCUS, value.toDouble())
        return focus
    }

    /** Switches CAP_PROP_AUTO_EXPOSURE with the backend's manual/auto convention. */
    fun setAutoExposure(enabled: Boolean): Boolean {
        val value = if (backend == CAP_V4L2) {
            if (enabled) AUTO_EXPOSURE_V4L2 else MANUAL_EXPOSURE_V4L2
        } else if (enabled) {
            AUTO_EXPOSURE_LOG2
        } else {
            MANUAL_EXPOSURE_LOG2
        }
        return write(CAP_PROP_AUTO_EXPOSURE, value)
    }

    /** Sets the raw CAP_PROP_EXPOSURE value; returns the value read back from the backend. */
    fun setExposure(value: Float): Float {
        write(CAP_PROP_EXPOSURE, value.toDouble())
        return exposure
    }

    /** Switches CAP_PROP_AUTO_WB; returns `false` when the backend rejected the change. */
    fun setAutoWhiteBalance(enabled: Boolean): Boolean =
        write(CAP_PROP_AUTO_WB, if (enabled) 1.0 else 0.0)

    /** Sets CAP_PROP_WB_TEMPERATURE in Kelvin; returns the value read back from the backend. */
    fun setColorTemperature(kelvin: Float): Float {
        write(CAP_PROP_WB_TEMPERATURE, kelvin.toDouble())
        return colorTemperature
    }

    /** Converts milliseconds into the raw CAP_PROP_EXPOSURE value of the active backend. */
    fun exposureRawForMs(timeMs: Float): Float = if (backend == CAP_V4L2) {
        timeMs * 10f
    } else {
        (ln((timeMs / 1000f).toDouble()) / ln(2.0)).toFloat()
            .coerceIn(EXPOSURE_LOG_MIN, EXPOSURE_LOG_MAX)
    }

    /** Converts a raw CAP_PROP_EXPOSURE value into milliseconds. */
    fun exposureMsForRaw(raw: Float): Float = if (backend == CAP_V4L2) {
        raw / 10f
    } else {
        1000f * 2f.pow(raw)
    }

    private fun supports(property: Int): Boolean = synchronized(lock) {
        runCatching { grabber.getOption(property) >= 0.0 }.getOrDefault(false)
    }

    private fun option(property: Int): Float = synchronized(lock) {
        runCatching { grabber.getOption(property).toFloat() }.getOrDefault(-1f)
    }

    private fun write(property: Int, value: Double): Boolean = synchronized(lock) {
        try {
            grabber.setOption(property, value)
            kotlin.math.abs(grabber.getOption(property) - value) < 0.5
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set camera property $property: ${throwable.message}", throwable)
            false
        }
    }

    // Reused across grabs; getBufferedImage returns the converter's internal BufferedImage
    // (the same instance every frame), so grabImage copies it into a fresh output image to
    // keep StateFlow values distinct while avoiding converter reallocations per frame.
    private val converter = Java2DFrameConverter()

    internal fun grabImage(): BufferedImage? = synchronized(lock) {
        val frame: Frame = runCatching { grabber.grab() }
            .onFailure { CameraLogger.debug("Failed to grab frame: ${it.message}", it) }
            .getOrNull() ?: return null

        val image = converter.getBufferedImage(frame) ?: return null

        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null

        // Desktop cameras are delivered horizontally mirrored by the OpenCV backend; un-mirror
        // frames so preview, capture and analysis all work on forward images like other
        // platforms. Digital zoom is a centered crop scaled back to the full size. Flipping is
        // expressed by swapping the horizontal source coordinates, so crop, zoom scale and
        // un-mirror all happen in a single drawImage into one fresh BufferedImage — the only
        // per-frame allocation on this path.
        val ratio = zoomRatio
        val cropWidth = (width / ratio).roundToInt().coerceIn(1, width)
        val cropHeight = (height / ratio).roundToInt().coerceIn(1, height)
        val cropX = (width - cropWidth) / 2
        val cropY = (height - cropHeight) / 2

        val type = if (image.type == BufferedImage.TYPE_CUSTOM) {
            BufferedImage.TYPE_INT_ARGB
        } else {
            image.type
        }
        val output = BufferedImage(width, height, type)
        val graphics = output.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR,
            )
            graphics.drawImage(
                image,
                0, 0, width, height,
                cropX + cropWidth, cropY, cropX, cropY + cropHeight,
                null,
            )
        } finally {
            graphics.dispose()
        }
        return output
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

    companion object {
        const val MIN_ZOOM_RATIO = 1f
        const val MAX_ZOOM_RATIO = 4f

        // OpenCV exposes torch through this backend property (AVFoundation on Apple platforms).
        private const val TORCH_PROPERTY = CAP_PROP_IOS_DEVICE_TORCH

        // V4L2: 1 = manual, 3 = auto. DirectShow/MSMF: 0.25 = manual, 0.75 = auto.
        private const val MANUAL_EXPOSURE_V4L2 = 1.0
        private const val AUTO_EXPOSURE_V4L2 = 3.0
        private const val MANUAL_EXPOSURE_LOG2 = 0.25
        private const val AUTO_EXPOSURE_LOG2 = 0.75

        // DirectShow/MSMF exposure is log2(seconds) in discrete stops.
        private const val EXPOSURE_LOG_MIN = -13f
        private const val EXPOSURE_LOG_MAX = 0f

        // Common UVC focus property range and white balance temperature range (Kelvin).
        const val MAX_FOCUS_RAW = 255f
        const val MIN_COLOR_TEMPERATURE = 2500
        const val MAX_COLOR_TEMPERATURE = 10000
    }
}
