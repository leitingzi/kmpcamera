@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.suspendCancellableCoroutine
import types.CameraDeviceInfo
import kotlin.coroutines.resume

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraEnumerator {
    actual suspend fun enumerate(): List<CameraDeviceInfo> {
        if (!supportsEnumeration()) {
            CameraLogger.warn("Media Capture API does not support device enumeration")
            return emptyList()
        }

        val entries = suspendCancellableCoroutine { continuation ->
            enumerateVideoInputsJs { pairs ->
                if (continuation.isActive) continuation.resume(pairs)
            }
        }

        val tokens = entries.split('\u0000')
        val cameras = mutableListOf<CameraDeviceInfo>()
        var index = 0
        while (index + 1 < tokens.size) {
            val id = tokens[index]
            val label = tokens[index + 1]
            index += 2
            // Browsers return a placeholder entry with a blank deviceId until camera permission
            // is granted; it cannot be used to open a camera.
            if (id.isBlank()) continue
            cameras += CameraDeviceInfo(
                id = id,
                displayName = label.ifBlank { "Camera ${cameras.size + 1}" },
                lens = null,
            )
        }
        return cameras
    }
}

@Composable
actual fun rememberCameraEnumerator(): CameraEnumerator = remember { CameraEnumerator() }

private fun supportsEnumeration(): Boolean = js(
    """
    !!(
        navigator.mediaDevices &&
        typeof navigator.mediaDevices.enumerateDevices === 'function'
    )
    """
)

/**
 * Resolves video-input device IDs and labels as a NUL-separated [id, label, ...] string.
 *
 * Passing a plain string to the callback avoids Kotlin/Wasm external-interface casts on
 * browser objects.
 */
@JsFun(
    """(callback) => {
    const md = navigator.mediaDevices;
    if (!md || typeof md.enumerateDevices !== 'function') {
        callback('');
        return;
    }
    md.enumerateDevices().then(
        (devices) => callback(devices
            .filter((d) => d && d.kind === 'videoinput' && typeof d.deviceId === 'string' && d.deviceId)
            .flatMap((d) => [d.deviceId, typeof d.label === 'string' ? d.label : ''])
            .join('\u0000')),
        () => callback(''),
    );
}""",
)
private external fun enumerateVideoInputsJs(callback: (String) -> Unit)
