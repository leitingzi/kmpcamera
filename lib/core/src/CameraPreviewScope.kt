import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.StateFlow
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraLensInfo
import types.CameraStartConfig
import types.CameraState
import types.PreviewAspectRatio
import types.PreviewResolution
import types.PreviewRotation
import types.PreviewScale

/**
 * Single entry point for a camera preview session: owns the common [CameraPreviewViewModel]
 * and the platform [CameraPreviewController], which must be created inside a composition.
 */
@Stable
class CameraPreviewScope internal constructor(
    internal val viewModel: CameraPreviewViewModel,
    val controller: CameraPreviewController,
) {
    val state: StateFlow<CameraState> get() = viewModel.state

    fun start() = viewModel.start()

    fun stop() = viewModel.stop()

    fun setLens(lens: CameraLens) = viewModel.setLens(lens)

    fun setCamera(device: CameraDeviceInfo) = viewModel.setCamera(device)

    fun setCamera(device: CameraDeviceInfo, physicalLens: CameraLensInfo?) =
        viewModel.setCamera(device, physicalLens)

    fun setCameraId(cameraId: String?) = viewModel.setCameraId(cameraId)

    fun setPhysicalLens(lens: CameraLensInfo?) = viewModel.setPhysicalLens(lens)

    fun setPhysicalLensId(physicalLensId: String?) = viewModel.setPhysicalLensId(physicalLensId)

    fun setPreviewResolution(resolution: PreviewResolution) = viewModel.setPreviewResolution(resolution)

    fun setMirrorPreview(mirrored: Boolean) = viewModel.setMirrorPreview(mirrored)

    fun setPreviewAspectRatio(aspectRatio: PreviewAspectRatio) =
        viewModel.setPreviewAspectRatio(aspectRatio)

    fun setPreviewScale(scale: PreviewScale) = viewModel.setPreviewScale(scale)

    fun setPreviewRotation(rotation: PreviewRotation) = viewModel.setPreviewRotation(rotation)
}

/** Creates and binds a preview scope whose lifetime follows this composition. */
@Composable
fun rememberCameraPreviewScope(
    startConfig: CameraStartConfig = CameraStartConfig(),
): CameraPreviewScope {
    val viewModel = viewModel { CameraPreviewViewModel(initialConfig = startConfig) }
    val controller = rememberCameraPreviewController()
    val scope = remember(viewModel, controller) {
        CameraPreviewScope(viewModel, controller)
    }

    DisposableEffect(scope) {
        viewModel.attach(controller = controller)
        onDispose {
            viewModel.detach(controller = controller)
        }
    }

    // Only keep the configuration in sync. The ViewModel owns whether the preview should run,
    // so a configuration change does not restart a camera the user has closed.
    LaunchedEffect(scope, startConfig) {
        viewModel.setStartConfig(startConfig = startConfig)
    }

    return scope
}