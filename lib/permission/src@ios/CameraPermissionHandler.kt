import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusDenied
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVAuthorizationStatusRestricted
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType

object CameraPermissionHandler {

    fun isSupported(): Boolean {
        val supported = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) != null
        CameraLogger.debug("Camera device available: $supported")
        return supported
    }

    fun requestPermission(onResult: (Boolean) -> Unit) {
        val status = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
        CameraLogger.debug("Camera authorization status: $status")

        when (status) {
            AVAuthorizationStatusAuthorized -> {
                CameraLogger.debug("Camera permission already authorized")
                onResult(true)
            }

            AVAuthorizationStatusNotDetermined -> {
                CameraLogger.debug("Requesting camera permission")
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    CameraLogger.debug("Camera access request result: granted=$granted")
                    onResult(granted)
                }
            }

            AVAuthorizationStatusDenied, AVAuthorizationStatusRestricted -> {
                CameraLogger.warn("Camera permission denied or restricted by the system")
                onResult(false)
            }

            else -> {
                CameraLogger.warn("Unknown camera authorization status: $status")
                onResult(false)
            }
        }
    }

    fun hasPermission(): Boolean {
        return AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
    }
}