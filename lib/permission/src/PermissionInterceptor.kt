import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * Observes the state of [permissions] and requests any missing ones in a single pass.
 * Implemented per platform; the interceptors below render the returned state.
 */
@Composable
expect fun rememberPermissionsState(permissions: List<Permission>): PermissionsState

/**
 * Automatically requests [permissions] and renders the content slot matching the overall result.
 *
 * Unsupported permissions are skipped and reported through [PermissionsState.unsupported] in the
 * [content] overload; they do not prevent the other permissions from being requested.
 */
@Composable
fun PermissionInterceptor(
    permissions: List<Permission> = listOf(Permission.Camera),
    modifier: Modifier = Modifier,
    checkingContent: @Composable BoxScope.() -> Unit = {},
    grantedContent: @Composable BoxScope.() -> Unit = {},
    deniedContent: @Composable BoxScope.() -> Unit = {},
    unSupportedContent: @Composable BoxScope.() -> Unit = {},
) {
    val state = rememberPermissionsState(permissions)

    PermissionContent(
        modifier = modifier,
        state = state,
        checkingContent = checkingContent,
        grantedContent = grantedContent,
        deniedContent = deniedContent,
        unSupportedContent = unSupportedContent,
    )
}

/** Same flow as the slot-based overload, but exposes the full [PermissionsState]. */
@Composable
fun PermissionInterceptor(
    permissions: List<Permission> = listOf(Permission.Camera),
    modifier: Modifier = Modifier,
    content: @Composable (PermissionsState) -> Unit,
) {
    val state = rememberPermissionsState(permissions)

    LaunchedEffect(state) {
        CameraLogger.debug("Permission state changed: $state")
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        content(state)
    }
}

/** Logs state changes and renders the content matching [state] for every platform. */
@Composable
internal fun PermissionContent(
    modifier: Modifier,
    state: PermissionsState,
    checkingContent: @Composable BoxScope.() -> Unit,
    grantedContent: @Composable BoxScope.() -> Unit,
    deniedContent: @Composable BoxScope.() -> Unit,
    unSupportedContent: @Composable BoxScope.() -> Unit,
) {
    LaunchedEffect(state) {
        CameraLogger.debug("Permission state changed: $state")
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        when (state.state) {
            PermissionStatus.Checking -> checkingContent()
            PermissionStatus.Granted -> grantedContent()
            PermissionStatus.Denied -> deniedContent()
            PermissionStatus.Unsupported -> unSupportedContent()
        }
    }
}

/**
 * Shared permission check flow for platforms whose handler can be driven from common code.
 * [requestPermission] receives every permission that still needs a prompt at once and reports
 * their outcomes through the callback passed to it.
 */
@Composable
internal fun PermissionCheckEffect(
    permissions: List<Permission>,
    isSupported: suspend (Permission) -> Boolean,
    hasPermission: suspend (Permission) -> Boolean,
    requestPermission: suspend (List<Permission>, (Map<Permission, Boolean>) -> Unit) -> Unit,
    onStateChange: (PermissionsState) -> Unit,
) {
    LaunchedEffect(permissions) {
        val requested = permissions.distinct()
        if (requested.isEmpty()) {
            CameraLogger.warn("No permissions requested")
            onStateChange(PermissionsState())
            return@LaunchedEffect
        }

        CameraLogger.debug("Starting permission check: $requested")

        var state = PermissionsState.checking(requested)

        requested.forEach { permission ->
            state = if (!isSupported(permission)) {
                CameraLogger.warn("$permission is not supported on this device")
                state.with(permission, PermissionStatus.Unsupported)
            } else if (hasPermission(permission)) {
                CameraLogger.debug("$permission permission already granted")
                state.with(permission, PermissionStatus.Granted)
            } else {
                state
            }
        }

        val pending = state.statuses.filterValues { it == PermissionStatus.Checking }.keys.toList()
        if (pending.isEmpty()) {
            onStateChange(state)
            return@LaunchedEffect
        }

        CameraLogger.debug("Launching permission request: $pending")

        val resolved = state
        requestPermission(pending) { results ->
            var next = resolved
            pending.forEach { permission ->
                val granted = results[permission] ?: false
                CameraLogger.debug("$permission request result: granted=$granted")
                next = next.with(permission, if (granted) PermissionStatus.Granted else PermissionStatus.Denied)
            }
            onStateChange(next)
        }
    }
}
