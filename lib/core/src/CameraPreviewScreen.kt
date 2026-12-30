import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier


/** Renders the native preview owned by [scope]. */
@Composable
fun CameraPreviewScreen(
    scope: CameraPreviewScope,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize()
    ) {
        CameraPreviewContent(
            controller = scope.controller,
            modifier = Modifier.matchParentSize(),
        )
    }
}
