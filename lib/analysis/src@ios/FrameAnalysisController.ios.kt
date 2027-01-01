@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.*
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.Foundation.NSDate
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        field = MutableStateFlow(FrameAnalysisState.Unavailable)

    private val tracker = FrameAnalysisTracker()
    private val analysisQueue = dispatch_queue_create("kmpcamera.frame-analysis", null)

    private var videoOutput: AVCaptureVideoDataOutput? = null
    private var delegate: FrameAnalysisDelegate? = null
    private var analyzer: FrameAnalyzer? = null
    private var released = false

    /** Binds to the video data output attached to the preview session. */
    fun attach(output: AVCaptureVideoDataOutput?) {
        if (videoOutput === output) {
            return
        }

        detach()
        if (released) return

        if (output == null) {
            CameraLogger.warn("Frame analysis unavailable: no bound camera")
            return
        }

        val frameDelegate = FrameAnalysisDelegate { frame ->
            handleFrame(output, frame)
        }

        try {
            output.setSampleBufferDelegate(frameDelegate, analysisQueue)
            videoOutput = output
            delegate = frameDelegate
            tracker.reset()
            state.value = FrameAnalysisState(isAvailable = true)
            CameraLogger.info("Frame analysis controller attached")
        } catch (throwable: Throwable) {
            videoOutput = null
            delegate = null
            state.value = FrameAnalysisState.Unavailable
            CameraLogger.error("Failed to start frame analysis: ${throwable.message}", throwable)
        }
    }

    actual fun setAnalyzer(analyzer: FrameAnalyzer?) {
        this.analyzer = analyzer
    }

    actual fun release() {
        released = true
        detach()
        analyzer = null
        state.value = FrameAnalysisState.Unavailable
    }

    private fun detach() {
        val output = videoOutput
        videoOutput = null
        delegate = null
        if (output != null) {
            try {
                output.setSampleBufferDelegate(null, null)
            } catch (throwable: Throwable) {
                CameraLogger.debug("Ignoring frame analysis delegate clear error: ${throwable.message}", throwable)
            }
        }
        tracker.reset()
        state.value = FrameAnalysisState.Unavailable
    }

    private fun handleFrame(output: AVCaptureVideoDataOutput, frame: CameraFrame) {
        if (released || videoOutput !== output) return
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

private class FrameAnalysisDelegate(
    private val onFrame: (CameraFrame) -> Unit,
) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputSampleBuffer: CMSampleBufferRef?,
        fromConnection: AVCaptureConnection,
    ) {
        val sampleBuffer = didOutputSampleBuffer ?: return
        val frame = sampleBuffer.toCameraFrame() ?: return
        onFrame(frame)
    }
}

private fun CMSampleBufferRef.toCameraFrame(): CameraFrame? {
    val pixelBuffer = CMSampleBufferGetImageBuffer(this) ?: return null
    CVPixelBufferLockBaseAddress(pixelBuffer, kCVPixelBufferLock_ReadOnly)
    try {
        val baseAddress = CVPixelBufferGetBaseAddress(pixelBuffer) ?: return null
        val width = CVPixelBufferGetWidth(pixelBuffer).toInt()
        val height = CVPixelBufferGetHeight(pixelBuffer).toInt()
        val bytesPerRow = CVPixelBufferGetBytesPerRow(pixelBuffer).toInt()
        if (width <= 0 || height <= 0 || bytesPerRow <= 0) return null

        val pixels = baseAddress.reinterpret<ByteVar>()
        val luminance = ByteArray(width * height)
        var index = 0
        for (y in 0 until height) {
            val rowOffset = y * bytesPerRow
            for (x in 0 until width) {
                val offset = rowOffset + x * 4
                val blue = pixels[offset].toInt() and 0xFF
                val green = pixels[offset + 1].toInt() and 0xFF
                val red = pixels[offset + 2].toInt() and 0xFF
                luminance[index++] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
            }
        }

        val presentationTime = CMSampleBufferGetPresentationTimeStamp(this)
        val seconds = CMTimeGetSeconds(presentationTime)
        val timestampMillis = if (seconds.isFinite() && seconds >= 0.0) {
            (seconds * 1000.0).toLong()
        } else {
            (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        }

        return CameraFrame(
            width = width,
            height = height,
            rotationDegrees = 0,
            timestampMillis = timestampMillis,
            luminance = luminance,
        )
    } finally {
        CVPixelBufferUnlockBaseAddress(pixelBuffer, kCVPixelBufferLock_ReadOnly)
    }
}

@Composable
internal actual fun rememberPlatformFrameAnalysisController(
    previewController: CameraPreviewController,
): FrameAnalysisController {
    val controller = remember { FrameAnalysisController() }

    LaunchedEffect(previewController, controller) {
        previewController.videoOutput.collect { output ->
            controller.attach(output)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
