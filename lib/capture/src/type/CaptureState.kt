package type

/**
 * State of the still photo capture bound to the current preview session.
 *
 * [isAvailable] is false when the camera is stopped or the platform cannot capture photos.
 * [lastPhoto] keeps the most recent successfully captured photo in memory so it can be
 * previewed until it is replaced or the controller is released.
 * [isHighResSupported] reports whether the backend can capture stills larger than the preview;
 * [captureQuality] is the currently selected strategy and [targetResolution] is the size the
 * backend reports for the next still photo (`null` when it cannot be determined up front).
 */
data class CaptureState(
    val isAvailable: Boolean = false,
    val isCapturing: Boolean = false,
    val lastPhoto: CapturedPhoto? = null,
    val isHighResSupported: Boolean = false,
    val captureQuality: CaptureQuality = CaptureQuality.Standard,
    val targetResolution: PhotoResolution? = null,
) {
    /** Whether the next capture uses the high-resolution path. */
    val isHighResEnabled: Boolean
        get() = isHighResSupported && captureQuality == CaptureQuality.HighResolution

    companion object {
        val Unavailable = CaptureState()
    }
}
