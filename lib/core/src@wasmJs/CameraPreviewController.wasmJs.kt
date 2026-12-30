import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStream
import org.w3c.dom.mediacapture.MediaStreamConstraints
import types.CameraLens
import kotlin.coroutines.resume

@OptIn(ExperimentalWasmJsInterop::class)
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController {

    private var activeVideo: HTMLVideoElement? = null
    private var activeStream: MediaStream? = null

    fun attach(video: HTMLVideoElement) {
        if (activeVideo === video) return
        activeVideo = video
        activeStream?.let { bindVideo(video, it) }
    }

    fun release() {
        stop()
        activeVideo = null
    }

    actual suspend fun start(lens: CameraLens) {
        val facing = when (lens) {
            CameraLens.BACK -> "environment"
            CameraLens.FRONT -> "user"
        }
        val constraints = cameraConstraints(facing)

        activeStream?.let(::stopStream)
        activeStream = null

        val stream = try {
            requestStream(constraints)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: throw IllegalStateException("Camera permission denied or unavailable")

        activeStream = stream
        activeVideo?.let { bindVideo(it, stream) }
    }

    actual fun stop() {
        activeStream?.let(::stopStream)
        activeStream = null
        activeVideo?.let(::stopPreview)
    }

    private suspend fun requestStream(constraints: MediaStreamConstraints): MediaStream? =
        suspendCancellableCoroutine { continuation ->
            @Suppress("UNUSED_VARIABLE")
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

// Kotlin/Wasm's MediaTrackConstraints builder emits null for every unset optional field,
// which makes getUserMedia reject with a TypeError (e.g. "advanced" cannot be converted to a sequence).
@OptIn(ExperimentalWasmJsInterop::class)
@JsFun("(facing) => ({ video: { facingMode: { ideal: facing } }, audio: false })")
private external fun cameraConstraints(facing: String): MediaStreamConstraints

@OptIn(ExperimentalWasmJsInterop::class)
@JsFun("(video) => { const result = video.play(); if (result && typeof result.catch === 'function') result.catch(() => {}); }")
private external fun playVideo(video: HTMLVideoElement)
