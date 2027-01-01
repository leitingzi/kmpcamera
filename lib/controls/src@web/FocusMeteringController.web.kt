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
import org.w3c.dom.mediacapture.MediaStreamTrack
import track.TrackControl
import track.TrackControlBinding
import track.applyTrackConstraints
import track.capabilityHasMode
import track.capabilityRange
import track.clearKeysJson
import track.constraintValues
import track.numericSetting
import track.stringSetting
import type.FocusMeteringState
import kotlin.math.roundToInt

/**
 * Browser focus/metering points are unavailable: browsers do not expose point-of-interest
 * targeting on a `MediaStreamTrack`. Manual focus is available on browsers that expose the Image
 * Capture `focusDistance` capability and `focusMode: manual`; `focusDistance` is normally in
 * metres (min = closest, max = farthest), matching the normalized `0f..1f` lens focus value.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FocusMeteringController internal constructor(
    private val intent: FocusMeteringIntentHolder,
) {
    actual val state: StateFlow<FocusMeteringState>
        field = MutableStateFlow(FocusMeteringState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var binding: TrackControlBinding? = null
    private var minFocusDistance: Float = 0f
    private var maxFocusDistance: Float = 0f
    private var step: Float = 0f
    private var applyJob: Job? = null

    /** Latest requested focus value or reset waiting to be applied. */
    private var pendingValues: Map<String, String>? = null
    private var pendingClearKeys: List<String> = emptyList()

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Focus and metering unavailable: no bound camera")
            return
        }

        val manualMode = capabilityHasMode(track, "focusMode", "manual") &&
            capabilityHasMode(track, "focusMode", "continuous")
        val min = capabilityRange(track, "focusDistance", "min")
        val max = capabilityRange(track, "focusDistance", "max")
        val rangeStep = capabilityRange(track, "focusDistance", "step")
        if (!manualMode || min.isNaN() || max.isNaN() || max <= min) {
            CameraLogger.warn("Manual focus unavailable: browser does not expose focusDistance")
            return
        }

        this.track = track
        minFocusDistance = min.toFloat()
        maxFocusDistance = max.toFloat()
        step = if (rangeStep.isNaN() || rangeStep <= 0.0) 0f else rangeStep.toFloat()
        val setting = numericSetting(track, "focusDistance")
        val distance = if (setting.isNaN()) minFocusDistance else setting.toFloat().coerceIn(minFocusDistance, maxFocusDistance)
        state.value = FocusMeteringState(
            manualFocusSupported = true,
            isManualFocus = stringSetting(track, "focusMode") == "manual",
            linearFocus = linearOf(distance),
            minFocusDistance = minFocusDistance,
            maxFocusDistance = maxFocusDistance,
        )
        binding = TrackControl.acquire(track) { onTrackEnded(track) }
        CameraLogger.info("Manual focus controller attached")

        intent.linearFocus?.let { linearFocus ->
            setLinearManualFocus(linearFocus)
        }
    }

    actual fun focusAndMeterAt(x: Float, y: Float) {
        CameraLogger.warn("Cannot focus and meter: browser does not support focus/metering points")
    }

    actual fun resetFocusAndMetering() {
        CameraLogger.warn("Cannot reset focus and metering: browser does not support focus/metering points")
    }

    actual fun setLinearManualFocus(linearFocus: Float) {
        val current = state.value
        if (track == null || binding == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot set manual focus: browser does not expose focusDistance")
            return
        }

        val clamped = if (linearFocus.isNaN()) 1f else linearFocus.coerceIn(0f, 1f)
        val distance = quantize(
            minFocusDistance + clamped * (maxFocusDistance - minFocusDistance),
            minFocusDistance,
            step,
        )
        CameraLogger.info("Setting manual focus: $clamped (distance=$distance)")
        intent.linearFocus = clamped
        enqueue(
            mapOf(
                "focusMode" to "\"manual\"",
                "focusDistance" to distance.toString(),
            )
        )
    }

    actual fun resetManualFocus() {
        val current = state.value
        if (track == null || binding == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot reset manual focus: browser does not expose focusDistance")
            return
        }

        CameraLogger.info("Resetting manual focus")
        intent.linearFocus = null
        enqueue(mapOf("focusMode" to "\"continuous\""), listOf("focusDistance"))
    }

    actual fun release() {
        detach()
        scope.cancel()
        state.value = FocusMeteringState.Unavailable
    }

    private fun enqueue(values: Map<String, String>, clears: List<String> = emptyList()) {
        val track = track ?: return
        val binding = binding ?: return
        pendingValues = values
        pendingClearKeys = clears
        if (applyJob?.isActive == true) return
        applyJob = scope.launch { drainPending(track, binding) }
    }

    private suspend fun drainPending(boundTrack: MediaStreamTrack, binding: TrackControlBinding) {
        while (pendingValues != null) {
            val values = pendingValues ?: return
            val clears = pendingClearKeys
            pendingValues = null
            pendingClearKeys = emptyList()

            val applied = binding.withConstraintLock {
                applyTrackConstraints(boundTrack, constraintValues(values), clearKeysJson(clears))
            }
            if (this.track !== boundTrack) return
            if (!applied) {
                CameraLogger.error("Failed to apply manual focus constraints: $values")
                return
            }
        }
        refreshState(boundTrack)
    }

    private fun refreshState(boundTrack: MediaStreamTrack) {
        val latest = state.value
        if (!latest.manualFocusSupported) return
        val setting = numericSetting(boundTrack, "focusDistance")
        val linear = if (setting.isNaN()) {
            latest.linearFocus
        } else {
            linearOf(setting.toFloat().coerceIn(minFocusDistance, maxFocusDistance))
        }
        state.value = latest.copy(
            isManualFocus = stringSetting(boundTrack, "focusMode") == "manual",
            linearFocus = linear,
        )
    }

    private fun linearOf(distance: Float): Float =
        ((distance - minFocusDistance) / (maxFocusDistance - minFocusDistance)).coerceIn(0f, 1f)

    private fun detach() {
        track ?: return
        track = null
        pendingValues = null
        pendingClearKeys = emptyList()
        binding?.release()
        binding = null
        applyJob?.cancel()
        applyJob = null
        minFocusDistance = 0f
        maxFocusDistance = 0f
        step = 0f
        state.value = FocusMeteringState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        detach()
        CameraLogger.warn("Manual focus unavailable: video track ended")
    }
}

@Composable
internal actual fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController {
    val controller = remember { FocusMeteringController(intent) }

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

private fun quantize(value: Float, min: Float, step: Float): Float {
    if (step <= 0f) return value
    return (min + ((value - min) / step).roundToInt() * step)
}
