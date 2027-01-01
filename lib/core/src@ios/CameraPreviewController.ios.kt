import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import platform.AVFoundation.*
import platform.CoreMedia.CMTimeMake
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import types.CameraLens
import types.CameraStartConfig
import types.PreviewResolution
import kotlin.math.abs

@OptIn(ExperimentalForeignApi::class)
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {

    internal val sessions = MutableStateFlow<AVCaptureSession?>(null)

    /** Bound device, exposed so control modules (e.g. //lib/controls) can drive the torch. */
    val devices: StateFlow<AVCaptureDevice?>
        field = MutableStateFlow<AVCaptureDevice?>(null)

    /** Photo output attached to the session, exposed so capture modules can take photos. */
    val photoOutput: StateFlow<AVCapturePhotoOutput?>
        field = MutableStateFlow<AVCapturePhotoOutput?>(null)

    /** Video data output attached to the session, exposed so analysis modules can process frames. */
    val videoOutput: StateFlow<AVCaptureVideoDataOutput?>
        field = MutableStateFlow<AVCaptureVideoDataOutput?>(null)

    /** Movie file output attached to the session, exposed so record modules can record videos. */
    val movieOutput: StateFlow<AVCaptureMovieFileOutput?>
        field = MutableStateFlow<AVCaptureMovieFileOutput?>(null)

    /**
     * Current mirror setting, exposed so capture/record modules can align their output with
     * the preview (the preview layer mirrors exactly when this flag is set).
     */
    val mirrorPreview: StateFlow<Boolean>
        field = MutableStateFlow(false)

    private var currentSession: AVCaptureSession? = null
    private var previewSessionPreset: AVCaptureSessionPreset? = null

    /** Records the preview mirror setting so capture/record modules can follow it. */
    fun setMirrorPreview(mirrored: Boolean) {
        mirrorPreview.value = mirrored
    }

    /**
     * Switches the session to `AVCaptureSessionPresetPhoto` so `AVCapturePhotoOutput` delivers
     * full-sensor stills instead of preview-sized ones, and restores the preview preset when
     * disabled. The photo output is shared with the capture module, which keeps the flash and
     * mirroring settings in sync across the preset change.
     */
    fun setHighResCaptureEnabled(enabled: Boolean) {
        val session = currentSession ?: return
        val preset = if (enabled) AVCaptureSessionPresetPhoto else previewSessionPreset ?: return
        if (session.sessionPreset == preset) return

        session.beginConfiguration()
        try {
            if (session.canSetSessionPreset(preset)) {
                session.sessionPreset = preset
            }
        } finally {
            session.commitConfiguration()
        }
    }

    actual suspend fun start(startConfig: CameraStartConfig) = withContext(Dispatchers.Default) {
        val device = startConfig.cameraId?.let { cameraId ->
            AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
                .filterIsInstance<AVCaptureDevice>()
                .firstOrNull { it.uniqueID == cameraId }
                ?: throw IllegalStateException("Camera not found: $cameraId")
        } ?: run {
            val position = when (startConfig.lens) {
                CameraLens.BACK -> AVCaptureDevicePositionBack
                CameraLens.FRONT -> AVCaptureDevicePositionFront
            }

            val discovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
                deviceTypes = listOf(AVCaptureDeviceTypeBuiltInWideAngleCamera),
                mediaType = AVMediaTypeVideo,
                position = position,
            )

            discovery.devices.filterIsInstance<AVCaptureDevice>().firstOrNull()
                ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
                ?: throw IllegalStateException("No camera device available")
        }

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
        val output = AVCapturePhotoOutput()
        val movieOutput = AVCaptureMovieFileOutput()
        val videoOutput = AVCaptureVideoDataOutput().apply {
            alwaysDiscardsLateVideoFrames = true
            videoSettings = mapOf<Any?, Any?>(
                kCVPixelBufferPixelFormatTypeKey to kCVPixelFormatType_32BGRA
            )
        }

        val session = AVCaptureSession().apply {
            beginConfiguration()

            if (canAddInput(input)) {
                addInput(input)
            }

            if (canAddOutput(output)) {
                addOutput(output)
            }

            if (canAddOutput(movieOutput)) {
                addOutput(movieOutput)
            }

            if (canAddOutput(videoOutput)) {
                addOutput(videoOutput)
            }

            // Pick the supported capture preset closest to the requested resolution. AUTO keeps
            // the high-quality default instead of constraining the capture session.
            val targetPreset = resolveSessionPreset(this, startConfig.previewResolution)
            if (canSetSessionPreset(targetPreset)) {
                sessionPreset = targetPreset
            }
            previewSessionPreset = sessionPreset

            commitConfiguration()
            startRunning()
        }

        currentSession = session
        sessions.value = session
        devices.value = device
        photoOutput.value = output
        movieOutput.value = movieOutput
        this.videoOutput.value = videoOutput
    }

    actual fun stop() {
        val session = currentSession ?: return
        currentSession = null
        previewSessionPreset = null
        sessions.value = null
        devices.value = null
        photoOutput.value = null
        movieOutput.value = null
        videoOutput.value = null
        session.stopRunning()
        session.inputs.filterIsInstance<AVCaptureInput>().forEach { session.removeInput(it) }
        session.outputs.filterIsInstance<AVCaptureOutput>().forEach { session.removeOutput(it) }
    }
}

private data class PresetSize(val width: Int, val height: Int)

private val IOS_SESSION_PRESETS = listOf(
    AVCaptureSessionPreset352x288 to PresetSize(352, 288),
    AVCaptureSessionPreset640x480 to PresetSize(640, 480),
    AVCaptureSessionPreset1280x720 to PresetSize(1280, 720),
    AVCaptureSessionPreset1920x1080 to PresetSize(1920, 1080),
    AVCaptureSessionPreset3840x2160 to PresetSize(3840, 2160),
)

private fun resolveSessionPreset(
    session: AVCaptureSession,
    resolution: PreviewResolution,
): AVCaptureSessionPreset {
    if (resolution.isAuto) {
        return AVCaptureSessionPresetHigh
    }

    val targetWidth = resolution.width ?: return AVCaptureSessionPresetHigh
    val targetHeight = resolution.height ?: return AVCaptureSessionPresetHigh
    val targetArea = targetWidth.toLong() * targetHeight.toLong()

    val best = IOS_SESSION_PRESETS
        .filter { [preset, _] -> session.canSetSessionPreset(preset) }
        .minByOrNull { [_, size] ->
            val area = size.width.toLong() * size.height.toLong()
            val areaDelta = abs(area - targetArea)
            val dimensionDelta =
                abs(size.width - targetWidth).toLong() + abs(size.height - targetHeight).toLong()
            areaDelta * 1000L + dimensionDelta
        }

    return best?.first
        ?: AVCaptureSessionPresetHigh.takeIf { session.canSetSessionPreset(it) }
        ?: session.sessionPreset
}
