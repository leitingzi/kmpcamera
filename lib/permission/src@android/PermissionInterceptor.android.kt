import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberPermissionsState(permissions: List<Permission>): PermissionsState {
    val context = LocalContext.current
    var state by remember(permissions) { mutableStateOf(PermissionsState.checking(permissions)) }

    val resultCallback = remember { mutableStateOf<((Map<Permission, Boolean>) -> Unit)?>(null) }
    val pendingPermissions = remember { mutableStateOf<Map<String, Permission>>(emptyMap()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        // One Android dialog covers every requested permission; group the manifest strings
        // back into the shared Permission entries and require all of them to be granted.
        val outcomes = pendingPermissions.value.entries
            .groupBy({ it.value }, { it.key })
            .mapValues { (_, manifestPermissions) -> manifestPermissions.all { result[it] == true } }

        CameraLogger.debug("Permission request result: $outcomes")

        resultCallback.value?.invoke(outcomes)
        resultCallback.value = null
    }

    PermissionCheckEffect(
        permissions = permissions,
        isSupported = { PermissionHandler.isSupported(context, it) },
        hasPermission = { PermissionHandler.hasPermission(context, it) },
        requestPermission = { toRequest, onResult ->
            val mapping = toRequest.flatMap { permission ->
                PermissionHandler.androidPermissions(permission).map { it to permission }
            }.toMap()

            if (mapping.isEmpty()) {
                onResult(toRequest.associateWith { true })
            } else {
                resultCallback.value = onResult
                pendingPermissions.value = mapping
                permissionLauncher.launch(mapping.keys.toTypedArray())
            }
        },
        onStateChange = { state = it },
    )

    return state
}
