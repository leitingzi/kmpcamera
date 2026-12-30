import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.CoreGraphics.CGRect
import platform.UIKit.UIColor
import platform.UIKit.UIView

@OptIn(ExperimentalForeignApi::class)
internal class CameraPreviewUIView(
    initialSession: AVCaptureSession?
): UIView(frame = cValue<CGRect>()) {

    private val previewLayer = AVCaptureVideoPreviewLayer().apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
        previewLayer.session = initialSession
    }

    var session: AVCaptureSession?
        get() = previewLayer.session
        set(value) {
            previewLayer.session = value
        }

    override fun layoutSubviews() {
        super.layoutSubviews()
        previewLayer.frame = bounds
    }

    fun release() {
        previewLayer.session = null
        previewLayer.removeFromSuperlayer()
    }
}