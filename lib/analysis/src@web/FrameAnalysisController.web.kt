@file:OptIn(ExperimentalWasmJsInterop::class)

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

/**
 * Browser frame analysis samples the active preview video element onto a downscaled 2D canvas
 * and converts each sampled frame to grayscale luminance. Sampling is capped at
 * [ANALYSIS_MAX_FPS] and the longest side is scaled down to [MAX_ANALYSIS_DIMENSION] to keep the
 * per-frame canvas readback cheap on mobile browsers.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        field = MutableStateFlow(FrameAnalysisState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val tracker = FrameAnalysisTracker()

    private var previewController: CameraPreviewController? = null
    private var track: MediaStreamTrack? = null
    private var loopJob: Job? = null
    private var analyzer: FrameAnalyzer? = null

    /** Binds to the preview controller and video track currently used by the preview session. */
    fun attach(previewController: CameraPreviewController, track: MediaStreamTrack?) {
        if (this.previewController === previewController && this.track === track) {
            return
        }

        detach()

        if (track == null) {
            CameraLogger.warn("Frame analysis unavailable: no bound camera")
            return
        }

        this.previewController = previewController
        this.track = track
        tracker.reset()
        state.value = FrameAnalysisState(isAvailable = true)
        loopJob = scope.launch { runLoop(previewController, track) }
        CameraLogger.info("Frame analysis controller attached")
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        this.analyzer = analyzer
    }

    actual fun release() {
        detach()
        analyzer = null
        scope.cancel()
        state.value = FrameAnalysisState.Unavailable
    }

    private fun detach() {
        val hadTrack = track != null
        previewController = null
        track = null
        loopJob?.cancel()
        loopJob = null
        tracker.reset()
        state.value = FrameAnalysisState.Unavailable
        if (!hadTrack) {
            CameraLogger.debug("Frame analysis already detached")
        }
    }

    private suspend fun runLoop(
        previewController: CameraPreviewController,
        boundTrack: MediaStreamTrack,
    ) {
        var lastCaptureTimeMs = 0.0
        var lastVideoTime = -1.0
        val frameIntervalMs = 1000.0 / ANALYSIS_MAX_FPS

        while (true) {
            if (track !== boundTrack) return

            val video = previewController.activeVideo
            if (video == null || video.readyState < 2 || video.paused || video.ended) {
                delay(50)
                continue
            }

            val videoWidth = video.videoWidth
            val videoHeight = video.videoHeight
            if (videoWidth <= 0 || videoHeight <= 0) {
                delay(30)
                continue
            }

            val videoTime = video.currentTime
            if (videoTime == lastVideoTime) {
                delay(8)
                continue
            }

            val now = performanceNow()
            if (now - lastCaptureTimeMs < frameIntervalMs) {
                delay(8)
                continue
            }

            lastVideoTime = videoTime
            lastCaptureTimeMs = now

            val scale = minOf(
                1.0,
                MAX_ANALYSIS_DIMENSION.toDouble() / maxOf(videoWidth, videoHeight),
            )
            val width = maxOf(1, (videoWidth * scale).roundToInt())
            val height = maxOf(1, (videoHeight * scale).roundToInt())

            try {
                val encoded = captureLuminanceBase64(video, width, height)
                if (encoded.isNotEmpty()) {
                    val luminance = Base64.decode(encoded)
                    if (luminance.size == width * height) {
                        handleFrame(
                            CameraFrame(
                                width = width,
                                height = height,
                                rotationDegrees = 0,
                                timestampMillis = now.toLong(),
                                luminance = luminance,
                            )
                        )
                    }
                }
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to analyze preview frame: ${throwable.message}", throwable)
            }
            delay(8)
        }
    }

    private fun handleFrame(frame: CameraFrame) {
        state.value = tracker.snapshot(frame)
        val currentAnalyzer = analyzer
        if (currentAnalyzer != null) {
            try {
                currentAnalyzer.onFrame(frame)
            } catch (throwable: Throwable) {
                CameraLogger.error("Frame analyzer failed: ${throwable.message}", throwable)
            }
        }
    }
}

private const val ANALYSIS_MAX_FPS = 15.0
private const val MAX_ANALYSIS_DIMENSION = 480

@Composable
internal actual fun rememberPlatformFrameAnalysisController(
    previewController: CameraPreviewController,
): FrameAnalysisController {
    val controller = remember { FrameAnalysisController() }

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

@JsFun("() => performance.now()")
private external fun performanceNow(): Double

@JsFun("""(video, width, height) => {
    try {
        const canvas = globalThis.__kmpCameraAnalysisCanvas ||
            (globalThis.__kmpCameraAnalysisCanvas = document.createElement('canvas'));
        if (canvas.width !== width) canvas.width = width;
        if (canvas.height !== height) canvas.height = height;
        const context = canvas.getContext('2d', { willReadFrequently: true });
        if (!context) return '';
        context.drawImage(video, 0, 0, width, height);
        const data = context.getImageData(0, 0, width, height).data;
        const luminance = new Uint8Array(width * height);
        for (let i = 0, j = 0; i < data.length; i += 4, j++) {
            luminance[j] = (data[i] * 77 + data[i + 1] * 150 + data[i + 2] * 29) >> 8;
        }
        let binary = '';
        const chunkSize = 0x8000;
        for (let i = 0; i < luminance.length; i += chunkSize) {
            binary += String.fromCharCode.apply(null, luminance.subarray(i, i + chunkSize));
        }
        return btoa(binary);
    } catch (error) {
        return '';
    }
}""")
private external fun captureLuminanceBase64(video: HTMLVideoElement, width: Int, height: Int): String
