@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.browser.document
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import org.jetbrains.skia.Image
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLVideoElement
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController =
    remember { CameraPreviewController() }

@Composable
@OptIn(ExperimentalEncodingApi::class)
actual fun CameraPreviewContent(controller: CameraPreviewController, modifier: Modifier) {
    // HtmlElementView places the <video> in a separate DOM layer above the Compose canvas,
    // which Skiko clears to opaque white. Compose UI (text, buttons) can therefore never be
    // drawn on top of it. Keep the <video> off-screen and paint its frames into the canvas.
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
                delay(66.milliseconds)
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
                val image = Image.makeFromEncoded(Base64.decode(toJpegBase64(captureCanvas)))
                    .toComposeImageBitmap()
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
        drawImage(
            image = bitmap,
            dstOffset = IntOffset(
                ((size.width - drawWidth) / 2).toInt(),
                ((size.height - drawHeight) / 2).toInt(),
            ),
            dstSize = IntSize(drawWidth.toInt(), drawHeight.toInt()),
        )
    }
}

@JsFun("(canvas) => canvas.toDataURL('image/jpeg', 0.7).split(',')[1]")
private external fun toJpegBase64(canvas: HTMLCanvasElement): String
