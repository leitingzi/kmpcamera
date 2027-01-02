/** Outcome of a single [Permission] request. */
enum class PermissionStatus {
    Checking,
    Granted,
    Denied,
    Unsupported,
}

/**
 * Aggregated outcome of a [PermissionInterceptor] request.
 *
 * [state] is the state used to pick a content slot: `Checking` while any permission is pending,
 * `Denied` if any permission was denied, `Unsupported` if any permission is unavailable, and
 * `Granted` only when every permission is granted. Use [statuses], [denied] or [unsupported] to
 * inspect individual results.
 */
data class PermissionsState(
    val statuses: Map<Permission, PermissionStatus> = emptyMap(),
) {
    val state: PermissionStatus
        get() = when {
            statuses.isEmpty() || PermissionStatus.Checking in statuses.values -> PermissionStatus.Checking
            PermissionStatus.Denied in statuses.values -> PermissionStatus.Denied
            PermissionStatus.Unsupported in statuses.values -> PermissionStatus.Unsupported
            else -> PermissionStatus.Granted
        }

    val isAllGranted: Boolean
        get() = state == PermissionStatus.Granted

    val granted: List<Permission>
        get() = statuses.filterValues { it == PermissionStatus.Granted }.keys.toList()

    val denied: List<Permission>
        get() = statuses.filterValues { it == PermissionStatus.Denied }.keys.toList()

    val unsupported: List<Permission>
        get() = statuses.filterValues { it == PermissionStatus.Unsupported }.keys.toList()

    operator fun get(permission: Permission): PermissionStatus =
        statuses[permission] ?: PermissionStatus.Checking

    fun with(permission: Permission, status: PermissionStatus): PermissionsState =
        copy(statuses = statuses + (permission to status))

    companion object {
        fun checking(permissions: Iterable<Permission>): PermissionsState =
            PermissionsState(permissions.associateWith { PermissionStatus.Checking })
    }
}
