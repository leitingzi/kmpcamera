import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.HtmlElementView
import kotlinx.browser.document
import org.w3c.dom.HTMLVideoElement

@Composable
fun CameraPreviewScreen(
    viewModel: CameraPreviewViewModel,
    modifier: Modifier = Modifier
) {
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
        update = { video -> viewModel.attach(video) },
        onRelease = { viewModel.release() },
    )
}
