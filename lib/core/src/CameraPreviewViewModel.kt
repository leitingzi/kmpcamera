import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CameraPreviewViewModel : ViewModel() {

    private val _state = MutableStateFlow<CameraPreviewState>(CameraPreviewState.Idle)
    val state: StateFlow<CameraPreviewState> = _state.asStateFlow()

    private val _lens = MutableStateFlow(CameraLens.BACK)
    val lens: StateFlow<CameraLens> = _lens.asStateFlow()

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
                _state.value = CameraPreviewState.Starting
                try {
                    activeController.start(_lens.value)
                    _state.value = CameraPreviewState.Active
                    awaitCancellation()
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    _state.value = CameraPreviewState.Failed(t.message ?: "Camera unavailable")
                } finally {
                    activeController.stop()
                    if (_state.value !is CameraPreviewState.Failed) {
                        _state.value = CameraPreviewState.Idle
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
        if (_lens.value == lens) return
        val wasRunning = previewJob?.isActive == true
        _lens.value = lens
        if (wasRunning) {
            stop()
            start()
        }
    }

    fun switchLens() {
        setLens(if (_lens.value == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK)
    }

    override fun onCleared() {
        stop()
        controller = null
        super.onCleared()
    }
}
