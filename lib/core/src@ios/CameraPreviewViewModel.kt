import androidx.lifecycle.ViewModel
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import platform.AVFoundation.*

@OptIn(ExperimentalForeignApi::class)
class CameraPreviewViewModel : ViewModel() {

    val sessions: StateFlow<AVCaptureSession?>
        field = MutableStateFlow<AVCaptureSession?>(null)

    suspend fun bind() {
        val session = withContext(Dispatchers.Default) {

            val discovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
                deviceTypes = listOf(AVCaptureDeviceTypeBuiltInWideAngleCamera),
                mediaType = AVMediaTypeVideo,
                position = AVCaptureDevicePositionBack
            )

            val device = discovery.devices.filterIsInstance<AVCaptureDevice>().firstOrNull()
                ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
                ?: return@withContext null

            val input = AVCaptureDeviceInput(device, error = null)

            AVCaptureSession().apply {
                beginConfiguration()

                if (canAddInput(input)) {
                    addInput(input)
                    sessionPreset = AVCaptureSessionPresetHigh
                }

                commitConfiguration()
                startRunning()
            }
        } ?: return

        sessions.value = session

        try {
            awaitCancellation()
        } finally {
            withContext(Dispatchers.Default) {
                session.stopRunning()
                session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
            }
            sessions.value = null
        }
    }
}
