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
import type.ExposureState
import type.WhiteBalanceMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Browser exposure is driven by MediaStream Image Capture track constraints
 * (`MediaStreamTrack.getCapabilities()` / `applyConstraints()`): `exposureCompensation` (EV),
 * `exposureTime` (100 µs units), `iso` and `colorTemperature` (Kelvin), gated by `exposureMode`
 * and `whiteBalanceMode`. Support depends on the browser and camera; capabilities that are not
 * exposed keep their state fields unavailable.
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(private val intent: ExposureIntentHolder) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var binding: TrackControlBinding? = null
    private var compensationStep: Float = 0f
    private var exposureTimeStep: Float = 0f
    private var isoStep: Float = 0f
    private var temperatureStep: Float = 0f
    private var manualExposureMode: Boolean = false
    private var manualWhiteBalanceMode: Boolean = false
    private var applyJob: Job? = null

    /** Latest requested constraints waiting to be applied; only one `applyConstraints` runs at a time. */
    private val pendingOptions = mutableMapOf<String, String>()
    private val pendingClearKeys = mutableSetOf<String>()

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Exposure unavailable: no bound camera")
            return
        }

        val minEv = capabilityRange(track, "exposureCompensation", "min")
        val maxEv = capabilityRange(track, "exposureCompensation", "max")
        compensationStep = stepOf(track, "exposureCompensation")
        // W3C Image Capture defines exposureTime in 100 µs units, i.e. 10 units per millisecond.
        val minTimeUnits = capabilityRange(track, "exposureTime", "min")
        val maxTimeUnits = capabilityRange(track, "exposureTime", "max")
        val minTime = minTimeUnits / 10.0
        val maxTime = maxTimeUnits / 10.0
        exposureTimeStep = stepOf(track, "exposureTime")
        val minIso = capabilityRange(track, "iso", "min")
        val maxIso = capabilityRange(track, "iso", "max")
        isoStep = stepOf(track, "iso")
        val minTemperature = capabilityRange(track, "colorTemperature", "min")
        val maxTemperature = capabilityRange(track, "colorTemperature", "max")
        temperatureStep = stepOf(track, "colorTemperature")
        manualExposureMode = capabilityHasMode(track, "exposureMode", "manual") &&
            capabilityHasMode(track, "exposureMode", "continuous")
        manualWhiteBalanceMode = capabilityHasMode(track, "whiteBalanceMode", "manual") &&
            capabilityHasMode(track, "whiteBalanceMode", "continuous")

        val hasCompensation = !minEv.isNaN() && !maxEv.isNaN() && maxEv > minEv
        val hasExposureTime = manualExposureMode &&
            !minTime.isNaN() && !maxTime.isNaN() && maxTime > minTime
        val hasIso = manualExposureMode && !minIso.isNaN() && !maxIso.isNaN() && maxIso > minIso
        val hasWhiteBalance = manualWhiteBalanceMode &&
            !minTemperature.isNaN() && !maxTemperature.isNaN() && maxTemperature > minTemperature

        if (!hasCompensation && !hasExposureTime && !hasIso && !hasWhiteBalance) {
            CameraLogger.warn("Exposure unavailable: camera exposes no exposure constraints")
            return
        }

        this.track = track
        state.value = ExposureState(
            exposureCompensation = if (hasCompensation) {
                bounded(numericSetting(track, "exposureCompensation"), minEv, maxEv) ?: 0f
            } else {
                0f
            },
            minExposureCompensation = if (hasCompensation) minEv.toFloat() else 0f,
            maxExposureCompensation = if (hasCompensation) maxEv.toFloat() else 0f,
            isManualExposure = stringSetting(track, "exposureMode") == "manual",
            minExposureTimeMs = if (hasExposureTime) minTime.toFloat() else 0f,
            maxExposureTimeMs = if (hasExposureTime) maxTime.toFloat() else 0f,
            exposureTimeMs = if (hasExposureTime) {
                (bounded(numericSetting(track, "exposureTime"), minTimeUnits, maxTimeUnits)
                    ?: minTimeUnits.toFloat()) / 10f
            } else {
                0f
            },
            minIso = if (hasIso) minIso.toInt() else 0,
            maxIso = if (hasIso) maxIso.toInt() else 0,
            iso = if (hasIso) bounded(numericSetting(track, "iso"), minIso, maxIso)?.toInt() ?: 0 else 0,
            whiteBalanceMode = if (stringSetting(track, "whiteBalanceMode") == "manual") {
                WhiteBalanceMode.Manual
            } else {
                WhiteBalanceMode.Auto
            },
            minColorTemperature = if (hasWhiteBalance) minTemperature.toInt() else 0,
            maxColorTemperature = if (hasWhiteBalance) maxTemperature.toInt() else 0,
            colorTemperature = if (hasWhiteBalance) {
                bounded(numericSetting(track, "colorTemperature"), minTemperature, maxTemperature)
                    ?.toInt() ?: 0
            } else {
                0
            },
        )
        binding = TrackControl.acquire(track) { onTrackEnded(track) }
        CameraLogger.info("Exposure controller attached")

        // The camera resets its constraints when it restarts; replay the user's choices.
        intent.exposureCompensation?.let { ev -> setExposureCompensation(ev) }
        intent.exposureTimeMs?.let { ms -> setExposureTime(ms) }
        intent.iso?.let { iso -> setIso(iso) }
        intent.colorTemperature?.let { kelvin -> setColorTemperature(kelvin) }
    }

    actual fun setExposureCompensation(ev: Float) {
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
        val quantized = quantize(clamped, current.minExposureCompensation, compensationStep)
        if (noChange("exposureCompensation", quantized, current.exposureCompensation)) return

        CameraLogger.info("Setting exposure compensation: $quantized")
        intent.exposureCompensation = quantized
        enqueue(mapOf("exposureCompensation" to quantized.toString()))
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

    actual fun setExposureTime(timeMs: Float) {
        val current = state.value
        if (track == null || binding == null || !current.manualExposureSupported || !manualExposureMode) {
            CameraLogger.warn("Cannot set exposure time: camera does not support manual exposure")
            return
        }

        val clamped = if (timeMs.isNaN()) {
            current.minExposureTimeMs
        } else {
            timeMs.coerceIn(current.minExposureTimeMs, current.maxExposureTimeMs)
        }
        val units = quantize(clamped * 10f, current.minExposureTimeMs * 10f, exposureTimeStep)
        CameraLogger.info("Setting exposure time: $clamped ms")
        intent.exposureTimeMs = clamped
        val values = mutableMapOf(
            "exposureMode" to "\"manual\"",
            "exposureTime" to units.toString(),
        )
        // Chromium can turn the image black when AE is switched off without an explicit ISO.
        if (current.isoSupported) values["iso"] = current.iso.toString()
        enqueue(values)
    }

    actual fun setIso(iso: Int) {
        val current = state.value
        if (track == null || binding == null || !current.isoSupported || !manualExposureMode) {
            CameraLogger.warn("Cannot set ISO: camera does not support manual ISO")
            return
        }

        val clamped = quantize(
            iso.toFloat(),
            current.minIso.toFloat(),
            isoStep,
        ).toInt().coerceIn(current.minIso, current.maxIso)
        CameraLogger.info("Setting ISO: $clamped")
        intent.iso = clamped
        val values = mutableMapOf(
            "exposureMode" to "\"manual\"",
            "iso" to clamped.toString(),
        )
        if (current.manualExposureSupported) {
            values["exposureTime"] = (current.exposureTimeMs * 10f).toString()
        }
        enqueue(values)
    }

    actual fun setAutoExposure() {
        val current = state.value
        if (track == null || binding == null ||
            (!current.manualExposureSupported && !current.isoSupported) || !manualExposureMode
        ) {
            CameraLogger.warn("Cannot restore auto exposure: camera does not support manual exposure")
            return
        }

        CameraLogger.info("Restoring auto exposure")
        intent.exposureTimeMs = null
        intent.iso = null
        enqueue(mapOf("exposureMode" to "\"continuous\""), listOf("exposureTime", "iso"))
    }

    actual fun setColorTemperature(kelvin: Int) {
        val current = state.value
        if (track == null || binding == null || !current.whiteBalanceSupported || !manualWhiteBalanceMode) {
            CameraLogger.warn("Cannot set color temperature: camera does not support manual white balance")
            return
        }

        val clamped = quantize(
            kelvin.toFloat(),
            current.minColorTemperature.toFloat(),
            temperatureStep,
        ).toInt().coerceIn(current.minColorTemperature, current.maxColorTemperature)
        CameraLogger.info("Setting white balance temperature: $clamped K")
        intent.colorTemperature = clamped
        enqueue(
            mapOf(
                "whiteBalanceMode" to "\"manual\"",
                "colorTemperature" to clamped.toString(),
            )
        )
    }

    actual fun setAutoWhiteBalance() {
        val current = state.value
        if (track == null || binding == null || !current.whiteBalanceSupported || !manualWhiteBalanceMode) {
            CameraLogger.warn("Cannot restore auto white balance: camera does not support manual white balance")
            return
        }

        CameraLogger.info("Restoring auto white balance")
        intent.colorTemperature = null
        enqueue(mapOf("whiteBalanceMode" to "\"continuous\""), listOf("colorTemperature"))
    }

    actual fun release() {
        detach()
        scope.cancel()
        state.value = ExposureState.Unavailable
    }

    /** Queues constraints and starts at most one `applyConstraints` chain at a time. */
    private fun enqueue(values: Map<String, String>, clears: List<String> = emptyList()) {
        val track = track ?: return
        val binding = binding ?: return
        pendingOptions.putAll(values)
        pendingClearKeys.addAll(clears)
        pendingOptions.keys.removeAll(pendingClearKeys)
        if (applyJob?.isActive == true) return
        applyJob = scope.launch { drainPending(track, binding) }
    }

    private suspend fun drainPending(boundTrack: MediaStreamTrack, binding: TrackControlBinding) {
        while (pendingOptions.isNotEmpty() || pendingClearKeys.isNotEmpty()) {
            val batch = pendingOptions.toMap()
            pendingOptions.clear()
            val clears = pendingClearKeys.toList()
            pendingClearKeys.clear()

            val applied = binding.withConstraintLock {
                applyTrackConstraints(boundTrack, constraintValues(batch), clearKeysJson(clears))
            }
            if (this.track !== boundTrack) return
            if (!applied) {
                CameraLogger.error("Failed to apply exposure constraints: $batch")
                return
            }
        }
        refreshState(boundTrack)
    }

    private fun refreshState(boundTrack: MediaStreamTrack) {
        val latest = state.value
        val compensation = bounded(
            numericSetting(boundTrack, "exposureCompensation"),
            latest.minExposureCompensation.toDouble(),
            latest.maxExposureCompensation.toDouble(),
        )
        val time = bounded(
            numericSetting(boundTrack, "exposureTime"),
            latest.minExposureTimeMs.toDouble() * 10.0,
            latest.maxExposureTimeMs.toDouble() * 10.0,
        )
        val iso = bounded(
            numericSetting(boundTrack, "iso"),
            latest.minIso.toDouble(),
            latest.maxIso.toDouble(),
        )
        val temperature = bounded(
            numericSetting(boundTrack, "colorTemperature"),
            latest.minColorTemperature.toDouble(),
            latest.maxColorTemperature.toDouble(),
        )
        state.value = latest.copy(
            exposureCompensation = if (latest.isAvailable) compensation ?: latest.exposureCompensation else 0f,
            isManualExposure = stringSetting(boundTrack, "exposureMode") == "manual",
            exposureTimeMs = if (latest.manualExposureSupported) {
                (time ?: latest.exposureTimeMs * 10f) / 10f
            } else {
                0f
            },
            iso = if (latest.isoSupported) iso?.toInt() ?: latest.iso else 0,
            whiteBalanceMode = if (stringSetting(boundTrack, "whiteBalanceMode") == "manual") {
                WhiteBalanceMode.Manual
            } else {
                WhiteBalanceMode.Auto
            },
            colorTemperature = if (latest.whiteBalanceSupported) {
                temperature?.toInt() ?: latest.colorTemperature
            } else {
                0
            },
        )
        if (latest.isAvailable && compensation != null) intent.exposureCompensation = compensation
    }

    private fun noChange(key: String, requested: Float, current: Float): Boolean {
        if (pendingOptions[key] == requested.toString()) return true
        return key !in pendingOptions && abs(requested - current) < EXPOSURE_EPSILON
    }

    private fun detach() {
        track ?: return
        track = null
        pendingOptions.clear()
        pendingClearKeys.clear()
        binding?.release()
        binding = null
        applyJob?.cancel()
        applyJob = null
        compensationStep = 0f
        exposureTimeStep = 0f
        isoStep = 0f
        temperatureStep = 0f
        manualExposureMode = false
        manualWhiteBalanceMode = false
        state.value = ExposureState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        detach()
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

private fun stepOf(track: MediaStreamTrack, key: String): Float {
    val step = capabilityRange(track, key, "step")
    return if (step.isNaN() || step <= 0.0) 0f else step.toFloat()
}

private fun bounded(value: Double, min: Double, max: Double): Float? =
    if (value.isNaN() || min.isNaN() || max.isNaN() || max <= min) {
        null
    } else {
        value.toFloat().coerceIn(min.toFloat(), max.toFloat())
    }

private fun quantize(value: Float, min: Float, step: Float): Float {
    if (step <= 0f) return value
    return (min + ((value - min) / step).roundToInt() * step)
}
