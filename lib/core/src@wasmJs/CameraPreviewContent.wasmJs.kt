@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class)

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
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
        try {
            while (true) {
                val fps = 1000.0 / controller.targetFps
                delay(fps.milliseconds)

                if (video.srcObject == null) {
                    frame = null
                    currentFrame?.asSkiaBitmap()?.close()
                    currentFrame = null
                    continue
                }
                // HAVE_CURRENT_DATA
                if (video.readyState < 2) continue
                val width = video.videoWidth
                val height = video.videoHeight
                if (width <= 0 || height <= 0) continue

                if (captureCanvas.width != width) captureCanvas.width = width
                if (captureCanvas.height != height) captureCanvas.height = height
                context.drawImage(video, 0.0, 0.0, width.toDouble(), height.toDouble())

                val imageBytes = Base64.decode(toJpegBase64(captureCanvas))
                val image = Image.makeFromEncoded(imageBytes).toComposeImageBitmap()

                val previous = currentFrame
                currentFrame = image
                frame = image
                previous?.asSkiaBitmap()?.close()
            }
        } finally {
            currentFrame?.asSkiaBitmap()?.close()
        }
    }

    Canvas(modifier = modifier) {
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

@JsFun("(canvas) => canvas.toDataURL('image/jpeg', 0.7).split(',')[1]")
private external fun toJpegBase64(canvas: HTMLCanvasElement): String
