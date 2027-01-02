/**
 * Runtime permissions that can be requested through [PermissionInterceptor].
 *
 * A permission without a runtime equivalent on the current platform is reported as
 * [PermissionStatus.Unsupported] instead of blocking the other permissions in the request.
 */
enum class Permission {
    /** Camera capture: Android `CAMERA`, iOS `AVMediaTypeVideo`, web `getUserMedia(video)`. */
    Camera,

    /** Audio recording: Android `RECORD_AUDIO`, iOS `AVMediaTypeAudio`, web `getUserMedia(audio)`. */
    Microphone,

    /** Media library access: Android `READ_MEDIA_IMAGES`, iOS PhotoKit. */
    PhotoLibrary,

    /** Location: Android `ACCESS_FINE_LOCATION`, web geolocation. */
    Location,

    /** Local notifications: Android `POST_NOTIFICATIONS`, iOS `UNUserNotificationCenter`, web `Notification`. */
    Notifications,
}
