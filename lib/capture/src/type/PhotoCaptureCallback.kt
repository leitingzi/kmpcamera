package type

/**
 * Functional interface for consumers that want to process a captured photo, for example to
 * persist or upload it. Persisting photos to platform storage is opt-in through the capture
 * storage policy of `rememberCaptureController`.
 */
fun interface PhotoCaptureCallback {
    fun onPhotoCaptured(photo: CapturedPhoto)
}
