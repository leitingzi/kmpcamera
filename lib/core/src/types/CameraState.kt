package types

data class CameraState(
    val lens: CameraLens = CameraLens.BACK,
    val previewState: CameraPreviewState = CameraPreviewState.Idle,
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
    /** Whether the preview is horizontally mirrored. Defaults to forward (not mirrored). */
    val mirrorPreview: Boolean = false,
    /** Platform camera ID currently selected, or null when selected by [lens]. */
    val cameraId: String? = null,
)
