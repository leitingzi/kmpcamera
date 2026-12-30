import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
expect fun CameraPermissionInterceptor(
    modifier: Modifier = Modifier,
    checkingContent: @Composable BoxScope.() -> Unit = {},
    grantedContent: @Composable BoxScope.() -> Unit = {},
    deniedContent: @Composable BoxScope.() -> Unit = {},
    unSupportedContent: @Composable BoxScope.() -> Unit = {},
)