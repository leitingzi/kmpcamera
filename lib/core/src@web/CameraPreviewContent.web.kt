import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import types.PreviewRotation
import types.PreviewScale

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController {
    return remember { CameraPreviewController() }
}


/** Default Web preview mode: native [CameraPreviewVideoContent]. */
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

    val previewMode = remember { PreviewMode.DEFAULT }
    when(previewMode) {
        PreviewMode.VIDEO -> {
            CameraPreviewVideoContent(
                controller = controller,
                modifier = modifier,
                mirrorPreview = mirrorPreview,
                previewScale = previewScale,
                previewRotation = previewRotation,
            )
        }
        PreviewMode.CANVAS -> {
            CameraPreviewCanvasContent(
                controller = controller,
                modifier = modifier,
                mirrorPreview = mirrorPreview,
                previewScale = previewScale,
                previewRotation = previewRotation,
            )
        }
    }
}