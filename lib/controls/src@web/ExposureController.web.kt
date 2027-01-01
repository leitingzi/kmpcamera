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
import track.TrackControl
import track.TrackControlBinding
import type.ExposureState
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Browser exposure compensation is driven by the MediaStream Image Capture
 * `exposureCompensation` track constraint (`MediaStreamTrack.getCapabilities()` /
 * `applyConstraints()`), expressed in EV. Support depends on the browser and camera; when
 * `exposureCompensation` is not exposed the state stays [type.ExposureState.Unavailable].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var binding: TrackControlBinding? = null
    private var step: Float = 0f
    private var applyJob: Job? = null

    /** Latest requested compensation waiting to be applied; only one `applyConstraints` runs at a time. */
    private var pendingCompensation: Float? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Exposure unavailable: no bound camera")
            return
        }

        val min = exposureCapability(track, "min")
        val max = exposureCapability(track, "max")
        val rangeStep = exposureCapability(track, "step")
        if (min.isNaN() || max.isNaN() || max <= min) {
            CameraLogger.warn("Exposure unavailable: camera does not support exposure compensation")
            return
        }

        this.track = track
        step = if (rangeStep.isNaN() || rangeStep <= 0.0) 0f else rangeStep.toFloat()
        val current = exposureSetting(track).let { if (it.isNaN()) 0.0 else it.coerceIn(min, max) }
        state.value = ExposureState(
            exposureCompensation = current.toFloat(),
            minExposureCompensation = min.toFloat(),
            maxExposureCompensation = max.toFloat(),
        )
        binding = TrackControl.acquire(track) { onTrackEnded(track) }
        CameraLogger.info("Exposure controller attached")

        // The camera resets its exposure when it restarts; replay the user's choice.
        intent.exposureCompensation?.let { ev ->
            setExposureCompensation(ev)
        }
    }

    actual fun setExposureCompensation(ev: Float) {
        val track = track
        val binding = binding
        val current = state.value
        if (track == null || binding == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
            return
        }

        val clamped = if (ev.isNaN()) {
            0f
        } else {
            ev.coerceIn(current.minExposureCompensation, current.maxExposureCompensation)
        }
        val quantized = quantizeExposure(
            clamped,
            current.minExposureCompensation,
            current.maxExposureCompensation,
            step,
        )
        if (quantized == pendingCompensation) return
        if (pendingCompensation == null && abs(quantized - current.exposureCompensation) < EXPOSURE_EPSILON) return

        CameraLogger.info("Setting exposure compensation: $quantized")
        pendingCompensation = quantized
        intent.exposureCompensation = quantized

        // Coalesce rapid slider updates: do not start a second applyConstraints while one is running.
        if (applyJob?.isActive == true) return
        applyJob = scope.launch { applyPending(track, binding) }
    }

    actual fun setLinearExposure(linearExposure: Float) {
        val current = state.value
        if (!current.isAvailable) {
            CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
            return
        }

        val clamped = if (linearExposure.isNaN()) 0.5f else linearExposure.coerceIn(0f, 1f)
        val ev = current.minExposureCompensation +
            clamped * (current.maxExposureCompensation - current.minExposureCompensation)
        setExposureCompensation(ev)
    }

    actual fun release() {
        detach()
        scope.cancel()
        state.value = ExposureState.Unavailable
    }

    private suspend fun applyPending(boundTrack: MediaStreamTrack, binding: TrackControlBinding) {
        while (true) {
            val target = pendingCompensation ?: return

            val applied = binding.withConstraintLock { applyExposure(boundTrack, target.toDouble()) }
            if (this.track !== boundTrack) return

            val isLatest = pendingCompensation == target
            if (isLatest) pendingCompensation = null
            if (!applied) {
                pendingCompensation = null
                CameraLogger.error("Failed to set exposure compensation: $target")
                return
            }
            // A newer request arrived while this one was in flight; apply it next.
            if (!isLatest) continue

            val actual = exposureSetting(boundTrack)
            val latest = state.value
            if (!latest.isAvailable) return
            val reported = (if (actual.isNaN()) target else actual.toFloat())
                .coerceIn(latest.minExposureCompensation, latest.maxExposureCompensation)
            intent.exposureCompensation = reported
            state.value = latest.copy(exposureCompensation = reported)
            return
        }
    }

    private fun detach() {
        track ?: return
        track = null
        pendingCompensation = null
        binding?.release()
        binding = null
        applyJob?.cancel()
        applyJob = null
        state.value = ExposureState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        track = null
        pendingCompensation = null
        binding?.release()
        binding = null
        applyJob?.cancel()
        applyJob = null
        state.value = ExposureState.Unavailable
        CameraLogger.warn("Exposure unavailable: video track ended")
    }
}

@Composable
internal actual fun rememberPlatformExposureController(
    previewController: CameraPreviewController,
    intent: ExposureIntentHolder,
): ExposureController {
    val controller = remember { ExposureController(intent) }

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

private const val EXPOSURE_EPSILON = 1e-3f

private fun quantizeExposure(value: Float, min: Float, max: Float, step: Float): Float {
    if (step <= 0f) return value
    val steps = ((value - min) / step).roundToInt()
    return (min + steps * step).coerceIn(min, max)
}

@JsFun("""(track, key) => {
    const caps = track && typeof track.getCapabilities === 'function' ? track.getCapabilities() : null;
    const exposure = caps ? caps.exposureCompensation : null;
    const value = exposure ? exposure[key] : undefined;
    return typeof value === 'number' ? value : NaN;
}""")
private external fun exposureCapability(track: MediaStreamTrack, key: String): Double

@JsFun("""(track) => {
    const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
    const exposure = settings ? settings.exposureCompensation : undefined;
    return typeof exposure === 'number' ? exposure : NaN;
}""")
private external fun exposureSetting(track: MediaStreamTrack): Double

@JsFun("""(track, ev, onResult) => {
    try {
        // applyConstraints replaces the whole constraint set, so keep the track's current
        // resolution/frame rate and other advanced constraints (e.g. zoom, torch) to avoid forcing
        // the browser to reconfigure and restart the camera just to change exposure.
        const current = track && typeof track.getConstraints === 'function'
            ? track.getConstraints()
            : null;
        const next = {};
        if (current && typeof current === 'object') {
            for (const key of Object.keys(current)) {
                if (key === 'advanced' || key === 'exposureCompensation') continue;
                next[key] = current[key];
            }
        }
        const advanced = [];
        if (current && Array.isArray(current.advanced)) {
            for (const entry of current.advanced) {
                if (!entry || typeof entry !== 'object') continue;
                const copy = {};
                for (const key of Object.keys(entry)) {
                    if (key !== 'exposureCompensation') copy[key] = entry[key];
                }
                if (Object.keys(copy).length > 0) advanced.push(copy);
            }
        }
        advanced.push({ exposureCompensation: ev });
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
private external fun applyExposureConstraint(track: MediaStreamTrack, ev: Double, onResult: (Boolean) -> Unit)

private suspend fun applyExposure(track: MediaStreamTrack, ev: Double): Boolean =
    suspendCancellableCoroutine { continuation ->
        applyExposureConstraint(track, ev) { applied ->
            continuation.resume(applied)
        }
    }
