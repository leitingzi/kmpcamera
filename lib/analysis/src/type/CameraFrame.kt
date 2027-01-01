package type

/**
 * A single camera frame converted to grayscale luminance for analysis.
 *
 * [luminance] holds [width] × [height] unsigned 8-bit luminance values in row-major order
 * (`0` = black, `255` = white). [averageLuminance] is the normalized mean brightness in
 * `0f..1f`.
 *
 * The array is owned by the frame and is not reused by the analysis module, so a callback may
 * retain it while processing the frame.
 */
class CameraFrame(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val timestampMillis: Long,
    val luminance: ByteArray,
) {
    /** Normalized mean luminance in `0f..1f`. */
    val averageLuminance: Float = if (luminance.isEmpty()) {
        0f
    } else {
        var sum = 0L
        for (value in luminance) {
            sum += value.toInt() and 0xFF
        }
        (sum.toFloat() / (luminance.size * 255f)).coerceIn(0f, 1f)
    }

    internal fun toInfo(): FrameInfo = FrameInfo(
        width = width,
        height = height,
        rotationDegrees = rotationDegrees,
        timestampMillis = timestampMillis,
        averageLuminance = averageLuminance,
    )
}
