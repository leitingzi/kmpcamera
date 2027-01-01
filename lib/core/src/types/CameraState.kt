package types

data class CameraState(
    val lens: CameraLens = CameraLens.BACK,
    val previewState: CameraPreviewState = CameraPreviewState.Idle,
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
    /** Whether the preview is horizontally mirrored. Defaults to forward (not mirrored). */
    val mirrorPreview: Boolean = false,
)
