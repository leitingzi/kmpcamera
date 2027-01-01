package type

/**
 * A video recorded from the camera, kept in memory.
 *
 * [bytes] holds the encoded video file (MP4 on Android, iOS and JVM; MP4 or WebM on the web
 * depending on browser support — see [mimeType]). The bytes are read from the platform's
 * temporary recording file after the recording finishes, so callers can preview, persist or
 * upload them directly. Recording long videos keeps the whole file in memory.
 */
class RecordedVideo(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationMs: Long,
) {
    val sizeBytes: Int get() = bytes.size
}
