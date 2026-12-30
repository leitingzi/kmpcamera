@file:OptIn(ExperimentalWasmJsInterop::class)

object CameraPermissionHandler {

    fun isSupported(): Boolean {
        return isCameraSupported()
    }

    fun hasPermission(): Boolean? {
        return hasCameraPermission()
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
    """
        (async () => {
            try {
                const devices = await navigator.mediaDevices.enumerateDevices();
    
                return devices.some(device =>
                    device.kind === 'videoinput'
                );
            } catch (error) {
                return false;
            }
        })()
    """
)

@Suppress("RedundantNullableReturnType")
private fun hasCameraPermission(): Boolean? = js(
    """
        (async () => {
            if (!navigator.permissions ||
                typeof navigator.permissions.query !== 'function') {
                return null;
            }

            try {
                const result = await navigator.permissions.query({
                    name: 'camera'
                });

                return result.state === 'granted';
            } catch (error) {
                return null;
            }
        })()
    """
)

private fun requestCameraAccess(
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