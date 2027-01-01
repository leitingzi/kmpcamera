import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import PhotoSaveResult
import type.CaptureQuality
import type.CaptureState
import type.CaptureStorageMode
import type.CaptureStoragePolicy
import type.CapturedPhoto
import type.PhotoCaptureCallback
import type.PhotoSaveState

/**
 * Captures still photos from the camera bound by [CameraPreviewController].
 *
 * The controller follows the lifecycle of that preview: [state] becomes unavailable whenever
 * the camera is stopped, and [capture] is a no-op in that case or while a capture is already
 * running. Captured photos are always kept in memory ([CaptureState.lastPhoto]) and forwarded
 * to the registered [PhotoCaptureCallback]. Depending on the [CaptureStoragePolicy] set on
 * [rememberCaptureController], photos are additionally persisted through lib/storage's
 * [PhotoStorage], with progress exposed via [photoSaveState]. [setCaptureQuality] switches
 * between the preview-sized still path and the largest still resolution the camera supports.
 */
class CaptureController internal constructor(
    private val platform: PlatformCaptureController,
    private val photoStorage: PhotoStorage,
) {
    val state: StateFlow<CaptureState>
        get() = platform.state

    /** Progress and result of persisting captured photos to device / browser storage. */
    val photoSaveState: StateFlow<PhotoSaveState>
        field = MutableStateFlow(PhotoSaveState())

    /** Takes a single still photo using the bound camera session. */
    fun capture() {
        platform.capture()
    }

    /**
     * Selects the resolution used by [capture]. High-resolution captures are only applied when
     * [CaptureState.isHighResSupported] is true; the choice is replayed when the camera rebinds.
     */
    fun setCaptureQuality(quality: CaptureQuality) {
        platform.setCaptureQuality(quality)
    }

    /** Registers the callback invoked after each successful capture. */
    fun setCallback(callback: PhotoCaptureCallback?) {
        platform.setCallback(callback)
    }

    /**
     * Persists [photo] to [target] using the storage module and updates [photoSaveState].
     * Can be called directly for manual saves even when the policy is [CaptureStorageMode.MemoryOnly].
     */
    suspend fun savePhoto(
        photo: CapturedPhoto,
        target: PhotoStorageTarget = PhotoStorageTarget.AppInternal,
    ): PhotoSaveResult {
        photoSaveState.value = photoSaveState.value.copy(isSaving = true, lastError = null)
        val result = photoStorage.save(
            PhotoSaveRequest(
                bytes = photo.bytes,
                mimeType = photo.mimeType,
                target = target,
            )
        )
        photoSaveState.value = when (result) {
            is PhotoSaveResult.Success -> photoSaveState.value.copy(
                isSaving = false,
                lastStoredPhoto = result.photo,
                lastError = null,
            )

            is PhotoSaveResult.Failure -> photoSaveState.value.copy(
                isSaving = false,
                lastError = result.message,
            )
        }
        return result
    }

    /** Detaches from the camera and releases platform resources. */
    fun release() {
        platform.release()
    }
}

/**
 * Creates a capture controller bound to [previewController]'s camera session.
 *
 * [storagePolicy] selects whether captured photos stay in memory only or are also persisted
 * through the storage module ([PhotoStorage]). [photoStorage] overrides the platform storage
 * used for persistence; by default the platform storage from lib/storage is used.
 * [captureQuality] selects the still-photo resolution; use [CaptureController.setCaptureQuality]
 * to change it at runtime.
 */
@Composable
fun rememberCaptureController(
    previewController: CameraPreviewController,
    callback: PhotoCaptureCallback? = null,
    storagePolicy: CaptureStoragePolicy = CaptureStoragePolicy(),
    photoStorage: PhotoStorage? = null,
    captureQuality: CaptureQuality = CaptureQuality.Standard,
): CaptureController {
    val platformController = rememberPlatformCaptureController(previewController)
    val defaultPhotoStorage = rememberPhotoStorage()
    val storage = photoStorage ?: defaultPhotoStorage
    val scope = rememberCoroutineScope()
    val controller = remember(platformController, storage) {
        CaptureController(platformController, storage)
    }
    val latestCallback = rememberUpdatedState(callback)
    val latestPolicy = rememberUpdatedState(storagePolicy)

    LaunchedEffect(controller, captureQuality) {
        controller.setCaptureQuality(captureQuality)
    }

    DisposableEffect(controller) {
        val bridge = object : PhotoCaptureCallback {
            override fun onPhotoCaptured(photo: CapturedPhoto) {
                latestCallback.value?.onPhotoCaptured(photo)
                (val mode, val target) = latestPolicy.value
                if (mode == CaptureStorageMode.Device) {
                    scope.launch {
                        controller.savePhoto(photo, target)
                    }
                }
            }
        }
        controller.setCallback(bridge)

        onDispose {
            controller.setCallback(null)
        }
    }

    return controller
}

/** Switches between [CaptureQuality.Standard] and [CaptureQuality.HighResolution]. */
fun CaptureController.toggleHighRes() {
    val current = state.value
    if (!current.isHighResSupported) return
    setCaptureQuality(
        if (current.captureQuality == CaptureQuality.HighResolution) {
            CaptureQuality.Standard
        } else {
            CaptureQuality.HighResolution
        }
    )
}

/** Observes the capture state from a composition. */
@Composable
fun rememberCaptureState(controller: CaptureController): CaptureState {
    return controller.state.collectAsStateWithLifecycle().value
}

/** Observes the photo save state from a composition. */
@Composable
fun rememberPhotoSaveState(controller: CaptureController): PhotoSaveState {
    return controller.photoSaveState.collectAsStateWithLifecycle().value
}

/** Platform-specific capture backend wrapped by [CaptureController]. */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
internal expect class PlatformCaptureController {
    val state: StateFlow<CaptureState>

    fun capture()

    fun setCaptureQuality(quality: CaptureQuality)

    fun setCallback(callback: PhotoCaptureCallback?)

    fun release()
}

/** Platform-specific creation. */
@Composable
internal expect fun rememberPlatformCaptureController(previewController: CameraPreviewController): PlatformCaptureController
