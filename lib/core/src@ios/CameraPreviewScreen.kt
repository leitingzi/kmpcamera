import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun CameraPreviewScreen(
    viewModel: CameraPreviewViewModel,
    modifier: Modifier = Modifier
) {
    val session by viewModel.sessions.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.bind()
    }

    UIKitView(
        factory = { CameraPreviewUIView(session) },
        modifier = modifier.fillMaxSize(),
        update = { view -> view.session = session },
        onRelease = { view -> view.release() },
    )
}