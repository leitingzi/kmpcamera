import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import types.CameraStartConfig
import types.PreviewRotation
import types.PreviewScale

/**
 * Platform bridge for camera preview.
 *
 * [start] opens the camera with the requested lens and returns once the preview source is ready;
 * [stop] releases the camera and all native preview resources. Errors during [start] are thrown
 * to the common [CameraPreviewViewModel], which exposes them via [types.CameraPreviewState.Failed].
 */
@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
expect class CameraPreviewController {

    suspend fun start(startConfig: CameraStartConfig)

    fun stop()
}

/** Creates a controller bound to the current Compose/platform environment (e.g. Android lifecycle). */
@Composable
expect fun rememberCameraPreviewController(): CameraPreviewController

/**
 * Renders the native preview owned by [controller].
 *
 * [mirrorPreview] flips it horizontally, [previewScale] controls fit/fill scaling of the
 * image into its viewport, and [previewRotation] rotates the image clockwise.
 */
@Composable
expect fun CameraPreviewContent(
    controller: CameraPreviewController,
    modifier: Modifier,
    mirrorPreview: Boolean = false,
    previewScale: PreviewScale = PreviewScale.DEFAULT,
    previewRotation: PreviewRotation = PreviewRotation.DEFAULT,
)
