@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.w3c.dom.mediacapture.MediaStreamTrack
import track.TrackControl
import track.TrackControlBinding
import type.FlashMode
import type.FlashState
import type.TorchState
import kotlin.coroutines.resume

/**
 * Browser torch is driven by the MediaStream Image Capture `torch` track constraint.
 *
 * Photo flash is a `PhotoCapabilities`/`PhotoSettings` member of the `ImageCapture` API, not a
 * track constraint; the controller configures it through `ImageCapture.setOptions`. It only takes
 * effect for `takePhoto()` captures, so it stays partial until the capture backend uses that API.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    actual val flashState: StateFlow<FlashState>
        field = MutableStateFlow(FlashState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var binding: TrackControlBinding? = null
    private var applyJob: Job? = null
    private var flashJob: Job? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Torch unavailable: no bound camera")
            return
        }

        if (!hasControllableTorch(track)) {
            // Photo flash can still be available through ImageCapture without a track torch.
            this.track = track
            refreshFlash(track)
            CameraLogger.warn("Torch unavailable: camera does not support torch")
            return
        }

        this.track = track
        state.value = if (torchSetting(track) == 1) TorchState.On else TorchState.Off
        binding = TrackControl.acquire(track) { onTrackEnded(track) }
        CameraLogger.info("Torch controller attached")
        refreshFlash(track)

        // The camera resets its torch when it restarts; replay the user's choice.
        if (intent.enabled && state.value == TorchState.Off) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val track = track
        val binding = binding
        if (track == null || binding == null || state.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")

        applyJob?.cancel()
        applyJob = scope.launch {
            val applied = binding.withConstraintLock { applyTorch(track, enabled) }
            ensureActive()
            if (!applied) {
                CameraLogger.error("Failed to set torch: device rejected the request")
                return@launch
            }
            if (this@TorchController.track !== track) return@launch

            val actual = when (torchSetting(track)) {
                1 -> true
                0 -> false
                else -> enabled
            }
            intent.enabled = actual
            state.value = if (actual) TorchState.On else TorchState.Off
        }
    }

    actual fun setFlashMode(mode: FlashMode) {
        val track = track
        val current = flashState.value
        if (track == null || !current.isAvailable || mode !in current.supportedModes) {
            CameraLogger.warn("Cannot set flash mode: flash mode is not supported")
            return
        }

        CameraLogger.info("Setting flash mode: $mode")
        flashJob?.cancel()
        flashJob = scope.launch {
            val applied = applyFlashMode(track, mode.name.lowercase())
            ensureActive()
            if (this@TorchController.track !== track) return@launch
            if (applied) {
                intent.flashMode = mode
                flashState.value = flashState.value.copy(mode = mode)
            } else {
                CameraLogger.error("Failed to set flash mode: browser rejected the request")
            }
        }
    }

    actual fun release() {
        detach()
        scope.cancel()
        state.value = TorchState.Unavailable
        flashState.value = FlashState.Unavailable
    }

    private fun refreshFlash(track: MediaStreamTrack) {
        flashJob?.cancel()
        flashJob = scope.launch {
            val reported = queryFlashModes(track)
            if (this@TorchController.track !== track) return@launch
            val supported = reported.split(',')
                .mapNotNull { value -> FlashMode.entries.firstOrNull { it.name.equals(value, ignoreCase = true) } }
                .toSet()
            if (supported.size <= 1) {
                flashState.value = FlashState.Unavailable
                return@launch
            }
            flashState.value = FlashState(mode = FlashMode.Off, supportedModes = supported)
            if (intent.flashMode != FlashMode.Off) setFlashMode(intent.flashMode)
        }
    }

    private fun detach() {
        track ?: return
        track = null
        binding?.release()
        binding = null
        applyJob?.cancel()
        applyJob = null
        flashJob?.cancel()
        flashJob = null
        state.value = TorchState.Unavailable
        flashState.value = FlashState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        detach()
        CameraLogger.warn("Torch unavailable: video track ended")
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    val controller = remember { TorchController(intent) }

    LaunchedEffect(previewController, controller) {
        previewController.videoTrack.collect { track ->
            controller.attach(track)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}

private suspend fun queryFlashModes(track: MediaStreamTrack): String =
    suspendCancellableCoroutine { continuation ->
        queryFlashModesJs(track) { modes ->
            continuation.resume(modes)
        }
    }

private suspend fun applyFlashMode(track: MediaStreamTrack, mode: String): Boolean =
    suspendCancellableCoroutine { continuation ->
        applyFlashModeJs(track, mode) { applied ->
            continuation.resume(applied)
        }
    }

@JsFun("""(track, onResult) => {
    try {
        const root = globalThis;
        if (typeof root.ImageCapture !== 'function') { onResult(''); return; }
        const registry = root.__kmpCameraImageCaptures || (root.__kmpCameraImageCaptures = new WeakMap());
        let capture = registry.get(track);
        if (!capture) { capture = new root.ImageCapture(track); registry.set(track, capture); }
        const promise = typeof capture.getPhotoCapabilities === 'function'
            ? capture.getPhotoCapabilities() : null;
        if (promise && typeof promise.then === 'function') {
            promise.then(caps => {
                const modes = caps && Array.isArray(caps.fillLightMode)
                    ? caps.fillLightMode.join(',') : '';
                onResult(modes);
            }, () => onResult(''));
        } else {
            onResult('');
        }
    } catch (error) {
        onResult('');
    }
}""")
private external fun queryFlashModesJs(track: MediaStreamTrack, onResult: (String) -> Unit)

@JsFun("""(track, mode, onResult) => {
    try {
        const root = globalThis;
        if (typeof root.ImageCapture !== 'function') { onResult(false); return; }
        const registry = root.__kmpCameraImageCaptures || (root.__kmpCameraImageCaptures = new WeakMap());
        let capture = registry.get(track);
        if (!capture) { capture = new root.ImageCapture(track); registry.set(track, capture); }
        const promise = typeof capture.setOptions === 'function'
            ? capture.setOptions({ fillLightMode: mode }) : null;
        if (promise && typeof promise.then === 'function') {
            promise.then(() => onResult(true), () => onResult(false));
        } else {
            onResult(false);
        }
    } catch (error) {
        onResult(false);
    }
}""")
private external fun applyFlashModeJs(track: MediaStreamTrack, mode: String, onResult: (Boolean) -> Unit)

@JsFun("""(track) => {
    const caps = track && typeof track.getCapabilities === 'function' ? track.getCapabilities() : null;
    const torch = caps ? caps.torch : undefined;
    if (Array.isArray(torch)) return torch.includes(true) && torch.includes(false);
    return torch === true;
}""")
private external fun hasControllableTorch(track: MediaStreamTrack): Boolean

@JsFun("""(track) => {
    const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
    if (settings && typeof settings.torch === 'boolean') return settings.torch ? 1 : 0;
    return -1;
}""")
private external fun torchSetting(track: MediaStreamTrack): Int

@JsFun("""(track, enabled, onResult) => {
    try {
        // applyConstraints replaces the whole constraint set, so keep the track's current
        // resolution/frame rate and other advanced constraints (e.g. zoom) to avoid forcing
        // the browser to reconfigure and restart the camera just to toggle the torch.
        const current = track && typeof track.getConstraints === 'function'
            ? track.getConstraints()
            : null;
        const next = {};
        if (current && typeof current === 'object') {
            for (const key of Object.keys(current)) {
                if (key === 'advanced' || key === 'torch') continue;
                next[key] = current[key];
            }
        }
        const advanced = [];
        if (current && Array.isArray(current.advanced)) {
            for (const entry of current.advanced) {
                if (!entry || typeof entry !== 'object') continue;
                const copy = {};
                for (const key of Object.keys(entry)) {
                    if (key !== 'torch') copy[key] = entry[key];
                }
                if (Object.keys(copy).length > 0) advanced.push(copy);
            }
        }
        advanced.push({ torch: enabled });
        next.advanced = advanced;

        const promise = track.applyConstraints(next);
        if (promise && typeof promise.then === 'function') {
            promise.then(() => onResult(true), () => onResult(false));
        } else {
            onResult(true);
        }
    } catch (error) {
        onResult(false);
    }
}""")
private external fun applyTorchConstraint(track: MediaStreamTrack, enabled: Boolean, onResult: (Boolean) -> Unit)

private suspend fun applyTorch(track: MediaStreamTrack, enabled: Boolean): Boolean =
    suspendCancellableCoroutine { continuation ->
        applyTorchConstraint(track, enabled) { applied ->
            continuation.resume(applied)
        }
    }
