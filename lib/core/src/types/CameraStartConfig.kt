package types

data class CameraStartConfig(
    val lens: CameraLens = CameraLens.BACK,
    val previewFps: IntRange = IntRange(15, 24)
) {
    init {
        checkPreviewFps()
    }

    private fun checkPreviewFps() {
        require(!previewFps.isEmpty()) {
            "previewFps must not be empty"
        }

        require(previewFps.first > 0) {
            "previewFps minimum must be greater than 0"
        }

        require(previewFps.last > 0) {
            "previewFps maximum must be greater than 0"
        }

        require(previewFps.first <= previewFps.last) {
            "previewFps minimum must not exceed maximum"
        }

        require(previewFps.last <= 240) {
            "previewFps maximum must not exceed 240"
        }
    }
}
