package type

/**
 * State of the still photo capture bound to the current preview session.
 *
 * [isAvailable] is false when the camera is stopped or the platform cannot capture photos.
 * [lastPhoto] keeps the most recent successfully captured photo in memory so it can be
 * previewed until it is replaced or the controller is released.
 */
data class CaptureState(
    val isAvailable: Boolean = false,
    val isCapturing: Boolean = false,
    val lastPhoto: CapturedPhoto? = null,
) {
    companion object {
        val Unavailable = CaptureState()
    }
}
