import android.os.Build
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import types.PreviewRotation
import types.PreviewScale

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    return remember(context, lifecycleOwner) {
        CameraPreviewController(context, lifecycleOwner)
    }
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

    val surfaceRequest by controller.surfaceRequests.collectAsStateWithLifecycle()

    surfaceRequest?.let { request ->
        // Preview.setMirrorMode only takes effect on Android 13+; fall back to a Compose flip below.
        val composeMirror = mirrorPreview && Build.VERSION.SDK_INT < 33
        val previewModifier = if (previewRotation.degrees != 0 || composeMirror) {
            modifier.graphicsLayer {
                rotationZ = previewRotation.degrees.toFloat()
                if (composeMirror) scaleX = -1f
            }
        } else {
            modifier
        }
        CameraXViewfinder(
            surfaceRequest = request,
            modifier = previewModifier,
            contentScale = if (previewScale == PreviewScale.FILL) {
                ContentScale.Crop
            } else {
                ContentScale.Fit
            },
        )
    }
}
