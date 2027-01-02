@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.delay
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLVideoElement
import org.khronos.webgl.Int32Array
import org.khronos.webgl.get
import types.PreviewRotation
import types.PreviewScale
import kotlin.time.Duration.Companion.milliseconds

/**
 * Canvas mode: off-screen [HTMLVideoElement] -> HTMLCanvasElement -> [ImageBitmap] -> Compose Canvas.
 *
 * The capture canvas is bounded to the preview size (at most [MAX_CAPTURE_SIZE] px) and the
 * capture rate is capped by [CameraPreviewController.targetFps], so mobile browsers don't
 * encode/jpeg-decode full-resolution camera frames continuously.
 */
@Composable
fun CameraPreviewCanvasContent(
    controller: CameraPreviewController,
    modifier: Modifier = Modifier,
    mirrorPreview: Boolean = false,
    previewScale: PreviewScale = PreviewScale.DEFAULT,
    previewRotation: PreviewRotation = PreviewRotation.DEFAULT,
) {
    val video = remember {
        (document.createElement("video") as HTMLVideoElement).apply {
            autoplay = true
            muted = true
            playsInline = true
            style.apply {
                position = "fixed"
                left = "-9999px"
                top = "-9999px"
                width = "1px"
                height = "1px"
                opacity = "0"
                setProperty("pointer-events", "none")
            }
        }.also { document.body?.appendChild(it) }
    }

    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }

    DisposableEffect(controller, video) {
        controller.attach(video)
        onDispose {
            controller.release()
            video.remove()
        }
    }

    LaunchedEffect(video) {
        val captureCanvas = document.createElement("canvas") as HTMLCanvasElement
        // willReadFrequently keeps the canvas CPU-backed so the per-frame getImageData readback
        // below stays cheap.
        val context = createCaptureContext(captureCanvas) ?: return@LaunchedEffect
        var currentFrame: ImageBitmap? = null
        var lastCaptureTimeMs = 0.0
        var lastVideoFrameCount = -1.0
        var lastVideoTime = -1.0
        try {
            while (true) {
                val targetFps = controller.targetFps.coerceIn(1, MAX_PREVIEW_FPS)
                val intervalMs = 1000.0 / targetFps
                val waitMs = intervalMs - (window.performance.now() - lastCaptureTimeMs)
                if (waitMs > 0) {
                    delay(waitMs.milliseconds)
                    continue
                }

                if (!isPageVisible()) {
                    delay(100.milliseconds)
                    continue
                }
                if (video.srcObject == null) {
                    frame = null
                    currentFrame?.asSkiaBitmap()?.close()
                    currentFrame = null
                    lastVideoFrameCount = -1.0
                    lastVideoTime = -1.0
                    delay(50.milliseconds)
                    continue
                }
                if (video.paused || video.ended) {
                    delay(50.milliseconds)
                    continue
                }
                // HAVE_CURRENT_DATA
                if (video.readyState < 2) {
                    delay(16.milliseconds)
                    continue
                }
                val videoFrameCount = videoFrameCount(video)
                val videoTime = video.currentTime
                if (videoFrameCount == lastVideoFrameCount && videoTime == lastVideoTime) {
                    delay(8.milliseconds)
                    continue
                }
                val width = video.videoWidth
                val height = video.videoHeight
                if (width <= 0 || height <= 0) {
                    delay(16.milliseconds)
                    continue
                }

                lastVideoFrameCount = videoFrameCount
                lastVideoTime = videoTime

                try {
                    val maxWidth = (previewSize.width.takeIf { it > 0 } ?: DEFAULT_CAPTURE_SIZE)
                        .coerceAtMost(MAX_CAPTURE_SIZE)
                    val maxHeight = (previewSize.height.takeIf { it > 0 } ?: DEFAULT_CAPTURE_SIZE)
                        .coerceAtMost(MAX_CAPTURE_SIZE)
                    // Cover the preview area while preserving aspect ratio and capping total pixels.
                    var scale = minOf(1.0, maxOf(maxWidth.toDouble() / width, maxHeight.toDouble() / height))
                    scale = minOf(scale, MAX_CAPTURE_SIZE.toDouble() / maxOf(width, height))
                    val captureWidth = maxOf(1, (width * scale).toInt())
                    val captureHeight = maxOf(1, (height * scale).toInt())

                    if (captureCanvas.width != captureWidth) captureCanvas.width = captureWidth
                    if (captureCanvas.height != captureHeight) captureCanvas.height = captureHeight
                    context.drawImage(video, 0.0, 0.0, captureWidth.toDouble(), captureHeight.toDouble())

                    val image = captureRgbaImageBitmap(captureCanvas, context)

                    val previous = currentFrame
                    currentFrame = image
                    frame = image
                    previous?.asSkiaBitmap()?.close()
                } catch (t: Throwable) {
                    CameraLogger.warn("Canvas preview frame capture failed: ${t.message}", t)
                }
                lastCaptureTimeMs = window.performance.now()
            }
        } finally {
            frame = null
            currentFrame?.asSkiaBitmap()?.close()
        }
    }

    Canvas(
        modifier = modifier
            .graphicsLayer {
                scaleX = if (mirrorPreview) -1f else 1f
                rotationZ = previewRotation.degrees.toFloat()
            }
            .onSizeChanged { previewSize = it }
    ) {
        val bitmap = frame ?: return@Canvas
        val scale = if (previewScale == PreviewScale.FILL) {
            maxOf(size.width / bitmap.width, size.height / bitmap.height)
        } else {
            minOf(size.width / bitmap.width, size.height / bitmap.height)
        }
        val drawWidth = bitmap.width * scale
        val drawHeight = bitmap.height * scale

        val offsetWidth = ((size.width - drawWidth) / 2).toInt()
        val offsetHeight = ((size.height - drawHeight) / 2).toInt()

        drawImage(
            image = bitmap,
            dstOffset = IntOffset(offsetWidth, offsetHeight),
            dstSize = IntSize(drawWidth.toInt(), drawHeight.toInt()),
        )
    }
}

