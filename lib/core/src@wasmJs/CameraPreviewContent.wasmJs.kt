import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
import org.w3c.dom.HTMLVideoElement

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController =
    remember { CameraPreviewController() }

@Composable
actual fun CameraPreviewContent(controller: CameraPreviewController, modifier: Modifier) {
    HtmlElementView(
        factory = {
            (document.createElement("video") as HTMLVideoElement).apply {
                autoplay = true
                muted = true
                playsInline = true
                style.setProperty("object-fit", "cover")
            }
        },
        modifier = modifier.fillMaxSize(),
        update = { video -> controller.attach(video) },
        onRelease = { controller.release() },
    )
}
