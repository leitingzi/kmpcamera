import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraLensInfo
import types.CameraPreviewState
import types.CameraStartConfig
import types.CameraState
import types.PreviewAspectRatio
import types.PreviewResolution
import types.PreviewRotation
import types.PreviewScale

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
                physicalLensId = initialConfig.physicalLensId,
                previewAspectRatio = initialConfig.previewAspectRatio,
                previewScale = initialConfig.previewScale,
                previewRotation = initialConfig.previewRotation,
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
                physicalLensId = startConfig.physicalLensId,
                previewAspectRatio = startConfig.previewAspectRatio,
                previewScale = startConfig.previewScale,
                previewRotation = startConfig.previewRotation,
            )
        }

        CameraLogger.info("Start config updated: $startConfig")

        val requiresRestart = previousConfig.lens != startConfig.lens ||
            previousConfig.previewFps != startConfig.previewFps ||
            previousConfig.previewResolution != startConfig.previewResolution ||
            previousConfig.previewAspectRatio != startConfig.previewAspectRatio ||
            previousConfig.cameraId != startConfig.cameraId ||
            previousConfig.physicalLensId != startConfig.physicalLensId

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
                physicalLensId = config.physicalLensId,
                previewAspectRatio = config.previewAspectRatio,
                previewScale = config.previewScale,
                previewRotation = config.previewRotation,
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

    /**
     * Selects a camera by lens, clearing any specific [CameraStartConfig.cameraId] or
     * [CameraStartConfig.physicalLensId] selection.
     */
    fun setLens(lens: CameraLens) {
        if (state.value.lens == lens && startConfig.cameraId == null && startConfig.physicalLensId == null) {
            CameraLogger.debug("Lens unchanged: $lens")
            return
        }

        CameraLogger.info("Switching lens: ${state.value.lens} -> $lens")
        applyCameraSelection(startConfig.copy(lens = lens, cameraId = null, physicalLensId = null))
    }

    /**
     * Selects a specific enumerated camera, keeping its lens hint for facing-dependent behavior.
     * A specific [physicalLens] selects one of the camera's multi-camera lenses; null falls back
     * to the camera's default lens.
     */
    fun setCamera(device: CameraDeviceInfo, physicalLens: CameraLensInfo? = null) {
        applyCameraSelection(
            startConfig.copy(
                cameraId = device.id,
                lens = device.lens ?: startConfig.lens,
                physicalLensId = physicalLens?.id,
            )
        )
    }

    /** Selects a camera by platform ID, or clears the selection when null so [lens] applies. */
    fun setCameraId(cameraId: String?) {
        if (startConfig.cameraId == cameraId) {
            CameraLogger.debug("Camera ID unchanged: $cameraId")
            return
        }
        applyCameraSelection(startConfig.copy(cameraId = cameraId, physicalLensId = null))
    }

    /** Selects a physical lens of the current camera, or clears it when null. */
    fun setPhysicalLensId(physicalLensId: String?) {
        if (startConfig.physicalLensId == physicalLensId) {
            CameraLogger.debug("Physical lens unchanged: $physicalLensId")
            return
        }

        val config = startConfig.copy(physicalLensId = physicalLensId)
        this.startConfig = config

        updateState {
            copy(physicalLensId = physicalLensId)
        }

        CameraLogger.info("Selecting physical lens: id=$physicalLensId")

        restartPreviewIfRunning()
    }

    /** Selects a physical lens from [CameraDeviceInfo.lenses], or clears it when null. */
    fun setPhysicalLens(lens: CameraLensInfo?) = setPhysicalLensId(lens?.id)

    private fun applyCameraSelection(config: CameraStartConfig) {
        val previousLens = startConfig.lens
        val previousCameraId = startConfig.cameraId
        val previousPhysicalLensId = startConfig.physicalLensId
        this.startConfig = config

        updateState {
            copy(
                lens = config.lens,
                cameraId = config.cameraId,
                physicalLensId = config.physicalLensId,
            )
        }

        CameraLogger.info(
            "Selecting camera: id=${config.cameraId}, lens=${config.lens}, " +
                "physicalLensId=${config.physicalLensId}"
        )

        if (previousCameraId != config.cameraId ||
            previousLens != config.lens ||
            previousPhysicalLensId != config.physicalLensId
        ) {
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

    /**
     * Changes the preview aspect ratio. The camera may have to pick a different stream
     * configuration, so a running preview is restarted.
     */
    fun setPreviewAspectRatio(aspectRatio: PreviewAspectRatio) {
        require(aspectRatio.isValid) {
            "Unsupported preview aspect ratio: $aspectRatio"
        }

        val previousAspectRatio = state.value.previewAspectRatio
        if (previousAspectRatio == aspectRatio) {
            CameraLogger.debug("Preview aspect ratio unchanged: $aspectRatio")
            return
        }

        startConfig = startConfig.copy(previewAspectRatio = aspectRatio)

        updateState {
            copy(previewAspectRatio = aspectRatio)
        }

        CameraLogger.info("Switching preview aspect ratio: $previousAspectRatio -> $aspectRatio")

        val wasRunning = previewJob?.isActive == true
        if (wasRunning) {
            stopInternal()
            start()
        }
    }

    /** Changes how the preview image is scaled into the viewport without restarting the camera. */
    fun setPreviewScale(scale: PreviewScale) {
        if (state.value.previewScale == scale) {
            CameraLogger.debug("Preview scale unchanged: $scale")
            return
        }

        startConfig = startConfig.copy(previewScale = scale)

        updateState {
            copy(previewScale = scale)
        }

        CameraLogger.info("Preview scale updated: $scale")
    }

    /** Rotates the preview image without restarting the camera. */
    fun setPreviewRotation(rotation: PreviewRotation) {
        if (state.value.previewRotation == rotation) {
            CameraLogger.debug("Preview rotation unchanged: $rotation")
            return
        }

        startConfig = startConfig.copy(previewRotation = rotation)

        updateState {
            copy(previewRotation = rotation)
        }

        CameraLogger.info("Preview rotation updated: $rotation")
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
