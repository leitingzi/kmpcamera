import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import log.CameraLogger
import types.CameraLens
import types.CameraPreviewState

class CameraPreviewViewModel : ViewModel() {

    val state: StateFlow<CameraPreviewState>
        field = MutableStateFlow<CameraPreviewState>(CameraPreviewState.Idle)

    val lens: StateFlow<CameraLens>
        field = MutableStateFlow(CameraLens.BACK)

    private var controller: CameraPreviewController? = null
    private var previewJob: Job? = null
    private val controllerLock = Mutex()

    internal fun attach(controller: CameraPreviewController) {
        if (this.controller === controller) {
            CameraLogger.debug("Controller already attached")
            return
        }

        CameraLogger.debug("Attaching controller")

        stop()
        this.controller = controller

        CameraLogger.info("Controller attached")
    }

    internal fun detach(controller: CameraPreviewController) {
        if (this.controller !== controller) {
            CameraLogger.warn("Ignoring detach: controller mismatch")
            return
        }

        CameraLogger.debug("Detaching controller")

        stop()
        this.controller = null

        CameraLogger.info("Controller detached")
    }

    fun start() {
        if (controller == null) {
            CameraLogger.warn("Cannot start preview: controller is null")
            return
        }

        if (previewJob?.isActive == true) {
            CameraLogger.debug("Preview is already running")
            return
        }

        CameraLogger.info("Starting preview, lens=${lens.value}")

        previewJob = viewModelScope.launch {
            controllerLock.withLock {
                val activeController = this@CameraPreviewViewModel.controller ?: run {
                    CameraLogger.warn("Preview start cancelled: controller is null")
                    return@withLock
                }

                state.value = CameraPreviewState.Starting

                CameraLogger.debug("Preview state: Starting")

                try {
                    activeController.start(lens.value)
                    state.value = CameraPreviewState.Active
                    CameraLogger.info("Preview started, lens=${lens.value}")

                    awaitCancellation()
                } catch (e: CancellationException) {
                    CameraLogger.debug("Preview coroutine cancelled")
                    throw e
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        ensureActive()
                    }
                    CameraLogger.error("Preview start failed: ${t.message}", throwable = t)

                    state.value = CameraPreviewState.Failed(t.message ?: "Camera unavailable")
                } finally {
                    CameraLogger.debug("Stopping camera controller")

                    try {
                        activeController.stop()
                    } catch (t: Throwable) {
                        CameraLogger.error("Failed to stop camera controller", throwable = t)
                    }

                    if (state.value !is CameraPreviewState.Failed) {
                        state.value = CameraPreviewState.Idle
                        CameraLogger.debug("Preview state: Idle")
                    }

                    CameraLogger.info("Preview stopped")
                }
            }
        }
    }

    fun stop() {
        if (previewJob == null) {
            CameraLogger.debug("Preview is not running")
            return
        }

        CameraLogger.info("Stopping preview")

        previewJob?.cancel()
        previewJob = null
    }

    fun setLens(lens: CameraLens) {
        val previousLens = this.lens.value
        if (previousLens == lens) {
            CameraLogger.debug("Lens unchanged: $lens")
            return
        }

        this.lens.value = lens
        CameraLogger.info("Switching lens: $previousLens -> $lens")

        val wasRunning = previewJob?.isActive == true
        if (wasRunning) {
            stop()
            start()
        }
    }

    override fun onCleared() {
        CameraLogger.info("CameraPreviewViewModel cleared")

        stop()
        controller = null

        super.onCleared()
    }
}
