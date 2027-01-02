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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawCameraFrame
import type.RawFrameAnalyzer
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

/**
 * Browser frame analysis samples the active preview video element onto a downscaled 2D canvas
 * and converts each sampled frame to grayscale luminance (and packed RGBA when raw-frame
 * analyzers are registered). Sampling is capped at [ANALYSIS_MAX_FPS] and the longest side is
 * scaled down to [MAX_ANALYSIS_DIMENSION] to keep the per-frame canvas readback cheap on mobile
 * browsers.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        get() = pipeline.state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val pipeline = FrameAnalysisPipeline()

    private var previewController: CameraPreviewController? = null
    private var track: MediaStreamTrack? = null
    private var loopJob: Job? = null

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
        pipeline.markAttached()
        loopJob = scope.launch { runLoop(previewController, track) }
        CameraLogger.info("Frame analysis controller attached")
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        pipeline.setAnalyzer(analyzer)
    }

    actual fun addAnalyzer(analyzer: FrameAnalyzer) {
        pipeline.addAnalyzer(analyzer)
    }

    actual fun removeAnalyzer(analyzer: FrameAnalyzer) {
        pipeline.removeAnalyzer(analyzer)
    }

    actual fun addRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        pipeline.addRawFrameAnalyzer(analyzer)
    }

    actual fun removeRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        pipeline.removeRawFrameAnalyzer(analyzer)
    }

    actual fun release() {
        detach()
        pipeline.clearAnalyzers()
        scope.cancel()
    }

    private fun detach() {
        val hadTrack = track != null
        previewController = null
        track = null
        loopJob?.cancel()
        loopJob = null
        pipeline.markDetached()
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
            val timestampMillis = now.toLong()

            try {
                if (pipeline.hasRawAnalyzers) {
                    val encoded = captureRgbaBase64(video, width, height)
                    if (encoded.isNotEmpty()) {
                        val rgba = Base64.decode(encoded)
                        if (rgba.size == width * height * 4) {
                            val luminance = luminanceFromRgba(rgba)
                            handleFrame(
                                frame = CameraFrame(
                                    width = width,
                                    height = height,
                                    rotationDegrees = 0,
                                    timestampMillis = timestampMillis,
                                    luminance = luminance,
                                ),
                                rawFrame = RawCameraFrame(
                                    width = width,
                                    height = height,
                                    rotationDegrees = 0,
                                    timestampMillis = timestampMillis,
                                    rgba = rgba,
                                ),
                            )
                        }
                    }
                } else {
                    val encoded = captureLuminanceBase64(video, width, height)
                    if (encoded.isNotEmpty()) {
                        val luminance = Base64.decode(encoded)
                        if (luminance.size == width * height) {
                            handleFrame(
                                frame = CameraFrame(
                                    width = width,
                                    height = height,
                                    rotationDegrees = 0,
                                    timestampMillis = timestampMillis,
                                    luminance = luminance,
                                ),
                                rawFrame = null,
                            )
                        }
                    }
                }
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to analyze preview frame: ${throwable.message}", throwable)
            }
            delay(8)
        }
    }

    private fun handleFrame(frame: CameraFrame, rawFrame: RawCameraFrame?) {
        pipeline.process(frame, rawFrame)
    }
}

private const val ANALYSIS_MAX_FPS = 15.0
private const val MAX_ANALYSIS_DIMENSION = 480

private fun luminanceFromRgba(rgba: ByteArray): ByteArray {
    val luminance = ByteArray(rgba.size / 4)
    var source = 0
    for (index in luminance.indices) {
        val red = rgba[source].toInt() and 0xFF
        val green = rgba[source + 1].toInt() and 0xFF
        val blue = rgba[source + 2].toInt() and 0xFF
        luminance[index] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
        source += 4
    }
    return luminance
}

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
        let binary = '';
        const chunkSize = 0x8000;
        for (let i = 0; i < data.length; i += chunkSize) {
            binary += String.fromCharCode.apply(null, data.subarray(i, i + chunkSize));
        }
        return btoa(binary);
    } catch (error) {
        return '';
    }
}""")
private external fun captureRgbaBase64(video: HTMLVideoElement, width: Int, height: Int): String
