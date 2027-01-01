import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.position
import types.CameraDeviceInfo
import types.CameraLens

@OptIn(ExperimentalForeignApi::class)
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraEnumerator {
    actual suspend fun enumerate(): List<CameraDeviceInfo> =
        AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
            .filterIsInstance<AVCaptureDevice>()
            .map { device ->
                val lens = when (device.position) {
                    AVCaptureDevicePositionBack -> CameraLens.BACK
                    AVCaptureDevicePositionFront -> CameraLens.FRONT
                    else -> null
                }
                CameraDeviceInfo(
                    id = device.uniqueID,
                    displayName = device.localizedName,
                    lens = lens,
                )
            }
}

@Composable
actual fun rememberCameraEnumerator(): CameraEnumerator = remember { CameraEnumerator() }
