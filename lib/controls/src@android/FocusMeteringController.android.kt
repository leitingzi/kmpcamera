import android.content.Context
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.MeteringPointFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import type.FocusMeteringPoint
import type.FocusMeteringState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class FocusMeteringController internal constructor(
    private val context: Context,
    private val intent: FocusMeteringIntentHolder,
) {
    actual val state: StateFlow<FocusMeteringState>
        field = MutableStateFlow(FocusMeteringState.Unavailable)

    private val meteringPointFactory = NormalizedMeteringPointFactory()

    private var camera: Camera? = null
    private var focusSupported: Boolean = false
    private var meteringSupported: Boolean = false
    private var aeSupported: Boolean = false
    private var awbSupported: Boolean = false

    /** Binds to the CameraX camera currently held by the preview controller. */
    fun attach(camera: Camera?) {
        if (this.camera === camera) {
            return
        }

        release()
        this.camera = camera

        if (camera == null) {
            CameraLogger.warn("Focus and metering unavailable: no bound camera")
            return
        }

        focusSupported = supports(camera, FocusMeteringAction.FLAG_AF)
        aeSupported = supports(camera, FocusMeteringAction.FLAG_AE)
        awbSupported = supports(camera, FocusMeteringAction.FLAG_AWB)
        meteringSupported = aeSupported || awbSupported

        if (!focusSupported && !meteringSupported) {
            CameraLogger.warn(
                "Focus and metering unavailable: camera does not support focus/metering points"
            )
            return
        }

        state.value = FocusMeteringState(
            focusSupported = focusSupported,
            meteringSupported = meteringSupported,
            point = null,
        )
        CameraLogger.info("Focus and metering controller attached")

        // A configuration change rebinds CameraX with focus/metering reset; replay the user's choice.
        intent.point?.let { point ->
            focusAndMeterAt(point.x, point.y)
        }
    }

    actual fun focusAndMeterAt(x: Float, y: Float) {
        val camera = camera
        val current = state.value
        if (camera == null || !current.isAvailable) {
            CameraLogger.warn("Cannot focus and meter: camera does not support focus/metering points")
            return
        }

        val normalizedX = if (x.isNaN()) 0.5f else x.coerceIn(0f, 1f)
        val normalizedY = if (y.isNaN()) 0.5f else y.coerceIn(0f, 1f)
        val (sensorX, sensorY) = toSensorPoint(camera, normalizedX, normalizedY)
        val point = meteringPointFactory.createPoint(sensorX, sensorY)

        var flags = 0
        if (focusSupported) flags = flags or FocusMeteringAction.FLAG_AF
        if (aeSupported) flags = flags or FocusMeteringAction.FLAG_AE
        if (awbSupported) flags = flags or FocusMeteringAction.FLAG_AWB
        if (flags == 0) {
            CameraLogger.warn("Cannot focus and meter: no supported focus/metering mode")
            return
        }

        val requested = FocusMeteringPoint(normalizedX, normalizedY)
        CameraLogger.info(
            "Setting focus and metering point: ($normalizedX, $normalizedY), flags=$flags"
        )

        try {
            val action = FocusMeteringAction.Builder(point, flags).build()
            val future = camera.cameraControl.startFocusAndMetering(action)
            intent.point = requested
            state.value = current.copy(point = requested)
            val listener: Runnable = {
                try {
                    val result = future.get()
                    if (this.camera === camera) {
                        if (result.isFocusSuccessful) {
                            CameraLogger.info("Focus and metering completed")
                        } else {
                            CameraLogger.warn("Focus and metering completed without focus lock")
                        }
                    }
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to focus and meter: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to focus and meter: ${throwable.message}", throwable)
        }
    }

    actual fun resetFocusAndMetering() {
        intent.point = null

        val camera = camera
        val current = state.value
        if (camera == null || !current.isAvailable) {
            CameraLogger.warn("Cannot reset focus and metering: camera does not support focus/metering points")
            return
        }

        CameraLogger.info("Resetting focus and metering")
        state.value = current.copy(point = null)

        try {
            val future = camera.cameraControl.cancelFocusAndMetering()
            val listener: Runnable = {
                try {
                    future.get()
                } catch (throwable: Throwable) {
                    CameraLogger.error("Failed to reset focus and metering: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to reset focus and metering: ${throwable.message}", throwable)
        }
    }

    actual fun release() {
        camera = null
        focusSupported = false
        meteringSupported = false
        aeSupported = false
        awbSupported = false
        state.value = FocusMeteringState.Unavailable
    }

    private fun supports(camera: Camera, flag: Int): Boolean = runCatching {
        val point = meteringPointFactory.createPoint(0.5f, 0.5f)
        val action = FocusMeteringAction.Builder(point, flag).build()
        camera.cameraInfo.isFocusMeteringSupported(action)
    }.getOrDefault(false)

    /**
     * Converts a point normalized to the displayed preview into CameraX's normalized sensor
     * coordinate system, which is unrotated relative to the active display orientation.
     */
    private fun toSensorPoint(camera: Camera, x: Float, y: Float): Pair<Float, Float> {
        val rotation = camera.cameraInfo.getSensorRotationDegrees(currentDisplayRotation())
        return when (rotation) {
            90 -> y to (1f - x)
            180 -> (1f - x) to (1f - y)
            270 -> (1f - y) to x
            else -> x to y
        }
    }

    private fun currentDisplayRotation(): Int {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        return display?.rotation ?: Surface.ROTATION_0
    }

    /** CameraX expects points normalized in [0..1] in the unrotated sensor coordinate space. */
    private class NormalizedMeteringPointFactory : MeteringPointFactory() {
        override fun convertPoint(x: Float, y: Float): PointF =
            PointF(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    }
}

@Composable
internal actual fun rememberPlatformFocusMeteringController(
    previewController: CameraPreviewController,
    intent: FocusMeteringIntentHolder,
): FocusMeteringController {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { FocusMeteringController(context, intent) }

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
