import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun CameraPreviewScreen(
    viewModel: CameraPreviewViewModel = viewModel { CameraPreviewViewModel() },
    modifier: Modifier = Modifier.fillMaxSize(),
) {
    val controller = rememberCameraPreviewController()

    DisposableEffect(controller) {
        viewModel.attach(controller)
        onDispose { viewModel.detach(controller) }
    }

    LaunchedEffect(controller) {
        viewModel.start()
    }

    Box(modifier.fillMaxSize()) {
        CameraPreviewContent(controller, Modifier.matchParentSize())
    }
}
