@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStream
import org.w3c.dom.mediacapture.MediaStreamConstraints
import org.w3c.dom.mediacapture.MediaStreamTrack
import types.CameraLens
import types.CameraStartConfig
import types.PreviewAspectRatio
import types.PreviewResolution
import kotlin.coroutines.resume

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {
    /** Active preview video element, exposed so capture modules can grab frames. */
    var activeVideo: HTMLVideoElement? = null
        private set

    /** Video track of the active stream, exposed so control modules (e.g. //lib/controls) can drive it. */
    val videoTrack: StateFlow<MediaStreamTrack?>
        field = MutableStateFlow<MediaStreamTrack?>(null)

    /**
     * Facing mode of the active video track as reported by the browser (`"user"` or
     * `"environment"`), or `null` when no camera is active.
     */
    val facingMode: StateFlow<String?>
        field = MutableStateFlow<String?>(null)

    /** Active media stream, exposed so record modules can feed a MediaRecorder. */
    val mediaStream: StateFlow<MediaStream?>
        field = MutableStateFlow<MediaStream?>(null)

    /**
     * Current mirror setting, exposed so capture/record modules can align their output with
     * the preview. The visible video-mode preview is mirrored when this flag differs from
     * the front-facing ("user") facing mode, matching the CSS flip in [CameraPreviewVideoContent].
     */
    val mirrorPreview: StateFlow<Boolean>
        field = MutableStateFlow(false)

    private var activeStream: MediaStream? = null
    internal var previewFpsRange: IntRange = 60..60
        private set

    internal val targetFps: Int get() = previewFpsRange.last

    fun attach(video: HTMLVideoElement) {
        if (activeVideo === video) return
        activeVideo = video
        activeStream?.let { bindVideo(video, it) }
    }

    fun release() {
        stop()
        activeVideo = null
    }

    /** Records the preview mirror setting so capture/record modules can follow it. */
    fun setMirrorPreview(mirrored: Boolean) {
        mirrorPreview.value = mirrored
    }

    actual suspend fun start(startConfig: CameraStartConfig) {
        previewFpsRange = startConfig.previewFps
        if (startConfig.physicalLensId != null) {
            CameraLogger.warn(
                "Physical lens selection is not supported on Web; ignoring ${startConfig.physicalLensId}"
            )
        }

        val constraints = startConfig.cameraId?.let { cameraId ->
            cameraConstraintsForDevice(
                deviceId = cameraId,
                fps = previewFpsRange.last,
                resolution = startConfig.previewResolution,
                aspectRatio = startConfig.previewAspectRatio,
            )
        } ?: cameraConstraints(
            facing = when (startConfig.lens) {
                CameraLens.BACK -> "environment"
                CameraLens.FRONT -> "user"
            },
            fps = previewFpsRange.last,
            resolution = startConfig.previewResolution,
            aspectRatio = startConfig.previewAspectRatio,
        )

        activeStream?.let(::stopStream)
        activeStream = null
        videoTrack.value = null
        facingMode.value = null
        mediaStream.value = null

        val stream = try {
            requestStream(constraints)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: throw IllegalStateException("Camera permission denied or unavailable")

        activeStream = stream
        mediaStream.value = stream
        val videoTracks = stream.getVideoTracks()
        val track = if (videoTracks.length > 0) videoTracks[0] else null
        videoTrack.value = track
        facingMode.value = resolveFacingMode(track, startConfig.lens)
        activeVideo?.let { bindVideo(it, stream) }
    }

    actual fun stop() {
        activeStream?.let(::stopStream)
        activeStream = null
        videoTrack.value = null
        facingMode.value = null
        mediaStream.value = null
        activeVideo?.let(::stopPreview)
    }

    private suspend fun requestStream(constraints: MediaStreamConstraints): MediaStream? =
        suspendCancellableCoroutine { continuation ->
            @Suppress("UNUSED_VARIABLE", "unused")
            val ignored = window.navigator.mediaDevices.getUserMedia(constraints).then(
                onFulfilled = { stream ->
                    if (continuation.isActive) continuation.resume(stream)
                    else stopStream(stream)
                    null
                },
                onRejected = {
                    if (continuation.isActive) continuation.resume(null)
                    null
                },
            )
        }

    private fun bindVideo(video: HTMLVideoElement, stream: MediaStream) {
        video.autoplay = true
        video.muted = true
        video.playsInline = true
        video.srcObject = stream
        playVideo(video)
    }

    private fun stopPreview(video: HTMLVideoElement) {
        (video.srcObject as? MediaStream)?.let(::stopStream)
        video.srcObject = null
    }

    private fun stopStream(stream: MediaStream) {
        stream.getTracks().toList().forEach { it.stop() }
    }
}

private fun resolveFacingMode(track: MediaStreamTrack?, lens: CameraLens): String {
    val reported = track?.let(::trackFacingMode).orEmpty()
    if (reported.isNotEmpty()) return reported
    return when (lens) {
        CameraLens.FRONT -> "user"
        CameraLens.BACK -> "environment"
    }
}

private fun cameraConstraints(
    facing: String,
    fps: Int,
    resolution: PreviewResolution,
    aspectRatio: PreviewAspectRatio,
): MediaStreamConstraints = cameraConstraintsJs(
    facing,
    fps,
    resolution.width,
    resolution.height,
    aspectRatio.widthRatio,
    aspectRatio.heightRatio,
)

@JsFun("(facing, fps, width, height, ratioWidth, ratioHeight) => ({ video: { facingMode: { ideal: facing }, frameRate: { ideal: fps, max: fps }, ...(width && height ? { width: { ideal: width }, height: { ideal: height } } : {}), ...(ratioWidth && ratioHeight ? { aspectRatio: { ideal: ratioWidth / ratioHeight } } : {}) }, audio: false })")
private external fun cameraConstraintsJs(
    facing: String,
    fps: Int,
    width: Int?,
    height: Int?,
    ratioWidth: Int,
    ratioHeight: Int,
): MediaStreamConstraints

private fun cameraConstraintsForDevice(
    deviceId: String,
    fps: Int,
    resolution: PreviewResolution,
    aspectRatio: PreviewAspectRatio,
): MediaStreamConstraints = cameraConstraintsForDeviceJs(
    deviceId,
    fps,
    resolution.width,
    resolution.height,
    aspectRatio.widthRatio,
    aspectRatio.heightRatio,
)

@JsFun("(deviceId, fps, width, height, ratioWidth, ratioHeight) => ({ video: { deviceId: { exact: deviceId }, frameRate: { ideal: fps, max: fps }, ...(width && height ? { width: { ideal: width }, height: { ideal: height } } : {}), ...(ratioWidth && ratioHeight ? { aspectRatio: { ideal: ratioWidth / ratioHeight } } : {}) }, audio: false })")
private external fun cameraConstraintsForDeviceJs(
    deviceId: String,
    fps: Int,
    width: Int?,
    height: Int?,
    ratioWidth: Int,
    ratioHeight: Int,
): MediaStreamConstraints

@JsFun("(video) => { const result = video.play(); if (result && typeof result.catch === 'function') result.catch(() => {}); }")
private external fun playVideo(video: HTMLVideoElement)

@JsFun("""(track) => {
    try {
        const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
        const facing = settings ? settings.facingMode : '';
        return typeof facing === 'string' ? facing : '';
    } catch (error) {
        return '';
    }
}""")
private external fun trackFacingMode(track: MediaStreamTrack): String
