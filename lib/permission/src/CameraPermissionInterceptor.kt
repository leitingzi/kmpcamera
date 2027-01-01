import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
expect fun CameraPermissionInterceptor(
    modifier: Modifier = Modifier,
    checkingContent: @Composable BoxScope.() -> Unit = {},
    grantedContent: @Composable BoxScope.() -> Unit = {},
    deniedContent: @Composable BoxScope.() -> Unit = {},
    unSupportedContent: @Composable BoxScope.() -> Unit = {},
)

@Composable
fun CameraPermissionInterceptor(
    modifier: Modifier = Modifier,
    content: @Composable (CameraPermissionState) -> Unit,
) {
    CameraPermissionInterceptor(
        modifier = modifier,
        checkingContent = { content(CameraPermissionState.Checking) },
        grantedContent = { content(CameraPermissionState.Granted) },
        deniedContent = { content(CameraPermissionState.Denied) },
        unSupportedContent = { content(CameraPermissionState.Unsupported) },
    )
}

/** Logs state changes and renders the content matching [state] for every platform. */
@Composable
internal fun CameraPermissionContent(
    modifier: Modifier,
    state: CameraPermissionState,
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
        when (state) {
            CameraPermissionState.Checking -> checkingContent()
            CameraPermissionState.Granted -> grantedContent()
            CameraPermissionState.Denied -> deniedContent()
            CameraPermissionState.Unsupported -> unSupportedContent()
        }
    }
}

/**
 * Shared permission check flow for platforms whose handler can be driven from common code.
 * [requestPermission] reports the outcome through the callback passed to it.
 */
@Composable
internal fun CameraPermissionCheckEffect(
    isSupported: suspend () -> Boolean,
    hasPermission: suspend () -> Boolean,
    requestPermission: suspend ((Boolean) -> Unit) -> Unit,
    onStateChange: (CameraPermissionState) -> Unit,
) {
    LaunchedEffect(Unit) {
        CameraLogger.debug("Starting camera permission check")

        if (!isSupported()) {
            CameraLogger.warn("Camera is not supported on this device")
            onStateChange(CameraPermissionState.Unsupported)
            return@LaunchedEffect
        }

        if (hasPermission()) {
            CameraLogger.debug("Camera permission already granted")
            onStateChange(CameraPermissionState.Granted)
            return@LaunchedEffect
        }

        CameraLogger.debug("Camera permission not granted, launching permission request")

        requestPermission { granted ->
            CameraLogger.debug("Permission request result: granted=$granted")

            onStateChange(
                if (granted) CameraPermissionState.Granted else CameraPermissionState.Denied
            )
        }
    }
}
