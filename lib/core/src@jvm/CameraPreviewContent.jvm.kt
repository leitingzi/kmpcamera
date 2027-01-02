import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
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

    val frame by controller.frames.collectAsStateWithLifecycle()
    val bitmap = remember(frame) { frame?.toComposeImageBitmap() }

    // Each frame creates a new Skia-backed ImageBitmap; close the previous one as soon as it
    // leaves the composition, otherwise the native pixel memory of every preview frame piles
    // up until GC (Skia memory is native and invisible to the JVM garbage collector).
    DisposableEffect(bitmap) {
        onDispose { bitmap?.asSkiaBitmap()?.close() }
    }

    bitmap?.let { imageBitmap ->
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            modifier = modifier.graphicsLayer {
                scaleX = if (mirrorPreview) -1f else 1f
                rotationZ = previewRotation.degrees.toFloat()
            },
            contentScale = if (previewScale == PreviewScale.FILL) {
                ContentScale.Crop
            } else {
                ContentScale.Fit
            },
        )
    }
}
