import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
actual fun rememberPermissionsState(permissions: List<Permission>): PermissionsState {
    var state by remember(permissions) { mutableStateOf(PermissionsState.checking(permissions)) }

    LaunchedEffect(Unit) {
        CameraLogger.debug("Runtime permissions are not required on JVM")
    }

    PermissionCheckEffect(
        permissions = permissions,
        isSupported = { true },
        hasPermission = { true },
        requestPermission = { toRequest, onResult -> onResult(toRequest.associateWith { true }) },
        onStateChange = { state = it },
    )

    return state
}
