import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.util.Range
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceRequest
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

    private val mutableCameras = MutableStateFlow<Camera?>(null)

    /** Bound camera, exposed so control modules (e.g. //lib/controls) can drive the flash unit. */
    val cameras: StateFlow<Camera?> = mutableCameras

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

                val minFps = startConfig.previewFps.first
                val maxFps = startConfig.previewFps.last

                setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    Range(minFps, maxFps)
                )
            }
        }.build()

        val selector = when (startConfig.lens) {
            CameraLens.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
            CameraLens.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
        }

        sessionConfig = session
        mutableCameras.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
    }

    actual fun stop() {
        sessionConfig?.let { cameraProvider?.unbind(it) }
        sessionConfig = null
        cameraProvider = null
        mutableCameras.value = null
        surfaceRequests.value = null
    }
}
