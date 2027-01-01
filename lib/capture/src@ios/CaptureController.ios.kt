@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import org.jetbrains.skia.Image
import platform.AVFoundation.*
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import type.CaptureQuality
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor(
    private val previewController: CameraPreviewController,
) {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private var photoOutput: AVCapturePhotoOutput? = null
    private var callback: PhotoCaptureCallback? = null
    private var pendingDelegate: PhotoCaptureDelegate? = null
    private var captureQuality: CaptureQuality = CaptureQuality.Standard

    /** Binds to the photo output attached to the preview session. */
    fun attach(output: AVCapturePhotoOutput?, mirrorPreview: Boolean) {
        if (this.photoOutput === output) {
            applyMirror(output, mirrorPreview)
            return
        }

        this.photoOutput = output
        applyMirror(output, mirrorPreview)
        if (output != null) {
            // A restarted session falls back to the preview preset; replay the still quality.
            previewController.setHighResCaptureEnabled(captureQuality == CaptureQuality.HighResolution)
        }
        state.value = state.value.copy(
            isAvailable = output != null,
            isCapturing = output != null && state.value.isCapturing,
            isHighResSupported = output != null,
            captureQuality = captureQuality,
        )

        if (output == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
        } else {
            CameraLogger.info("Capture controller attached")
        }
    }

    /**
     * `AVCaptureSessionPresetPhoto` makes the shared photo output deliver full-sensor stills
     * instead of preview-sized ones. The session preset is owned by [previewController]; the
     * photo output itself is untouched, so flash/mirror settings stay applied.
     */
    actual fun setCaptureQuality(quality: CaptureQuality) {
        if (quality == captureQuality && state.value.captureQuality == quality) return
        captureQuality = quality
        state.value = state.value.copy(captureQuality = quality)
        previewController.setHighResCaptureEnabled(quality == CaptureQuality.HighResolution)
    }

    /**
     * Mirrors the photo output exactly like the preview layer.
     *
     * AVFoundation automatically mirrors front-camera output connections, but the preview
     * disables that automatic mirroring and only mirrors when `mirrorPreview` is requested.
     * Without this alignment, front-camera photos come out mirrored while the preview shows
     * the forward image.
     */
    private fun applyMirror(output: AVCapturePhotoOutput?, mirrorPreview: Boolean) {
        val connection = output?.connectionWithMediaType(AVMediaTypeVideo) ?: return
        if (!connection.supportsVideoMirroring) return
        connection.automaticallyAdjustsVideoMirroring = false
        connection.videoMirrored = mirrorPreview
    }

    actual fun capture() {
        val output = photoOutput
        val current = state.value
        if (output == null || !current.isAvailable) {
            CameraLogger.warn("Cannot capture: camera unavailable")
            return
        }
        if (current.isCapturing) {
            CameraLogger.debug("Capture already in progress")
            return
        }

        CameraLogger.info("Capturing photo${if (current.isHighResEnabled) " (high resolution)" else ""}")
        state.value = current.copy(isCapturing = true)

        val settings = AVCapturePhotoSettings.photoSettingsWithFormat(
            mapOf<Any?, Any?>(AVVideoCodecKey to AVVideoCodecTypeJPEG)
        )
        // AVFoundation configures flash per capture; TorchController records the requested mode in core.
        settings.flashMode = CameraFlashModeStore.flashMode

        lateinit var delegate: PhotoCaptureDelegate
        delegate = PhotoCaptureDelegate { bytes, errorMessage ->
            val photo = if (bytes != null) {
                try {
                    decodePhoto(bytes)
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to process captured photo: ${throwable.message}", throwable)
                    null
                }
            } else {
                if (errorMessage != null) {
                    CameraLogger.error("Photo capture failed: $errorMessage")
                }
                null
            }

            dispatch_async(dispatch_get_main_queue()) {
                if (pendingDelegate === delegate) {
                    pendingDelegate = null
                    finishCapture(photo)
                }
            }
        }

        pendingDelegate = delegate
        try {
            output.capturePhotoWithSettings(settings, delegate)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to start capture: ${throwable.message}", throwable)
            pendingDelegate = null
            finishCapture(null)
        }
    }

    actual fun setCallback(callback: PhotoCaptureCallback?) {
        this.callback = callback
    }

    actual fun release() {
        photoOutput = null
        callback = null
        pendingDelegate = null
        state.value = CaptureState()
    }

    private fun finishCapture(photo: CapturedPhoto?) {
        state.value = state.value.copy(
            isCapturing = false,
            lastPhoto = photo ?: state.value.lastPhoto,
        )
        if (photo != null) {
            callback?.onPhotoCaptured(photo)
        }
    }
}

private class PhotoCaptureDelegate(
    private val onFinished: (bytes: ByteArray?, errorMessage: String?) -> Unit,
) : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    private var completed = false

    override fun captureOutput(
        output: AVCapturePhotoOutput,
        didFinishProcessingPhoto: AVCapturePhoto,
        error: NSError?,
    ) {
        if (completed) return
        completed = true

        if (error != null) {
            onFinished(null, error.localizedDescription)
            return
        }

        val data = didFinishProcessingPhoto.fileDataRepresentation()
        if (data == null) {
            onFinished(null, "No photo data")
            return
        }

        val bytes = try {
            data.toByteArray()
        } catch (throwable: Throwable) {
            onFinished(null, throwable.message ?: "Failed to read photo data")
            return
        }
        onFinished(bytes, null)
    }
}

private fun decodePhoto(bytes: ByteArray): CapturedPhoto {
    val image = Image.makeFromEncoded(bytes)
    return CapturedPhoto(
        image = image.toComposeImageBitmap(),
        bytes = bytes,
        width = image.width,
        height = image.height,
    )
}

private fun NSData.toByteArray(): ByteArray {
    val size = length
    if (size == 0UL) {
        return ByteArray(0)
    }
    val result = ByteArray(size.toInt())
    result.usePinned { pinned ->
        memcpy(pinned.addressOf(0), bytes, size)
    }
    return result
}

@Composable
internal actual fun rememberPlatformCaptureController(
    previewController: CameraPreviewController,
): PlatformCaptureController {
    val controller = remember(previewController) { PlatformCaptureController(previewController) }

    LaunchedEffect(previewController, controller) {
        combine(previewController.photoOutput, previewController.mirrorPreview) { output, mirror ->
            output to mirror
        }.collect { [output, mirror] ->
            controller.attach(output, mirror)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
