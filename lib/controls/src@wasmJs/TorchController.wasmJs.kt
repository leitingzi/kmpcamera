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
import kotlin.js.JsArray
import kotlin.js.JsBoolean
import kotlin.js.definedExternally
import kotlin.js.toBoolean
import kotlin.js.unsafeCast
import org.w3c.dom.mediacapture.MediaStreamTrack
import type.TorchState
import kotlin.coroutines.resume

/**
 * Browser torch is driven by the MediaStream Image Capture `torch` track constraint
 * (`MediaStreamTrack.getCapabilities()` / `applyConstraints()`). Support depends on the
 * browser and camera; when `torch` is not controllable the state stays
 * [type.TorchState.Unavailable].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class TorchController internal constructor(private val intent: TorchIntentHolder) {
    actual val state: StateFlow<TorchState>
        field = MutableStateFlow(TorchState.Unavailable)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var track: MediaStreamTrack? = null
    private var applyJob: Job? = null

    /** Binds to the video track currently used by the preview session. */
    fun attach(track: MediaStreamTrack?) {
        if (this.track === track) return

        detach()

        if (track == null) {
            CameraLogger.warn("Torch unavailable: no bound camera")
            return
        }

        if (!hasControllableTorch(track)) {
            CameraLogger.warn("Torch unavailable: camera does not support torch")
            return
        }

        this.track = track
        state.value = if (torchSetting(track) == true) TorchState.On else TorchState.Off
        CameraLogger.info("Torch controller attached")

        track.onended = { onTrackEnded(track) }

        // The camera resets its torch when it restarts; replay the user's choice.
        if (intent.enabled && state.value == TorchState.Off) {
            setTorch(true)
        }
    }

    actual fun setTorch(enabled: Boolean) {
        val track = track
        if (track == null || state.value == TorchState.Unavailable) {
            CameraLogger.warn("Cannot set torch: flash unit unavailable")
            return
        }

        CameraLogger.info("Setting torch: $enabled")

        applyJob?.cancel()
        applyJob = scope.launch {
            val applied = applyTorch(track, enabled)
            if (!applied) {
                CameraLogger.error("Failed to set torch: device rejected the request")
                return@launch
            }
            if (this@TorchController.track !== track) return@launch

            val actual = torchSetting(track) ?: enabled
            intent.enabled = actual
            state.value = if (actual) TorchState.On else TorchState.Off
        }
    }

    actual fun release() {
        detach()
        scope.cancel()
        state.value = TorchState.Unavailable
    }

    private fun detach() {
        val bound = track ?: return
        track = null
        bound.onended = null
        applyJob?.cancel()
        applyJob = null
        state.value = TorchState.Unavailable
    }

    private fun onTrackEnded(ended: MediaStreamTrack) {
        if (track !== ended) return
        track = null
        ended.onended = null
        applyJob?.cancel()
        applyJob = null
        state.value = TorchState.Unavailable
        CameraLogger.warn("Torch unavailable: video track ended")
    }
}

@Composable
internal actual fun rememberPlatformTorchController(
    previewController: CameraPreviewController,
    intent: TorchIntentHolder,
): TorchController {
    val controller = remember { TorchController(intent) }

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

private external interface TorchCapabilities : JsAny {
    val torch: JsAny?
        get() = definedExternally
}

private external interface TorchSettings : JsAny {
    val torch: Boolean?
        get() = definedExternally
}

private fun hasControllableTorch(track: MediaStreamTrack): Boolean {
    val torch = track.getCapabilities().unsafeCast<TorchCapabilities>().torch ?: return false
    if (torch is JsArray<*>) {
        val values = torch.unsafeCast<JsArray<JsAny?>>()
        var hasOn = false
        var hasOff = false
        for (index in 0 until values.length) {
            val value = values[index]
            if (value !is JsBoolean) continue
            if (value.toBoolean()) hasOn = true else hasOff = true
        }
        return hasOn && hasOff
    }
    return torch is JsBoolean && torch.toBoolean()
}

private fun torchSetting(track: MediaStreamTrack): Boolean? =
    track.getSettings().unsafeCast<TorchSettings>().torch

private suspend fun applyTorch(track: MediaStreamTrack, enabled: Boolean): Boolean {
    val promise = try {
        track.applyConstraints(track.constraintsWithTorch(enabled))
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
