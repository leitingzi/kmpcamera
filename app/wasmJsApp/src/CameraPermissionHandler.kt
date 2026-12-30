@file:OptIn(ExperimentalWasmJsInterop::class)

package org.example.kmpcamera

object CameraPermissionHandler {

    fun isSupported(): Boolean {
        return isCameraSupported()
    }

    fun requestPermission(onResult: (Boolean) -> Unit) {
        requestCameraAccess(
            onGranted = {
                onResult(true)
            },
            onDenied = { error ->
                println("Camera permission denied: $error")
                onResult(false)
            }
        )
    }
}

private fun isCameraSupported(): Boolean = js(
    "!!(navigator.mediaDevices && navigator.mediaDevices.getUserMedia)"
)

fun requestCameraAccess(
    onGranted: () -> Unit,
    onDenied: (String) -> Unit
): Unit = js(
    """
    {
        const mediaDevices = navigator.mediaDevices;

        if (!mediaDevices || !mediaDevices.getUserMedia) {
            onDenied("Camera API is not supported");
            return;
        }

        mediaDevices.getUserMedia({
            video: true,
            audio: false
        })
        .then(stream => {
            stream.getTracks().forEach(track => track.stop());
            onGranted();
        })
        .catch(error => {
            onDenied(error.message || String(error));
        });
    }
    """
)