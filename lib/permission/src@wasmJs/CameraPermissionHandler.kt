@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.browser.window
import org.w3c.dom.mediacapture.MediaStreamConstraints

object CameraPermissionHandler {

    private var permissionGranted = false

    fun isSupported(): Boolean = isCameraSupported()

    fun hasPermission(): Boolean? {
        return if (permissionGranted) true else null
    }

    fun requestPermission(onResult: (Boolean) -> Unit) {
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

private fun isCameraSupported(): Boolean = js("!!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia)")
