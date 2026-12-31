import android.content.Context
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
            CameraLogger.warn("Exposure unavailable: camera does not support exposure compensation")
            state.value = ExposureState.Unavailable
            return
        }

        val range = exposureState.exposureCompensationRange
        val compensationStep = exposureState.exposureCompensationStep.toFloat()
        if (compensationStep <= 0f || range.upper <= range.lower) {
            CameraLogger.warn("Exposure unavailable: camera does not support exposure compensation")
            state.value = ExposureState.Unavailable
            return
        }

        step = compensationStep
        minIndex = range.lower
        maxIndex = range.upper
        state.value = buildState(exposureState.exposureCompensationIndex)
        CameraLogger.info("Exposure controller attached")

        // A configuration change rebinds CameraX with exposure reset; replay the user's choice.
        intent.exposureCompensation?.let { ev ->
            setExposureCompensation(ev)
        }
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

    actual fun release() {
        camera = null
        step = 0f
        minIndex = 0
        maxIndex = 0
        state.value = ExposureState.Unavailable
    }

    private fun buildState(index: Int): ExposureState =
        ExposureState(
            exposureCompensation = index * step,
            minExposureCompensation = minIndex * step,
            maxExposureCompensation = maxIndex * step,
        )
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
