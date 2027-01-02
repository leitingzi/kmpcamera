import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Camera-only shortcut for [PermissionInterceptor]. Kept for the original interceptor style;
 * use [PermissionInterceptor] with a list of [Permission] values for multiple permissions.
 */
@Composable
fun CameraPermissionInterceptor(
    modifier: Modifier = Modifier,
    checkingContent: @Composable BoxScope.() -> Unit = {},
    grantedContent: @Composable BoxScope.() -> Unit = {},
    deniedContent: @Composable BoxScope.() -> Unit = {},
    unSupportedContent: @Composable BoxScope.() -> Unit = {},
) {
    PermissionInterceptor(
        permissions = listOf(Permission.Camera),
        modifier = modifier,
        checkingContent = checkingContent,
        grantedContent = grantedContent,
        deniedContent = deniedContent,
        unSupportedContent = unSupportedContent,
    )
}

@Composable
fun CameraPermissionInterceptor(
    modifier: Modifier = Modifier,
    content: @Composable (CameraPermissionState) -> Unit,
) {
    PermissionInterceptor(
        permissions = listOf(Permission.Camera),
        modifier = modifier
    ) { state ->
        content(state.state.toCameraPermissionState())
    }
}

private fun PermissionStatus.toCameraPermissionState(): CameraPermissionState = when (this) {
    PermissionStatus.Checking -> CameraPermissionState.Checking
    PermissionStatus.Granted -> CameraPermissionState.Granted
    PermissionStatus.Denied -> CameraPermissionState.Denied
    PermissionStatus.Unsupported -> CameraPermissionState.Unsupported
}
