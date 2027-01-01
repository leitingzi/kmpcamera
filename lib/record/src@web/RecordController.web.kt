@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStreamTrack
import kotlin.io.encoding.Base64
import type.RecordState
import type.RecordedVideo
import type.VideoRecordCallback

/** Opaque JS recorder handle created by [createRecorder]. */
private external interface RecorderHandle : kotlin.js.JsAny {
    /** Selected recording MIME type, or null when the browser default is used. */
    val mimeType: kotlin.js.JsString?

    val width: Int

    val height: Int

    /** Set to true by JS once the recording has been stopped and its data collected. */
    val finished: Boolean

    /** Base64-encoded recording data, set by JS when [finished] is true; null on failure. */
    val result: kotlin.js.JsString?
}

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformRecordController internal constructor() {
    actual val state: StateFlow<RecordState>
        field = MutableStateFlow(RecordState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var previewController: CameraPreviewController? = null
    private var track: MediaStreamTrack? = null
    private var callback: VideoRecordCallback? = null
    private var handle: RecorderHandle? = null
    private var startedAtMs: Double = 0.0

    /** Binds to the preview controller and video track currently used by the preview session. */
    fun attach(previewController: CameraPreviewController, track: MediaStreamTrack?) {
        this.previewController = previewController
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Record unavailable: no bound camera")
            return
        }

        this.track = track
        state.value = state.value.copy(isAvailable = true)
        CameraLogger.info("Record controller attached")
    }

    actual fun startRecording() {
        val previewController = previewController
        val current = state.value
        if (previewController == null || track == null || !current.isAvailable) {
            CameraLogger.warn("Cannot record: camera unavailable")
            return
        }
        if (current.isRecording || handle != null) {
            CameraLogger.debug("Recording already in progress")
            return
        }

        val video = previewController.activeVideo
        if (video == null || video.readyState < 2 || video.videoWidth <= 0 || video.videoHeight <= 0) {
            CameraLogger.warn("Cannot record: preview frame not ready")
            return
        }

        val mirrored = isPreviewMirrored(previewController)
        val newHandle = createRecorder(video, mirrored, RECORD_FPS, MIME_CANDIDATES)
        if (newHandle == null) {
            CameraLogger.error("Failed to create MediaRecorder")
            return
        }

        CameraLogger.info(
            "Starting video recording (${newHandle.mimeType?.toString() ?: "browser default"})"
        )
        handle = newHandle
        startedAtMs = nowMs()
        startRecorder(newHandle)
        state.value = state.value.copy(
            isRecording = true,
            recordingStartTimeMs = startedAtMs.toLong(),
        )
    }

    actual fun stopRecording() {
        val currentHandle = handle
        if (currentHandle == null) {
            CameraLogger.debug("No recording in progress")
            return
        }

        CameraLogger.info("Stopping video recording")
        handle = null
        val durationMs = (nowMs() - startedAtMs).toLong()
        val mimeType = currentHandle.mimeType?.toString() ?: "video/webm"
        val width = currentHandle.width
        val height = currentHandle.height
        state.value = state.value.copy(isRecording = false, recordingStartTimeMs = null)

        scope.launch {
            val base64 = runCatching {
                stopAndCollect(currentHandle)
            }.getOrNull()

            if (base64.isNullOrEmpty()) {
                CameraLogger.error("Recording failed: no data produced")
                return@launch
            }

            val video = try {
                RecordedVideo(
                    bytes = Base64.decode(base64),
                    mimeType = mimeType,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                )
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to read recorded video: ${throwable.message}", throwable)
                null
            }

            if (video != null) {
                CameraLogger.info(
                    "Video recorded: ${video.width}x${video.height}, ${video.durationMs} ms, ${video.sizeBytes} bytes"
                )
                state.value = state.value.copy(lastVideo = video)
                callback?.onVideoRecorded(video)
            }
        }
    }

    actual fun setCallback(callback: VideoRecordCallback?) {
        this.callback = callback
    }

    actual fun release() {
        handle?.let { currentHandle ->
            handle = null
            scope.launch {
                runCatching { stopAndCollect(currentHandle) }
            }
        }
        previewController = null
        callback = null
        detach()
    }

    private fun detach() {
        if (track == null) return
        track = null
        state.value = state.value.copy(
            isAvailable = false,
            isRecording = false,
            recordingStartTimeMs = null,
        )
    }

    /**
     * Whether the preview is displayed horizontally mirrored and the recorded video must be
     * flipped to match it.
     *
     * The visible video-mode preview applies a CSS `scaleX(-1)` when the mirror setting
     * differs from the front-facing ("user") facing mode, so the recording canvas draws with
     * the same flip. The recording is fed from a canvas stream instead of the raw stream for
     * that reason.
     */
    private fun isPreviewMirrored(previewController: CameraPreviewController): Boolean {
        val frontFacing = previewController.facingMode.value == "user"
        return previewController.mirrorPreview.value != frontFacing
    }
}

