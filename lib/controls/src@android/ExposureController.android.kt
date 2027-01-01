import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.RggbChannelVector
import android.util.Range
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CameraControlCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.core.Camera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.ExposureState
import type.WhiteBalanceMode
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ExposureController internal constructor(
    private val context: Context,
    private val intent: ExposureIntentHolder,
) {
    actual val state: StateFlow<ExposureState>
        field = MutableStateFlow(ExposureState.Unavailable)

    private var camera: Camera? = null
    private var step: Float = 0f
    private var minIndex: Int = 0
    private var maxIndex: Int = 0

    /** Binds to the CameraX camera currently held by the preview controller. */
    fun attach(camera: Camera?) {
        if (this.camera === camera) {
            return
        }

        release()
        this.camera = camera

        if (camera == null) {
            CameraLogger.warn("Exposure unavailable: no bound camera")
            state.value = ExposureState.Unavailable
            return
        }

        val exposureState = camera.cameraInfo.exposureState
        if (!exposureState.isExposureCompensationSupported) {
            // Manual exposure / ISO / white balance can still work through Camera2Interop.
            state.value = ExposureState.Unavailable
        } else {
            val range = exposureState.exposureCompensationRange
            val compensationStep = exposureState.exposureCompensationStep.toFloat()
            if (compensationStep <= 0f || range.upper <= range.lower) {
                state.value = ExposureState.Unavailable
            } else {
                step = compensationStep
                minIndex = range.lower
                maxIndex = range.upper
                state.value = buildState(exposureState.exposureCompensationIndex)
            }
        }

        val capabilities = camera2Capabilities(camera)
        state.value = state.value.copy(
            minExposureTimeMs = capabilities.exposureTimeRange?.let { it.lower / 1_000_000f } ?: 0f,
            maxExposureTimeMs = capabilities.exposureTimeRange?.let { it.upper / 1_000_000f } ?: 0f,
            exposureTimeMs = capabilities.exposureTimeRange?.let {
                (it.lower + it.upper) / 2_000_000f
            } ?: 0f,
            minIso = capabilities.isoRange?.lower ?: 0,
            maxIso = capabilities.isoRange?.upper ?: 0,
            iso = capabilities.isoRange?.let { (it.lower + it.upper) / 2 } ?: 0,
            minColorTemperature = if (capabilities.manualWhiteBalance) MIN_COLOR_TEMPERATURE else 0,
            maxColorTemperature = if (capabilities.manualWhiteBalance) MAX_COLOR_TEMPERATURE else 0,
            colorTemperature = if (capabilities.manualWhiteBalance) DEFAULT_COLOR_TEMPERATURE else 0,
        )
        CameraLogger.info("Exposure controller attached")

        // A configuration change rebinds CameraX with exposure reset; replay the user's choice.
        intent.exposureCompensation?.let { ev -> setExposureCompensation(ev) }
        intent.exposureTimeMs?.let { ms -> setExposureTime(ms) }
        intent.iso?.let { iso -> setIso(iso) }
        intent.colorTemperature?.let { kelvin -> setColorTemperature(kelvin) }
    }

    actual fun setExposureCompensation(ev: Float) {
        val camera = camera
        val current = state.value
        if (camera == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set exposure compensation: camera does not support exposure compensation")
            return
        }

        val clamped = if (ev.isNaN()) {
            0f
        } else {
            ev.coerceIn(current.minExposureCompensation, current.maxExposureCompensation)
        }
        val appliedStep = step
        val index = (clamped / appliedStep).roundToInt().coerceIn(minIndex, maxIndex)
        val applied = index * appliedStep
        CameraLogger.info("Setting exposure compensation: $applied (index=$index)")
        intent.exposureCompensation = applied

        try {
            val future = camera.cameraControl.setExposureCompensationIndex(index)
            val listener: Runnable = {
                try {
                    val actualIndex = future.get()
                    if (this.camera === camera) {
                        val latest = state.value
                        if (latest.isAvailable) {
                            val actual = actualIndex * appliedStep
                            intent.exposureCompensation = actual
                            state.value = latest.copy(exposureCompensation = actual)
                        }
                    }
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to set exposure compensation: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set exposure compensation: ${throwable.message}", throwable)
        }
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
        if (camera == null || !current.manualExposureSupported) {
            CameraLogger.warn("Cannot set exposure time: camera does not support manual exposure")
            return
        }

        val clamped = if (timeMs.isNaN()) {
            current.minExposureTimeMs
        } else {
            timeMs.coerceIn(current.minExposureTimeMs, current.maxExposureTimeMs)
        }
        val nanos = (clamped * 1_000_000.0).toLong().coerceAtLeast(1L)
        CameraLogger.info("Setting exposure time: $clamped ms")
        intent.exposureTimeMs = clamped
        state.value = current.copy(isManualExposure = true, exposureTimeMs = clamped)

        applyCamera2Options {
            setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, nanos)
            // Without an explicit sensitivity the sensor can go black once AE is off.
            if (current.isoSupported) {
                setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, current.iso)
            }
        }
    }

    actual fun setIso(iso: Int) {
        val current = state.value
        if (camera == null || !current.isoSupported) {
            CameraLogger.warn("Cannot set ISO: camera does not support manual sensitivity")
            return
        }

        val clamped = iso.coerceIn(current.minIso, current.maxIso)
        val nanos = (current.exposureTimeMs * 1_000_000.0).toLong().coerceAtLeast(1L)
        CameraLogger.info("Setting ISO: $clamped")
        intent.iso = clamped
        state.value = current.copy(isManualExposure = true, iso = clamped)

        applyCamera2Options {
            setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, clamped)
            if (current.manualExposureSupported) {
                setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, nanos)
            }
        }
    }

    actual fun setAutoExposure() {
        val current = state.value
        if (camera == null || (!current.manualExposureSupported && !current.isoSupported)) {
            CameraLogger.warn("Cannot restore auto exposure: camera does not support manual exposure")
            return
        }

        CameraLogger.info("Restoring auto exposure")
        intent.exposureTimeMs = null
        intent.iso = null
        state.value = current.copy(isManualExposure = false)
        applyCamera2Options {
            clearCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE)
            clearCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME)
            clearCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY)
        }
    }

    actual fun setColorTemperature(kelvin: Int) {
        val current = state.value
        if (camera == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot set color temperature: camera does not support manual white balance")
            return
        }

        val clamped = kelvin.coerceIn(current.minColorTemperature, current.maxColorTemperature)
        val gains = gainsForTemperature(clamped)
        CameraLogger.info("Setting white balance temperature: $clamped K")
        intent.colorTemperature = clamped
        state.value = current.copy(
            whiteBalanceMode = WhiteBalanceMode.Manual,
            colorTemperature = clamped,
        )

        // Camera2 has no Kelvin setting: COLOR_CORRECTION_GAINS are RGB gains derived from an
        // approximate Planckian locus, so this is an approximation, not a calibrated temperature.
        applyCamera2Options {
            setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            setCaptureRequestOption(
                CaptureRequest.COLOR_CORRECTION_MODE,
                CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX,
            )
            setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS, gains)
        }
    }

    actual fun setAutoWhiteBalance() {
        val current = state.value
        if (camera == null || !current.whiteBalanceSupported) {
            CameraLogger.warn("Cannot restore auto white balance: camera does not support manual white balance")
            return
        }

        CameraLogger.info("Restoring auto white balance")
        intent.colorTemperature = null
        state.value = current.copy(whiteBalanceMode = WhiteBalanceMode.Auto)
        applyCamera2Options {
            clearCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE)
            clearCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_MODE)
            clearCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS)
        }
    }

    actual fun release() {
        camera = null
        step = 0f
        minIndex = 0
        maxIndex = 0
        state.value = ExposureState.Unavailable
    }

    /** Applies incremental Camera2 request options, preserving keys set by other controllers. */
    private fun applyCamera2Options(block: CameraControlCamera2Interop.() -> Unit) {
        val camera = camera ?: return
        try {
            val future = camera.cameraControl.applyInteropAsync(
                Camera2Interop.forCameraControl { interop -> block(interop) }
            )
            val listener: Runnable = {
                try {
                    future.get()
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to apply exposure request options: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to apply exposure request options: ${throwable.message}", throwable)
        }
    }

    private fun buildState(index: Int): ExposureState =
        ExposureState(
            exposureCompensation = index * step,
            minExposureCompensation = minIndex * step,
            maxExposureCompensation = maxIndex * step,
        )

    private data class Capabilities(
        val exposureTimeRange: Range<Long>?,
        val isoRange: Range<Int>?,
        val manualWhiteBalance: Boolean,
    )

    private fun camera2Capabilities(camera: Camera): Capabilities = runCatching {
        val characteristics = camera.cameraInfo.cameraCharacteristics
        val available = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val manualSensor = available?.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) == true
        val aeModes = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
        val manualExposure = manualSensor &&
            aeModes?.contains(CameraMetadata.CONTROL_AE_MODE_OFF) == true
        val awbModes = characteristics.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
        Capabilities(
            exposureTimeRange = if (manualExposure) {
                characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                    ?.takeIf { it.upper > it.lower }
            } else {
                null
            },
            isoRange = if (manualExposure) {
                characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    ?.takeIf { it.upper > it.lower }
            } else {
                null
            },
            manualWhiteBalance = manualSensor &&
                awbModes?.contains(CameraMetadata.CONTROL_AWB_MODE_OFF) == true,
        )
    }.getOrDefault(Capabilities(null, null, false))

    companion object {
        // Camera2 exposes WB as RGB gains rather than Kelvin; this is a practical UI range.
        private const val MIN_COLOR_TEMPERATURE = 2000
        private const val MAX_COLOR_TEMPERATURE = 10000
        private const val DEFAULT_COLOR_TEMPERATURE = 6500
    }
}

