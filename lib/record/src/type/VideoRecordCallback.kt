package type

/**
 * Functional interface for consumers that want to process a recorded video, for example to
 * persist or upload it. The video bytes are kept in memory on [RecordState.lastVideo] as well.
 */
fun interface VideoRecordCallback {
    fun onVideoRecorded(video: RecordedVideo)
}
