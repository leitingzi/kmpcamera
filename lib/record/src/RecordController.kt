import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import VideoSaveRequest
import VideoSaveResult
import VideoStorage
import VideoStorageTarget
import type.RecordState
import type.RecordStorageMode
import type.RecordStoragePolicy
import type.RecordedVideo
import type.VideoRecordCallback
import type.VideoSaveState

/**
 * Records videos from the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes unavailable whenever
 * the camera is stopped, and [startRecording] is a no-op in that case or while a recording is
 * already running. Finished recordings are kept in memory ([RecordState.lastVideo]) and
 * forwarded to the registered [VideoRecordCallback]. Recorded videos are mirrored to match the
 * preview's mirror setting (where the platform allows it). Microphone audio can be recorded
 * alongside the video by enabling [setAudioEnabled]; the setting is applied when the next
 * recording starts. Depending on the
 * [RecordStoragePolicy] set on [rememberRecordController], videos are additionally persisted
 * through lib/storage's [VideoStorage], with progress exposed via [videoSaveState].
 */
class RecordController internal constructor(
    private val platform: PlatformRecordController,
    private val videoStorage: VideoStorage,
) {
    val state: StateFlow<RecordState>
        get() = platform.state

    /** Progress and result of persisting recorded videos to device / browser storage. */
    val videoSaveState: StateFlow<VideoSaveState>
        field = MutableStateFlow(VideoSaveState())

    /** Starts recording a video using the bound camera session. */
    fun startRecording() {
        platform.startRecording()
    }

    /** Stops the running recording; the result is delivered once finalization completes. */
    fun stopRecording() {
        platform.stopRecording()
    }

    /**
     * Enables or disables microphone audio for recordings. The change is applied when the next
     * recording starts; an in-progress recording keeps the audio state it started with.
     * Enabling audio is a no-op when [RecordState.isAudioSupported] is false.
     */
    fun setAudioEnabled(enabled: Boolean) {
        platform.setAudioEnabled(enabled)
    }

    /** Registers the callback invoked after each successful recording. */
    fun setCallback(callback: VideoRecordCallback?) {
        platform.setCallback(callback)
    }

    /**
     * Persists [video] to [target] using the storage module and updates [videoSaveState].
     * Can be called directly for manual saves even when the policy is [RecordStorageMode.MemoryOnly].
     */
    suspend fun saveVideo(
        video: RecordedVideo,
        target: VideoStorageTarget = VideoStorageTarget.AppInternal,
    ): VideoSaveResult {
        videoSaveState.value = videoSaveState.value.copy(isSaving = true, lastError = null)
        val result = videoStorage.save(
            VideoSaveRequest(
                bytes = video.bytes,
                mimeType = video.mimeType,
                target = target,
            )
        )
        videoSaveState.value = when (result) {
            is VideoSaveResult.Success -> videoSaveState.value.copy(
                isSaving = false,
                lastStoredVideo = result.video,
                lastError = null,
            )

            is VideoSaveResult.Failure -> videoSaveState.value.copy(
                isSaving = false,
                lastError = result.message,
            )
        }
        return result
    }

    /** Detaches from the camera and releases platform resources. */
    fun release() {
        platform.release()
    }
}

/**
 * Creates a record controller bound to [previewController]'s camera session.
 *
 * The controller binds a platform video output alongside the preview (CameraX `VideoCapture`
 * on Android, `AVCaptureMovieFileOutput` on iOS, a `MediaRecorder` on the web and an
 * `FFmpegFrameRecorder` on the JVM).
 *
 * [storagePolicy] selects whether recorded videos stay in memory only or are also persisted
 * through the storage module ([VideoStorage]). [videoStorage] overrides the platform storage
 * used for persistence; by default the platform storage from lib/storage is used.
 * [audioEnabled] selects whether microphone audio is recorded with the video; use
 * [RecordController.setAudioEnabled] to change it at runtime.
 */
@Composable
fun rememberRecordController(
    previewController: CameraPreviewController,
    callback: VideoRecordCallback? = null,
    storagePolicy: RecordStoragePolicy = RecordStoragePolicy(),
    videoStorage: VideoStorage? = null,
    audioEnabled: Boolean = false,
): RecordController {
    val platformController = rememberPlatformRecordController(previewController)
    val defaultVideoStorage = rememberVideoStorage()
    val storage = videoStorage ?: defaultVideoStorage
    val scope = rememberCoroutineScope()
    val controller = remember(platformController, storage) {
        RecordController(platformController, storage)
    }
    val latestCallback = rememberUpdatedState(callback)
    val latestPolicy = rememberUpdatedState(storagePolicy)

    LaunchedEffect(controller, audioEnabled) {
        controller.setAudioEnabled(audioEnabled)
    }

    DisposableEffect(controller) {
        val bridge = VideoRecordCallback { video ->
            latestCallback.value?.onVideoRecorded(video)
            val policy = latestPolicy.value
            if (policy.mode == RecordStorageMode.Device) {
                scope.launch {
                    controller.saveVideo(video, policy.target)
                }
            }
        }
        controller.setCallback(bridge)

        onDispose {
            controller.setCallback(null)
        }
    }

    return controller
}

/** Switches audio recording on or off for upcoming recordings when audio is supported. */
fun RecordController.toggleAudio() {
    val current = state.value
    if (!current.isAudioSupported) return
    setAudioEnabled(!current.isAudioEnabled)
}

/** Observes the record state from a composition. */
@Composable
fun rememberRecordState(controller: RecordController): RecordState {
    return controller.state.collectAsStateWithLifecycle().value
}

/** Platform-specific record backend wrapped by [RecordController]. */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal expect class PlatformRecordController {
    val state: StateFlow<RecordState>

    fun startRecording()

    fun stopRecording()

    fun setAudioEnabled(enabled: Boolean)

    fun setCallback(callback: VideoRecordCallback?)

    fun release()
}

/** Platform-specific creation. */
@Composable
internal expect fun rememberPlatformRecordController(previewController: CameraPreviewController): PlatformRecordController
