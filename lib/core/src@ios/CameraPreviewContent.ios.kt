import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController {
    return remember { CameraPreviewController() }
}

@Composable
actual fun CameraPreviewContent(
    controller: CameraPreviewController,
    modifier: Modifier,
    mirrorPreview: Boolean,
) {
    LaunchedEffect(controller, mirrorPreview) {
        controller.setMirrorPreview(mirrorPreview)
    }

    val session by controller.sessions.collectAsStateWithLifecycle()

    UIKitView(
        factory = { CameraPreviewUIView(session, mirrorPreview) },
        modifier = modifier,
        update = { view ->
            view.session = session
            view.mirrorPreview = mirrorPreview
        },
        onRelease = { view -> view.release() },
    )
}
