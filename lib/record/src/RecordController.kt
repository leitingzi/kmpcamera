import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import type.RecordState
import type.RecordedVideo
import type.VideoRecordCallback

/**
 * Records videos from the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes unavailable whenever
 * the camera is stopped, and [startRecording] is a no-op in that case or while a recording is
 * already running. Finished recordings are kept in memory ([RecordState.lastVideo]) and
 * forwarded to the registered [VideoRecordCallback]. Recorded videos are mirrored to match the
 * preview's mirror setting (where the platform allows it).
 */
class RecordController internal constructor(
    private val platform: PlatformRecordController,
) {
    val state: StateFlow<RecordState>
        get() = platform.state

    /** Starts recording a video using the bound camera session. */
    fun startRecording() {
        platform.startRecording()
    }

    /** Stops the running recording; the result is delivered once finalization completes. */
    fun stopRecording() {
        platform.stopRecording()
    }

    /** Registers the callback invoked after each successful recording. */
    fun setCallback(callback: VideoRecordCallback?) {
        platform.setCallback(callback)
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
 */
@Composable
fun rememberRecordController(
    previewController: CameraPreviewController,
    callback: VideoRecordCallback? = null,
): RecordController {
    val platformController = rememberPlatformRecordController(previewController)
    val controller = remember(platformController) {
        RecordController(platformController)
    }
    val latestCallback = rememberUpdatedState(callback)

    DisposableEffect(controller) {
        val bridge = VideoRecordCallback { video ->
            latestCallback.value?.onVideoRecorded(video)
        }
        controller.setCallback(bridge)

        onDispose {
            controller.setCallback(null)
        }
    }

    return controller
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

    fun setCallback(callback: VideoRecordCallback?)

    fun release()
}

/** Platform-specific creation. */
@Composable
internal expect fun rememberPlatformRecordController(previewController: CameraPreviewController): PlatformRecordController
