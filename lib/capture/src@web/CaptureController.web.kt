@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.jetbrains.skia.Image
import org.w3c.dom.CanvasRenderingContext2D
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.CaptureQuality
import type.CaptureState
import type.CapturedPhoto
import type.PhotoCaptureCallback
import type.PhotoResolution
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal actual class PlatformCaptureController internal constructor() {
    actual val state: StateFlow<CaptureState>
        field = MutableStateFlow(CaptureState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var previewController: CameraPreviewController? = null
    private var track: MediaStreamTrack? = null
    private var callback: PhotoCaptureCallback? = null
    private var captureQuality: CaptureQuality = CaptureQuality.Standard
    private var maxPhotoResolution: PhotoResolution? = null
    private var capabilityJob: Job? = null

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
        state.value = state.value.copy(
            isAvailable = true,
            captureQuality = captureQuality,
            isHighResSupported = false,
            targetResolution = previewResolution(),
        )
        CameraLogger.info("Capture controller attached")
        refreshCapabilities(track)
    }

    actual fun capture() {
        val previewController = previewController
        val track = track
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

        val mirrored = isPreviewMirrored()
        CameraLogger.info("Capturing photo${if (current.isHighResEnabled) " (high resolution)" else ""}")
        state.value = current.copy(isCapturing = true)

        if (current.isHighResEnabled) {
            // MediaStream Image Capture takePhoto() is promise based; fall back to a video
            // frame whenever the browser rejects the still capture or cannot encode the blob.
            scope.launch {
                val photo = try {
                    takeHighResPhoto(track, mirrored) ?: captureFrame(video, mirrored)
                } catch (throwable: Throwable) {
                    CameraLogger.error("High-res photo capture failed: ${throwable.message}", throwable)
                    try {
                        captureFrame(video, mirrored)
                    } catch (fallback: Throwable) {
                        CameraLogger.error("Photo capture failed: ${fallback.message}", fallback)
                        null
                    }
                }
                if (this@PlatformCaptureController.track === track) {
                    finishCapture(photo)
                }
            }
            return
        }

        val photo = try {
            captureFrame(video, mirrored)
        } catch (throwable: Throwable) {
            CameraLogger.error("Photo capture failed: ${throwable.message}", throwable)
            null
        }
        finishCapture(photo)
    }

    /**
     * High-res stills come from the MediaStream Image Capture API, which exposes the sensor's
     * maximum `imageWidth`/`imageHeight` through `getPhotoCapabilities()`. Not every browser
     * implements `ImageCapture`, so [CaptureState.isHighResSupported] stays false in that case.
     */
    actual fun setCaptureQuality(quality: CaptureQuality) {
        captureQuality = quality
        state.value = state.value.copy(
            captureQuality = quality,
            targetResolution = if (quality == CaptureQuality.HighResolution) {
                maxPhotoResolution ?: previewResolution()
            } else {
                previewResolution()
            },
        )
        if (quality == CaptureQuality.HighResolution && maxPhotoResolution == null) {
            val track = track
            if (track != null) {
                refreshCapabilities(track)
            }
        }
    }

    actual fun setCallback(callback: PhotoCaptureCallback?) {
        this.callback = callback
    }

    actual fun release() {
        previewController = null
        callback = null
        detach()
        scope.cancel()
    }

    private fun refreshCapabilities(track: MediaStreamTrack) {
        capabilityJob?.cancel()
        capabilityJob = scope.launch {
            val max = queryMaxPhotoResolution(track)
            if (this@PlatformCaptureController.track !== track) return@launch
            maxPhotoResolution = max
            val preview = previewResolution()
            val supported = max != null && (preview == null || max.pixelCount > preview.pixelCount)
            state.value = state.value.copy(
                isHighResSupported = supported,
                targetResolution = if (supported && captureQuality == CaptureQuality.HighResolution) {
                    max
                } else {
                    preview
                },
            )
        }
    }

    private fun previewResolution(): PhotoResolution? {
        val video = previewController?.activeVideo ?: return null
        return if (video.videoWidth > 0 && video.videoHeight > 0) {
            PhotoResolution(video.videoWidth, video.videoHeight)
        } else {
            null
        }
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
        capabilityJob?.cancel()
        capabilityJob = null
        maxPhotoResolution = null
        if (track == null) return
        track = null
        state.value = state.value.copy(
            isAvailable = false,
            isCapturing = false,
            isHighResSupported = false,
            targetResolution = null,
        )
    }

    /**
     * Whether the preview is displayed horizontally mirrored and the captured frame must be
     * flipped to match it.
     *
     * The visible video-mode preview applies a CSS `scaleX(-1)` when the mirror setting
     * differs from the front-facing ("user") facing mode, while the raw `MediaStream` frames
     * are never mirrored, so both the canvas capture and the high-res still have to apply the
     * same flip.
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

private suspend fun queryMaxPhotoResolution(track: MediaStreamTrack): PhotoResolution? =
    suspendCancellableCoroutine { continuation ->
        queryPhotoResolutionJs(track) { value ->
            if (!continuation.isActive) return@queryPhotoResolutionJs
            val dimensions = value.split(',').mapNotNull { it.toIntOrNull() }
            continuation.resume(
                if (dimensions.size == 2 && dimensions[0] > 0 && dimensions[1] > 0) {
                    PhotoResolution(dimensions[0], dimensions[1])
                } else {
                    null
                }
            )
        }
    }

/**
 * Takes a full-resolution still through `ImageCapture.takePhoto()`, mirrors it to match the
 * preview and returns the JPEG as base64. An empty string signals that the high-res path is
 * unavailable so the caller can fall back to a video frame.
 */
private suspend fun takeHighResPhoto(track: MediaStreamTrack, mirrored: Boolean): CapturedPhoto? =
    suspendCancellableCoroutine { continuation ->
        takeHighResPhotoJs(track, mirrored) { encoded ->
            if (!continuation.isActive) return@takeHighResPhotoJs
            val photo = try {
                if (encoded.isEmpty()) {
                    null
                } else {
                    val bytes = Base64.decode(encoded)
                    val image = Image.makeFromEncoded(bytes)
                    CapturedPhoto(
                        image = image.toComposeImageBitmap(),
                        bytes = bytes,
                        width = image.width,
                        height = image.height,
                    )
                }
            } catch (throwable: Throwable) {
                CameraLogger.error("Failed to process high-res photo: ${throwable.message}", throwable)
                null
            }
            continuation.resume(photo)
        }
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

@JsFun("""(track, onResult) => {
    try {
        const root = globalThis;
        if (typeof root.ImageCapture !== 'function') { onResult(''); return; }
        const registry = root.__kmpCameraImageCaptures || (root.__kmpCameraImageCaptures = new WeakMap());
        let capture = registry.get(track);
        if (!capture) { capture = new root.ImageCapture(track); registry.set(track, capture); }
        if (typeof capture.getPhotoCapabilities !== 'function') { onResult(''); return; }
        capture.getPhotoCapabilities().then(caps => {
            const width = caps && caps.imageWidth ? caps.imageWidth.max : 0;
            const height = caps && caps.imageHeight ? caps.imageHeight.max : 0;
            onResult(typeof width === 'number' && typeof height === 'number'
                ? width + ',' + height : '');
        }, () => onResult(''));
    } catch (error) {
        onResult('');
    }
}""")
private external fun queryPhotoResolutionJs(track: MediaStreamTrack, onResult: (String) -> Unit)

@JsFun("""(track, mirrored, onResult) => {
    try {
        const root = globalThis;
        if (typeof root.ImageCapture !== 'function') { onResult(''); return; }
        const registry = root.__kmpCameraImageCaptures || (root.__kmpCameraImageCaptures = new WeakMap());
        let capture = registry.get(track);
        if (!capture) { capture = new root.ImageCapture(track); registry.set(track, capture); }
        const caps = typeof capture.getPhotoCapabilities === 'function'
            ? capture.getPhotoCapabilities() : Promise.resolve(null);
        caps.then(photoCaps => {
            const options = {};
            const width = photoCaps && photoCaps.imageWidth ? photoCaps.imageWidth.max : 0;
            const height = photoCaps && photoCaps.imageHeight ? photoCaps.imageHeight.max : 0;
            if (typeof width === 'number' && width > 0) options.imageWidth = width;
            if (typeof height === 'number' && height > 0) options.imageHeight = height;
            return capture.takePhoto(options);
        }).then(blob => {
            if (typeof root.createImageBitmap !== 'function') { onResult(''); return; }
            return root.createImageBitmap(blob).then(bitmap => {
                const canvas = root.document.createElement('canvas');
                canvas.width = bitmap.width;
                canvas.height = bitmap.height;
                const context = canvas.getContext('2d');
                if (mirrored) { context.translate(bitmap.width, 0); context.scale(-1, 1); }
                context.drawImage(bitmap, 0, 0);
                if (typeof bitmap.close === 'function') bitmap.close();
                onResult(canvas.toDataURL('image/jpeg', 0.95).split(',')[1]);
            });
        }).catch(() => onResult(''));
    } catch (error) {
        onResult('');
    }
}""")
private external fun takeHighResPhotoJs(track: MediaStreamTrack, mirrored: Boolean, onResult: (String) -> Unit)
