import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDevicePositionFront
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInTelephotoCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInUltraWideCamera
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.constituentDevices
import platform.AVFoundation.deviceType
import platform.AVFoundation.position
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraLensInfo
import types.CameraLensType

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
                    lenses = iosLensesForDevice(device),
                )
            }
}

@Composable
actual fun rememberCameraEnumerator(): CameraEnumerator = remember { CameraEnumerator() }

/**
 * Lists the constituent physical lenses of a virtual iOS camera (dual/triple camera). Physical
 * and single-lens devices expose no multi-camera lens list; they are already individual cameras.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun iosLensesForDevice(device: AVCaptureDevice): List<CameraLensInfo> {
    val constituents = device.constituentDevices.filterIsInstance<AVCaptureDevice>()
    if (constituents.size < 2) return emptyList()
    return constituents.map { constituent ->
        CameraLensInfo(
            id = constituent.uniqueID,
            displayName = constituent.localizedName,
            type = iosLensType(constituent.deviceType),
        )
    }
}

/** Maps an `AVCaptureDeviceType` to its optical [CameraLensType]. */
@OptIn(ExperimentalForeignApi::class)
internal fun iosLensType(deviceType: String?): CameraLensType = when (deviceType) {
    AVCaptureDeviceTypeBuiltInUltraWideCamera -> CameraLensType.ULTRA_WIDE
    AVCaptureDeviceTypeBuiltInWideAngleCamera -> CameraLensType.WIDE
    AVCaptureDeviceTypeBuiltInTelephotoCamera -> CameraLensType.TELEPHOTO
    else -> CameraLensType.UNKNOWN
}