private const val MAX_CAPTURE_SIZE = 1280
private const val DEFAULT_CAPTURE_SIZE = 720
private const val MAX_PREVIEW_FPS = 60

@JsFun("() => document.visibilityState === 'visible'")
private external fun isPageVisible(): Boolean

@JsFun("(video) => video.getVideoPlaybackQuality ? Number(video.getVideoPlaybackQuality().totalVideoFrames) : -1")
private external fun videoFrameCount(video: HTMLVideoElement): Double

@JsFun("(canvas) => canvas.getContext('2d', { willReadFrequently: true })")
private external fun createCaptureContext(canvas: HTMLCanvasElement): CanvasRenderingContext2D?

@JsFun("""(canvas, context) => {
    const data = context.getImageData(0, 0, canvas.width, canvas.height);
    const src = data.data;
    return new Int32Array(src.buffer, src.byteOffset, (src.byteLength / 4) | 0);
}""")
private external fun readRgbaPixelInts(canvas: HTMLCanvasElement, context: CanvasRenderingContext2D): Int32Array?

/**
 * Converts the current canvas pixels into a Compose [ImageBitmap] without any JPEG or Base64
 * roundtrip: the browser hands over raw RGBA pixel data (one [Int32] per pixel, read once per
 * pixel across the JS/Wasm boundary) and Skia consumes the unpacked byte buffer directly.
 *
 * The [Int32Array] view is little-endian, so each element decodes to `R | G << 8 | B << 16 |
 * A << 24`, matching the RGBA_8888 layout expected by the [ImageInfo] below.
 */
private fun captureRgbaImageBitmap(
    canvas: HTMLCanvasElement,
    context: CanvasRenderingContext2D,
): ImageBitmap? {
    val width = canvas.width
    val height = canvas.height
    if (width <= 0 || height <= 0) return null

    val pixels = readRgbaPixelInts(canvas, context) ?: return null
    val bytes = ByteArray(pixels.length * 4)
    var index = 0
    for (i in 0 until pixels.length) {
        val pixel = pixels[i]
        bytes[index] = (pixel and 0xFF).toByte()
        bytes[index + 1] = ((pixel shr 8) and 0xFF).toByte()
        bytes[index + 2] = ((pixel shr 16) and 0xFF).toByte()
        bytes[index + 3] = ((pixel shr 24) and 0xFF).toByte()
        index += 4
    }

    val info = ImageInfo(
        width = width,
        height = height,
        colorType = ColorType.RGBA_8888,
        alphaType = ColorAlphaType.OPAQUE,
        colorSpace = ColorSpace.sRGB,
    )
    val bitmap = Bitmap()
    if (!bitmap.installPixels(info, bytes, width * 4)) {
        bitmap.close()
        return null
    }
    val image = Image.makeFromBitmap(bitmap)
    bitmap.close()
    return image.toComposeImageBitmap()
}
