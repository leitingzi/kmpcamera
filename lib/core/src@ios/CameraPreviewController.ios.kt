import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import platform.AVFoundation.*
import platform.CoreMedia.CMTimeMake
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_32BGRA
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import types.CameraLens
import types.CameraStartConfig
import types.PreviewAspectRatio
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
    private var audioInput: AVCaptureDeviceInput? = null
    private var audioInputRequested: Boolean = false
    private var audioAccessRequested: Boolean = false

    /** Records the preview mirror setting so capture/record modules can follow it. */
    fun setMirrorPreview(mirrored: Boolean) {
        mirrorPreview.value = mirrored
    }

    /** Whether a microphone capture device is available for audio recording. */
    fun isAudioCaptureSupported(): Boolean =
        AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeAudio) != null

    /**
     * Adds or removes the microphone input on the active capture session. Returns true when
     * the session currently has a microphone input; false when no session is running, no
     * microphone is available, microphone access is denied or the permission request is
     * still pending (the request is started automatically when needed).
     */
    fun setAudioInputEnabled(enabled: Boolean): Boolean {
        audioInputRequested = enabled
        val session = currentSession ?: return false
        if (!enabled) return removeAudioInput(session)

        val status = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeAudio)
        return when (status) {
            AVAuthorizationStatusAuthorized -> addAudioInput(session)
            AVAuthorizationStatusDenied, AVAuthorizationStatusRestricted -> {
                removeAudioInput(session)
                CameraLogger.warn("Audio recording permission denied or restricted")
                false
            }
            AVAuthorizationStatusNotDetermined -> {
                requestAudioAccess(session)
                false
            }
            else -> false
        }
    }

    private fun requestAudioAccess(session: AVCaptureSession) {
        if (audioAccessRequested) return
        audioAccessRequested = true
        CameraLogger.info("Requesting microphone permission")
        AVCaptureDevice.requestAccessForMediaType(AVMediaTypeAudio) { granted ->
            dispatch_async(dispatch_get_main_queue()) {
                audioAccessRequested = false
                if (granted && audioInputRequested && currentSession === session) {
                    addAudioInput(session)
                }
            }
        }
    }

    private fun addAudioInput(session: AVCaptureSession): Boolean {
        if (audioInput != null) return true
        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeAudio)
        if (device == null) {
            CameraLogger.warn("Audio recording unavailable: no microphone device")
            return false
        }
        val input: AVCaptureDeviceInput = AVCaptureDeviceInput(device, error = null)
        session.beginConfiguration()
        try {
            if (!session.canAddInput(input)) {
                CameraLogger.warn("Audio recording unavailable: capture session rejected microphone input")
                return false
            }
            session.addInput(input)
            audioInput = input
            return true
        } finally {
            session.commitConfiguration()
        }
    }

    private fun removeAudioInput(session: AVCaptureSession): Boolean {
        val input = audioInput ?: return true
        session.beginConfiguration()
        try {
            session.removeInput(input)
            audioInput = null
        } finally {
            session.commitConfiguration()
        }
        return true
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
        val device = resolveDevice(startConfig)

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
        val movieFileOutput = AVCaptureMovieFileOutput()
        val videoDataOutput = AVCaptureVideoDataOutput().apply {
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

            if (canAddOutput(movieFileOutput)) {
                addOutput(movieFileOutput)
            }

            if (canAddOutput(videoDataOutput)) {
                addOutput(videoDataOutput)
            }

            // Pick the supported capture preset closest to the requested resolution and aspect
            // ratio. AUTO keeps the high-quality default instead of constraining the session.
            val targetPreset = resolveSessionPreset(
                session = this,
                resolution = startConfig.previewResolution,
                aspectRatio = startConfig.previewAspectRatio,
            )
            if (canSetSessionPreset(targetPreset)) {
                sessionPreset = targetPreset
            }
            previewSessionPreset = sessionPreset

            commitConfiguration()
            startRunning()
        }

        currentSession = session
        audioInput = null
        sessions.value = session
        devices.value = device
        photoOutput.value = output
        movieOutput.value = movieFileOutput
        videoOutput.value = videoDataOutput
    }

    /**
     * Resolves the capture device for [startConfig]. A [CameraStartConfig.physicalLensId]
     * selects the matching constituent physical lens (or physical device) instead of the
     * virtual/preset camera; otherwise the camera ID or facing selects the device.
     */
    private fun resolveDevice(startConfig: CameraStartConfig): AVCaptureDevice {
        val videoDevices = AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
            .filterIsInstance<AVCaptureDevice>()
        val cameraDevice = startConfig.cameraId?.let { cameraId ->
            videoDevices.firstOrNull { it.uniqueID == cameraId }
                ?: throw IllegalStateException("Camera not found: $cameraId")
        }

        val physicalLensId = startConfig.physicalLensId
        if (physicalLensId != null) {
            val lensDevice = resolvePhysicalLensDevice(
                videoDevices = videoDevices,
                cameraDevice = cameraDevice,
                physicalLensId = physicalLensId,
            ) ?: throw IllegalStateException("Physical lens not found: $physicalLensId")
            if (cameraDevice == null) {
                val position = when (startConfig.lens) {
                    CameraLens.BACK -> AVCaptureDevicePositionBack
                    CameraLens.FRONT -> AVCaptureDevicePositionFront
                }
                if (lensDevice.position != position) {
                    throw IllegalStateException("Physical lens not found: $physicalLensId")
                }
            }
            return lensDevice
        }

        if (cameraDevice != null) return cameraDevice

        val position = when (startConfig.lens) {
            CameraLens.BACK -> AVCaptureDevicePositionBack
            CameraLens.FRONT -> AVCaptureDevicePositionFront
        }

        val discovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
            deviceTypes = listOf(AVCaptureDeviceTypeBuiltInWideAngleCamera),
            mediaType = AVMediaTypeVideo,
            position = position,
        )

        return discovery.devices.filterIsInstance<AVCaptureDevice>().firstOrNull()
            ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
            ?: throw IllegalStateException("No camera device available")
    }

    private fun resolvePhysicalLensDevice(
        videoDevices: List<AVCaptureDevice>,
        cameraDevice: AVCaptureDevice?,
        physicalLensId: String,
    ): AVCaptureDevice? {
        if (cameraDevice != null) {
            if (cameraDevice.uniqueID == physicalLensId) return cameraDevice
            return cameraDevice.constituentDevices
                .filterIsInstance<AVCaptureDevice>()
                .firstOrNull { it.uniqueID == physicalLensId }
        }
        return videoDevices.firstOrNull { it.uniqueID == physicalLensId }
    }

    actual fun stop() {
        val session = currentSession ?: return
        currentSession = null
        previewSessionPreset = null
        audioInput = null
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
    aspectRatio: PreviewAspectRatio = PreviewAspectRatio.AUTO,
): AVCaptureSessionPreset {
    val supported = IOS_SESSION_PRESETS.filter { [preset, _] -> session.canSetSessionPreset(preset) }
    val ratio = aspectRatio.ratio

    if (resolution.isAuto && ratio == null) {
        return AVCaptureSessionPresetHigh
    }

    val candidates = if (ratio != null) {
        // iOS presets only cover 4:3 and 16:9 families; map other ratios (e.g. 1:1) to the
        // closest family and let the display viewport apply the exact ratio.
        val normalized = if (ratio >= 1f) ratio else 1f / ratio
        val targetRatio = if (abs(normalized - 16f / 9f) < abs(normalized - 4f / 3f)) {
            16f / 9f
        } else {
            4f / 3f
        }
        supported.filter { [_, size] ->
            abs(size.width.toFloat() / size.height.toFloat() - targetRatio) < 0.05f
        }.ifEmpty { supported }
    } else {
        supported
    }

    if (resolution.isAuto) {
        val targetArea = 1280L * 720L
        val bestForAuto = candidates.minByOrNull { [_, size] ->
            abs(size.width.toLong() * size.height.toLong() - targetArea)
        }
        return bestForAuto?.first
            ?: AVCaptureSessionPresetHigh.takeIf { session.canSetSessionPreset(it) }
            ?: session.sessionPreset
    }

    val targetWidth = resolution.width ?: return AVCaptureSessionPresetHigh
    val targetHeight = resolution.height ?: return AVCaptureSessionPresetHigh
    val targetArea = targetWidth.toLong() * targetHeight.toLong()

    val best = candidates.minByOrNull { [_, size] ->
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
