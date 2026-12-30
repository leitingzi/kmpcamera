import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
actual fun CameraPermissionInterceptor(
    modifier: Modifier,
    checkingContent: @Composable BoxScope.() -> Unit,
    grantedContent: @Composable BoxScope.() -> Unit,
    deniedContent: @Composable BoxScope.() -> Unit,
    unSupportedContent: @Composable BoxScope.() -> Unit,
) {
    var state by remember { mutableStateOf(CameraPermissionState.Checking) }

    LaunchedEffect(Unit) {
        if (!CameraPermissionHandler.isSupported()) {
            state = CameraPermissionState.Unsupported
            return@LaunchedEffect
        }
        if (CameraPermissionHandler.hasPermission() == true) {
            state = CameraPermissionState.Granted
            return@LaunchedEffect
        }
        CameraPermissionHandler.requestPermission { granted ->
            state = if (granted) {
                CameraPermissionState.Granted
            } else {
                CameraPermissionState.Denied
            }
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        when (state) {
            CameraPermissionState.Checking -> checkingContent()
            CameraPermissionState.Granted -> grantedContent()
            CameraPermissionState.Denied -> deniedContent()
            CameraPermissionState.Unsupported -> unSupportedContent()
        }
    }
}