package types

data class CameraState(
    val lens: CameraLens = CameraLens.BACK,
    val previewState: CameraPreviewState = CameraPreviewState.Idle
)
