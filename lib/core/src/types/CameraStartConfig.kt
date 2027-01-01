package types

data class CameraStartConfig(
    val lens: CameraLens = CameraLens.BACK,
    val previewFps: IntRange = IntRange(15, 24),
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
    /** Whether the preview is horizontally mirrored. Defaults to forward (not mirrored). */
    val mirrorPreview: Boolean = false,
    /**
     * Platform camera ID from [CameraDeviceInfo.id]. When set, it selects the exact camera
     * instead of choosing one by [lens]; when null, [lens] determines the camera.
     */
    val cameraId: String? = null,
) {
    init {
        checkPreviewFps()
        checkPreviewResolution()
        checkCameraId()
    }

    private fun checkCameraId() {
        if (cameraId != null) {
            require(cameraId.isNotBlank()) {
                "cameraId must not be blank"
            }
        }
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

    private fun checkPreviewResolution() {
        require(previewResolution.isValid) {
            "previewResolution must be AUTO or a fixed resolution with even, landscape " +
                "dimensions within ${PreviewResolution.MIN_WIDTH}x${PreviewResolution.MIN_HEIGHT}" +
                "..${PreviewResolution.MAX_WIDTH}x${PreviewResolution.MAX_HEIGHT}, " +
                "got $previewResolution"
        }
    }
}
