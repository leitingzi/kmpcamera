import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_H264
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_MPEG4
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Java2DFrameConverter
import type.RecordState
import type.RecordedVideo
import type.VideoRecordCallback
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformRecordController internal constructor() {
    actual val state: StateFlow<RecordState>
        field = MutableStateFlow(RecordState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var device: JvmCameraDevice? = null
    private var framesFlow: StateFlow<BufferedImage?>? = null
    private var mirrorPreview: Boolean = false
    private var callback: VideoRecordCallback? = null
    private var recordingJob: Job? = null
    private var recordingRequested = false
    private var released = false

    /** Binds to the camera device and preview frame stream used by the preview session. */
    fun attach(device: JvmCameraDevice?) {
        if (this.device === device) {
            return
        }

        if (device == null && recordingJob?.isActive == true) {
            stopRecording()
        }

        this.device = device
        state.value = state.value.copy(
            isAvailable = device != null,
            isRecording = if (device == null) false else state.value.isRecording,
        )

        if (device == null) {
            CameraLogger.warn("Record unavailable: no bound camera")
        } else {
            CameraLogger.info("Record controller attached")
        }
    }

    /** Connects the preview frame stream and mirror setting used by the recording loop. */
    fun bindSources(frames: StateFlow<BufferedImage?>, mirrorPreview: Boolean) {
        framesFlow = frames
        this.mirrorPreview = mirrorPreview
    }

    /** Called whenever the preview mirror setting changes. */
    fun setMirrorPreview(mirrored: Boolean) {
        mirrorPreview = mirrored
    }

    actual fun startRecording() {
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot record: camera unavailable")
            return
        }
        if (current.isRecording || recordingJob?.isActive == true) {
            CameraLogger.debug("Recording already in progress")
            return
        }

        CameraLogger.info("Starting video recording")
        recordingRequested = true
        state.value = state.value.copy(
            isRecording = true,
            recordingStartTimeMs = System.currentTimeMillis(),
        )
        recordingJob = scope.launch { recordLoop() }
    }

    actual fun stopRecording() {
        if (recordingJob?.isActive != true) {
            CameraLogger.debug("No recording in progress")
            return
        }

        CameraLogger.info("Stopping video recording")
        recordingRequested = false
    }

    actual fun setCallback(callback: VideoRecordCallback?) {
        this.callback = callback
    }

    actual fun release() {
        released = true
        recordingRequested = false
        recordingJob?.cancel()
        recordingJob = null
        device = null
        framesFlow = null
        callback = null
        scope.cancel()
        state.value = RecordState()
    }

    private suspend fun recordLoop() {
        val frames = framesFlow
        if (frames == null) {
            finishRecording(null, null)
            return
        }

        // Wait briefly for the preview to deliver the first frame so the recording has a size.
        var firstFrameRef: BufferedImage? = null
        try {
            withTimeoutOrNull(FIRST_FRAME_TIMEOUT_MS) {
                while (firstFrameRef == null && isActive) {
                    firstFrameRef = frames.value
                    if (firstFrameRef == null) delay(50)
                }
            }
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to wait for the first frame: ${throwable.message}", throwable)
        }

        val firstFrame = firstFrameRef
        if (firstFrame == null) {
            CameraLogger.warn("Cannot record: preview frame not ready")
            finishRecording(null, null)
            return
        }

        val width = firstFrame.width
        val height = firstFrame.height
        val file = File(System.getProperty("java.io.tmpdir"), "kmpcamera_record_${System.currentTimeMillis()}.mp4")
        val startedAtMs = System.currentTimeMillis()
        val converter = Java2DFrameConverter()
        var recorder: FFmpegFrameRecorder? = null

        try {
            try {
                val initial = createRecorder(file, width, height, AV_CODEC_ID_H264)
                try {
                    initial.start()
                    recorder = initial
                } catch (throwable: Throwable) {
                    try {
                        initial.release()
                    } catch (releaseError: Throwable) {
                        CameraLogger.debug("Ignoring recorder release error: ${releaseError.message}", releaseError)
                    }
                    throw throwable
                }
            } catch (throwable: Throwable) {
                CameraLogger.warn("H.264 recording unavailable, falling back to MPEG-4: ${throwable.message}", throwable)
                recorder = createRecorder(file, width, height, AV_CODEC_ID_MPEG4).also { it.start() }
            }

            while (recordingRequested && recordingJob?.isActive == true) {
                val frame = frames.value
                if (frame != null) {
                    val image = if (mirrorPreview) frame.mirrored() else frame
                    recorder.record(converter.convert(image))
                }
                delay(RECORD_FRAME_INTERVAL_MS)
            }

            recorder.stop()
            recorder.release()
            recorder = null

            val bytes = file.readBytes()
            val video = if (bytes.isNotEmpty()) {
                RecordedVideo(
                    bytes = bytes,
                    mimeType = "video/mp4",
                    width = width,
                    height = height,
                    durationMs = System.currentTimeMillis() - startedAtMs,
                )
            } else {
                null
            }
            file.delete()
            finishRecording(video, null)
        } catch (throwable: Throwable) {
            if (throwable is kotlinx.coroutines.CancellationException) {
                CameraLogger.debug("Recording cancelled")
                finishRecording(null, null)
            } else {
                CameraLogger.error("Recording failed: ${throwable.message}", throwable)
                finishRecording(null, throwable.message ?: "Recording failed")
            }
        } finally {
            try {
                recorder?.release()
            } catch (releaseError: Throwable) {
                CameraLogger.debug("Ignoring recorder release error: ${releaseError.message}", releaseError)
            }
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private fun finishRecording(video: RecordedVideo?, errorMessage: String?) {
        if (released) {
            return
        }

        recordingJob = null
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

    private fun createRecorder(file: File, width: Int, height: Int, codecId: Int): FFmpegFrameRecorder =
        FFmpegFrameRecorder(file, width, height).apply {
            videoCodec = codecId
            format = "mp4"
            frameRate = RECORD_FPS.toDouble()
            videoQuality = 0.0
        }
}

/**
 * Flips the frame horizontally so the recording looks like the mirrored preview (the JVM
 * preview renders mirrored exactly when the mirror setting is on).
 */
private fun BufferedImage.mirrored(): BufferedImage {
    val result = BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR)
    val graphics = result.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.scale(-1.0, 1.0)
        graphics.drawImage(this, -width, 0, null)
    } finally {
        graphics.dispose()
    }
    return result
}

private const val RECORD_FPS = 30
private const val RECORD_FRAME_INTERVAL_MS = 33L
private const val FIRST_FRAME_TIMEOUT_MS = 3000L

@Composable
internal actual fun rememberPlatformRecordController(
    previewController: CameraPreviewController,
): PlatformRecordController {
    val controller = remember { PlatformRecordController() }

    LaunchedEffect(previewController, controller) {
        controller.bindSources(previewController.frames, false)
        previewController.camera.collect { device ->
            controller.attach(device)
        }
    }

    LaunchedEffect(previewController, controller) {
        previewController.mirrorPreview.collect { mirrored ->
            controller.setMirrorPreview(mirrored)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
