@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.browser.window
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.mediacapture.MediaDeviceKind
import org.w3c.dom.mediacapture.MediaStreamConstraints
import org.w3c.dom.mediacapture.VIDEOINPUT
import kotlin.coroutines.resume

object CameraPermissionHandler {

    private var permissionGranted = false

    suspend fun isSupported(): Boolean = hasAvailableCamera()

    fun hasPermission(): Boolean? {
        return if (permissionGranted) true else null
    }

    suspend fun requestPermission(onResult: (Boolean) -> Unit) {
        if (!isSupported()) {
            onResult(false)
            return
        }

        val constraints = MediaStreamConstraints(
            video = true.toJsBoolean(),
            audio = false.toJsBoolean(),
        )

        try {
            @Suppress("UNUSED_VARIABLE")
            val ignored = window.navigator.mediaDevices.getUserMedia(constraints).then(
                onFulfilled = { stream ->
                    stream.getTracks().toList().forEach { it.stop() }
                    permissionGranted = true
                    onResult(true)
                    null
                },
                onRejected = {
                    onResult(false)
                    null
                }
            )
        } catch (_: Throwable) {
            onResult(false)
        }
    }
}

private fun isCameraAPISupported(): Boolean = js(
    """
    !!(
        navigator.mediaDevices &&
        typeof navigator.mediaDevices.getUserMedia === 'function' &&
        typeof navigator.mediaDevices.enumerateDevices === 'function'
    )
    """
)

private suspend fun hasAvailableCamera(): Boolean {
    if (!isCameraAPISupported()) {
        return false
    }

    return suspendCancellableCoroutine { continuation ->
        val _ = window.navigator.mediaDevices.enumerateDevices().then(
            onFulfilled = { devices ->
                val available = (0 until devices.length).any { index ->
                    devices[index]?.kind == MediaDeviceKind.VIDEOINPUT
                }

                if (continuation.isActive) {
                    continuation.resume(available)
                }
                null
            },
            onRejected = {
                if (continuation.isActive) {
                    continuation.resume(false)
                }
                null
            }
        )
    }
}
