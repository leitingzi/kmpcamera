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
import org.bytedeco.ffmpeg.global.avcodec.AV_CODEC_ID_AAC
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
import java.nio.ShortBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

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
    private var audioEnabled = false
    private var audioSupported = false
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
        audioSupported = device != null && isMicrophoneSupported()
        state.value = state.value.copy(
            isAvailable = device != null,
            isRecording = if (device == null) false else state.value.isRecording,
            isAudioSupported = audioSupported,
            isAudioEnabled = audioEnabled && audioSupported,
            isRecordingAudio = if (device == null) false else state.value.isRecordingAudio,
        )

        if (device == null) {
            CameraLogger.warn("Record unavailable: no bound camera")
        } else {
            CameraLogger.info("Record controller attached")
        }
    }

    actual fun setAudioEnabled(enabled: Boolean) {
        audioEnabled = enabled
        val supported = audioSupported
        state.value = state.value.copy(isAudioEnabled = enabled && supported)
        if (enabled && !supported) {
            if (state.value.isAvailable) {
                CameraLogger.warn("Audio recording unavailable on this device")
            }
        }
        if (state.value.isRecording) {
            CameraLogger.info("Audio recording setting will apply to the next recording")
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
        val wantsAudio = audioEnabled && current.isAudioSupported
        val captureAudio = wantsAudio && isMicrophoneSupported()
        if (wantsAudio && !captureAudio) {
            CameraLogger.warn("Recording without audio: microphone unavailable")
        }
        recordingRequested = true
        state.value = state.value.copy(
            isRecording = true,
            recordingStartTimeMs = System.currentTimeMillis(),
            isRecordingAudio = false,
        )
        recordingJob = scope.launch { recordLoop(captureAudio) }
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
        audioEnabled = false
        audioSupported = false
        scope.cancel()
        state.value = RecordState()
    }

    private suspend fun recordLoop(captureAudio: Boolean) {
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
        var microphone: JvmMicrophoneCapture? = null

        try {
            if (captureAudio) {
                val opened = openMicrophone()
                if (opened != null) {
                    try {
                        opened.start()
                        microphone = opened
                    } catch (throwable: Throwable) {
                        CameraLogger.warn(
                            "Recording without audio: failed to start microphone: ${throwable.message}",
                            throwable,
                        )
                        opened.close(null)
                    }
                }
                if (microphone == null) {
                    CameraLogger.warn("Recording without audio: microphone unavailable")
                }
            }
            val recordAudio = microphone != null

            try {
                val initial = createRecorder(file, width, height, AV_CODEC_ID_H264, recordAudio)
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
                CameraLogger.warn(
                    "H.264 recording unavailable, falling back to MPEG-4: ${throwable.message}",
                    throwable,
                )
                recorder = createRecorder(file, width, height, AV_CODEC_ID_MPEG4, recordAudio).also { it.start() }
            }
            val activeRecorder = recorder

            if (recordAudio) {
                state.value = state.value.copy(isRecordingAudio = true)
                CameraLogger.info("Recording microphone audio")
            }

            while (recordingRequested && recordingJob?.isActive == true) {
                val frame = frames.value
                if (frame != null) {
                    val image = if (mirrorPreview) frame.mirrored() else frame
                    activeRecorder.record(converter.convert(image))
                }
                microphone?.drain(activeRecorder)
                delay(RECORD_FRAME_INTERVAL_MS)
            }

            microphone?.close(activeRecorder)
            microphone = null
            activeRecorder.stop()
            activeRecorder.release()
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
            microphone?.close(recorder)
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
            isRecordingAudio = false,
            lastVideo = video ?: state.value.lastVideo,
        )
        if (video != null) {
            CameraLogger.info(
                "Video recorded: ${video.width}x${video.height}, ${video.durationMs} ms, ${video.sizeBytes} bytes"
            )
            callback?.onVideoRecorded(video)
        }
    }

    private fun createRecorder(
        file: File,
        width: Int,
        height: Int,
        codecId: Int,
        withAudio: Boolean,
    ): FFmpegFrameRecorder =
        FFmpegFrameRecorder(file, width, height, if (withAudio) AUDIO_CHANNELS else 0).apply {
            videoCodec = codecId
            format = "mp4"
            frameRate = RECORD_FPS.toDouble()
            videoQuality = 0.0
            if (withAudio) {
                audioCodec = AV_CODEC_ID_AAC
                sampleRate = AUDIO_SAMPLE_RATE
                audioChannels = AUDIO_CHANNELS
                audioBitrate = AUDIO_BITRATE
                audioQuality = 0.0
            }
        }
}

