import CameraPreviewController
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
actual fun rememberCameraPreviewController(): CameraPreviewController =
    remember { CameraPreviewController() }

@Composable
actual fun CameraPreviewContent(controller: CameraPreviewController, modifier: Modifier) {
    val frame by controller.frames.collectAsStateWithLifecycle()
    val bitmap = remember(frame) { frame?.toComposeImageBitmap() }

    bitmap?.let { imageBitmap ->
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            modifier = modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}
