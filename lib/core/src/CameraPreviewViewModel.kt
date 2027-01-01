import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraPreviewState
import types.CameraStartConfig
import types.CameraState
import types.PreviewResolution

class CameraPreviewViewModel(
    initialConfig: CameraStartConfig = CameraStartConfig(),
): ViewModel() {

    val state: StateFlow<CameraState>
        field = MutableStateFlow(
            value = CameraState(
                lens = initialConfig.lens,
                previewResolution = initialConfig.previewResolution,
                mirrorPreview = initialConfig.mirrorPreview,
                cameraId = initialConfig.cameraId,
            )
        )

    private var controller: CameraPreviewController? = null
    private var previewJob: Job? = null
    private val controllerLock = Mutex()

    private var startConfig: CameraStartConfig = initialConfig

    /** User's intent, kept across configuration changes while the controller is rebound. */
    private var previewRequested = true

    internal fun attach(controller: CameraPreviewController) {
        if (this.controller === controller) {
            CameraLogger.debug("Controller already attached")
            return
        }

        CameraLogger.debug("Attaching controller")

        stopInternal()

        this.controller = controller

        CameraLogger.info("Controller attached")

        if (previewRequested) {
            start()
        }
    }

    internal fun detach(controller: CameraPreviewController) {
        if (this.controller !== controller) {
            CameraLogger.warn("Ignoring detach: controller mismatch")
            return
        }

        CameraLogger.debug("Detaching controller")

        stopInternal()

        this.controller = null

        CameraLogger.info("Controller detached")
    }

    fun setStartConfig(startConfig: CameraStartConfig) {
        if (this.startConfig == startConfig) {
            CameraLogger.debug("Start config unchanged")
            return
        }

        val previousConfig = this.startConfig
        this.startConfig = startConfig

        updateState {
            copy(
                lens = startConfig.lens,
                previewResolution = startConfig.previewResolution,
                mirrorPreview = startConfig.mirrorPreview,
                cameraId = startConfig.cameraId,
            )
        }

        CameraLogger.info("Start config updated: $startConfig")

        val requiresRestart = previousConfig.lens != startConfig.lens ||
            previousConfig.previewFps != startConfig.previewFps ||
            previousConfig.previewResolution != startConfig.previewResolution ||
            previousConfig.cameraId != startConfig.cameraId

        if (requiresRestart && previewJob?.isActive == true) {
            stopInternal()
            start()
        }
    }

    fun start() {
        previewRequested = true

        if (controller == null) {
            CameraLogger.warn("Cannot start preview: controller is null")
            return
        }

        if (previewJob?.isActive == true) {
            CameraLogger.debug("Preview is already running")
            return
        }

        val config = startConfig

        updateState {
            copy(
                lens = config.lens,
                previewResolution = config.previewResolution,
                mirrorPreview = config.mirrorPreview,
                cameraId = config.cameraId,
            )
        }

        CameraLogger.info("Starting preview, lens=${state.value.lens}, resolution=${state.value.previewResolution}")

        previewJob = viewModelScope.launch {
            controllerLock.withLock {
                val activeController = this@CameraPreviewViewModel.controller ?: run {
                    CameraLogger.warn("Preview start cancelled: controller is null")
                    return@withLock
                }

                updateState {
                    copy(previewState = CameraPreviewState.Starting)
                }

                CameraLogger.debug("Preview state: Starting")

                try {
                    activeController.start(config)

                    updateState {
                        copy(previewState = CameraPreviewState.Active)
                    }

                    CameraLogger.info("Preview started, lens=${state.value.lens}, resolution=${state.value.previewResolution}")

                    awaitCancellation()
                } catch (e: CancellationException) {
                    CameraLogger.debug("Preview coroutine cancelled")
                    throw e
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        ensureActive()
                    }
                    CameraLogger.error("Preview start failed: ${t.message}", throwable = t)

                    updateState {
                        copy(previewState = CameraPreviewState.Failed(t.message ?: "Camera unavailable"))
                    }
                } finally {
                    CameraLogger.debug("Stopping camera controller")

                    try {
                        activeController.stop()
                    } catch (throwable: Throwable) {
                        CameraLogger.error("Failed to stop camera controller", throwable = throwable)
                    }

                    if (state.value.previewState !is CameraPreviewState.Failed) {
                        updateState {
                            copy(previewState = CameraPreviewState.Idle)
                        }

                        CameraLogger.debug("Preview state: Idle")
                    }

                    CameraLogger.info("Preview stopped")
                }
            }
        }
    }

    fun stop() {
        previewRequested = false
        stopInternal()
    }

    /** Releases the running controller without changing the user's [previewRequested] intent. */
    private fun stopInternal() {
        if (previewJob == null) {
            CameraLogger.debug("Preview is not running")
            return
        }

        CameraLogger.info("Stopping preview")

        previewJob?.cancel()
        previewJob = null
    }

    /** Selects a camera by lens, clearing any specific [CameraStartConfig.cameraId] selection. */
    fun setLens(lens: CameraLens) {
        if (state.value.lens == lens && startConfig.cameraId == null) {
            CameraLogger.debug("Lens unchanged: $lens")
            return
        }

        CameraLogger.info("Switching lens: ${state.value.lens} -> $lens")
        applyCameraSelection(startConfig.copy(lens = lens, cameraId = null))
    }

    /** Selects a specific enumerated camera, keeping its lens hint for facing-dependent behavior. */
    fun setCamera(device: CameraDeviceInfo) {
        applyCameraSelection(
            startConfig.copy(
                cameraId = device.id,
                lens = device.lens ?: startConfig.lens,
            )
        )
    }

    /** Selects a camera by platform ID, or clears the selection when null so [lens] applies. */
    fun setCameraId(cameraId: String?) {
        if (startConfig.cameraId == cameraId) {
            CameraLogger.debug("Camera ID unchanged: $cameraId")
            return
        }
        applyCameraSelection(startConfig.copy(cameraId = cameraId))
    }

    private fun applyCameraSelection(config: CameraStartConfig) {
        val previous = startConfig
        this.startConfig = config

        updateState {
            copy(lens = config.lens, cameraId = config.cameraId)
        }

        CameraLogger.info("Selecting camera: id=${config.cameraId}, lens=${config.lens}")

        if (previous.cameraId != config.cameraId || previous.lens != config.lens) {
            restartPreviewIfRunning()
        }
    }

    private fun restartPreviewIfRunning() {
        if (previewJob?.isActive == true) {
            stopInternal()
            start()
        }
    }

    fun setPreviewResolution(resolution: PreviewResolution) {
        require(resolution.isValid) {
            "Unsupported preview resolution: $resolution"
        }

        val previousResolution = state.value.previewResolution
        if (previousResolution == resolution) {
            CameraLogger.debug("Preview resolution unchanged: $resolution")
            return
        }

        startConfig = startConfig.copy(previewResolution = resolution)

        updateState {
            copy(previewResolution = resolution)
        }

        CameraLogger.info("Switching preview resolution: $previousResolution -> $resolution")

        val wasRunning = previewJob?.isActive == true
        if (wasRunning) {
            stopInternal()
            start()
        }
    }

    /** Flips the preview horizontally without restarting the camera. */
    fun setMirrorPreview(mirrored: Boolean) {
        if (state.value.mirrorPreview == mirrored) {
            CameraLogger.debug("Preview mirror unchanged: $mirrored")
            return
        }

        startConfig = startConfig.copy(mirrorPreview = mirrored)

        updateState {
            copy(mirrorPreview = mirrored)
        }

        CameraLogger.info("Preview mirror updated: $mirrored")
    }

    override fun onCleared() {
        CameraLogger.info("CameraPreviewViewModel cleared")

        stopInternal()
        controller = null

        super.onCleared()
    }

    private fun updateState(update: CameraState.() -> CameraState) {
        state.value = state.value.update()
    }
}
