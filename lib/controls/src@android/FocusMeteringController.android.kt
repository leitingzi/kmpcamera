import android.content.Context
import android.graphics.PointF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CameraControlCamera2Interop
import androidx.camera.camera2.interop.cameraCharacteristics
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

    /** Diopters at the closest focus; `0f` when manual focus is unavailable. */
    private var minFocusDiopter: Float = 0f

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

        // CameraX has no manual focus API; Camera2Interop exposes LENS_FOCUS_DISTANCE (1/metre).
        val characteristics = runCatching { camera.cameraInfo.cameraCharacteristics }.getOrNull()
        minFocusDiopter = runCatching {
            val diopters = characteristics?.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)
            val afModes = characteristics?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            if (diopters != null && diopters > 0f &&
                afModes?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true
            ) {
                diopters
            } else {
                0f
            }
        }.getOrDefault(0f)
        val manualFocusSupported = minFocusDiopter > 0f

        if (!focusSupported && !meteringSupported && !manualFocusSupported) {
            CameraLogger.warn(
                "Focus and metering unavailable: camera does not support focus/metering points"
            )
            return
        }

        state.value = FocusMeteringState(
            focusSupported = focusSupported,
            meteringSupported = meteringSupported,
            point = null,
            manualFocusSupported = manualFocusSupported,
            minFocusDistance = if (minFocusDiopter > 0f) 1f / minFocusDiopter else 0f,
        )
        CameraLogger.info("Focus and metering controller attached")

        // A configuration change rebinds CameraX with focus/metering reset; replay the user's choice.
        intent.point?.let { point ->
            focusAndMeterAt(point.x, point.y)
        }
        intent.linearFocus?.let { linearFocus ->
            setLinearManualFocus(linearFocus)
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
        val [sensorX, sensorY] = toSensorPoint(camera, normalizedX, normalizedY)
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

    actual fun setLinearManualFocus(linearFocus: Float) {
        val camera = camera
        val current = state.value
        if (camera == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot set manual focus: camera does not support a manual lens position")
            return
        }

        // LENS_FOCUS_DISTANCE is in diopters: minFocusDiopter = closest, 0 = infinity.
        val clamped = if (linearFocus.isNaN()) 1f else linearFocus.coerceIn(0f, 1f)
        val diopters = minFocusDiopter * (1f - clamped)
        CameraLogger.info("Setting manual focus: $clamped (diopters=$diopters)")
        intent.linearFocus = clamped
        state.value = current.copy(isManualFocus = true, linearFocus = clamped)

        applyCamera2Options {
            setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
        }
    }

    actual fun resetManualFocus() {
        intent.linearFocus = null

        val current = state.value
        if (camera == null || !current.manualFocusSupported) {
            CameraLogger.warn("Cannot reset manual focus: camera does not support a manual lens position")
            return
        }

        CameraLogger.info("Resetting manual focus")
        state.value = current.copy(isManualFocus = false, linearFocus = 1f)
        applyCamera2Options {
            clearCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE)
            clearCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE)
        }
    }

    actual fun release() {
        camera = null
        focusSupported = false
        meteringSupported = false
        aeSupported = false
        awbSupported = false
        minFocusDiopter = 0f
        state.value = FocusMeteringState.Unavailable
    }

    /** Applies incremental Camera2 request options; unlike the old interop API this does not drop other keys. */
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
                    CameraLogger.error("Failed to apply focus request options: ${throwable.message}", throwable)
                }
            }
            future.addListener(listener, ContextCompat.getMainExecutor(context))
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to apply focus request options: ${throwable.message}", throwable)
        }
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
