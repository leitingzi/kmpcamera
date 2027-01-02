import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
actual fun rememberPermissionsState(permissions: List<Permission>): PermissionsState {
    var state by remember(permissions) { mutableStateOf(PermissionsState.checking(permissions)) }

    PermissionCheckEffect(
        permissions = permissions,
        isSupported = { PermissionHandler.isSupported(it) },
        hasPermission = { PermissionHandler.hasPermission(it) },
        requestPermission = { toRequest, onResult ->
            PermissionHandler.requestPermission(toRequest, onResult)
        },
        onStateChange = { state = it },
    )

    return state
}
