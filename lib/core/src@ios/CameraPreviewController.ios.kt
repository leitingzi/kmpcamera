import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import platform.AVFoundation.*
import platform.CoreMedia.CMTimeMake
import types.CameraLens
import types.CameraStartConfig

@OptIn(ExperimentalForeignApi::class)
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {

    internal val sessions = MutableStateFlow<AVCaptureSession?>(null)

    private val mutableDevices = MutableStateFlow<AVCaptureDevice?>(null)

    /** Bound device, exposed so control modules (e.g. //lib/controls) can drive the torch. */
    val devices: StateFlow<AVCaptureDevice?> = mutableDevices

    private var currentSession: AVCaptureSession? = null

    actual suspend fun start(startConfig: CameraStartConfig) = withContext(Dispatchers.Default) {
        val position = when (startConfig.lens) {
            CameraLens.BACK -> AVCaptureDevicePositionBack
            CameraLens.FRONT -> AVCaptureDevicePositionFront
        }

        val discovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
            deviceTypes = listOf(AVCaptureDeviceTypeBuiltInWideAngleCamera),
            mediaType = AVMediaTypeVideo,
            position = position,
        )

        val device = discovery.devices.filterIsInstance<AVCaptureDevice>().firstOrNull()
            ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
            ?: throw IllegalStateException("No camera device available")

        device.lockForConfiguration(null)

        try {
            val minFps = CMTimeMake(value = 1, timescale = startConfig.previewFps.first)
            val maxFps = CMTimeMake(value = 1, timescale = startConfig.previewFps.last)
            device.activeVideoMinFrameDuration = minFps
            device.activeVideoMaxFrameDuration = maxFps
        } finally {
            device.unlockForConfiguration()
        }

        val input = AVCaptureDeviceInput(device, error = null)

        val session = AVCaptureSession().apply {
            beginConfiguration()

            if (canAddInput(input)) {
                addInput(input)
                sessionPreset = AVCaptureSessionPresetHigh
            }

            commitConfiguration()
            startRunning()
        }

        currentSession = session
        sessions.value = session
        mutableDevices.value = device
    }

    actual fun stop() {
        val session = currentSession ?: return
        currentSession = null
        sessions.value = null
        mutableDevices.value = null
        session.stopRunning()
        session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
    }
}
