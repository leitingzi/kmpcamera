import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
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
import types.PreviewAspectRatio
import types.PreviewResolution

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
    private var activeStartConfig: CameraStartConfig? = null
    private var activeCameraSelector: CameraSelector? = null
    private var activePhysicalLensId: String? = null
    private var highResCaptureEnabled = false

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

    /**
     * Switches the still-capture use case between a preview-sized, low-latency capture and the
     * highest still resolution CameraX can select ([ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY]).
     *
     * CameraX accepts the resolution selector and capture mode only when building the use case,
     * so the session is rebound with a fresh [ImageCapture]. [imageCapture] emits the new use
     * case, which makes capture/controls modules reattach and replay their settings.
     */
    fun setHighResCaptureEnabled(enabled: Boolean) {
        if (highResCaptureEnabled == enabled) return
        val provider = cameraProvider ?: return
        val startConfig = activeStartConfig ?: return
        val selector = activeCameraSelector ?: return
        val preview = preview ?: return
        val imageAnalysis = imageAnalysis.value ?: return
        val videoCapture = videoCapture.value ?: return
        val previous = imageCapture.value ?: return

        highResCaptureEnabled = enabled
        val flashMode = previous.flashMode
        sessionConfig?.let { provider.unbind(it) }

        try {
            val capture = buildImageCapture(startConfig, enabled, activePhysicalLensId)
                .apply { this.flashMode = flashMode }
            val session = buildSession(startConfig, preview, capture, imageAnalysis, videoCapture)
            sessionConfig = session
            imageCapture.value = capture
            camera.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
        } catch (throwable: Throwable) {
            CameraLogger.error("Failed to switch still capture resolution: ${throwable.message}", throwable)
            highResCaptureEnabled = !enabled
            runCatching {
                val session = buildSession(startConfig, preview, previous, imageAnalysis, videoCapture)
                sessionConfig = session
                imageCapture.value = previous
                camera.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
            }.onFailure {
                CameraLogger.error("Failed to restore still capture resolution: ${it.message}", it)
            }
        }
    }

    actual suspend fun start(startConfig: CameraStartConfig) {
        val provider = ProcessCameraProvider.awaitInstance(appContext)
        cameraProvider = provider
        activeStartConfig = startConfig
        activeCameraSelector = resolveCameraSelector(provider, startConfig)
        val physicalLensId = resolvePhysicalLensId(provider, startConfig)
        activePhysicalLensId = physicalLensId

        lens.value = startConfig.cameraId?.let { cameraLensForId(appContext, it) } ?: startConfig.lens

        val preview = Preview.Builder().apply {
            withPhysicalLens(physicalLensId)
            setMirrorMode(
                if (mirrorPreviewValue) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
            )
            // Treat the preset as a target and fall back to the closest supported size when
            // the device cannot deliver the exact resolution or aspect ratio.
            buildResolutionSelector(startConfig)?.let(::setResolutionSelector)
        }.build().apply {
            setSurfaceProvider { request ->
                surfaceRequests.value = request
            }
        }
        this.preview = preview

        val imageCapture = buildImageCapture(startConfig, highResCaptureEnabled, physicalLensId)
        this.imageCapture.value = imageCapture

        val imageAnalysis = ImageAnalysis.Builder()
            .apply { withPhysicalLens(physicalLensId) }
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
            // Expose packed RGBA pixels so the analysis module can deliver raw frames without
            // converting YUV planes itself.
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        this.imageAnalysis.value = imageAnalysis

        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(listOf(Quality.FHD, Quality.HD, Quality.SD))
            )
            .build()
        val videoCapture = VideoCapture.Builder(recorder)
            .apply { withPhysicalLens(physicalLensId) }
            .setMirrorMode(
                if (mirrorPreviewValue) MirrorMode.MIRROR_MODE_ON else MirrorMode.MIRROR_MODE_OFF
            )
            .build()
        this.videoCapture.value = videoCapture

        val session = buildSession(startConfig, preview, imageCapture, imageAnalysis, videoCapture)
        val selector = activeCameraSelector ?: return

        sessionConfig = session
        camera.value = provider.bindToLifecycle(lifecycleOwner, selector, session)
    }

    /**
     * Standard captures target the preview resolution for low latency; high-resolution captures
     * leave the selector unset so CameraX uses its default `HIGHEST_AVAILABLE_STRATEGY`.
     * `PreviewResolution.AUTO` delegates the standard choice to the platform as well.
     */
    private fun buildImageCapture(
        startConfig: CameraStartConfig,
        highRes: Boolean,
        physicalLensId: String?,
    ): ImageCapture =
        ImageCapture.Builder()
            .apply { withPhysicalLens(physicalLensId) }
            .setCaptureMode(
                if (highRes) {
                    ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                } else {
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                }
            )
            .apply {
                if (!highRes) {
                    buildResolutionSelector(startConfig)?.let(::setResolutionSelector)
                }
            }
            .build()

    /**
     * Builds the resolution selector for the preview and standard still capture.
     *
     * A fixed [PreviewAspectRatio] adds a CameraX [AspectRatioStrategy] and constrains the
     * requested [PreviewResolution] to that ratio (for example `1280x720` at `4:3` becomes
     * `960x720`). [PreviewAspectRatio.AUTO] keeps the existing resolution-only behavior.
     */
    private fun buildResolutionSelector(startConfig: CameraStartConfig): ResolutionSelector? {
        val aspectRatio = startConfig.previewAspectRatio
        val resolution: PreviewResolution = startConfig.previewResolution
        val builder = ResolutionSelector.Builder()
        var configured = false

        when (aspectRatio) {
            PreviewAspectRatio.AUTO -> Unit
            PreviewAspectRatio.RATIO_16_9,
            PreviewAspectRatio.RATIO_9_16 -> {
                builder.setAspectRatioStrategy(
                    AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                )
                configured = true
            }
            PreviewAspectRatio.RATIO_4_3,
            PreviewAspectRatio.RATIO_3_4,
            PreviewAspectRatio.RATIO_1_1 -> {
                // CameraX only exposes 4:3 and 16:9 strategies; 1:1 is closest to 4:3 and
                // the display viewport applies the exact ratio.
                builder.setAspectRatioStrategy(
                    AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                )
                configured = true
            }
        }

        val width = resolution.width
        val height = resolution.height
        if (width != null && height != null) {
            val (streamWidth, streamHeight) = aspectRatio.fitStreamSize(width, height)
                ?: (width to height)
            builder.setResolutionStrategy(
                ResolutionStrategy(
                    Size(streamWidth, streamHeight),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                )
            )
            configured = true
        }

        return if (configured) builder.build() else null
    }

    private fun buildSession(
        startConfig: CameraStartConfig,
        preview: Preview,
        imageCapture: ImageCapture,
        imageAnalysis: ImageAnalysis,
        videoCapture: VideoCapture<Recorder>,
    ): SessionConfig =
        SessionConfig.Builder(preview, imageCapture, imageAnalysis, videoCapture).apply {
            camera2Interop {
                setCaptureRequestOption(
                    key = CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    value = Range(startConfig.previewFps.first, startConfig.previewFps.last)
                )
            }
        }.build()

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

    /**
     * Resolves the physical camera ID to apply to all use cases. Physical lens selection is a
     * Camera2 logical multi-camera feature available on Android 9+; invalid IDs on a capable
     * logical camera fail like an unknown camera ID, while unsupported devices fall back to the
     * camera's default lens.
     */
    private fun resolvePhysicalLensId(
        provider: ProcessCameraProvider,
        startConfig: CameraStartConfig,
    ): String? {
        val requested = startConfig.physicalLensId ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            CameraLogger.warn("Physical lens selection requires Android 9+; ignoring $requested")
            return null
        }

        val logicalCameraId = resolveLogicalCameraId(provider, startConfig)
        if (logicalCameraId == null) {
            CameraLogger.warn("No logical camera found for physical lens $requested")
            return null
        }

        if (requested !in physicalCameraIdsForId(appContext, logicalCameraId)) {
            throw IllegalStateException("Physical lens not found: $requested")
        }

        CameraLogger.info("Using physical lens $requested on logical camera $logicalCameraId")
        return requested
    }

    /** Logical Camera2 camera ID selected by [startConfig], or null when it cannot be resolved. */
    private fun resolveLogicalCameraId(
        provider: ProcessCameraProvider,
        startConfig: CameraStartConfig,
    ): String? {
        startConfig.cameraId?.let { return it }
        return provider.availableCameraInfos
            .asSequence()
            .mapNotNull { info ->
                val id = runCatching { Camera2Interop.getCameraId(info) }.getOrNull()
                    ?: return@mapNotNull null
                id to cameraLensForId(appContext, id)
            }
            .firstOrNull { (_, lens) -> lens == startConfig.lens }
            ?.first
    }

    /** Forces use case output through the requested physical lens when one is selected. */
    private fun Preview.Builder.withPhysicalLens(physicalLensId: String?) = apply {
        if (physicalLensId != null) camera2Interop { physicalCameraId = physicalLensId }
    }

    private fun ImageCapture.Builder.withPhysicalLens(physicalLensId: String?) = apply {
        if (physicalLensId != null) camera2Interop { physicalCameraId = physicalLensId }
    }

    private fun ImageAnalysis.Builder.withPhysicalLens(physicalLensId: String?) = apply {
        if (physicalLensId != null) camera2Interop { physicalCameraId = physicalLensId }
    }

    private fun VideoCapture.Builder<Recorder>.withPhysicalLens(physicalLensId: String?) = apply {
        if (physicalLensId != null) camera2Interop { physicalCameraId = physicalLensId }
    }

    actual fun stop() {
        sessionConfig?.let { cameraProvider?.unbind(it) }
        sessionConfig = null
        cameraProvider = null
        activeStartConfig = null
        activeCameraSelector = null
        activePhysicalLensId = null
        preview = null
        camera.value = null
        imageCapture.value = null
        imageAnalysis.value = null
        videoCapture.value = null
        surfaceRequests.value = null
    }
}
