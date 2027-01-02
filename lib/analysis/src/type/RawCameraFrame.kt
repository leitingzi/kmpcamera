package type

/**
 * A single camera frame with packed RGBA_8888 pixel data.
 *
 * [rgba] holds [width] × [height] pixels in row-major order with 4 bytes per pixel in
 * `red, green, blue, alpha` order. Alpha is opaque (`255`) for camera frames. The array is
 * owned by the frame and is not reused by the analysis module, so a callback may retain it
 * while processing the frame.
 *
 * Raw frames are delivered at the same dimensions and timestamp as the grayscale
 * [CameraFrame] for the same captured frame. Platform analyzers may downscale the analysis
 * stream (for example Android caps it at 640x480, iOS at 640 on the longest side and Web at
 * 480), so raw frames share that analysis resolution.
 */
class RawCameraFrame(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val timestampMillis: Long,
    val rgba: ByteArray,
)
