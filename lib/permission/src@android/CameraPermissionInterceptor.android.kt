import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun CameraPermissionInterceptor(
    modifier: Modifier,
    checkingContent: @Composable BoxScope.() -> Unit,
    grantedContent: @Composable BoxScope.() -> Unit,
    deniedContent: @Composable BoxScope.() -> Unit,
    unSupportedContent: @Composable BoxScope.() -> Unit,
) {
    var state by remember { mutableStateOf(CameraPermissionState.Checking) }

    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state = if (granted) {
            CameraPermissionState.Granted
        } else {
            CameraPermissionState.Denied
        }
    }

    LaunchedEffect(Unit) {
        if (!CameraPermissionHandler.isSupported(context)) {
            state = CameraPermissionState.Unsupported
            return@LaunchedEffect
        }

        if (CameraPermissionHandler.hasPermission(context)) {
            state = CameraPermissionState.Granted
            return@LaunchedEffect
        }

        permissionLauncher.launch(Manifest.permission.CAMERA)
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