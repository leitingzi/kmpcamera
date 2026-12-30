import com.github.sarxos.webcam.Webcam
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import types.CameraStartConfig
import java.awt.image.BufferedImage
import kotlin.time.Duration.Companion.milliseconds

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {

    internal val frames = MutableStateFlow<BufferedImage?>(null)

    private var webcam: Webcam? = null
    private var captureScope: CoroutineScope? = null

    actual suspend fun start(startConfig: CameraStartConfig): Unit = withContext(Dispatchers.IO) {
        // webcam-capture does not expose lens selection; keep the API uniform by ignoring it.
        val camera = runCatching { Webcam.getDefault() }.getOrNull()
            ?: throw IllegalStateException("No camera device available")

        val opened = runCatching {
            camera.viewSizes.firstOrNull()?.let { camera.viewSize = it }
            camera.open()
        }

        if (opened.isFailure) {
            throw opened.exceptionOrNull() ?: IllegalStateException("Unable to open camera")
        }

        webcam = camera
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        captureScope = scope
        scope.launch {
            while (isActive) {
                val image = runCatching { camera.image }.getOrNull() ?: break
                frames.value = image

                val fps = 1000.0 / startConfig.previewFps.last.toDouble()
                delay(fps.milliseconds)
            }
        }
    }

    actual fun stop() {
        captureScope?.cancel()
        captureScope = null
        try {
            webcam?.close()
        } catch (_: Exception) {
            // Ignore errors while closing the device.
        }
        webcam = null
        frames.value = null
    }
}
