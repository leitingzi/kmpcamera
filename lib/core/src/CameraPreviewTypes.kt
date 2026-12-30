enum class CameraLens {
    BACK,
    FRONT,
}

sealed interface CameraPreviewState {
    data object Idle : CameraPreviewState
    data object Starting : CameraPreviewState
    data object Active : CameraPreviewState
    data class Failed(val message: String) : CameraPreviewState
}
