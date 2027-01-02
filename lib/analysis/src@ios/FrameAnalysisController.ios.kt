@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.plus
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreVideo.CVPixelBufferGetBaseAddress
import platform.CoreVideo.CVPixelBufferGetBytesPerRow
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import kotlin.math.min
import kotlin.math.roundToInt
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawCameraFrame
import type.RawFrameAnalyzer

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FrameAnalysisController internal constructor() {
    actual val state: StateFlow<FrameAnalysisState>
        get() = pipeline.state

    private val pipeline = FrameAnalysisPipeline()
    private val analysisQueue = dispatch_queue_create("kmpcamera.frame-analysis", null)

    private var videoOutput: AVCaptureVideoDataOutput? = null
    private var delegate: FrameAnalysisDelegate? = null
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

        val frameDelegate = FrameAnalysisDelegate { sampleBuffer ->
            handleSampleBuffer(output, sampleBuffer)
        }

        try {
            output.setSampleBufferDelegate(frameDelegate, analysisQueue)
            videoOutput = output
            delegate = frameDelegate
            pipeline.markAttached()
            CameraLogger.info("Frame analysis controller attached")
        } catch (throwable: Throwable) {
            videoOutput = null
            delegate = null
            pipeline.markDetached()
            CameraLogger.error("Failed to start frame analysis: ${throwable.message}", throwable)
        }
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
        released = true
        detach()
        pipeline.clearAnalyzers()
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
        pipeline.markDetached()
    }

    private fun handleSampleBuffer(output: AVCaptureVideoDataOutput, sampleBuffer: CMSampleBufferRef) {
        if (released || videoOutput !== output) return
        val frames = sampleBuffer.toFrames(includeRaw = pipeline.hasRawAnalyzers) ?: return
        pipeline.process(frames.luminance, frames.raw)
    }
}

private class FrameAnalysisDelegate(
    private val onSampleBuffer: (CMSampleBufferRef) -> Unit,
) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputSampleBuffer: CMSampleBufferRef?,
        fromConnection: AVCaptureConnection,
    ) {
        val sampleBuffer = didOutputSampleBuffer ?: return
        onSampleBuffer(sampleBuffer)
    }
}

private class ConvertedFrames(
    val luminance: CameraFrame,
    val raw: RawCameraFrame?,
)

private fun CMSampleBufferRef.toFrames(includeRaw: Boolean): ConvertedFrames? {
    val pixelBuffer = CMSampleBufferGetImageBuffer(this) ?: return null
    CVPixelBufferLockBaseAddress(pixelBuffer, kCVPixelBufferLock_ReadOnly)
    try {
        val baseAddress = CVPixelBufferGetBaseAddress(pixelBuffer) ?: return null
        val width = CVPixelBufferGetWidth(pixelBuffer).toInt()
        val height = CVPixelBufferGetHeight(pixelBuffer).toInt()
        val bytesPerRow = CVPixelBufferGetBytesPerRow(pixelBuffer).toInt()
        if (width <= 0 || height <= 0 || bytesPerRow <= 0) return null

        val pixels = baseAddress.reinterpret<ByteVar>()

        // Downscale to ANALYSIS_MAX_DIMENSION so the per-frame cost stays bounded regardless of
        // the capture session preset (the Android analysis use case is capped at 640x480, the
        // web analyzer scales down to 480 the same way).
        val scale = min(1.0, ANALYSIS_MAX_DIMENSION.toDouble() / maxOf(width, height))
        val outWidth = maxOf(1, (width * scale).roundToInt())
        val outHeight = maxOf(1, (height * scale).roundToInt())

        // Nearest-neighbour sampling of the BGRA pixel buffer. Sampled rows are copied out of
        // native memory with one bulk cinterop read per row; per-pixel cinterop accesses would
        // dominate the analysis queue at full sensor resolution (millions of interop calls per
        // frame at 1080p/4K).
        val luminance = ByteArray(outWidth * outHeight)
        val rgba = if (includeRaw) ByteArray(outWidth * outHeight * 4) else null
        val stepX = width.toDouble() / outWidth
        val stepY = height.toDouble() / outHeight
        var index = 0
        for (outY in 0 until outHeight) {
            val y = min(height - 1, (outY * stepY).toInt())
            val row = (pixels + (y.toLong() * bytesPerRow))?.readBytes(width * 4) ?: return null
            for (outX in 0 until outWidth) {
                val offset = min(width - 1, (outX * stepX).toInt()) * 4
                val blue = row[offset].toInt() and 0xFF
                val green = row[offset + 1].toInt() and 0xFF
                val red = row[offset + 2].toInt() and 0xFF
                luminance[index] = ((red * 77 + green * 150 + blue * 29) shr 8).toByte()
                if (rgba != null) {
                    val pixel = index * 4
                    rgba[pixel] = red.toByte()
                    rgba[pixel + 1] = green.toByte()
                    rgba[pixel + 2] = blue.toByte()
                    rgba[pixel + 3] = row[offset + 3]
                }
                index++
            }
        }

        val presentationTime = CMSampleBufferGetPresentationTimeStamp(this)
        val seconds = CMTimeGetSeconds(presentationTime)
        val timestampMillis = if (seconds.isFinite() && seconds >= 0.0) {
            (seconds * 1000.0).toLong()
        } else {
            (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        }

        val luminanceFrame = CameraFrame(
            width = outWidth,
            height = outHeight,
            rotationDegrees = 0,
            timestampMillis = timestampMillis,
            luminance = luminance,
        )
        val rawFrame = rgba?.let {
            RawCameraFrame(
                width = outWidth,
                height = outHeight,
                rotationDegrees = 0,
                timestampMillis = timestampMillis,
                rgba = it,
            )
        }
        return ConvertedFrames(luminanceFrame, rawFrame)
    } finally {
        CVPixelBufferUnlockBaseAddress(pixelBuffer, kCVPixelBufferLock_ReadOnly)
    }
}

/** Longest side of the downsampled analysis frames, aligned with the Android analysis cap. */
private const val ANALYSIS_MAX_DIMENSION = 640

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
