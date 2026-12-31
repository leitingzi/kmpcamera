import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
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
    val context = LocalContext.current

    var state by remember { mutableStateOf(CameraPermissionState.Checking) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->

        CameraLogger.debug( "Permission request result: granted=$granted")

        state = if (granted) {
            CameraPermissionState.Granted
        } else {
            CameraPermissionState.Denied
        }
    }

    LaunchedEffect(Unit) {

        CameraLogger.debug( "Starting camera permission check")

        if (!CameraPermissionHandler.isSupported(context)) {
            CameraLogger.warn("Camera is not supported on this device")
            state = CameraPermissionState.Unsupported
            return@LaunchedEffect
        }

        if (CameraPermissionHandler.hasPermission(context)) {
            CameraLogger.debug("Camera permission already granted")
            state = CameraPermissionState.Granted
            return@LaunchedEffect
        }

        CameraLogger.debug("Camera permission not granted, launching permission request")

        permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    CameraPermissionContent(
        modifier = modifier,
        state = state,
        checkingContent = checkingContent,
        grantedContent = grantedContent,
        deniedContent = deniedContent,
        unSupportedContent = unSupportedContent,
    )
}
