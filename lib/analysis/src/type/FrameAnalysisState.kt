package type

/**
 * Metadata and luminance statistics of a single analyzed frame.
 *
 * [width] and [height] describe the analysis buffer (platform analyzers may downscale frames).
 * [rotationDegrees] is the clockwise rotation that should be applied to display the frame
 * upright (currently reported on Android; other platforms report `0`).
 * [averageLuminance] is normalized to `0f..1f`, where `0f` is black and `1f` is white.
 */
data class FrameInfo(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val timestampMillis: Long,
    val averageLuminance: Float,
)

/**
 * State of the frame analysis bound to the current preview session.
 *
 * [isAvailable] is true while camera frames are being delivered to the analyzer. [fps] is a
 * smoothed estimate based on frame timestamps. [lastFrame] keeps the metadata of the most
 * recently analyzed frame.
 */
data class FrameAnalysisState(
    val isAvailable: Boolean = false,
    val frameCount: Long = 0L,
    val fps: Float = 0f,
    val lastFrame: FrameInfo? = null,
) {
    companion object {
        val Unavailable = FrameAnalysisState()
    }
}