private suspend fun stopAndCollect(handle: RecorderHandle): String? {
    stopRecorder(handle)
    val deadlineMs = nowMs() + STOP_TIMEOUT_MS
    while (!handle.finished && nowMs() < deadlineMs) {
        delay(50)
    }
    if (!handle.finished) {
        abortRecorder(handle)
        return null
    }
    return handle.result?.toString()
}

private const val RECORD_FPS = 30
private const val STOP_TIMEOUT_MS = 15000.0

/** Preferred first: MP4 plays everywhere; WebM is the fallback on Chromium browsers. */
private const val MIME_CANDIDATES = "video/mp4|video/webm;codecs=vp9|video/webm;codecs=vp8|video/webm"

@JsFun("""(video, mirrored, fps, mimeCandidates) => {
    try {
        if (typeof MediaRecorder === 'undefined') return null;
        const mimes = mimeCandidates.split('|');
        const mimeType = mimes.find((m) => m && MediaRecorder.isTypeSupported(m)) || '';
        const width = video.videoWidth;
        const height = video.videoHeight;
        if (width <= 0 || height <= 0) return null;
        const canvas = document.createElement('canvas');
        canvas.width = width;
        canvas.height = height;
        const ctx = canvas.getContext('2d');
        const handle = { mirror: !!mirrored, mimeType: mimeType || null, width: width, height: height };
        const draw = () => {
            handle.rafId = requestAnimationFrame(draw);
            if (video.readyState < 2) return;
            ctx.save();
            if (handle.mirror) { ctx.translate(width, 0); ctx.scale(-1, 1); }
            ctx.drawImage(video, 0, 0, width, height);
            ctx.restore();
        };
        draw();
        const stream = canvas.captureStream(fps);
        handle.stream = stream;
        handle.chunks = [];
        handle.recorder = mimeType
            ? new MediaRecorder(stream, { mimeType: mimeType })
            : new MediaRecorder(stream);
        handle.recorder.ondataavailable = (event) => {
            if (event.data && event.data.size > 0) handle.chunks.push(event.data);
        };
        return handle;
    } catch (error) {
        return null;
    }
}""")
private external fun createRecorder(
    video: HTMLVideoElement,
    mirrored: Boolean,
    fps: Int,
    mimeCandidates: String,
): RecorderHandle?

@JsFun("""(handle) => {
    if (!handle || !handle.recorder || handle.recorder.state !== 'inactive') return;
    handle.chunks = [];
    handle.recorder.start();
}""")
private external fun startRecorder(handle: RecorderHandle)

@JsFun("""(handle) => {
    handle.finished = false;
    handle.result = null;
    const cleanup = () => {
        if (!handle) return;
        if (handle.rafId) cancelAnimationFrame(handle.rafId);
        const stream = handle.stream;
        if (stream && stream.getTracks) stream.getTracks().forEach((t) => t.stop());
    };
    if (!handle || !handle.recorder || handle.recorder.state === 'inactive') {
        cleanup();
        handle.finished = true;
        return;
    }
    handle.recorder.onstop = () => {
        try {
            const blob = new Blob(handle.chunks || [], { type: handle.mimeType || 'video/webm' });
            const reader = new FileReader();
            reader.onload = () => {
                const result = String(reader.result || '');
                handle.result = result.split(',')[1] || null;
                handle.finished = true;
            };
            reader.onerror = () => { handle.finished = true; };
            reader.readAsDataURL(blob);
        } catch (error) {
            handle.finished = true;
        }
        cleanup();
    };
    handle.recorder.onerror = () => { cleanup(); handle.finished = true; };
    try {
        handle.recorder.stop();
    } catch (error) {
        cleanup();
        handle.finished = true;
    }
}""")
private external fun stopRecorder(handle: RecorderHandle)

@JsFun("""(handle) => {
    if (!handle) return;
    if (handle.rafId) cancelAnimationFrame(handle.rafId);
    const stream = handle.stream;
    if (stream && stream.getTracks) stream.getTracks().forEach((t) => t.stop());
    handle.finished = true;
}""")
private external fun abortRecorder(handle: RecorderHandle)

@JsFun("() => Date.now()")
private external fun nowMs(): Double

@Composable
internal actual fun rememberPlatformRecordController(
    previewController: CameraPreviewController,
): PlatformRecordController {
    val controller = remember { PlatformRecordController() }

    LaunchedEffect(previewController, controller) {
        previewController.videoTrack.collect { track ->
            controller.attach(previewController, track)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
