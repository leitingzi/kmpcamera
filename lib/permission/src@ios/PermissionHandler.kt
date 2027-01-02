@file:OptIn(ExperimentalForeignApi::class)

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHPhotoLibrary
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

object PermissionHandler {

    // UNUserNotificationCenter only exposes its status asynchronously; the last known result is
    // kept here so the synchronous status probe used by PermissionCheckEffect stays simple.
    private var notificationsGranted = false

    fun isSupported(permission: Permission): Boolean = when (permission) {
        Permission.Camera, Permission.Microphone, Permission.PhotoLibrary, Permission.Notifications -> true
        Permission.Location -> {
            CameraLogger.warn("Location permission requires a CLLocationManager delegate on iOS")
            false
        }
    }

    fun hasPermission(permission: Permission): Boolean = when (permission) {
        Permission.Camera -> mediaStatus(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
        Permission.Microphone -> mediaStatus(AVMediaTypeAudio) == AVAuthorizationStatusAuthorized
        Permission.PhotoLibrary -> photoStatus() in listOf(PHAuthorizationStatusAuthorized, PHAuthorizationStatusLimited)
        Permission.Notifications -> notificationsGranted
        Permission.Location -> false
    }

    /** Fires every request at once and reports the combined result after the last callback. */
    fun requestPermission(
        permissions: List<Permission>,
        onResult: (Map<Permission, Boolean>) -> Unit,
    ) {
        val requested = permissions.distinct()
        val results = mutableMapOf<Permission, Boolean>()

        fun complete(permission: Permission, granted: Boolean) {
            // AVFoundation/PhotoKit/UNUserNotificationCenter callbacks run on arbitrary queues;
            // hop back to the main queue before touching Compose state.
            dispatch_async(dispatch_get_main_queue()) {
                results[permission] = granted
                if (results.size == requested.size) onResult(results.toMap())
            }
        }

        requested.forEach { permission ->
            when (permission) {
                Permission.Camera -> requestMedia(AVMediaTypeVideo) { complete(permission, it) }
                Permission.Microphone -> requestMedia(AVMediaTypeAudio) { complete(permission, it) }
                Permission.PhotoLibrary -> requestPhotoLibrary { complete(permission, it) }
                Permission.Notifications -> requestNotifications { complete(permission, it) }
                Permission.Location -> complete(permission, false)
            }
        }
    }

    private fun mediaStatus(mediaType: String?): Long =
        AVCaptureDevice.authorizationStatusForMediaType(mediaType)

    private fun requestMedia(mediaType: String?, onResult: (Boolean) -> Unit) {
        val status = mediaStatus(mediaType)
        CameraLogger.debug("Media authorization status ($mediaType): $status")

        when (status) {
            AVAuthorizationStatusAuthorized -> onResult(true)
            AVAuthorizationStatusNotDetermined ->
                AVCaptureDevice.requestAccessForMediaType(mediaType) { granted ->
                    CameraLogger.debug("Media access request result ($mediaType): granted=$granted")
                    onResult(granted)
                }
            else -> onResult(false)
        }
    }

    private fun photoStatus(): Long =
        PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite)

    private fun requestPhotoLibrary(onResult: (Boolean) -> Unit) {
        val status = photoStatus()
        if (status == PHAuthorizationStatusAuthorized || status == PHAuthorizationStatusLimited) {
            onResult(true)
            return
        }

        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { result ->
            val granted = result == PHAuthorizationStatusAuthorized || result == PHAuthorizationStatusLimited
            CameraLogger.debug("Photo library request result: granted=$granted")
            onResult(granted)
        }
    }

    private fun requestNotifications(onResult: (Boolean) -> Unit) {
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge
        UNUserNotificationCenter.currentNotificationCenter()
            .requestAuthorizationWithOptions(options) { granted, error ->
                if (error != null) {
                    CameraLogger.warn("Notification authorization failed: ${error.localizedDescription}")
                }
                notificationsGranted = granted
                CameraLogger.debug("Notification request result: granted=$granted")
                onResult(granted)
            }
    }
}
