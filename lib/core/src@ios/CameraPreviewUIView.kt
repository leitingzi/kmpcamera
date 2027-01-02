import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.CoreGraphics.CGRect
import platform.UIKit.UIColor
import platform.UIKit.UIView
import types.PreviewScale

@OptIn(ExperimentalForeignApi::class)
internal class CameraPreviewUIView(
    initialSession: AVCaptureSession?,
    initialMirrorPreview: Boolean = false,
    initialPreviewScale: PreviewScale = PreviewScale.DEFAULT,
): UIView(frame = cValue<CGRect>()) {

    private val previewLayer = AVCaptureVideoPreviewLayer()

    var previewScale: PreviewScale = initialPreviewScale
        set(value) {
            if (field == value) return
            field = value
            applyScale()
        }

    var mirrorPreview: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyMirror()
        }

    var session: AVCaptureSession?
        get() = previewLayer.session
        set(value) {
            previewLayer.session = value
            applyMirror()
        }

    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(previewLayer)
        applyScale()
        mirrorPreview = initialMirrorPreview
        previewLayer.session = initialSession
        applyMirror()
    }

    private fun applyScale() {
        previewLayer.videoGravity = if (previewScale == PreviewScale.FILL) {
            AVLayerVideoGravityResizeAspectFill
        } else {
            AVLayerVideoGravityResizeAspect
        }
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        previewLayer.frame = bounds
    }

    private fun applyMirror() {
        val connection = previewLayer.connection ?: return
        if (!connection.supportsVideoMirroring) return
        // Disable AVFoundation's automatic front-camera mirroring so the requested orientation
        // is honored (forward by default).
        connection.automaticallyAdjustsVideoMirroring = false
        connection.videoMirrored = mirrorPreview
    }

    fun release() {
        previewLayer.session = null
        previewLayer.removeFromSuperlayer()
    }
}