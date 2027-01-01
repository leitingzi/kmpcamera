import android.os.Build
import androidx.camera.compose.CameraXViewfinder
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
        // Preview.setMirrorMode only takes effect on Android 13+; below that CameraX keeps
        // its default MIRROR_MODE_ON_FRONT_ONLY behavior (front camera is always mirrored),
        // so compensate with a Compose flip whenever the effective CameraX mirroring
        // (front-only default) differs from the requested mirror setting.
        val defaultMirrored = lens == CameraLens.FRONT
        val previewModifier =
            if (Build.VERSION.SDK_INT < 33 && mirrorPreview != defaultMirrored) {
                modifier.graphicsLayer { scaleX = -1f }
            } else {
                modifier
            }
        CameraXViewfinder(
            surfaceRequest = request,
            modifier = previewModifier
        )
    }
}
