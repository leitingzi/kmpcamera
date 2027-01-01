import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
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
    /** Surface requests emitted by the preview use case, consumed by [CameraPreviewContent]. */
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

    /** Video capture use case bound with the preview, exposed so record modules can record videos. */
    val videoCapture: StateFlow<VideoCapture<Recorder>?>
        field = MutableStateFlow<VideoCapture<Recorder>?>(null)

    /** Current mirror setting, exposed so capture/record modules can align their output with the preview. */
    val mirrorPreview: StateFlow<Boolean>
        field = MutableStateFlow(false)

    /** Lens of the bound camera, exposed so capture modules can apply facing-dependent behavior. */
    val lens: StateFlow<CameraLens>
        field = MutableStateFlow(CameraLens.BACK)

    private var cameraProvider: ProcessCameraProvider? = null
    private var sessionConfig: SessionConfig? = null
    private var preview: Preview? = null
    private var mirrorPreviewValue: Boolean = false

    /**
     * Applies the requested mirror setting to the preview and video capture without rebinding
     * the camera.
     *
     * CameraX's [Preview.setMirrorMode] takes effect on Android 13+; on older APIs the preview
     * keeps CameraX's default front-only mirroring. No display-layer transform is applied, so
     * [CameraPreviewContent] renders the CameraX output directly via `CameraXViewfinder`.
     */
    fun setMirrorPreview(mirrored: Boolean) {
        if (mirrorPreviewValue == mirrored) return
        mirrorPreviewValue = mirrored
        mirrorPreview.value = mirrored
        preview?.setMirrorMode(
            if (mirrored) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
        )
        videoCapture.value?.mirrorMode = if (mirrored) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
    }

    actual suspend fun start(startConfig: CameraStartConfig) {
        val provider = ProcessCameraProvider.awaitInstance(appContext)
        cameraProvider = provider

        lens.value = startConfig.cameraId?.let { cameraLensForId(appContext, it) } ?: startConfig.lens

        val resolution = startConfig.previewResolution
        val preview = Preview.Builder().apply {
            setMirrorMode(
                if (mirrorPreviewValue) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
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

        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD, Quality.SD))
            )
            .build()
        val videoCapture = VideoCapture.Builder(recorder)
            .setMirrorMode(
                if (mirrorPreviewValue) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
            )
            .build()
        this.videoCapture.value = videoCapture

        val session = SessionConfig.Builder(preview, imageCapture, imageAnalysis, videoCapture).apply {
            camera2Interop {
                setCaptureRequestOption(
                    key = CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    value = Range(startConfig.previewFps.first, startConfig.previewFps.last)
                )
            }
        }.build()

        val selector = resolveCameraSelector(provider, startConfig)

        sessionConfig = session
        camera.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
    }

    private fun resolveCameraSelector(
        provider: ProcessCameraProvider,
        startConfig: CameraStartConfig,
    ): CameraSelector {
        val cameraId = startConfig.cameraId
            ?: return when (startConfig.lens) {
                CameraLens.BACK -> CameraSelector.DEFAULT_BACK_CAMERA
                CameraLens.FRONT -> CameraSelector.DEFAULT_FRONT_CAMERA
            }

        if (provider.availableCameraInfos.none { info ->
                runCatching { Camera2Interop.getCameraId(info) }.getOrNull() == cameraId
            }
        ) {
            throw IllegalStateException("Camera not found: $cameraId")
        }

        return Camera2Interop.getCameraSelectorFromCameraId(cameraId)
    }

    actual fun stop() {
        sessionConfig?.let { cameraProvider?.unbind(it) }
        sessionConfig = null
        cameraProvider = null
        preview = null
        camera.value = null
        imageCapture.value = null
        imageAnalysis.value = null
        videoCapture.value = null
        surfaceRequests.value = null
    }
}
