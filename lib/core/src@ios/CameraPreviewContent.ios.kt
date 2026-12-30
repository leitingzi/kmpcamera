import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController =
    remember { CameraPreviewController() }

@Composable
actual fun CameraPreviewContent(controller: CameraPreviewController, modifier: Modifier) {
    val session by controller.sessions.collectAsStateWithLifecycle()

    UIKitView(
        factory = { CameraPreviewUIView(session) },
        modifier = modifier.fillMaxSize(),
        update = { view -> view.session = session },
        onRelease = { view -> view.release() },
    )
}
