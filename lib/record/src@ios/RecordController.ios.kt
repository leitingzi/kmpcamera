@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureFileOutput
import platform.AVFoundation.AVCaptureFileOutputRecordingDelegateProtocol
import platform.AVFoundation.AVCaptureInputPort
import platform.AVFoundation.AVCaptureMovieFileOutput
import platform.AVFoundation.AVMediaTypeVideo
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import type.RecordState
import type.RecordedVideo
import type.VideoRecordCallback

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformRecordController internal constructor() {
    actual val state: StateFlow<RecordState>
        field = MutableStateFlow(RecordState())

    private var movieOutput: AVCaptureMovieFileOutput? = null
    private var mirrorPreviewState: Boolean = false
    private var previewController: CameraPreviewController? = null
    private var callback: VideoRecordCallback? = null
    private var pendingDelegate: MovieRecordingDelegate? = null
    private var pendingOutputUrl: NSURL? = null
    private var audioEnabled = false
    private var audioSupported = false

    /** Binds to the movie file output attached to the preview session. */
    fun attach(
        previewController: CameraPreviewController,
        output: AVCaptureMovieFileOutput?,
        mirrorPreview: Boolean,
    ) {
        this.previewController = previewController
        mirrorPreviewState = mirrorPreview
        if (this.movieOutput === output) {
            applyMirror(output, mirrorPreview)
            return
        }

        this.movieOutput = output
        applyMirror(output, mirrorPreview)
        audioSupported = output != null && previewController.isAudioCaptureSupported()
        if (output != null) {
            if (audioEnabled && audioSupported) {
                if (!previewController.setAudioInputEnabled(true)) {
                    CameraLogger.info("Audio input not ready; microphone permission may be pending")
                }
            } else {
                previewController.setAudioInputEnabled(false)
            }
        }
        state.value = state.value.copy(
            isAvailable = output != null,
            isRecording = output != null && state.value.isRecording,
            isAudioSupported = audioSupported,
            isAudioEnabled = audioEnabled && audioSupported,
            isRecordingAudio = if (output == null) false else state.value.isRecordingAudio,
        )

        if (output == null) {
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
            return
        }
        if (state.value.isRecording) {
            CameraLogger.info("Audio recording setting will apply to the next recording")
            return
        }
        val preview = previewController ?: return
        if (!preview.setAudioInputEnabled(enabled && supported) && enabled && supported) {
            CameraLogger.info("Audio input not ready; recordings will be video-only until available")
        }
    }

    /**
     * Mirrors the movie output exactly like the preview layer.
     *
     * AVFoundation automatically mirrors front-camera output connections, but the preview
     * disables that automatic mirroring and only mirrors when `mirrorPreview` is requested.
     * Without this alignment, front-camera recordings come out mirrored while the preview
     * shows the forward image.
     */
    private fun applyMirror(output: AVCaptureMovieFileOutput?, mirrorPreview: Boolean) {
        val connection = output?.connectionWithMediaType(AVMediaTypeVideo) ?: return
        if (!connection.supportsVideoMirroring) return
        connection.automaticallyAdjustsVideoMirroring = false
        connection.videoMirrored = mirrorPreview
    }

    actual fun startRecording() {
        val output = movieOutput
        val current = state.value
        if (output == null || !current.isAvailable) {
            CameraLogger.warn("Cannot record: camera unavailable")
            return
        }
        if (current.isRecording || output.isRecording()) {
            CameraLogger.debug("Recording already in progress")
            return
        }

        applyMirror(output, mirrorPreviewState)

        val wantsAudio = audioEnabled && current.isAudioSupported
        val preview = previewController
        val audioReady = if (wantsAudio) {
            val enabled = preview?.setAudioInputEnabled(true) == true
            if (!enabled) {
                CameraLogger.warn("Recording without audio: microphone unavailable or permission denied")
            }
            enabled
        } else {
            preview?.setAudioInputEnabled(false)
            false
        }

        val path = "${NSTemporaryDirectory()}kmpcamera_record_${currentTimeMillis()}.mp4"
        val url = NSURL.fileURLWithPath(path)

        CameraLogger.info("Starting video recording${if (audioReady) " with audio" else ""}")
        lateinit var delegate: MovieRecordingDelegate
        delegate = MovieRecordingDelegate { url, errorMessage ->
            dispatch_async(dispatch_get_main_queue()) {
                if (pendingDelegate === delegate) {
                    pendingDelegate = null
                    finishRecording(url, errorMessage)
                }
            }
        }

        pendingDelegate = delegate
        pendingOutputUrl = url
        state.value = state.value.copy(
            isRecording = true,
            recordingStartTimeMs = currentTimeMillis(),
            isRecordingAudio = audioReady,
        )
        try {
            output.startRecordingToOutputFileURL(url, recordingDelegate = delegate)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to start recording: ${throwable.message}", throwable)
            pendingDelegate = null
            pendingOutputUrl = null
            state.value = state.value.copy(
                isRecording = false,
                recordingStartTimeMs = null,
                isRecordingAudio = false,
            )
        }
    }

    actual fun stopRecording() {
        val output = movieOutput
        if (output == null || !output.isRecording()) {
            CameraLogger.debug("No recording in progress")
            return
        }

        CameraLogger.info("Stopping video recording")
        recordedDurationMs = durationMs(output)
        output.stopRecording()
    }

    actual fun setCallback(callback: VideoRecordCallback?) {
        this.callback = callback
    }

    actual fun release() {
        movieOutput?.let { output ->
            if (output.isRecording()) {
                output.stopRecording()
            }
        }
        previewController?.setAudioInputEnabled(false)
        previewController = null
        movieOutput = null
        callback = null
        pendingDelegate = null
        pendingOutputUrl = null
        audioEnabled = false
        audioSupported = false
        state.value = RecordState()
    }

    private var recordedDurationMs: Long = 0

    private fun finishRecording(url: NSURL?, errorMessage: String?) {
        val output = movieOutput
        val duration = recordedDurationMs
        recordedDurationMs = 0
        pendingOutputUrl = null

        if (errorMessage != null) {
            CameraLogger.error("Recording failed: $errorMessage")
        }

        val video = if (errorMessage == null && url != null && output != null) {
            try {
                val bytes = url.path?.let { NSData.dataWithContentsOfFile(it) }?.toByteArray()
                if (bytes == null || bytes.isEmpty()) {
                    null
                } else {
                    val size = videoSize(output)
                    RecordedVideo(
                        bytes = bytes,
                        mimeType = "video/mp4",
                        width = size.first,
                        height = size.second,
                        durationMs = duration,
                    )
                }
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to read recorded video: ${throwable.message}", throwable)
                null
            }
        } else {
            null
        }

        url?.let { targetUrl ->
            runCatching {
                NSFileManager.defaultManager.removeItemAtURL(targetUrl, error = null)
            }.onFailure {
                CameraLogger.debug("Ignoring recording file cleanup error: ${it.message}", it)
            }
        }

        state.value = state.value.copy(
            isRecording = false,
            recordingStartTimeMs = null,
            isRecordingAudio = false,
            lastVideo = video ?: state.value.lastVideo,
        )
        // A preference changed during recording is applied now that the file is finalized.
        previewController?.setAudioInputEnabled(audioEnabled && audioSupported)
        if (video != null) {
            CameraLogger.info(
                "Video recorded: ${video.width}x${video.height}, ${video.durationMs} ms, ${video.sizeBytes} bytes"
            )
            callback?.onVideoRecorded(video)
        }
    }

    private fun durationMs(output: AVCaptureMovieFileOutput): Long {
        val seconds = CMTimeGetSeconds(output.recordedDuration)
        return if (seconds.isNaN() || seconds.isInfinite() || seconds <= 0.0) {
            0L
        } else {
            (seconds * 1000.0).toLong()
        }
    }

    private fun videoSize(output: AVCaptureMovieFileOutput): Pair<Int, Int> {
        val connection = output.connectionWithMediaType(AVMediaTypeVideo) ?: return 0 to 0
        val port = connection.inputPorts.filterIsInstance<AVCaptureInputPort>().firstOrNull()
        val description = port?.formatDescription ?: return 0 to 0
        val dimensions = CMVideoFormatDescriptionGetDimensions(description)
        return dimensions.useContents { width.toInt() to height.toInt() }
    }
}

