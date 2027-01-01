package type

/**
 * State of the video recorder bound to the current preview session.
 *
 * [isAvailable] is false when the camera is stopped or the platform cannot record videos.
 * [recordingStartTimeMs] is the wall-clock time at which the current recording started, or
 * `null` while no recording is running; combine it with [isRecording] to show an elapsed
 * time indicator. [lastVideo] keeps the most recent successfully recorded video in memory
 * until it is replaced or the controller is released.
 */
data class RecordState(
    val isAvailable: Boolean = false,
    val isRecording: Boolean = false,
    val recordingStartTimeMs: Long? = null,
    val lastVideo: RecordedVideo? = null,
) {
    companion object {
        val Unavailable = RecordState()
    }
}
