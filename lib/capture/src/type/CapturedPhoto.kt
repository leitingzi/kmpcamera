package type

import androidx.compose.ui.graphics.ImageBitmap

/**
 * A still photo captured in memory.
 *
 * [image] can be rendered directly in Compose and [bytes] holds the encoded JPEG data for
 * callers that want to persist, upload or otherwise process the photo. Capturing never
 * writes to platform storage.
 */
class CapturedPhoto(
    val image: ImageBitmap,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
) {
    val mimeType: String
        get() = "image/jpeg"

    val sizeBytes: Int
        get() = bytes.size
}
