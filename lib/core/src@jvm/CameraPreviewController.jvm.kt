import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.bytedeco.javacv.OpenCVFrameGrabber
import types.CameraLens
import types.CameraStartConfig
import types.PreviewAspectRatio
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
        if (startConfig.physicalLensId != null) {
            CameraLogger.warn(
                "Physical lens selection is not supported on JVM; ignoring ${startConfig.physicalLensId}"
            )
        }
        val opened = openCamera(
            cameraId = startConfig.cameraId,
            lens = startConfig.lens,
            resolution = startConfig.previewResolution,
            aspectRatio = startConfig.previewAspectRatio,
        )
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

    private fun openCamera(
        cameraId: String?,
        lens: CameraLens,
        resolution: PreviewResolution,
        aspectRatio: PreviewAspectRatio,
    ): JvmCameraDevice {
        val candidateIndices = cameraId?.let { id ->
            val index = id.toIntOrNull()
                ?.takeIf { it in 0 until JVM_MAX_CAMERA_INDEX }
                ?: throw IllegalStateException("Camera not found: $id")
            listOf(index)
        } ?: candidateIndices(lens)

        var foundDevice = false
        var lastError: Throwable? = null

        for (index in candidateIndices) {
            if (!isJvmCameraAvailable(index)) {
                continue
            }
            foundDevice = true

            val grabber = OpenCVFrameGrabber(index)
            try {
                applyResolution(grabber, resolution, aspectRatio)
                grabber.start()
                CameraLogger.info(
                    "Camera opened: index=$index, lens=$lens, resolution=$resolution, aspectRatio=$aspectRatio"
                )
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

        if (cameraId != null) {
            throw IllegalStateException("Camera not found: $cameraId")
        }
        if (foundDevice && lastError != null) {
            throw IllegalStateException("Unable to open camera: ${lastError.message}", lastError)
        }
        throw IllegalStateException("No camera device available")
    }

    private fun applyResolution(
        grabber: OpenCVFrameGrabber,
        resolution: PreviewResolution,
        aspectRatio: PreviewAspectRatio,
    ) {
        val width = resolution.width
        val height = resolution.height
        if (width == null || height == null) {
            return
        }

        val (targetWidth, targetHeight) = aspectRatio.fitStreamSize(width, height)
            ?: (width to height)

        // The backend treats these as requested capture dimensions and picks the closest
        // supported size; ignore failures so the camera still opens in AUTO-like behaviour.
        runCatching {
            grabber.setImageWidth(targetWidth)
            grabber.setImageHeight(targetHeight)
        }.onFailure {
            CameraLogger.warn(
                "Failed to request preview resolution ${targetWidth}x$targetHeight: ${it.message}",
                it,
            )
        }
    }

    private fun candidateIndices(lens: CameraLens): List<Int> {
        val remaining = (0 until JVM_MAX_CAMERA_INDEX).filter { it != 0 && it != 1 }
        return when (lens) {
            CameraLens.BACK -> listOf(0, 1) + remaining
            CameraLens.FRONT -> listOf(1, 0) + remaining
        }
    }
}
