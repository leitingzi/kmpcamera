package type

import PhotoStorageTarget
import StoredPhoto

/** Chooses whether captured photos stay in memory only or are persisted to the device. */
enum class CaptureStorageMode {
    /** Keep the captured photo in memory only ([CaptureState.lastPhoto]); nothing is persisted. */
    MemoryOnly,

    /**
     * Persist every captured photo through lib/storage's [PhotoStorage] in addition to keeping
     * it in memory for preview.
     */
    Device,
}

/** Configures how the capture controller stores captured photos. */
data class CaptureStoragePolicy(
    val mode: CaptureStorageMode = CaptureStorageMode.MemoryOnly,
    val target: PhotoStorageTarget = PhotoStorageTarget.AppInternal,
)

/** Observable progress and outcome of persisting captured photos. */
data class PhotoSaveState(
    val isSaving: Boolean = false,
    val lastStoredPhoto: StoredPhoto? = null,
    val lastError: String? = null,
)
