@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.AVFoundation.*
import type.ZoomState

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class ZoomController internal constructor(private val intent: ZoomIntentHolder) {
    actual val state: StateFlow<ZoomState>
        field = MutableStateFlow(ZoomState.Unavailable)

    private var device: AVCaptureDevice? = null

    /** Binds to the AVCaptureDevice currently used by the preview session. */
    fun attach(device: AVCaptureDevice?) {
        this.device = device

        state.value = if (device == null) {
            ZoomState.Unavailable
        } else {
            val min = device.minAvailableVideoZoomFactor.toFloat()
            val max = device.maxAvailableVideoZoomFactor.toFloat()
            if (max > min) {
                ZoomState(
                    zoomRatio = device.videoZoomFactor.toFloat().coerceIn(min, max),
                    minZoomRatio = min,
                    maxZoomRatio = max,
                )
            } else {
                ZoomState.Unavailable
            }
        }

        if (state.value.isAvailable) {
            CameraLogger.info("Zoom controller attached")
        } else {
            CameraLogger.warn("Zoom unavailable: device does not support zoom")
        }

        // A configuration change rebuilds the session with the zoom reset; replay the user's choice.
        intent.zoomRatio?.let { ratio ->
            setZoomRatio(ratio)
        }
    }

    actual fun setZoomRatio(ratio: Float) {
        val device = device
        val current = state.value
        if (device == null || !current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: device does not support zoom")
            return
        }

        val clamped = ratio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        if (!device.lockForConfiguration(null)) {
            CameraLogger.warn("Cannot set zoom: failed to lock device for configuration")
            return
        }

        CameraLogger.info("Setting zoom ratio: $clamped")

        try {
            device.videoZoomFactor = clamped.toDouble()
            intent.zoomRatio = clamped
            state.value = current.copy(zoomRatio = clamped)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to set zoom ratio: ${throwable.message}", throwable)
        } finally {
            device.unlockForConfiguration()
        }
    }

    actual fun setLinearZoom(linearZoom: Float) {
        val current = state.value
        if (!current.isAvailable) {
            CameraLogger.warn("Cannot set zoom: device does not support zoom")
            return
        }

        val clamped = linearZoom.coerceIn(0f, 1f)
        val ratio = current.minZoomRatio + clamped * (current.maxZoomRatio - current.minZoomRatio)
        setZoomRatio(ratio)
    }

    actual fun release() {
        device = null
        state.value = ZoomState.Unavailable
    }
}

@Composable
internal actual fun rememberPlatformZoomController(
    previewController: CameraPreviewController,
    intent: ZoomIntentHolder,
): ZoomController {
    val controller = remember { ZoomController(intent) }

    LaunchedEffect(previewController, controller) {
        previewController.devices.collect { device ->
            controller.attach(device)
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    return controller
}
