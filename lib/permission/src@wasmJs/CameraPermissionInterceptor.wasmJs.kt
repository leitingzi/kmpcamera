import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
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

    CameraPermissionCheckEffect(
        isSupported = { CameraPermissionHandler.isSupported() },
        hasPermission = { CameraPermissionHandler.hasPermission() == true },
        requestPermission = { onResult -> CameraPermissionHandler.requestPermission(onResult) },
        onStateChange = { state = it },
    )

    CameraPermissionContent(
        modifier = modifier,
        state = state,
        checkingContent = checkingContent,
        grantedContent = grantedContent,
        deniedContent = deniedContent,
        unSupportedContent = unSupportedContent,
    )
}
