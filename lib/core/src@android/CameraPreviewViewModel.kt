import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SessionConfig
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class CameraPreviewViewModel: ViewModel() {

    val surfaceRequests: StateFlow<SurfaceRequest?>
        field = MutableStateFlow<SurfaceRequest?>(null)

    private val preview = Preview.Builder().build().apply {
        setSurfaceProvider { request ->
            surfaceRequests.value = request
        }
    }

    suspend fun bind(appContext: Context, lifecycleOwner: LifecycleOwner) {
        val cameraProvider = ProcessCameraProvider.awaitInstance(appContext)
        val sessionConfig = SessionConfig(preview)
        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

        try {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, sessionConfig)
            awaitCancellation()
        } finally {
            cameraProvider.unbind(sessionConfig)
        }
    }
}