@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.delay
import org.jetbrains.skia.Image
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.HTMLElement
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.milliseconds

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController =
    remember { CameraPreviewController() }

/** Default Web preview mode: native [CameraPreviewVideoContent]. */
@Composable
actual fun CameraPreviewContent(controller: CameraPreviewController, modifier: Modifier) {
    CameraPreviewVideoContent(controller = controller, modifier = modifier)
}

/**
 * Video mode: bind the `MediaStream` directly to a visible [HTMLVideoElement] and let the
 * browser render it natively, without Canvas, Base64 or Skia frame conversions.
 *
 * Note: the HTML element lives in a DOM layer above the Compose canvas, so Compose content
 * drawn over the preview (e.g. text/buttons) will be covered by it. Pointer events are
 * disabled so Compose UI remains interactive.
 */
@Composable
fun CameraPreviewVideoContent(
    controller: CameraPreviewController,
    modifier: Modifier = Modifier,
) {
    key(controller) {
        HtmlElementView(
            factory = {
                (document.createElement("video") as HTMLVideoElement).apply {
                    autoplay = true
                    muted = true
                    playsInline = true
                    style.setProperty("object-fit", "cover")
                    style.setProperty("pointer-events", "none")
                }
            },
            modifier = modifier,
            update = { video ->
                video.style.setProperty("object-fit", "cover")
                video.style.setProperty("pointer-events", "none")
                (video.parentElement as? HTMLElement)?.style?.setProperty("pointer-events", "none")
                controller.attach(video)
            },
            onRelease = { controller.release() },
        )
    }
}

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
        val context = captureCanvas.getContext("2d") as CanvasRenderingContext2D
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

                    val imageBytes = Base64.decode(toJpegBase64(captureCanvas))
                    val image = Image.makeFromEncoded(imageBytes).toComposeImageBitmap()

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

    Canvas(modifier = modifier.onSizeChanged { previewSize = it }) {
        val bitmap = frame ?: return@Canvas
        val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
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

@JsFun("(canvas) => canvas.toDataURL('image/jpeg', 0.7).split(',')[1]")
private external fun toJpegBase64(canvas: HTMLCanvasElement): String