/** Approximate blackbody RGB (0..1) for a color temperature in Kelvin. */
private fun blackbodyRgb(kelvin: Int): Triple<Float, Float, Float> {
    val t = (kelvin / 100.0).coerceIn(10.0, 400.0)
    val red = if (t <= 66.0) 1.0 else 1.29293618606 * (t - 60.0).pow(-0.1332047592)
    val green = if (t <= 66.0) {
        0.39008157877 * ln(t) - 0.63184144378
    } else {
        1.1298908609 * (t - 60.0).pow(-0.0755148492)
    }
    val blue = when {
        t >= 66.0 -> 1.0
        t <= 19.0 -> 0.0
        else -> 0.54320678911 * ln(t - 10.0) - 1.19625408914
    }
    return Triple(
        red.coerceIn(0.0, 1.0).toFloat(),
        green.coerceIn(0.0, 1.0).toFloat(),
        blue.coerceIn(0.0, 1.0).toFloat(),
    )
}

/** Converts a color temperature into device RGB white balance gains, normalized to the lowest channel. */
private fun gainsForTemperature(kelvin: Int): RggbChannelVector {
    val (red, green, blue) = blackbodyRgb(kelvin)
    val brightest = maxOf(red, green, blue).coerceAtLeast(0.05f)
    val gains = listOf(
        brightest / red.coerceAtLeast(0.05f),
        brightest / green.coerceAtLeast(0.05f),
        brightest / blue.coerceAtLeast(0.05f),
    )
    val minimum = gains.min()
    val normalized = gains.map { (it / minimum).coerceIn(1f, 4f) }
    return RggbChannelVector(normalized[0], normalized[1], normalized[1], normalized[2])
}

@Composable
internal actual fun rememberPlatformExposureController(
    previewController: CameraPreviewController,
    intent: ExposureIntentHolder,
): ExposureController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { ExposureController(context, intent) }

    LaunchedEffect(previewController, controller) {
        previewController.camera.collect { camera ->
            controller.attach(camera)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
