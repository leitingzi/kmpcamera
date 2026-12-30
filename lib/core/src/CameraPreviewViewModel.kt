import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
        if (this.controller === controller) return
        stop()
        this.controller = controller
    }

    internal fun detach(controller: CameraPreviewController) {
        if (this.controller !== controller) return
        stop()
        this.controller = null
    }

    fun start() {
        if (controller == null || previewJob?.isActive == true) return

        previewJob = viewModelScope.launch {
            controllerLock.withLock {
                val activeController = this@CameraPreviewViewModel.controller ?: return@withLock
                state.value = CameraPreviewState.Starting
                try {
                    activeController.start(lens.value)
                    state.value = CameraPreviewState.Active
                    awaitCancellation()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        ensureActive()
                    }
                    state.value = CameraPreviewState.Failed(t.message ?: "Camera unavailable")
                } finally {
                    activeController.stop()
                    if (state.value !is CameraPreviewState.Failed) {
                        state.value = CameraPreviewState.Idle
                    }
                }
            }
        }
    }

    fun stop() {
        previewJob?.cancel()
        previewJob = null
    }

    fun setLens(lens: CameraLens) {
        if (this.lens.value == lens) return
        val wasRunning = previewJob?.isActive == true
        this.lens.value = lens
        if (wasRunning) {
            stop()
            start()
        }
    }

    fun switchLens() {
        setLens(if (lens.value == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK)
    }

    override fun onCleared() {
        stop()
        controller = null
        super.onCleared()
    }
}
