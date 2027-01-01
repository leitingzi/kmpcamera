@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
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
import platform.CoreMedia.CMVideoFormatDescription
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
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
    private var callback: VideoRecordCallback? = null
    private var pendingDelegate: MovieRecordingDelegate? = null
    private var pendingOutputUrl: NSURL? = null

    /** Binds to the movie file output attached to the preview session. */
    fun attach(output: AVCaptureMovieFileOutput?, mirrorPreview: Boolean) {
        mirrorPreviewState = mirrorPreview
        if (this.movieOutput === output) {
            applyMirror(output, mirrorPreview)
            return
        }

        this.movieOutput = output
        applyMirror(output, mirrorPreview)
        state.value = state.value.copy(
            isAvailable = output != null,
            isRecording = output != null && state.value.isRecording,
        )

        if (output == null) {
            CameraLogger.warn("Record unavailable: no bound camera")
        } else {
            CameraLogger.info("Record controller attached")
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

        val path = "${NSTemporaryDirectory()}kmpcamera_record_${currentTimeMillis()}.mp4"
        val url = NSURL.fileURLWithPath(path)

        CameraLogger.info("Starting video recording")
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
        )
        try {
            output.startRecordingToOutputFileURL(url, recordingDelegate = delegate)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to start recording: ${throwable.message}", throwable)
            pendingDelegate = null
            pendingOutputUrl = null
            state.value = state.value.copy(isRecording = false, recordingStartTimeMs = null)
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
        movieOutput = null
        callback = null
        pendingDelegate = null
        pendingOutputUrl = null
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
                val bytes = NSData.dataWithContentsOfURL(url)?.toByteArray()
                if (bytes.isNullOrEmpty()) {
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
            lastVideo = video ?: state.value.lastVideo,
        )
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
        val description = port?.format as? CMVideoFormatDescription ?: return 0 to 0
        val dimensions = CMVideoFormatDescriptionGetDimensions(description)
        return dimensions.width.toInt() to dimensions.height.toInt()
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
            controller.attach(output, mirror)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