private fun openMicrophone(): JvmMicrophoneCapture? =
    try {
        val info = DataLine.Info(TargetDataLine::class.java, MICROPHONE_FORMAT)
        if (!AudioSystem.isLineSupported(info)) {
            null
        } else {
            val line = AudioSystem.getLine(info) as? TargetDataLine
            if (line == null) {
                null
            } else {
                line.open(MICROPHONE_FORMAT, MICROPHONE_BUFFER_BYTES)
                JvmMicrophoneCapture(line)
            }
        }
    } catch (throwable: Throwable) {
        CameraLogger.warn("Failed to open microphone: ${throwable.message}", throwable)
        null
    }

private fun isMicrophoneSupported(): Boolean =
    try {
        AudioSystem.isLineSupported(DataLine.Info(TargetDataLine::class.java, MICROPHONE_FORMAT))
    } catch (_: Throwable) {
        false
    }

/** Streams 16-bit mono PCM from a [TargetDataLine] into chunks consumed by the recorder loop. */
private class JvmMicrophoneCapture(private val line: TargetDataLine) {
    private val queue = LinkedBlockingQueue<ShortArray>()
    private val running = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)
    private val reader = thread(start = false, name = "kmpcamera-audio", isDaemon = true) {
        val bytes = ByteArray(MICROPHONE_READ_BYTES)
        try {
            while (running.get()) {
                val read = line.read(bytes, 0, bytes.size)
                if (read <= 0) {
                    if (!running.get()) break
                    continue
                }
                val samples = ShortArray(read / 2)
                for (index in samples.indices) {
                    val low = bytes[index * 2].toInt() and 0xFF
                    val high = bytes[index * 2 + 1].toInt()
                    samples[index] = ((high shl 8) or low).toShort()
                }
                if (samples.isNotEmpty()) {
                    queue.offer(samples)
                }
            }
        } catch (_: Throwable) {
            // The line is closed while stopping.
        }
    }

    fun start() {
        line.start()
        reader.start()
    }

    fun drain(recorder: FFmpegFrameRecorder) {
        while (true) {
            val samples = queue.poll() ?: break
            recorder.recordSamples(AUDIO_SAMPLE_RATE, AUDIO_CHANNELS, ShortBuffer.wrap(samples))
        }
    }

    fun close(recorder: FFmpegFrameRecorder?) {
        if (!closed.compareAndSet(false, true)) return
        running.set(false)
        try {
            line.stop()
        } catch (_: Throwable) {
        }
        try {
            line.close()
        } catch (_: Throwable) {
        }
        try {
            reader.join(MICROPHONE_CLOSE_TIMEOUT_MS)
        } catch (_: Throwable) {
        }
        if (recorder != null) {
            runCatching { drain(recorder) }.onFailure {
                CameraLogger.debug("Ignoring final audio drain error: ${it.message}", it)
            }
        }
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
private const val AUDIO_SAMPLE_RATE = 44100
private const val AUDIO_CHANNELS = 1
private const val AUDIO_BITRATE = 128_000
private const val MICROPHONE_BUFFER_BYTES = 8192
private const val MICROPHONE_READ_BYTES = 2048
private const val MICROPHONE_CLOSE_TIMEOUT_MS = 1000L
private val MICROPHONE_FORMAT = AudioFormat(
    AUDIO_SAMPLE_RATE.toFloat(),
    16,
    AUDIO_CHANNELS,
    true,
    false,
)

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
