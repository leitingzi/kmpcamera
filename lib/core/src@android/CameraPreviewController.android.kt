import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.util.Range
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import types.CameraLens
import types.CameraStartConfig

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraPreviewController(
    private val appContext: Context,
    private val lifecycleOwner: LifecycleOwner,
) {
    internal val surfaceRequests = MutableStateFlow<SurfaceRequest?>(null)

    /** Bound camera, exposed so control modules (e.g. //lib/controls) can drive the flash unit. */
    val camera: StateFlow<Camera?>
        field = MutableStateFlow<Camera?>(null)

    private var cameraProvider: ProcessCameraProvider? = null
    private var sessionConfig: SessionConfig? = null

    actual suspend fun start(startConfig: CameraStartConfig) {
        val provider = ProcessCameraProvider.awaitInstance(appContext)
        cameraProvider = provider

        val preview = Preview.Builder().build().apply {
            setSurfaceProvider { request ->
                surfaceRequests.value = request
            }
        }

        val session = SessionConfig.Builder(preview).apply {
            camera2Interop {
                setCaptureRequestOption(
                    key = CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    value = Range(startConfig.previewFps.first, startConfig.previewFps.last)
                )
            }
        }.build()

        val selector = when (startConfig.lens) {
            CameraLens.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
            CameraLens.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
        }

        sessionConfig = session
        camera.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
    }

    actual fun stop() {
        sessionConfig?.let { cameraProvider?.unbind(it) }
        sessionConfig = null
        cameraProvider = null
        camera.value = null
        surfaceRequests.value = null
    }
}
