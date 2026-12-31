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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.ZoomState
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Browser zoom is driven by the MediaStream Image Capture `zoom` track constraint
 * (`MediaStreamTrack.getCapabilities()` / `applyConstraints()`), not by an `ImageCapture` object.
 * Support depends on the browser and camera; when `zoom` is not exposed the state stays
 * [type.ZoomState.Unavailable].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController internal constructor(private val intent: ZoomIntentHolder) {
    private val stateFlow = MutableStateFlow(ZoomState.Unavailable)

    actual val state: StateFlow<ZoomState>
        get() = stateFlow

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var step: Float = 0f
    private var applyJob: Job? = null

    /** Latest requested ratio waiting to be applied; only one `applyConstraints` runs at a time. */
    private var pendingRatio: Float? = null

    /** Last ratio the camera reported as applied, used to roll back if a request fails. */
    private var lastAppliedRatio: Float = 1f

    /** Timing of the last camera command, used to space out `applyConstraints` calls. */
    private var lastApplyStartedAt: TimeMark? = null
    private var lastApplyFinishedAt: TimeMark? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Zoom unavailable: no bound camera")
            return
        }

        val min = zoomCapability(track, "min")
        val max = zoomCapability(track, "max")
        val rangeStep = zoomCapability(track, "step")
        if (min.isNaN() || max.isNaN() || max <= min) {
            CameraLogger.warn("Zoom unavailable: camera does not support zoom")
            return
        }

        this.track = track
        step = if (rangeStep.isNaN() || rangeStep <= 0.0) 0f else rangeStep.toFloat()
        val current = zoomSetting(track).let { if (it.isNaN()) min else it.coerceIn(min, max) }
        lastAppliedRatio = current.toFloat()
        lastApplyStartedAt = null
        lastApplyFinishedAt = null
        stateFlow.value = ZoomState(
            zoomRatio = current.toFloat(),
            minZoomRatio = min.toFloat(),
            maxZoomRatio = max.toFloat(),
        )
        CameraLogger.info("Zoom controller attached")

        setOnEnded(track) { onTrackEnded(track) }

        // The camera resets its zoom when it restarts; replay the user's choice.
        intent.zoomRatio?.let { ratio ->
            setZoomRatio(ratio)
        }
    }

    actual fun setZoomRatio(ratio: Float) {
        val track = track
        val current = stateFlow.value
        if (track == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: camera does not support zoom")
            return
        }

        val clamped = if (ratio.isNaN()) {
            current.minZoomRatio
        } else {
            ratio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        }
        val quantized = quantize(clamped, current.minZoomRatio, current.maxZoomRatio, step)
        if (quantized == pendingRatio) return
        if (pendingRatio == null && abs(quantized - current.zoomRatio) < ZOOM_EPSILON) return

        pendingRatio = quantized
        intent.zoomRatio = quantized
        // Reflect the requested ratio immediately so the slider does not snap back while the
        // throttled camera command is pending; the applied value reconciles it afterwards.
        if (abs(quantized - current.zoomRatio) >= ZOOM_EPSILON) {
            stateFlow.value = current.copy(zoomRatio = quantized)
        }

        // Coalesce rapid slider updates: a single coroutine applies the latest pending ratio,
        // never more than one `applyConstraints` at a time (see applyPending).
        if (applyJob?.isActive == true) return
        applyJob = scope.launch { applyPending(track) }
    }

    actual fun setLinearZoom(linearZoom: Float) {
        val current = stateFlow.value
        if (!current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: camera does not support zoom")
            return
        }

        val clamped = if (linearZoom.isNaN()) 0f else linearZoom.coerceIn(0f, 1f)
        val ratio = current.minZoomRatio + clamped * (current.maxZoomRatio - current.minZoomRatio)
        setZoomRatio(ratio)
    }

    actual fun release() {
        detach()
        scope.cancel()
        stateFlow.value = ZoomState.Unavailable
    }

    private suspend fun applyPending(boundTrack: MediaStreamTrack) {
        while (true) {
            if (pendingRatio == null) return

            // Throttle camera commands: a fast slider swipe produces dozens of value changes,
            // and sending them back-to-back can make the browser reopen or stall the camera.
            awaitApplySlot()
            if (this.track !== boundTrack) return
            val target = pendingRatio ?: return

            CameraLogger.info("Setting zoom ratio: $target")
            lastApplyStartedAt = TimeSource.Monotonic.markNow()
            val applied = withTimeoutOrNull(APPLY_TIMEOUT) {
                applyZoom(boundTrack, target.toDouble())
            } ?: false
            lastApplyFinishedAt = TimeSource.Monotonic.markNow()
            if (this.track !== boundTrack) return

            val isLatest = pendingRatio == target
            if (isLatest) pendingRatio = null

            if (!applied) {
                CameraLogger.error("Failed to set zoom ratio: $target")
                if (!isLatest) continue
                restoreActualZoom(boundTrack)
                return
            }
            // A newer request arrived while this one was in flight; apply it after the throttle delay.
            if (!isLatest) continue

            val actual = zoomSetting(boundTrack)
            val latest = stateFlow.value
            if (!latest.isAvailable) return
            val reported = (if (actual.isNaN()) target else actual.toFloat())
                .coerceIn(latest.minZoomRatio, latest.maxZoomRatio)
            lastAppliedRatio = reported
            intent.zoomRatio = reported
            stateFlow.value = latest.copy(zoomRatio = reported)
            return
        }
    }

    /** Waits until the minimum spacing between camera commands and the settle time have passed. */
    private suspend fun awaitApplySlot() {
        val started = lastApplyStartedAt
        if (started != null) {
            val elapsed = started.elapsedNow()
            if (elapsed < MIN_APPLY_INTERVAL) {
                delay((MIN_APPLY_INTERVAL - elapsed).inWholeMilliseconds.coerceAtLeast(1L))
            }
        }
        val finished = lastApplyFinishedAt
        if (finished != null) {
            val elapsed = finished.elapsedNow()
            if (elapsed < APPLY_SETTLE_DELAY) {
                delay((APPLY_SETTLE_DELAY - elapsed).inWholeMilliseconds.coerceAtLeast(1L))
            }
        }
    }

    /** Reconciles the optimistic UI state with the ratio the camera actually has. */
    private fun restoreActualZoom(boundTrack: MediaStreamTrack) {
        val latest = stateFlow.value
        if (!latest.isAvailable) return
        val actual = zoomSetting(boundTrack)
        val reported = (if (actual.isNaN()) lastAppliedRatio else actual.toFloat())
            .coerceIn(latest.minZoomRatio, latest.maxZoomRatio)
        lastAppliedRatio = reported
        intent.zoomRatio = reported
        stateFlow.value = latest.copy(zoomRatio = reported)
    }

    private fun detach() {
        val bound = track ?: return
        track = null
        pendingRatio = null
        lastApplyStartedAt = null
        lastApplyFinishedAt = null
        clearOnEnded(bound)
        applyJob?.cancel()
        applyJob = null
        stateFlow.value = ZoomState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        track = null
        pendingRatio = null
        lastApplyStartedAt = null
        lastApplyFinishedAt = null
        clearOnEnded(ended)
        applyJob?.cancel()
        applyJob = null
        stateFlow.value = ZoomState.Unavailable
        CameraLogger.warn("Zoom unavailable: video track ended")
    }
}