private class MovieRecordingDelegate(
    private val onFinished: (url: NSURL?, errorMessage: String?) -> Unit,
) : NSObject(), AVCaptureFileOutputRecordingDelegateProtocol {
    private var completed = false

    override fun captureOutput(
        output: AVCaptureFileOutput,
        didFinishRecordingToOutputFileAtURL: NSURL,
        fromConnections: List<*>,
        error: NSError?,
    ) {
        if (completed) return
        completed = true

        if (error != null) {
            onFinished(didFinishRecordingToOutputFileAtURL, error.localizedDescription)
            return
        }

        onFinished(didFinishRecordingToOutputFileAtURL, null)
    }
}

private fun NSData.toByteArray(): ByteArray {
    val size = length
    if (size == 0UL) {
        return ByteArray(0)
    }
    val result = ByteArray(size.toInt())
    result.usePinned { pinned ->
        memcpy(pinned.addressOf(0), bytes, size)
    }
    return result
}

private fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

@Composable
internal actual fun rememberPlatformRecordController(
    previewController: CameraPreviewController,
): PlatformRecordController {
    val controller = remember { PlatformRecordController() }

    LaunchedEffect(previewController, controller) {
        combine(previewController.movieOutput, previewController.mirrorPreview) { output, mirror ->
            output to mirror
        }.collect { (output, mirror) ->
            controller.attach(previewController, output, mirror)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
