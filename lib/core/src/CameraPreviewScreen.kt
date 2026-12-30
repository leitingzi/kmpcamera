import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import types.CameraStartConfig

@Composable
fun CameraPreviewScreen(
    viewModel: CameraPreviewViewModel,
    modifier: Modifier = Modifier,
    startConfig: CameraStartConfig = CameraStartConfig(),
    controller: CameraPreviewController = rememberCameraPreviewController(),
) {
    DisposableEffect(controller) {
        viewModel.attach(controller = controller)
        onDispose { 
            viewModel.detach(controller = controller) 
        }
    }

    LaunchedEffect(key1 = controller, key2 = startConfig) {
        viewModel.setStartConfig(startConfig = startConfig)
        viewModel.start()
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        CameraPreviewContent(
            controller = controller,
            modifier = Modifier.matchParentSize(),
        )
    }
}
