package type

/**
 * Functional interface for consumers that want to process a captured photo, for example to
 * persist or upload it. The capture controller itself only keeps the photo in memory.
 */
fun interface PhotoCaptureCallback {
    fun onPhotoCaptured(photo: CapturedPhoto)
}
