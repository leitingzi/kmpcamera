package type

/**
 * Resolution strategy for still photo captures, independent of the preview resolution.
 *
 * [Standard] keeps the low-latency, preview-sized capture path. [HighResolution] asks the
 * backend for the largest still image the camera can deliver, which is usually much larger
 * than the live preview and can take noticeably longer to capture and encode.
 *
 * High-res support is reported by [CaptureState.isHighResSupported]; when the backend cannot
 * deliver a larger photo the capture falls back to the standard path instead of failing.
 */
enum class CaptureQuality {
    Standard,
    HighResolution,
}

/** Width and height (in pixels) of a still photo. */
data class PhotoResolution(val width: Int, val height: Int) {
    init {
        require(width > 0 && height > 0) {
            "Photo resolution dimensions must be positive, got ${width}x${height}"
        }
    }

    /** Human readable label for UI, e.g. `4000 × 3000`. */
    val displayName: String get() = "$width × $height"

    /** Number of pixels, used to compare resolutions without overflowing an [Int]. */
    val pixelCount: Long get() = width.toLong() * height.toLong()
}
