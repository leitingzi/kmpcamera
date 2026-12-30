package types

data class CameraStartConfig(
    val lens: CameraLens = CameraLens.BACK,
    val previewFps: IntRange = IntRange(60, 60)
) {
    init {
        require(previewFps.first > 0 && previewFps.last > 0) {
            "previewFps must be greater than 0"
        }

        require(!previewFps.isEmpty()) {
            "previewFps must not be empty"
        }
    }
}
