import androidx.lifecycle.ViewModel
import com.github.sarxos.webcam.Webcam
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import kotlin.time.Duration.Companion.milliseconds

class CameraPreviewViewModel : ViewModel() {

    val frames: StateFlow<BufferedImage?>
        field = MutableStateFlow<BufferedImage?>(null)

    suspend fun bind() = withContext(Dispatchers.IO) {
        val webcam = runCatching { Webcam.getDefault() }.getOrNull() ?: return@withContext

        val opened = runCatching {
            webcam.viewSizes.firstOrNull()?.let { webcam.viewSize = it }
            webcam.open()
        }
        if (opened.isFailure) return@withContext

        try {
            while (isActive) {
                val image = runCatching { webcam.image }.getOrNull() ?: break
                frames.value = image
                delay(33L.milliseconds)
            }
        } finally {
            try {
                webcam.close()
            } catch (_: Exception) {
            }
            frames.value = null
        }
    }
}
