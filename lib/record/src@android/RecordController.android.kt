import android.content.Context
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.RecordState
import type.RecordedVideo
import type.VideoRecordCallback
import java.io.File
import java.util.concurrent.Executor

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformRecordController internal constructor(
    private val context: Context,
) {
    actual val state: StateFlow<RecordState>
        field = MutableStateFlow(RecordState())

    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)

    private var videoCapture: VideoCapture<Recorder>? = null
    private var callback: VideoRecordCallback? = null
    private var activeRecording: Recording? = null
    private var outputFile: File? = null
    private var released = false

    /** Binds to the CameraX video capture use case currently held by the preview controller. */
    fun attach(videoCapture: VideoCapture<Recorder>?) {
        if (this.videoCapture === videoCapture) {
            return
        }

        if (videoCapture == null && activeRecording != null) {
            stopRecording()
        }

        this.videoCapture = videoCapture
        state.value = state.value.copy(
            isAvailable = videoCapture != null,
            isRecording = if (videoCapture == null) false else state.value.isRecording,
        )

        if (videoCapture == null) {
            CameraLogger.warn("Record unavailable: no bound camera")
        } else {
            CameraLogger.info("Record controller attached")
        }
    }

    actual fun startRecording() {
        val videoCapture = videoCapture
        val current = state.value
        if (videoCapture == null || !current.isAvailable) {
            CameraLogger.warn("Cannot record: camera unavailable")
            return
        }
        if (current.isRecording || activeRecording != null) {
            CameraLogger.debug("Recording already in progress")
            return
        }

        val file = File(context.cacheDir, "kmpcamera_record_${System.currentTimeMillis()}.mp4")
        CameraLogger.info("Starting video recording")

        try {
            val options = FileOutputOptions.Builder(file).build()
            val pendingRecording = videoCapture.output.prepareRecording(context, options)
            val recording = pendingRecording.start(mainExecutor, ::onRecordEvent)
            activeRecording = recording
            outputFile = file
            state.value = state.value.copy(
                isRecording = true,
                recordingStartTimeMs = System.currentTimeMillis(),
            )
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to start recording: ${throwable.message}", throwable)
            file.delete()
            outputFile = null
            state.value = state.value.copy(isRecording = false, recordingStartTimeMs = null)
        }
    }

    actual fun stopRecording() {
        val recording = activeRecording
        if (recording == null) {
            CameraLogger.debug("No recording in progress")
            return
        }

        CameraLogger.info("Stopping video recording")
        try {
            recording.stop()
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to stop recording: ${throwable.message}", throwable)
        }
    }

    actual fun setCallback(callback: VideoRecordCallback?) {
        this.callback = callback
    }

    actual fun release() {
        released = true
        activeRecording?.stop()
        activeRecording = null
        videoCapture = null
        callback = null
        state.value = RecordState()
    }

    private fun onRecordEvent(event: VideoRecordEvent) {
        when (event) {
            is VideoRecordEvent.Start -> {
                state.value = state.value.copy(isRecording = true)
            }

            is VideoRecordEvent.Finalize -> finalizeRecording(event)
            else -> Unit
        }
    }

    private fun finalizeRecording(event: VideoRecordEvent.Finalize) {
        if (released) {
            return
        }

        activeRecording = null
        val file = outputFile
        outputFile = null

        if (event.hasError()) {
            CameraLogger.error("Recording failed: code ${event.error}")
        }

        val video = if (!event.hasError() && file != null && file.exists() && file.length() > 0) {
            try {
                val resolution = videoCapture?.resolutionInfo?.resolution
                RecordedVideo(
                    bytes = file.readBytes(),
                    mimeType = "video/mp4",
                    width = resolution?.width ?: 0,
                    height = resolution?.height ?: 0,
                    durationMs = event.recordingStats.recordedDurationNanos / 1_000_000,
                )
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to read recorded video: ${throwable.message}", throwable)
                null
            }
        } else {
            null
        }

        file?.delete()

        state.value = state.value.copy(
            isRecording = false,
            recordingStartTimeMs = null,
            lastVideo = video ?: state.value.lastVideo,
        )
        if (video != null) {
            CameraLogger.info(
                "Video recorded: ${video.width}x${video.height}, ${video.durationMs} ms, ${video.sizeBytes} bytes"
            )
            callback?.onVideoRecorded(video)
        }
    }
}

@Composable
internal actual fun rememberPlatformRecordController(
    previewController: CameraPreviewController,
): PlatformRecordController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { PlatformRecordController(context) }

    LaunchedEffect(previewController, controller) {
        previewController.videoCapture.collect { videoCapture ->
            controller.attach(videoCapture)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
