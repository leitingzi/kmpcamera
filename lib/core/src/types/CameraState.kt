package types

data class CameraState(
    val lens: CameraLens = CameraLens.BACK,
    val previewState: CameraPreviewState = CameraPreviewState.Idle,
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
    /** Whether the preview is horizontally mirrored. Defaults to forward (not mirrored). */
    val mirrorPreview: Boolean = false,
    /** Platform camera ID currently selected, or null when selected by [lens]. */
    val cameraId: String? = null,
    /** Physical lens ID currently selected, or null when the camera uses its default lens. */
    val physicalLensId: String? = null,
    /** Target aspect ratio of the preview viewport. */
    val previewAspectRatio: PreviewAspectRatio = PreviewAspectRatio.DEFAULT,
    /** How the preview image is scaled into the viewport. */
    val previewScale: PreviewScale = PreviewScale.DEFAULT,
    /** Clockwise rotation applied to the preview image. */
    val previewRotation: PreviewRotation = PreviewRotation.DEFAULT,
)
