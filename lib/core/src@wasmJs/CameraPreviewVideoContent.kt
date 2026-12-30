@file:OptIn(ExperimentalComposeUiApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLVideoElement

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
        HtmlElementView<HTMLVideoElement>(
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
