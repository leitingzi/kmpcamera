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
import kotlin.js.JsAny
import kotlin.js.definedExternally
import kotlin.js.unsafeCast
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.ZoomState
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Browser zoom is driven by the MediaStream Image Capture `zoom` track constraint
 * (`MediaStreamTrack.getCapabilities()` / `applyConstraints()`), not by an `ImageCapture` object.
 * Support depends on the browser and camera; when `zoom` is not exposed the state stays
 * [type.ZoomState.Unavailable].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController internal constructor(private val intent: ZoomIntentHolder) {
    actual val state: StateFlow<ZoomState>
        field = MutableStateFlow(ZoomState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var step: Float = 0f
    private var applyJob: Job? = null

    /** Latest requested ratio waiting to be applied; only one `applyConstraints` runs at a time. */
    private var pendingRatio: Float? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Zoom unavailable: no bound camera")
            return
        }

        val zoom = track.getCapabilities().unsafeCast<ZoomCapabilities>().zoom
        val min = zoom?.min ?: Double.NaN
        val max = zoom?.max ?: Double.NaN
        val rangeStep = zoom?.step ?: Double.NaN
        if (min.isNaN() || max.isNaN() || max <= min) {
            CameraLogger.warn("Zoom unavailable: camera does not support zoom")
            return
        }

        this.track = track
        step = if (rangeStep.isNaN() || rangeStep <= 0.0) 0f else rangeStep.toFloat()
        val current = (zoomSetting(track) ?: min).coerceIn(min, max)
        state.value = ZoomState(
            zoomRatio = current.toFloat(),
            minZoomRatio = min.toFloat(),
            maxZoomRatio = max.toFloat(),
        )
        CameraLogger.info("Zoom controller attached")

        track.onended = { onTrackEnded(track) }

        // The camera resets its zoom when it restarts; replay the user's choice.
        intent.zoomRatio?.let { ratio ->
            setZoomRatio(ratio)
        }
    }

    actual fun setZoomRatio(ratio: Float) {
        val track = track
        val current = state.value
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

        CameraLogger.info("Setting zoom ratio: $quantized")
        pendingRatio = quantized
        intent.zoomRatio = quantized

        // Coalesce rapid slider updates: do not start a second applyConstraints while one is running.
        if (applyJob?.isActive == true) return
        applyJob = scope.launch { applyPending(track) }
    }

    actual fun setLinearZoom(linearZoom: Float) {
        val current = state.value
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
        state.value = ZoomState.Unavailable
    }

    private suspend fun applyPending(boundTrack: MediaStreamTrack) {
        while (true) {
            val target = pendingRatio ?: return

            val applied = applyZoom(boundTrack, target.toDouble())
            if (this.track !== boundTrack) return

            val isLatest = pendingRatio == target
            if (isLatest) pendingRatio = null
            if (!applied) {
                pendingRatio = null
                CameraLogger.error("Failed to set zoom ratio: $target")
                return
            }
            // A newer request arrived while this one was in flight; apply it next.
            if (!isLatest) continue

            val actual = zoomSetting(boundTrack)
            val latest = state.value
            if (!latest.isAvailable) return
            val reported = (actual ?: target).toFloat()
                .coerceIn(latest.minZoomRatio, latest.maxZoomRatio)
            intent.zoomRatio = reported
            state.value = latest.copy(zoomRatio = reported)
            return
        }
    }

    private fun detach() {
        val bound = track ?: return
        track = null
        pendingRatio = null
        bound.onended = null
        applyJob?.cancel()
        applyJob = null
        state.value = ZoomState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        track = null
        pendingRatio = null
        ended.onended = null
        applyJob?.cancel()
        applyJob = null
        state.value = ZoomState.Unavailable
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

private fun quantize(value: Float, min: Float, max: Float, step: Float): Float {
    if (step <= 0f) return value
    val steps = ((value - min) / step).roundToInt()
    return (min + steps * step).coerceIn(min, max)
}

private external interface ZoomRange : JsAny {
    val min: Double?
        get() = definedExternally
    val max: Double?
        get() = definedExternally
    val step: Double?
        get() = definedExternally
}

private external interface ZoomCapabilities : JsAny {
    val zoom: ZoomRange?
        get() = definedExternally
}

private external interface ZoomSettings : JsAny {
    val zoom: Double?
        get() = definedExternally
}

private fun zoomSetting(track: MediaStreamTrack): Double? =
    track.getSettings().unsafeCast<ZoomSettings>().zoom?.takeUnless { it.isNaN() }

private suspend fun applyZoom(track: MediaStreamTrack, ratio: Double): Boolean {
    val promise = try {
        track.applyConstraints(track.constraintsWithZoom(ratio))
    } catch (_: Throwable) {
        return false
    }
    return suspendCancellableCoroutine { continuation ->
        @Suppress("UNUSED_VARIABLE")
        val ignored = promise.then(
            onFulfilled = {
                if (continuation.isActive) continuation.resume(true)
                null
            },
            onRejected = {
                if (continuation.isActive) continuation.resume(false)
                null
            },
        )
    }
}
