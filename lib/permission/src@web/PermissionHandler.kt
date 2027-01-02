@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.browser.window
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.mediacapture.AUDIOINPUT
import org.w3c.dom.mediacapture.MediaDeviceInfo
import org.w3c.dom.mediacapture.MediaDeviceKind
import org.w3c.dom.mediacapture.VIDEOINPUT
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

object PermissionHandler {

    /** Browser permission prompts are one-shot; remember what was already granted this session. */
    private val granted = mutableSetOf<Permission>()

    suspend fun isSupported(permission: Permission): Boolean = when (permission) {
        Permission.Camera -> hasAvailableDevice(MediaDeviceKind.VIDEOINPUT, "video input")
        Permission.Microphone -> hasAvailableDevice(MediaDeviceKind.AUDIOINPUT, "audio input")
        Permission.Location -> isGeolocationSupportedJs()
        Permission.Notifications -> isNotificationSupportedJs()
        Permission.PhotoLibrary -> false
    }

    suspend fun hasPermission(permission: Permission): Boolean {
        if (permission in granted) return true

        val kind = permission.apiName() ?: return false
        val status = queryPermissionStatus(kind)
        CameraLogger.debug("Browser permission status ($kind): $status")

        if (status == "granted") {
            granted += permission
            return true
        }
        return false
    }

    /** Requests camera/microphone in one getUserMedia call, plus any other browser APIs. */
    fun requestPermission(
        permissions: List<Permission>,
        onResult: (Map<Permission, Boolean>) -> Unit,
    ) {
        val requested = permissions.distinct()
        if (requested.isEmpty()) {
            onResult(emptyMap())
            return
        }

        val results = mutableMapOf<Permission, Boolean>()

        fun record(permission: Permission, ok: Boolean) {
            results[permission] = ok
            if (ok) granted += permission
            if (results.size == requested.size) onResult(results.toMap())
        }

        val media = requested.filter { it == Permission.Camera || it == Permission.Microphone }
        if (media.isNotEmpty()) {
            requestMediaPermissionsJs(
                media.contains(Permission.Camera),
                media.contains(Permission.Microphone),
            ) { ok ->
                CameraLogger.debug("Media permission request result: granted=$ok")
                media.forEach { record(it, ok) }
            }
        }

        requested.filter { it !in media }.forEach { permission ->
            val kind = permission.apiName()
            if (kind == null) {
                record(permission, false)
            } else {
                requestBrowserPermissionJs(kind) { ok ->
                    CameraLogger.debug("$kind permission request result: granted=$ok")
                    record(permission, ok)
                }
            }
        }
    }

    private suspend fun hasAvailableDevice(kind: MediaDeviceKind, label: String): Boolean {
        if (!isMediaAPISupported()) {
            CameraLogger.warn("Media Capture API is not supported in this browser")
            return false
        }

        return suspendCancellableCoroutine { continuation ->
            val _ = window.navigator.mediaDevices.enumerateDevices().then(
                onFulfilled = { devices ->
                    val available = (0 until devices.length).any { index ->
                        val device: MediaDeviceInfo? = devices[index]
                        device?.kind == kind
                    }

                    CameraLogger.debug("$label devices available: $available")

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

    private suspend fun queryPermissionStatus(kind: String): String = suspendCoroutine { continuation ->
        queryPermissionStatusJs(kind) { status -> continuation.resume(status) }
    }

    private fun Permission.apiName(): String? = when (this) {
        Permission.Camera -> "camera"
        Permission.Microphone -> "microphone"
        Permission.Location -> "geolocation"
        Permission.Notifications -> "notifications"
        Permission.PhotoLibrary -> null
    }
}

private fun isMediaAPISupported(): Boolean = js(
    """
    !!(
        navigator.mediaDevices &&
        typeof navigator.mediaDevices.getUserMedia === 'function' &&
        typeof navigator.mediaDevices.enumerateDevices === 'function'
    )
    """
)

private fun isGeolocationSupportedJs(): Boolean = js(
    "!!(navigator.geolocation && typeof navigator.geolocation.getCurrentPosition === 'function')"
)

private fun isNotificationSupportedJs(): Boolean = js(
    "typeof Notification !== 'undefined' && typeof Notification.requestPermission === 'function'"
)

@JsFun(
    """(kind, callback) => {
    const permissions = navigator.permissions;
    if (!permissions || typeof permissions.query !== 'function') {
        callback('unsupported');
        return;
    }
    try {
        permissions.query({ name: kind }).then(
            (status) => callback(status && status.state ? status.state : 'unsupported'),
            () => callback('unsupported'),
        );
    } catch (e) {
        callback('unsupported');
    }
}""",
)
private external fun queryPermissionStatusJs(kind: String, callback: (String) -> Unit)

@JsFun(
    """(needVideo, needAudio, callback) => {
    const md = navigator.mediaDevices;
    if (!md || typeof md.getUserMedia !== 'function') {
        callback(false);
        return;
    }
    try {
        md.getUserMedia({ video: needVideo, audio: needAudio }).then(
            (stream) => {
                if (stream && typeof stream.getTracks === 'function') {
                    stream.getTracks().forEach((track) => track.stop());
                }
                callback(true);
            },
            () => callback(false),
        );
    } catch (e) {
        callback(false);
    }
}""",
)
private external fun requestMediaPermissionsJs(
    needVideo: Boolean,
    needAudio: Boolean,
    callback: (Boolean) -> Unit,
)

@JsFun(
    """(kind, callback) => {
    try {
        if (kind === 'geolocation') {
            if (!navigator.geolocation || typeof navigator.geolocation.getCurrentPosition !== 'function') {
                callback(false);
                return;
            }
            navigator.geolocation.getCurrentPosition(() => callback(true), () => callback(false));
        } else if (kind === 'notifications') {
            if (typeof Notification === 'undefined' || typeof Notification.requestPermission !== 'function') {
                callback(false);
                return;
            }
            const result = Notification.requestPermission();
            if (result && typeof result.then === 'function') {
                result.then((r) => callback(r === 'granted'), () => callback(false));
            } else {
                result((r) => callback(r === 'granted'));
            }
        } else {
            callback(false);
        }
    } catch (e) {
        callback(false);
    }
}""",
)
private external fun requestBrowserPermissionJs(kind: String, callback: (Boolean) -> Unit)
