package types

/**
 * Describes a camera currently exposed by the platform.
 *
 * [id] is the platform's device identifier: a Camera2 camera ID on Android, an
 * `AVCaptureDevice.uniqueID` on iOS, a numeric camera index on JVM, or a
 * `MediaDeviceInfo.deviceId` on Web. Pass it to [CameraStartConfig.cameraId] to open this
 * specific camera instead of letting [CameraLens] pick one.
 *
 * [lens] is the physical facing direction when the platform reports it, or `null` when
 * unknown (for example, an external USB camera or a browser device before permission is granted).
 *
 * [lenses] lists the physical lenses exposed by a multi-camera device (for example, ultra-wide,
 * wide and telephoto), in platform-defined order. It is empty on single-lens cameras and on
 * platforms that do not support physical lens selection (Desktop, Web). Pass a lens
 * [CameraLensInfo.id] to [CameraStartConfig.physicalLensId] to open that exact lens.
 */
data class CameraDeviceInfo(
    val id: String,
    val displayName: String,
    val lens: CameraLens? = null,
    val lenses: List<CameraLensInfo> = emptyList(),
)
