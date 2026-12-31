@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.TorchState
import kotlin.coroutines.resume

/**
 * Browser torch is driven by the MediaStream Image Capture `torch` track constraint
 * (`MediaStreamTrack.getCapabilities()` / `applyConstraints()`). Support depends on the
 * browser and camera; when `torch` is not controllable the state stays
 * [type.TorchState.Unavailable].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {
    private val stateFlow = MutableStateFlow(TorchState.Unavailable)

    actual val state: StateFlow<TorchState>
        get() = stateFlow

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var applyJob: Job? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Torch unavailable: no bound camera")
            return
        }

        if (!hasControllableTorch(track)) {
            CameraLogger.warn("Torch unavailable: camera does not support torch")
            return
        }

        this.track = track
        stateFlow.value = if (torchSetting(track) == 1) TorchState.On else TorchState.Off
        CameraLogger.info("Torch controller attached")

        setOnEnded(track) { onTrackEnded(track) }

        // The camera resets its torch when it restarts; replay the user's choice.
        if (intent.enabled && stateFlow.value == TorchState.Off) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val track = track
        if (track == null || stateFlow.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")

        applyJob?.cancel()
        applyJob = scope.launch {
            val applied = applyTorch(track, enabled)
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
            stateFlow.value = if (actual) TorchState.On else TorchState.Off
        }
    }

    actual fun release() {
        detach()
        scope.cancel()
        stateFlow.value = TorchState.Unavailable
    }

    private fun detach() {
        val bound = track ?: return
        track = null
        clearOnEnded(bound)
        applyJob?.cancel()
        applyJob = null
        stateFlow.value = TorchState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        track = null
        clearOnEnded(ended)
        applyJob?.cancel()
        applyJob = null
        stateFlow.value = TorchState.Unavailable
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
            if (continuation.isActive) continuation.resume(applied)
        }
    }

@JsFun("""(track, onEnded) => {
    track.onended = () => onEnded();
}""")
private external fun setOnEnded(track: MediaStreamTrack, onEnded: () -> Unit)

@JsFun("""(track) => {
    track.onended = null;
}""")
private external fun clearOnEnded(track: MediaStreamTrack)
