package types

/**
 * Describes one physical lens of a multi-camera device.
 *
 * [id] is the platform identifier of the physical lens within its parent [CameraDeviceInfo]:
 * a Camera2 physical camera ID on Android, or a constituent `AVCaptureDevice.uniqueID` on iOS.
 * Pass it to [CameraStartConfig.physicalLensId] or [CameraPreviewScope.setPhysicalLens] to
 * switch the preview to this lens.
 *
 * Platforms that do not expose physical lens selection (Desktop, Web) return no lenses.
 */
data class CameraLensInfo(
    val id: String,
    val displayName: String,
    val type: CameraLensType = CameraLensType.UNKNOWN,
)
