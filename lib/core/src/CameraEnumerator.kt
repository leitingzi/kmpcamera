import androidx.compose.runtime.Composable
import types.CameraDeviceInfo

/**
 * Enumerates cameras currently available on the platform.
 *
 * The returned [CameraDeviceInfo.id] values can be passed to [types.CameraStartConfig.cameraId]
 * to start a preview on a specific camera, and [CameraDeviceInfo.lenses] lists the physical
 * lenses of multi-camera devices for [types.CameraStartConfig.physicalLensId]. On Web, device
 * labels may be empty until camera permission has been granted.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class CameraEnumerator {
    /** Returns the available cameras in platform-defined order. */
    suspend fun enumerate(): List<CameraDeviceInfo>
}

/** Creates an enumerator bound to the current Compose/platform environment. */
@Composable
expect fun rememberCameraEnumerator(): CameraEnumerator
