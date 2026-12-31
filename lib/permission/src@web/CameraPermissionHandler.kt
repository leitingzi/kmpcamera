@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.browser.window
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.mediacapture.MediaDeviceInfo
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

    private suspend fun hasAvailableCamera(): Boolean {
        if (!isCameraAPISupported()) {
            CameraLogger.warn("Media Capture API is not supported in this browser")
            return false
        }

        return suspendCancellableCoroutine { continuation ->
            val _ = window.navigator.mediaDevices.enumerateDevices().then(
                onFulfilled = { devices ->
                    val available = (0 until devices.length).any { index ->
                        val device: MediaDeviceInfo? = devices[index]
                        device?.kind == MediaDeviceKind.VIDEOINPUT
                    }

                    CameraLogger.debug("Video input devices available: $available")

                    if (continuation.isActive) {
                        continuation.resume(available)
                    }
                    null
                },
                onRejected = {
                    CameraLogger.warn("Failed to enumerate media devices")
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                    null
                }
            )
        }
    }

    suspend fun requestPermission(onResult: (Boolean) -> Unit) {
        if (!isSupported()) {
            CameraLogger.warn("No available camera found")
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
                    CameraLogger.debug("Camera permission granted")
                    onResult(true)
                    null
                },
                onRejected = {
                    CameraLogger.warn("Camera permission request rejected")
                    onResult(false)
                    null
                }
            )
        } catch (t: Throwable) {
            CameraLogger.error("Failed to request camera permission: ${t.message}", throwable = t)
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