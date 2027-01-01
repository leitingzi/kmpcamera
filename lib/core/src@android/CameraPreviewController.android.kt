import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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

    /** Image capture use case bound with the preview, exposed so capture modules can take photos. */
    val imageCapture: StateFlow<ImageCapture?>
        field = MutableStateFlow<ImageCapture?>(null)

    /** Image analysis use case bound with the preview, exposed so analysis modules can process frames. */
    val imageAnalysis: StateFlow<ImageAnalysis?>
        field = MutableStateFlow<ImageAnalysis?>(null)

    private var cameraProvider: ProcessCameraProvider? = null
    private var sessionConfig: SessionConfig? = null
    private var preview: Preview? = null
    private var mirrorPreview: Boolean = false

    /**
     * Applies the horizontal mirror mode to the active preview without rebinding the camera.
     *
     * CameraX mirrors front-facing previews by default, so this explicitly sets the requested
     * orientation (forward by default) on Android 13+.
     */
    fun setMirrorPreview(mirrored: Boolean) {
        if (mirrorPreview == mirrored) return
        mirrorPreview = mirrored
        preview?.setMirrorMode(
            if (mirrored) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
        )
    }

    actual suspend fun start(startConfig: CameraStartConfig) {
        val provider = ProcessCameraProvider.awaitInstance(appContext)
        cameraProvider = provider

        val resolution = startConfig.previewResolution
        val preview = Preview.Builder().apply {
            setMirrorMode(
                if (mirrorPreview) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
            )
            val width = resolution.width
            val height = resolution.height
            if (width != null && height != null) {
                // Treat the preset as a target and fall back to the closest supported size when
                // the device cannot deliver the exact resolution.
                setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(width, height),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            )
                        )
                        .build()
                )
            }
        }.build().apply {
            setSurfaceProvider { request ->
                surfaceRequests.value = request
            }
        }
        this.preview = preview

        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        this.imageCapture.value = imageCapture

        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        )
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        this.imageAnalysis.value = imageAnalysis

        val session = SessionConfig.Builder(preview, imageCapture, imageAnalysis).apply {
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
        preview = null
        camera.value = null
        imageCapture.value = null
        imageAnalysis.value = null
        surfaceRequests.value = null
    }
}
