import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import types.PreviewRotation
import types.PreviewScale

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController {
    return remember { CameraPreviewController() }
}

@Composable
actual fun CameraPreviewContent(
    controller: CameraPreviewController,
    modifier: Modifier,
    mirrorPreview: Boolean,
    previewScale: PreviewScale,
    previewRotation: PreviewRotation,
) {
    LaunchedEffect(controller, mirrorPreview) {
        controller.setMirrorPreview(mirrorPreview)
    }

    val session by controller.sessions.collectAsStateWithLifecycle()
    val previewModifier = if (previewRotation.degrees != 0) {
        modifier.graphicsLayer { rotationZ = previewRotation.degrees.toFloat() }
    } else {
        modifier
    }

    UIKitView(
        factory = { CameraPreviewUIView(session, mirrorPreview, previewScale) },
        modifier = previewModifier,
        update = { view ->
            view.session = session
            view.mirrorPreview = mirrorPreview
            view.previewScale = previewScale
        },
        onRelease = { view -> view.release() },
    )
}
