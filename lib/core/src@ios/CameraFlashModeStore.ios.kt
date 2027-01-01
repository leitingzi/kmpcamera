import platform.AVFoundation.AVCaptureFlashModeOff

/**
 * Photo flash mode shared between camera modules on iOS.
 *
 * AVFoundation configures flash per `AVCapturePhotoSettings`, not on the device or the photo
 * output, so //lib/controls (TorchController) records the requested mode here and //lib/capture
 * reads it when building the settings for the next capture.
 */
object CameraFlashModeStore {
    var flashMode: Long = AVCaptureFlashModeOff
}
