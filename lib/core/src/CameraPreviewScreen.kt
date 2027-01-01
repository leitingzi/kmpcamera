import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle


/** Renders the native preview owned by [scope]. */
@Composable
fun CameraPreviewScreen(
    scope: CameraPreviewScope,
    modifier: Modifier = Modifier,
) {
    val state by scope.state.collectAsStateWithLifecycle()

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        CameraPreviewContent(
            controller = scope.controller,
            modifier = Modifier.matchParentSize(),
            mirrorPreview = state.mirrorPreview,
        )
    }
}
