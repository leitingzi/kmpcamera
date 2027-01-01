import androidx.camera.compose.CameraXViewfinder
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import types.CameraLens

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
) {
    LaunchedEffect(controller, mirrorPreview) {
        controller.setMirrorPreview(mirrorPreview)
    }

    val lens by controller.lens.collectAsStateWithLifecycle()
    val surfaceRequest by controller.surfaceRequests.collectAsStateWithLifecycle()

    surfaceRequest?.let { request ->
        // The preview use case keeps CameraX's default MIRROR_MODE_ON_FRONT_ONLY (front
        // camera mirrored) because some devices ignore an explicit MIRROR_MODE_OFF. Flip the
        // display whenever that default differs from the requested mirror setting so the
        // rendered preview mirrors exactly when mirrorPreview is on.
        val needsFlip = mirrorPreview != (lens == CameraLens.FRONT)
        val previewModifier =
            if (needsFlip) {
                modifier.graphicsLayer { scaleX = -1f }
            } else {
                modifier
            }
        if (needsFlip) {
            // SurfaceView (the default EXTERNAL viewfinder mode on API 29+) cannot be
            // reliably flipped by view-level transforms; only TextureView-style surfaces
            // honor them. Render into an embedded surface so the Compose flip takes effect.
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = previewModifier,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        } else {
            CameraXViewfinder(
                surfaceRequest = request,
                modifier = previewModifier,
            )
        }
    }
}
