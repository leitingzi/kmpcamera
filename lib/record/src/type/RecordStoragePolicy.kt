package type

import VideoStorageTarget
import StoredVideo

/** Chooses whether recorded videos stay in memory only or are persisted to the device. */
enum class RecordStorageMode {
    /** Keep the recorded video in memory only ([RecordState.lastVideo]); nothing is persisted. */
    MemoryOnly,

    /**
     * Persist every recorded video through lib/storage's [VideoStorage] in addition to keeping
     * it in memory for preview.
     */
    Device,
}

/** Configures how the record controller stores recorded videos. */
data class RecordStoragePolicy(
    val mode: RecordStorageMode = RecordStorageMode.MemoryOnly,
    val target: VideoStorageTarget = VideoStorageTarget.AppInternal,
)

/** Observable progress and outcome of persisting recorded videos. */
data class VideoSaveState(
    val isSaving: Boolean = false,
    val lastStoredVideo: StoredVideo? = null,
    val lastError: String? = null,
)
