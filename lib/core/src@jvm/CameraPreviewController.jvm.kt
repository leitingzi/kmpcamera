import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.bytedeco.javacv.OpenCVFrameGrabber
import org.bytedeco.opencv.opencv_videoio.VideoCapture
import types.CameraLens
import types.CameraStartConfig
import types.PreviewResolution
import java.awt.image.BufferedImage
import kotlin.time.Duration.Companion.milliseconds

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {

    /** Latest preview frame, exposed so analysis modules can process frames. */
    val frames: StateFlow<BufferedImage?>
        field = MutableStateFlow<BufferedImage?>(null)

    /** Bound camera device, exposed so control modules (e.g. //lib/controls) can drive it. */
    val camera: StateFlow<JvmCameraDevice?>
        field = MutableStateFlow<JvmCameraDevice?>(null)

    /**
     * Current mirror setting, exposed so capture/record modules can align their output with
     * the preview (the preview is rendered mirrored exactly when this flag is set).
     */
    val mirrorPreview: StateFlow<Boolean>
        field = MutableStateFlow(false)

    private var device: JvmCameraDevice? = null
    private var captureScope: CoroutineScope? = null

    /** Records the preview mirror setting so capture/record modules can follow it. */
    fun setMirrorPreview(mirrored: Boolean) {
        mirrorPreview.value = mirrored
    }

    actual suspend fun start(startConfig: CameraStartConfig): Unit = withContext(Dispatchers.IO) {
        stop()

        mirrorPreview.value = startConfig.mirrorPreview
        val opened = openCamera(startConfig.lens, startConfig.previewResolution)
        device = opened
        camera.value = opened

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        captureScope = scope
        val frameInterval = (1000.0 / startConfig.previewFps.last.toDouble()).milliseconds
        scope.launch {
            while (isActive) {
                val image = opened.grabImage() ?: break
                frames.value = image
                delay(frameInterval)
            }
        }
    }

    actual fun stop() {
        captureScope?.cancel()
        captureScope = null
        device?.release()
        device = null
        camera.value = null
        frames.value = null
    }

    private fun openCamera(lens: CameraLens, resolution: PreviewResolution): JvmCameraDevice {
        var foundDevice = false
        var lastError: Throwable? = null

        for (index in candidateIndices(lens)) {
            if (!isCameraAvailable(index)) {
                continue
            }
            foundDevice = true

            val grabber = OpenCVFrameGrabber(index)
            try {
                applyResolution(grabber, resolution)
                grabber.start()
                CameraLogger.info("Camera opened: index=$index, lens=$lens, resolution=$resolution")
                return JvmCameraDevice(index, grabber)
            } catch (throwable: Throwable) {
                lastError = throwable
                CameraLogger.warn("Failed to open camera at index $index: ${throwable.message}", throwable)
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

        if (foundDevice && lastError != null) {
            throw IllegalStateException("Unable to open camera: ${lastError.message}", lastError)
        }
        throw IllegalStateException("No camera device available")
    }

    private fun applyResolution(grabber: OpenCVFrameGrabber, resolution: PreviewResolution) {
        val width = resolution.width
        val height = resolution.height
        if (width == null || height == null) {
            return
        }

        // The backend treats these as requested capture dimensions and picks the closest
        // supported size; ignore failures so the camera still opens in AUTO-like behaviour.
        runCatching {
            grabber.setImageWidth(width)
            grabber.setImageHeight(height)
        }.onFailure {
            CameraLogger.warn(
                "Failed to request preview resolution ${width}x$height: ${it.message}",
                it,
            )
        }
    }

    private fun candidateIndices(lens: CameraLens): List<Int> {
        val remaining = (0 until MAX_CAMERA_INDEX).filter { it != 0 && it != 1 }
        return when (lens) {
            CameraLens.BACK -> listOf(0, 1) + remaining
            CameraLens.FRONT -> listOf(1, 0) + remaining
        }
    }

    private fun isCameraAvailable(index: Int): Boolean {
        var capture: VideoCapture? = null
        return try {
            capture = VideoCapture(index)
            capture.isOpened()
        } catch (throwable: Throwable) {
            CameraLogger.debug("Camera probe failed at index $index: ${throwable.message}", throwable)
            false
        } finally {
            runCatching {
                capture?.release()
            }.onFailure {
                CameraLogger.debug("Ignoring camera probe release error: ${it.message}", it)
            }
        }
    }

    private companion object {
        const val MAX_CAMERA_INDEX = 5
    }
}
