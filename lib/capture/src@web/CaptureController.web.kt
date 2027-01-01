@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.browser.document
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Image
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import kotlin.io.encoding.Base64

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor() {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private var previewController: CameraPreviewController? = null
    private var track: MediaStreamTrack? = null
    private var callback: PhotoCaptureCallback? = null

    /** Binds to the preview controller and video track currently used by the preview session. */
    fun attach(previewController: CameraPreviewController, track: MediaStreamTrack?) {
        this.previewController = previewController
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Capture unavailable: no bound camera")
            return
        }

        this.track = track
        state.value = state.value.copy(isAvailable = true)
        CameraLogger.info("Capture controller attached")
    }

    actual fun capture() {
        val previewController = previewController
        val current = state.value
        if (previewController == null || track == null || !current.isAvailable) {
            CameraLogger.warn("Cannot capture: camera unavailable")
            return
        }
        if (current.isCapturing) {
            CameraLogger.debug("Capture already in progress")
            return
        }

        val video = previewController.activeVideo
        if (video == null || video.readyState < 2 || video.videoWidth <= 0 || video.videoHeight <= 0) {
            CameraLogger.warn("Cannot capture: preview frame not ready")
            return
        }

        CameraLogger.info("Capturing photo")
        state.value = current.copy(isCapturing = true)

        val photo = try {
            captureFrame(video, isPreviewMirrored())
        } catch (throwable: Throwable) {
            CameraLogger.error("Photo capture failed: ${throwable.message}", throwable)
            null
        }
        finishCapture(photo)
    }

    actual fun setCallback(callback: PhotoCaptureCallback?) {
        this.callback = callback
    }

    actual fun release() {
        previewController = null
        callback = null
        detach()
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

    private fun detach() {
        if (track == null) return
        track = null
        state.value = state.value.copy(
            isAvailable = false,
            isCapturing = false,
        )
    }

    /**
     * Whether the preview is displayed horizontally mirrored and the captured frame must be
     * flipped to match it.
     *
     * The visible video-mode preview applies a CSS `scaleX(-1)` when the mirror setting
     * differs from the front-facing ("user") facing mode, while the raw `MediaStream` frames
     * are never mirrored, so the canvas capture has to apply the same flip.
     */
    private fun isPreviewMirrored(): Boolean {
        val previewController = previewController ?: return false
        val frontFacing = previewController.facingMode.value == "user"
        return previewController.mirrorPreview.value != frontFacing
    }
}

private fun captureFrame(video: HTMLVideoElement, mirrored: Boolean): CapturedPhoto {
    val width = video.videoWidth
    val height = video.videoHeight
    val canvas = document.createElement("canvas") as HTMLCanvasElement
    canvas.width = width
    canvas.height = height
    val context = canvas.getContext("2d") as CanvasRenderingContext2D
    if (mirrored) {
        context.translate(width.toDouble(), 0.0)
        context.scale(-1.0, 1.0)
    }
    context.drawImage(video, 0.0, 0.0, width.toDouble(), height.toDouble())

    val bytes = Base64.decode(toJpegBase64(canvas))
    val image = Image.makeFromEncoded(bytes)

    return CapturedPhoto(
        image = image.toComposeImageBitmap(),
        bytes = bytes,
        width = width,
        height = height,
    )
}

@Composable
internal actual fun rememberPlatformCaptureController(
    previewController: CameraPreviewController,
): PlatformCaptureController {
    val controller = remember { PlatformCaptureController() }

    LaunchedEffect(previewController, controller) {
        previewController.videoTrack.collect { track ->
            controller.attach(previewController, track)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}

@JsFun("(canvas) => canvas.toDataURL('image/jpeg', 0.92).split(',')[1]")
private external fun toJpegBase64(canvas: HTMLCanvasElement): String
