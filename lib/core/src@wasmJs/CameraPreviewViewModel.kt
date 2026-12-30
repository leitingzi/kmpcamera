@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.ConstrainDOMStringParameters
import org.w3c.dom.mediacapture.MediaStream
import org.w3c.dom.mediacapture.MediaStreamConstraints
import org.w3c.dom.mediacapture.MediaTrackConstraints
import kotlin.coroutines.resume
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.toJsBoolean
import kotlin.js.toJsString

class CameraPreviewViewModel : ViewModel() {

    private var activeVideo: HTMLVideoElement? = null
    private var bindJob: Job? = null

    fun attach(video: HTMLVideoElement) {
        if (activeVideo === video && bindJob?.isActive == true) return
        release()
        activeVideo = video
        bindJob = viewModelScope.launch {
            bind(video)
        }
    }

    fun release() {
        bindJob?.cancel()
        bindJob = null
        activeVideo?.let(::stopPreview)
        activeVideo = null
    }

    private suspend fun bind(video: HTMLVideoElement) {
        val constraints = MediaStreamConstraints(
            video = MediaTrackConstraints(
                facingMode = ConstrainDOMStringParameters(ideal = "environment".toJsString())
            ),
            audio = false.toJsBoolean(),
        )

        val stream = try {
            requestStream(constraints)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return

        try {
            video.srcObject = stream
            video.autoplay = true
            video.muted = true
            video.playsInline = true
            try {
                video.play().await<Nothing?>()
            } catch (_: Throwable) {
                // Ignore autoplay rejection and keep the stream until preview is released.
            }
            awaitCancellation()
        } finally {
            stopPreview(video)
        }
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

    private fun stopPreview(video: HTMLVideoElement) {
        (video.srcObject as? MediaStream)?.let(::stopStream)
        video.srcObject = null
    }

    private fun stopStream(stream: MediaStream) {
        stream.getTracks().toList().forEach { it.stop() }
    }
}
