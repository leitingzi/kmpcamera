package type

/**
 * State of the video recorder bound to the current preview session.
 *
 * [isAvailable] is false when the camera is stopped or the platform cannot record videos.
 * [recordingStartTimeMs] is the wall-clock time at which the current recording started, or
 * `null` while no recording is running; combine it with [isRecording] to show an elapsed
 * time indicator. [lastVideo] keeps the most recent successfully recorded video in memory
 * until it is replaced or the controller is released.
 *
 * [isAudioSupported] reports whether the bound platform/device can capture microphone audio
 * alongside video. [isAudioEnabled] is the audio recording preference applied when a recording
 * starts; changing it while a recording is running affects the next recording.
 * [isRecordingAudio] is true only while the current recording actually includes an audio track
 * (for example, it stays false when microphone permission was not granted).
 */
data class RecordState(
    val isAvailable: Boolean = false,
    val isRecording: Boolean = false,
    val recordingStartTimeMs: Long? = null,
    val lastVideo: RecordedVideo? = null,
    val isAudioSupported: Boolean = false,
    val isAudioEnabled: Boolean = false,
    val isRecordingAudio: Boolean = false,
) {
    companion object {
        val Unavailable = RecordState()
    }
}
