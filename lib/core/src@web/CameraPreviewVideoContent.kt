@file:OptIn(ExperimentalComposeUiApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLVideoElement
import types.PreviewRotation
import types.PreviewScale

/**
 * Video mode: bind the `MediaStream` directly to a visible [HTMLVideoElement] and let the
 * browser render it natively, without Canvas, Base64 or Skia frame conversions.
 *
 * Browsers render user-facing camera previews mirrored, so the CSS flip is derived from both
 * [mirrorPreview] and the active camera facing mode to keep the default output forward.
 *
 * Note: the HTML element lives in a DOM layer above the Compose canvas, so Compose content
 * drawn over the preview (e.g. text/buttons) will be covered by it. Pointer events are
 * disabled so Compose UI remains interactive.
 */
@Composable
fun CameraPreviewVideoContent(
    controller: CameraPreviewController,
    modifier: Modifier = Modifier,
    mirrorPreview: Boolean = false,
    previewScale: PreviewScale = PreviewScale.DEFAULT,
    previewRotation: PreviewRotation = PreviewRotation.DEFAULT,
) {
    val facingMode by controller.facingMode.collectAsState()
    val nativelyMirrored = facingMode == "user"
    val flipHorizontally = mirrorPreview != nativelyMirrored

    key(controller) {
        HtmlElementView(
            factory = {
                (document.createElement("video") as HTMLVideoElement).apply {
                    autoplay = true
                    muted = true
                    playsInline = true
                    style.setProperty("pointer-events", "none")
                    style.setProperty("transform-origin", "center")
                    applyVideoTransform(this, flipHorizontally, previewScale, previewRotation)
                }
            },
            modifier = modifier,
            update = { video ->
                video.style.setProperty("pointer-events", "none")
                applyVideoTransform(video, flipHorizontally, previewScale, previewRotation)
                (video.parentElement as? HTMLElement)?.style?.setProperty("pointer-events", "none")
                controller.attach(video)
            },
            onRelease = { controller.release() },
        )
    }
}

private fun applyVideoTransform(
    video: HTMLVideoElement,
    mirrored: Boolean,
    previewScale: PreviewScale,
    previewRotation: PreviewRotation,
) {
    video.style.setProperty(
        "object-fit",
        if (previewScale == PreviewScale.FILL) "cover" else "contain",
    )
    val transforms = buildList {
        if (previewRotation.degrees != 0) add("rotate(${previewRotation.degrees}deg)")
        if (mirrored) add("scaleX(-1)")
    }
    video.style.setProperty(
        "transform",
        if (transforms.isEmpty()) "none" else transforms.joinToString(" "),
    )
}