@Composable
internal actual fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController {
    val controller = remember { ZoomController(intent) }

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

private const val ZOOM_EPSILON = 1e-3f

/** Minimum time between two `applyConstraints` calls on the same track. */
private val MIN_APPLY_INTERVAL = 200.milliseconds

/** Extra quiet time after a command resolves so the camera pipeline can settle. */
private val APPLY_SETTLE_DELAY = 120.milliseconds

/** Upper bound for a single `applyConstraints` call so a stuck camera request cannot wedge zoom. */
private val APPLY_TIMEOUT = 2_500.milliseconds

private fun quantize(value: Float, min: Float, max: Float, step: Float): Float {
    if (step <= 0f) return value
    val steps = ((value - min) / step).roundToInt()
    return (min + steps * step).coerceIn(min, max)
}

@JsFun("""(track, key) => {
    const caps = track && typeof track.getCapabilities === 'function' ? track.getCapabilities() : null;
    const zoom = caps ? caps.zoom : null;
    const value = zoom ? zoom[key] : undefined;
    return typeof value === 'number' ? value : NaN;
}""")
private external fun zoomCapability(track: MediaStreamTrack, key: String): Double

@JsFun("""(track) => {
    const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
    const zoom = settings ? settings.zoom : undefined;
    return typeof zoom === 'number' ? zoom : NaN;
}""")
private external fun zoomSetting(track: MediaStreamTrack): Double

@JsFun("""(track, ratio, onResult) => {
    try {
        // applyConstraints replaces the whole constraint set, so keep the track's current
        // resolution/frame rate and other advanced constraints (e.g. torch) to avoid forcing
        // the browser to reconfigure and restart the camera just to change zoom.
        const current = track && typeof track.getConstraints === 'function'
            ? track.getConstraints()
            : null;
        const next = {};
        if (current && typeof current === 'object') {
            for (const key of Object.keys(current)) {
                if (key === 'advanced' || key === 'zoom') continue;
                next[key] = current[key];
            }
        }
        const advanced = [];
        if (current && Array.isArray(current.advanced)) {
            for (const entry of current.advanced) {
                if (!entry || typeof entry !== 'object') continue;
                const copy = {};
                for (const key of Object.keys(entry)) {
                    if (key !== 'zoom') copy[key] = entry[key];
                }
                if (Object.keys(copy).length > 0) advanced.push(copy);
            }
        }
        advanced.push({ zoom: ratio });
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
private external fun applyZoomConstraint(track: MediaStreamTrack, ratio: Double, onResult: (Boolean) -> Unit)

private suspend fun applyZoom(track: MediaStreamTrack, ratio: Double): Boolean =
    suspendCancellableCoroutine { continuation ->
        applyZoomConstraint(track, ratio) { applied ->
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
