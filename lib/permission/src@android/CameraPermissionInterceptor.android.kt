import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
actual fun CameraPermissionInterceptor(
    modifier: Modifier,
    checkingContent: @Composable BoxScope.() -> Unit,
    grantedContent: @Composable BoxScope.() -> Unit,
    deniedContent: @Composable BoxScope.() -> Unit,
    unSupportedContent: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val permission = Manifest.permission.CAMERA

    var state by remember { mutableStateOf(CameraPermissionState.Checking) }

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
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val isSupported = cameraManager.cameraIdList.isNotEmpty()
        if (!isSupported) {
            state = CameraPermissionState.Unsupported
            return@LaunchedEffect
        }

        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            state = CameraPermissionState.Granted
            return@LaunchedEffect
        }

        permissionLauncher.launch(permission)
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