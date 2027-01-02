package org.example.kmpcamera.ui

import CameraLogger
import CameraPermissionInterceptor
import CameraPreviewScope
import CameraPreviewScreen
import CameraSettings
import CameraSettingsStore
import CaptureController
import ExposureController
import FocusMeteringController
import FrameAnalysisController
import LogLevel
import RecordController
import PhotoDeleteResult
import PhotoListResult
import PhotoReadResult
import PhotoSaveResult
import PhotoSaveRequest
import PhotoStorage
import PhotoStorageTarget
import StoredPhoto
import StoredVideo
import TorchController
import VideoDeleteResult
import VideoListResult
import VideoReadResult
import VideoSaveResult
import VideoSaveRequest
import VideoStorage
import VideoStorageTarget
import ZoomController
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.example.kmpcamera.getPlatform
import rememberCameraEnumerator
import rememberCameraPreviewScope
import rememberCameraSettingsStore
import rememberCaptureController
import rememberExposureController
import rememberFocusMeteringController
import rememberFrameAnalysisController
import rememberPhotoStorage
import rememberRecordController
import rememberTorchController
import rememberVideoStorage
import rememberZoomController
import resetExposure
import resetZoom
import setLinearExposureTime
import setLinearIso
import setLinearWhiteBalance
import toggle
import toggleFlash
import type.CaptureState
import type.CaptureStorageMode
import type.CaptureStoragePolicy
import type.ExposureState
import type.FlashMode
import type.FlashState
import type.FocusMeteringState
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawFrameAnalyzer
import type.PhotoCaptureCallback
import type.PhotoSaveState
import type.RecordState
import type.RecordStorageMode
import type.RecordStoragePolicy
import type.RecordedVideo
import type.TorchState
import type.VideoRecordCallback
import type.VideoSaveState
import type.ZoomState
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
import kotlin.math.abs
import kotlin.math.roundToInt

private val CameraAccent = Color(0xFFF5D600)

private val PreviewFpsPresets = listOf(15..24, 15..30, 24..30, 30..30, 60..60, 1..240)

private enum class CameraFeaturePage(val label: String) {
    Preview("Preview"),
    Controls("Controls"),
    Exposure("Exposure"),
    Capture("Capture"),
    Analysis("Analysis"),
    Storage("Storage"),
    Logs("Logs"),
}

/** Mutable test-only settings that are not persisted by the library. */
private data class CameraTestConfig(
    val previewFps: IntRange = 15..24,
    val cameraId: String? = null,
    val physicalLensId: String? = null,
    val storageMode: CaptureStorageMode = CaptureStorageMode.Device,
    val storageTarget: PhotoStorageTarget = PhotoStorageTarget.AppInternal,
    val recordStorageMode: RecordStorageMode = RecordStorageMode.MemoryOnly,
    val recordStorageTarget: VideoStorageTarget = VideoStorageTarget.AppInternal,
    val showGrid: Boolean = true,
    val analyzerEnabled: Boolean = true,
    val rawAnalyzerEnabled: Boolean = false,
)

/** All controllers of one preview session, shared with the feature test pages. */
private class CameraTestSession(
    val camera: CameraPreviewScope,
    val settingsStore: CameraSettingsStore,
    val torchController: TorchController,
    val zoomController: ZoomController,
    val exposureController: ExposureController,
    val focusController: FocusMeteringController,
    val captureController: CaptureController,
    val recordController: RecordController,
    val analysisController: FrameAnalysisController,
    val photoStorage: PhotoStorage,
    val videoStorage: VideoStorage,
)

/** All observable states of one preview session, shared with the feature test pages. */
private data class CameraTestStates(
    val cameraState: CameraState,
    val settings: CameraSettings,
    val torchState: TorchState,
    val flashState: FlashState,
    val zoomState: ZoomState,
    val exposureState: ExposureState,
    val focusState: FocusMeteringState,
    val captureState: CaptureState,
    val photoSaveState: PhotoSaveState,
    val recordState: RecordState,
    val videoSaveState: VideoSaveState,
    val analysisState: FrameAnalysisState,
    val logs: List<String>,
)

@Composable
fun CameraScreen() {
    CameraPermissionInterceptor(
        modifier = Modifier.fillMaxSize(),
        checkingContent = { Text("Checking Camera Permission") },
        deniedContent = { Text("No Camera Permission") },
        grantedContent = { CameraPreview() },
        unSupportedContent = { Text("Camera UnSupported") }
    )
}

@Composable
fun CameraPreview() {
    val settingsStore = rememberCameraSettingsStore()
    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val overlayControls = remember { getPlatform().supportsPreviewOverlay }
    var lens by remember { mutableStateOf(CameraLens.BACK) }
    var config by remember { mutableStateOf(CameraTestConfig()) }
    var logLevel by remember { mutableStateOf(CameraLogger.level) }

    val enumerator = rememberCameraEnumerator()
    var cameras by remember { mutableStateOf(emptyList<CameraDeviceInfo>()) }
    var enumerationVersion by remember { mutableStateOf(0) }

    LaunchedEffect(enumerator, enumerationVersion) {
        cameras = try {
            enumerator.enumerate()
        } catch (t: Throwable) {
            if (t is CancellationException) {
                ensureActive()
            }
            CameraLogger.warn("Camera enumeration failed: ${t.message}", t)
            emptyList()
        }
    }

    val startConfig = remember(
        lens,
        settings.previewResolution,
        settings.mirrorPreview,
        settings.previewAspectRatio,
        settings.previewScale,
        settings.previewRotation,
        config.previewFps,
        config.cameraId,
        config.physicalLensId,
    ) {
        CameraStartConfig(
            lens = lens,
            previewFps = config.previewFps,
            previewResolution = settings.previewResolution,
            mirrorPreview = settings.mirrorPreview,
            cameraId = config.cameraId,
            physicalLensId = config.physicalLensId,
            previewAspectRatio = settings.previewAspectRatio,
            previewScale = settings.previewScale,
            previewRotation = settings.previewRotation,
        )
    }
    val camera = rememberCameraPreviewScope(startConfig = startConfig)
    val cameraState by camera.state.collectAsStateWithLifecycle()

    val torchController = rememberTorchController(camera.controller)
    val torchState by torchController.state.collectAsStateWithLifecycle()
    val flashState by torchController.flashState.collectAsStateWithLifecycle()

    val zoomController = rememberZoomController(camera.controller)
    val zoomState by zoomController.state.collectAsStateWithLifecycle()
    val zoomSliderState = rememberSliderState(
        value = zoomState.linearZoom,
        trackRange = 0f..1f,
    )
    LaunchedEffect(zoomState.linearZoom, zoomSliderState.isDragging) {
        if (!zoomSliderState.isDragging) {
            zoomSliderState.value = zoomState.linearZoom
        }
    }

    val exposureController = rememberExposureController(camera.controller)
    val exposureState by exposureController.state.collectAsStateWithLifecycle()
    val exposureSliderState = rememberSliderState(
        value = exposureState.linearExposure,
        trackRange = 0f..1f,
    )
    LaunchedEffect(exposureState.linearExposure, exposureSliderState.isDragging) {
        if (!exposureSliderState.isDragging) {
            exposureSliderState.value = exposureState.linearExposure
        }
    }

    val focusController = rememberFocusMeteringController(camera.controller)
    val focusState by focusController.state.collectAsStateWithLifecycle()

    val photoStorage = rememberPhotoStorage()
    val videoStorage = rememberVideoStorage()
    val captureController = rememberCaptureController(
        previewController = camera.controller,
        callback = PhotoCaptureCallback { photo ->
            CameraLogger.info("Photo captured: ${photo.width}x${photo.height}, ${photo.sizeBytes} bytes")
        },
        storagePolicy = CaptureStoragePolicy(
            mode = config.storageMode,
            target = config.storageTarget,
        ),
        photoStorage = photoStorage,
    )
    val captureState by captureController.state.collectAsStateWithLifecycle()
    val photoSaveState by captureController.photoSaveState.collectAsStateWithLifecycle()

    val recordController = rememberRecordController(
        previewController = camera.controller,
        callback = VideoRecordCallback { video ->
            CameraLogger.info(
                "Video recorded: ${video.width}x${video.height}, ${video.durationMs} ms, ${video.sizeBytes} bytes"
            )
        },
        storagePolicy = RecordStoragePolicy(
            mode = config.recordStorageMode,
            target = config.recordStorageTarget,
        ),
        videoStorage = videoStorage,
    )
    val recordState by recordController.state.collectAsStateWithLifecycle()
    val videoSaveState by recordController.videoSaveState.collectAsStateWithLifecycle()

    val analysisController = rememberFrameAnalysisController(camera.controller)
    val analysisState by analysisController.state.collectAsStateWithLifecycle()
    val luminanceAnalyzer = remember {
        FrameAnalyzer { frame ->
            println("Frame size: ${frame.width}x${frame.height}")
        }
    }
    val rawFrameAnalyzer = remember {
        RawFrameAnalyzer { frame ->
            println("Raw frame: ${frame.width}x${frame.height}, rgba=${frame.rgba.size} bytes")
        }
    }
    DisposableEffect(analysisController, config.analyzerEnabled) {
        if (config.analyzerEnabled) {
            analysisController.addAnalyzer(luminanceAnalyzer)
            onDispose { analysisController.removeAnalyzer(luminanceAnalyzer) }
        } else {
            onDispose {}
        }
    }
    DisposableEffect(analysisController, config.rawAnalyzerEnabled) {
        if (config.rawAnalyzerEnabled) {
            analysisController.addRawFrameAnalyzer(rawFrameAnalyzer)
            onDispose { analysisController.removeRawFrameAnalyzer(rawFrameAnalyzer) }
        } else {
            onDispose {}
        }
    }

    val logs by CameraLogger.logs.collectAsStateWithLifecycle()
    val session = CameraTestSession(
        camera = camera,
        settingsStore = settingsStore,
        torchController = torchController,
        zoomController = zoomController,
        exposureController = exposureController,
        focusController = focusController,
        captureController = captureController,
        recordController = recordController,
        analysisController = analysisController,
        photoStorage = photoStorage,
        videoStorage = videoStorage,
    )
    val states = CameraTestStates(
        cameraState = cameraState,
        settings = settings,
        torchState = torchState,
        flashState = flashState,
        zoomState = zoomState,
        exposureState = exposureState,
        focusState = focusState,
        captureState = captureState,
        photoSaveState = photoSaveState,
        recordState = recordState,
        videoSaveState = videoSaveState,
        analysisState = analysisState,
        logs = logs,
    )
    val onSwitchLens = {
        lens = if (lens == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK
        config = config.copy(cameraId = null, physicalLensId = null)
    }
    val onRefreshCameras = { enumerationVersion += 1 }
    val onSelectCamera: (CameraDeviceInfo) -> Unit = { device ->
        device.lens?.let { lens = it }
        config = config.copy(cameraId = device.id, physicalLensId = null)
        session.camera.setCamera(device)
    }
    val onClearCameraSelection = {
        config = config.copy(cameraId = null, physicalLensId = null)
        session.camera.setCameraId(null)
    }
    val onSelectPhysicalLens: (CameraLensInfo) -> Unit = { physicalLens ->
        val device = cameras.firstOrNull { it.id == config.cameraId }
            ?: cameras.firstOrNull { physicalLens in it.lenses }
        if (device != null) {
            device.lens?.let { lens = it }
            config = config.copy(cameraId = device.id, physicalLensId = physicalLens.id)
            session.camera.setCamera(device, physicalLens)
        } else {
            config = config.copy(physicalLensId = physicalLens.id)
            session.camera.setPhysicalLens(physicalLens)
        }
    }
    val onClearPhysicalLens = {
        config = config.copy(physicalLensId = null)
        session.camera.setPhysicalLensId(null)
    }

    CameraPreviewLayout(
        cameraState = cameraState,
        lens = cameraState.lens,
        torchState = torchState,
        captureState = captureState,
        overlayControls = overlayControls,
        showGrid = config.showGrid,
        onStart = camera::start,
        onStop = camera::stop,
        onSwitchLens = onSwitchLens,
        onToggleTorch = torchController::toggle,
        onCapture = captureController::capture,
        previewContent = {
            CameraPreviewScreen(
                scope = camera,
                modifier = Modifier.fillMaxSize()
            )
        },
        featurePanel = { modifier ->
            CameraFeaturePanel(
                session = session,
                states = states,
                config = config,
                onConfigChange = { config = it },
                cameras = cameras,
                onRefreshCameras = onRefreshCameras,
                onSelectCamera = onSelectCamera,
                onClearCameraSelection = onClearCameraSelection,
                onSelectPhysicalLens = onSelectPhysicalLens,
                onClearPhysicalLens = onClearPhysicalLens,
                logLevel = logLevel,
                onLogLevelChange = { level ->
                    logLevel = level
                    CameraLogger.level = level
                },
                zoomSliderState = zoomSliderState,
                exposureSliderState = exposureSliderState,
                onZoomChange = { value ->
                    zoomSliderState.value = value
                    zoomController.setLinearZoom(value)
                },
                onExposureChange = { value ->
                    exposureSliderState.value = value
                    exposureController.setLinearExposure(value)
                },
                onToggleTorch = torchController::toggle,
                onSwitchLens = onSwitchLens,
                onStart = camera::start,
                onStop = camera::stop,
                onCapture = captureController::capture,
                modifier = modifier,
            )
        },
    )
}

@Composable
private fun CameraPreviewLayout(
    cameraState: CameraState,
    lens: CameraLens,
    torchState: TorchState,
    captureState: CaptureState,
    overlayControls: Boolean,
    showGrid: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSwitchLens: () -> Unit,
    onToggleTorch: () -> Unit,
    onCapture: () -> Unit,
    previewContent: @Composable () -> Unit,
    featurePanel: @Composable (Modifier) -> Unit,
) {
    val previewActive = cameraState.previewState is CameraPreviewState.Active ||
        cameraState.previewState is CameraPreviewState.Starting
    val togglePreview = if (previewActive) onStop else onStart
    val statusMessage = cameraStatusMessage(cameraState.previewState)
    var controlsPanelVisible by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Black,
    ) { contentPadding ->
        if (overlayControls) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .background(Color.Black)
            ) {
                previewContent()

                if (showGrid) CameraGridOverlay()

                AnimatedVisibility(
                    visible = controlsPanelVisible,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(start = 12.dp, end = 12.dp, top = 62.dp),
                    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                ) {
                    featurePanel(Modifier.fillMaxWidth())
                }

                CameraTopBar(
                    torchState = torchState,
                    previewActive = previewActive,
                    controlsPanelVisible = controlsPanelVisible,
                    onToggleTorch = onToggleTorch,
                    onTogglePreview = togglePreview,
                    onToggleControlsPanel = { controlsPanelVisible = !controlsPanelVisible },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.38f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )

                CameraBottomPanel(
                    statusMessage = statusMessage,
                    lens = lens,
                    captureState = captureState,
                    onSwitchLens = onSwitchLens,
                    onCapture = onCapture,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.6f),
                                    Color.Black.copy(alpha = 0.9f),
                                )
                            )
                        )
                        .padding(horizontal = 16.dp)
                        .padding(top = 28.dp, bottom = 12.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
                    .background(Color.Black)
            ) {
                CameraTopBar(
                    torchState = torchState,
                    previewActive = previewActive,
                    controlsPanelVisible = controlsPanelVisible,
                    onToggleTorch = onToggleTorch,
                    onTogglePreview = togglePreview,
                    onToggleControlsPanel = { controlsPanelVisible = !controlsPanelVisible },
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.38f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )

                AnimatedVisibility(
                    visible = controlsPanelVisible,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    featurePanel(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    previewContent()
                    if (showGrid) CameraGridOverlay()
                }

                CameraBottomPanel(
                    statusMessage = statusMessage,
                    lens = lens,
                    captureState = captureState,
                    onSwitchLens = onSwitchLens,
                    onCapture = onCapture,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** Tabbed feature test panel: one page per group of library APIs. */
@Composable
private fun CameraFeaturePanel(
    session: CameraTestSession,
    states: CameraTestStates,
    config: CameraTestConfig,
    onConfigChange: (CameraTestConfig) -> Unit,
    cameras: List<CameraDeviceInfo>,
    onRefreshCameras: () -> Unit,
    onSelectCamera: (CameraDeviceInfo) -> Unit,
    onClearCameraSelection: () -> Unit,
    onSelectPhysicalLens: (CameraLensInfo) -> Unit,
    onClearPhysicalLens: () -> Unit,
    logLevel: LogLevel,
    onLogLevelChange: (LogLevel) -> Unit,
    zoomSliderState: SliderState,
    exposureSliderState: SliderState,
    onZoomChange: (Float) -> Unit,
    onExposureChange: (Float) -> Unit,
    onToggleTorch: () -> Unit,
    onSwitchLens: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf(CameraFeaturePage.Preview) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        color = Color(0xF218181C),
        contentColor = Color.White,
        tonalElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PrimaryScrollableTabRow(
                selectedTabIndex = page.ordinal,
                containerColor = Color(0xFF101014),
                contentColor = Color.White,
                edgePadding = 8.dp,
            ) {
                CameraFeaturePage.entries.forEach { entry ->
                    Tab(
                        selected = page == entry,
                        onClick = { page = entry },
                        text = {
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        selectedContentColor = CameraAccent,
                        unselectedContentColor = Color.White.copy(alpha = 0.65f),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                when (page) {
                    CameraFeaturePage.Preview -> PreviewFeaturePage(
                        session = session,
                        states = states,
                        config = config,
                        onConfigChange = onConfigChange,
                        cameras = cameras,
                        onRefreshCameras = onRefreshCameras,
                        onSelectCamera = onSelectCamera,
                        onClearCameraSelection = onClearCameraSelection,
                        onSelectPhysicalLens = onSelectPhysicalLens,
                        onClearPhysicalLens = onClearPhysicalLens,
                        onSwitchLens = onSwitchLens,
                        onStart = onStart,
                        onStop = onStop,
                    )

                    CameraFeaturePage.Controls -> ControlsFeaturePage(
                        session = session,
                        states = states,
                        zoomSliderState = zoomSliderState,
                        onZoomChange = onZoomChange,
                        onToggleTorch = onToggleTorch,
                    )

                    CameraFeaturePage.Exposure -> ExposureFeaturePage(
                        session = session,
                        states = states,
                        exposureSliderState = exposureSliderState,
                        onExposureChange = onExposureChange,
                    )

                    CameraFeaturePage.Capture -> CaptureFeaturePage(
                        session = session,
                        states = states,
                        config = config,
                        onConfigChange = onConfigChange,
                        onCapture = onCapture,
                    )

                    CameraFeaturePage.Analysis -> AnalysisFeaturePage(
                        states = states,
                        config = config,
                        onConfigChange = onConfigChange,
                    )

                    CameraFeaturePage.Storage -> StorageFeaturePage(
                        session = session,
                        states = states,
                    )

                    CameraFeaturePage.Logs -> LogsFeaturePage(
                        states = states,
                        logLevel = logLevel,
                        onLogLevelChange = onLogLevelChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewFeaturePage(
    session: CameraTestSession,
    states: CameraTestStates,
    config: CameraTestConfig,
    onConfigChange: (CameraTestConfig) -> Unit,
    cameras: List<CameraDeviceInfo>,
    onRefreshCameras: () -> Unit,
    onSelectCamera: (CameraDeviceInfo) -> Unit,
    onClearCameraSelection: () -> Unit,
    onSelectPhysicalLens: (CameraLensInfo) -> Unit,
    onClearPhysicalLens: () -> Unit,
    onSwitchLens: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    FeatureSection("Preview session") {
        FeatureRow("Preview", cameraPreviewStateLabel(states.cameraState.previewState))
        FeatureRow("Lens", states.cameraState.lens.name)
        FeatureRow("Camera ID", states.cameraState.cameraId ?: "Auto (by lens)")
        FeatureRow("Physical lens", states.cameraState.physicalLensId ?: "Auto (default)")
        FeatureRow("Resolution", states.cameraState.previewResolution.displayName)
        FeatureRow("Aspect ratio", states.cameraState.previewAspectRatio.displayName)
        FeatureRow("Scale", states.cameraState.previewScale.displayName)
        FeatureRow("Rotation", states.cameraState.previewRotation.displayName)
        FeatureRow("Mirror", states.cameraState.mirrorPreview.toString())
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("Start", onClick = onStart)
            FeatureActionButton("Stop", onClick = onStop)
            FeatureActionButton("Switch lens", onClick = onSwitchLens)
        }
    }

    FeatureSection("Start config & settings") {
        FeatureRow("FPS range", "${config.previewFps.first} - ${config.previewFps.last}")
        FeatureChoiceRow(
            options = PreviewFpsPresets,
            selected = config.previewFps,
            label = { "${it.first}-${it.last}" },
            onSelect = { onConfigChange(config.copy(previewFps = it)) },
        )
        Spacer(modifier = Modifier.height(6.dp))
        ResolutionSelector(
            previewResolution = states.settings.previewResolution,
            onPreviewResolutionChange = session.settingsStore::setPreviewResolution,
        )
        Spacer(modifier = Modifier.height(6.dp))
        PreviewTransformSettings(
            settings = states.settings,
            onAspectRatioChange = session.settingsStore::setPreviewAspectRatio,
            onScaleChange = session.settingsStore::setPreviewScale,
            onRotationChange = session.settingsStore::setPreviewRotation,
        )
        FeatureSwitchRow(
            label = "Mirror preview",
            checked = states.settings.mirrorPreview,
            onCheckedChange = session.settingsStore::setMirrorPreview,
        )
        FeatureSwitchRow(
            label = "Grid overlay",
            checked = config.showGrid,
            onCheckedChange = { onConfigChange(config.copy(showGrid = it)) },
        )
    }

    FeatureSection("Camera enumeration") {
        Text(
            text = "Select a specific device by platform ID, or fall back to lens-based selection.",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("Refresh", onClick = onRefreshCameras)
            FeatureActionButton(
                "Auto (by lens)",
                onClick = onClearCameraSelection,
                highlighted = states.cameraState.cameraId == null,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (cameras.isEmpty()) {
            Text(
                text = "No cameras enumerated",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                cameras.forEach { device ->
                    CameraDeviceItem(
                        device = device,
                        selected = states.cameraState.cameraId == device.id,
                        onClick = { onSelectCamera(device) },
                    )
                }
            }
        }
    }

    FeatureSection("Multi-camera lens") {
        val selectedCamera = cameras.firstOrNull { it.id == states.cameraState.cameraId }
        val lensOptions = selectedCamera?.lenses
            ?: cameras.firstOrNull { it.lens == states.cameraState.lens && it.lenses.isNotEmpty() }?.lenses
            ?: emptyList()
        if (lensOptions.isEmpty()) {
            Text(
                text = "No physical lenses exposed on this camera",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
            )
        } else {
            Text(
                text = "Switch the selected camera to a physical lens.",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
            )
            Spacer(modifier = Modifier.height(6.dp))
            FeatureChoiceRow(
                options = listOf<CameraLensInfo?>(null) + lensOptions,
                selected = lensOptions.firstOrNull { it.id == states.cameraState.physicalLensId },
                label = { lens -> lens?.displayName ?: "Auto" },
                onSelect = { lens ->
                    if (lens == null) onClearPhysicalLens() else onSelectPhysicalLens(lens)
                },
            )
        }
    }

    FeatureSection("Scope API (runtime, not persisted)") {
        Text(
            text = "Direct scope calls are replaced by the next persisted settings change.",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("Cycle resolution") {
                val options = PreviewResolution.options
                val index = options.indexOf(states.cameraState.previewResolution)
                session.camera.setPreviewResolution(options[(index + 1) % options.size])
            }
            FeatureActionButton("Toggle mirror") {
                session.camera.setMirrorPreview(!states.cameraState.mirrorPreview)
            }
            FeatureActionButton("Cycle aspect") {
                val options = PreviewAspectRatio.options
                val index = options.indexOf(states.cameraState.previewAspectRatio)
                session.camera.setPreviewAspectRatio(options[(index + 1) % options.size])
            }
            FeatureActionButton("Toggle scale") {
                val next = if (states.cameraState.previewScale == PreviewScale.FILL) {
                    PreviewScale.FIT
                } else {
                    PreviewScale.FILL
                }
                session.camera.setPreviewScale(next)
            }
            FeatureActionButton("Rotate +90°") {
                val options = PreviewRotation.options
                val index = options.indexOf(states.cameraState.previewRotation)
                session.camera.setPreviewRotation(options[(index + 1) % options.size])
            }
            FeatureActionButton("Reload settings", onClick = session.settingsStore::reload)
        }
    }
}

@Composable
private fun CameraDeviceItem(
    device: CameraDeviceInfo,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) CameraAccent.copy(alpha = 0.2f)
                else Color.White.copy(alpha = 0.08f)
            )
            .border(
                width = 1.dp,
                color = if (selected) CameraAccent else Color.White.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = device.displayName.ifBlank { "Camera ${device.id}" },
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) CameraAccent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${device.lens?.name ?: "Unknown lens"} · ${device.id}" +
                    if (device.lenses.isNotEmpty()) " · ${device.lenses.size} lenses" else "",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Selected camera",
                tint = CameraAccent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ControlsFeaturePage(
    session: CameraTestSession,
    states: CameraTestStates,
    zoomSliderState: SliderState,
    onZoomChange: (Float) -> Unit,
    onToggleTorch: () -> Unit,
) {
    val torchAvailable = states.torchState != TorchState.Unavailable
    FeatureSection("Torch (continuous light)") {
        FeatureRow("State", states.torchState.name)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                "On",
                onClick = { session.torchController.setTorch(true) },
                enabled = torchAvailable,
            )
            FeatureActionButton(
                "Off",
                onClick = { session.torchController.setTorch(false) },
                enabled = torchAvailable,
            )
            FeatureActionButton("Toggle", onClick = onToggleTorch, enabled = torchAvailable)
        }
    }

    FeatureSection("Photo flash") {
        FeatureRow("Mode", states.flashState.mode.name)
        FeatureRow(
            "Supported",
            states.flashState.supportedModes.joinToString { it.name }.ifEmpty { "N/A" },
        )
        FeatureChoiceRow(
            options = FlashMode.entries.toList(),
            selected = states.flashState.mode,
            label = { it.name },
            enabled = { it in states.flashState.supportedModes },
            onSelect = session.torchController::setFlashMode,
        )
        FeatureActionButton(
            text = "Cycle flash (toggleFlash)",
            onClick = session.torchController::toggleFlash,
            enabled = states.flashState.isAvailable,
        )
    }

    val zoom = states.zoomState
    FeatureSection("Zoom") {
        FeatureRow("Ratio", "${formatDecimal(zoom.zoomRatio)}x")
        FeatureRow("Range", "${formatDecimal(zoom.minZoomRatio)}x - ${formatDecimal(zoom.maxZoomRatio)}x")
        FeatureRow("Linear", formatDecimal(zoom.linearZoom))
        CameraSliderRow(
            icon = Icons.Filled.ZoomIn,
            label = "Zoom",
            sliderState = zoomSliderState,
            enabled = zoom.isAvailable,
            onValueChange = onZoomChange,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                "-0.5x",
                onClick = { session.zoomController.setZoomRatio(zoom.zoomRatio - 0.5f) },
                enabled = zoom.isAvailable,
            )
            FeatureActionButton(
                "+0.5x",
                onClick = { session.zoomController.setZoomRatio(zoom.zoomRatio + 0.5f) },
                enabled = zoom.isAvailable,
            )
            FeatureActionButton(
                "Reset",
                onClick = session.zoomController::resetZoom,
                enabled = zoom.isAvailable,
            )
        }
    }

    val focus = states.focusState
    FeatureSection("Focus & metering") {
        FeatureRow("Focus / metering", "${focus.focusSupported} / ${focus.meteringSupported}")
        FeatureRow(
            "Point",
            focus.point?.let { "${formatDecimal(it.x)}, ${formatDecimal(it.y)}" } ?: "Auto",
        )
        FeatureRow("Manual focus", focus.manualFocusSupported.toString())
        FeatureRow(
            "Focus distance",
            "${formatDecimal(focus.minFocusDistance)} - ${formatDecimal(focus.maxFocusDistance)} m",
        )
        Text(
            text = "Tap a cell to call focusAndMeterAt(x, y)",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(3) { column ->
                        FeatureActionButton(
                            text = "${row + 1}-${column + 1}",
                            onClick = {
                                session.focusController.focusAndMeterAt(
                                    x = (column + 0.5f) / 3f,
                                    y = (row + 0.5f) / 3f,
                                )
                            },
                            enabled = focus.isAvailable,
                            highlighted = focus.point?.let {
                                abs(it.x - (column + 0.5f) / 3f) < 0.01f &&
                                    abs(it.y - (row + 0.5f) / 3f) < 0.01f
                            } ?: false,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                "Reset focus",
                onClick = session.focusController::resetFocusAndMetering,
                enabled = focus.isAvailable,
            )
            FeatureActionButton(
                "Reset manual",
                onClick = session.focusController::resetManualFocus,
                enabled = focus.manualFocusSupported,
            )
        }
        FeatureRow("Lens position", formatDecimal(focus.linearFocus))
        FeatureSlider(
            label = "Manual focus (0 = closest, 1 = farthest)",
            value = focus.linearFocus,
            enabled = focus.manualFocusSupported,
            onValueChange = session.focusController::setLinearManualFocus,
        )
    }
}

@Composable
private fun ExposureFeaturePage(
    session: CameraTestSession,
    states: CameraTestStates,
    exposureSliderState: SliderState,
    onExposureChange: (Float) -> Unit,
) {
    val exposure = states.exposureState
    val controller = session.exposureController
    FeatureSection("Exposure compensation") {
        FeatureRow("EV", formatExposure(exposure.exposureCompensation))
        FeatureRow(
            "EV range",
            "${formatExposure(exposure.minExposureCompensation)} - " +
                formatExposure(exposure.maxExposureCompensation),
        )
        CameraSliderRow(
            icon = Icons.Filled.Exposure,
            label = "EV ${formatExposure(exposure.exposureCompensation)}",
            sliderState = exposureSliderState,
            enabled = exposure.isAvailable,
            onValueChange = onExposureChange,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                "Set 0 EV",
                onClick = { controller.setExposureCompensation(0f) },
                enabled = exposure.isAvailable,
            )
            FeatureActionButton(
                "Reset EV",
                onClick = controller::resetExposure,
                enabled = exposure.isAvailable,
            )
        }
    }

    FeatureSection("Manual exposure, ISO & white balance") {
        FeatureRow("Manual exposure", exposure.isManualExposure.toString())
        FeatureRow(
            "Time",
            "${formatDecimal(exposure.exposureTimeMs)} ms " +
                "(${formatDecimal(exposure.minExposureTimeMs)}-${formatDecimal(exposure.maxExposureTimeMs)})",
        )
        FeatureSlider(
            label = "Exposure time (linear)",
            value = exposure.linearExposureTime,
            enabled = exposure.manualExposureSupported,
            onValueChange = controller::setLinearExposureTime,
        )
        FeatureRow("ISO", "${exposure.iso} (${exposure.minIso}-${exposure.maxIso})")
        FeatureSlider(
            label = "ISO (linear)",
            value = exposure.linearIso,
            enabled = exposure.isoSupported,
            onValueChange = controller::setLinearIso,
        )
        FeatureRow(
            "White balance",
            "${exposure.whiteBalanceMode.name}, ${exposure.colorTemperature} K " +
                "(${exposure.minColorTemperature}-${exposure.maxColorTemperature})",
        )
        FeatureSlider(
            label = "Kelvin (linear)",
            value = exposure.linearWhiteBalance,
            enabled = exposure.whiteBalanceSupported,
            onValueChange = controller::setLinearWhiteBalance,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("Auto exposure", onClick = controller::setAutoExposure)
            FeatureActionButton("Auto WB", onClick = controller::setAutoWhiteBalance)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                "Mid time",
                onClick = {
                    controller.setExposureTime(
                        (exposure.minExposureTimeMs + exposure.maxExposureTimeMs) / 2f
                    )
                },
                enabled = exposure.manualExposureSupported,
            )
            FeatureActionButton(
                "Mid ISO",
                onClick = { controller.setIso((exposure.minIso + exposure.maxIso) / 2) },
                enabled = exposure.isoSupported,
            )
            FeatureActionButton(
                "Mid Kelvin",
                onClick = {
                    controller.setColorTemperature(
                        (exposure.minColorTemperature + exposure.maxColorTemperature) / 2
                    )
                },
                enabled = exposure.whiteBalanceSupported,
            )
        }
    }
}

@Composable
private fun CaptureFeaturePage(
    session: CameraTestSession,
    states: CameraTestStates,
    config: CameraTestConfig,
    onConfigChange: (CameraTestConfig) -> Unit,
    onCapture: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val capture = states.captureState
    val photo = capture.lastPhoto
    FeatureSection("Capture") {
        FeatureRow("Available", capture.isAvailable.toString())
        FeatureRow("Capturing", capture.isCapturing.toString())
        FeatureRow("Last photo", photo?.let { "${it.width}x${it.height}, ${it.sizeBytes} B" } ?: "N/A")
        FeatureActionButton(
            text = "Capture",
            onClick = onCapture,
            enabled = capture.isAvailable && !capture.isCapturing,
        )
        if (photo != null) {
            Image(
                bitmap = photo.image,
                contentDescription = "Last captured photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
    }

    val record = states.recordState
    FeatureSection("Video recording") {
        FeatureRow("Available", record.isAvailable.toString())
        FeatureRow("Recording", record.isRecording.toString())
        FeatureRow("Audio supported", record.isAudioSupported.toString())
        FeatureRow("Audio enabled", record.isAudioEnabled.toString())
        FeatureRow("Recording audio", record.isRecordingAudio.toString())
        FeatureRow(
            "Last video",
            record.lastVideo
                ?.let { "${it.width}x${it.height}, ${it.durationMs} ms, ${it.sizeBytes} B" }
                ?: "N/A",
        )
        FeatureSwitchRow(
            label = "Record audio",
            checked = record.isAudioEnabled,
            onCheckedChange = session.recordController::setAudioEnabled,
            enabled = record.isAudioSupported,
        )
        if (record.isRecording) {
            Text(
                text = "Audio changes apply to the next recording.",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton(
                text = "Start recording",
                onClick = session.recordController::startRecording,
                enabled = record.isAvailable && !record.isRecording,
            )
            FeatureActionButton(
                text = "Stop recording",
                onClick = session.recordController::stopRecording,
                enabled = record.isRecording,
            )
        }
    }

    val videoSave = states.videoSaveState
    FeatureSection("Record storage policy & manual save") {
        FeatureRow("Saving", videoSave.isSaving.toString())
        FeatureRow("Last stored", videoSave.lastStoredVideo?.fileName ?: "N/A")
        FeatureRow("Last error", videoSave.lastError ?: "N/A")
        FeatureChoiceRow(
            options = RecordStorageMode.entries.toList(),
            selected = config.recordStorageMode,
            label = { it.name },
            onSelect = { onConfigChange(config.copy(recordStorageMode = it)) },
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureChoiceRow(
            options = VideoStorageTarget.entries.toList(),
            selected = config.recordStorageTarget,
            label = { it.name },
            enabled = { it in session.videoStorage.supportedTargets },
            onSelect = { onConfigChange(config.copy(recordStorageTarget = it)) },
        )
        FeatureActionButton(
            text = "Manual saveVideo()",
            onClick = {
                record.lastVideo?.let {
                    scope.launch {
                        session.recordController.saveVideo(it, config.recordStorageTarget)
                    }
                }
            },
            enabled = record.lastVideo != null && !videoSave.isSaving,
        )
    }

    val save = states.photoSaveState
    FeatureSection("Capture storage policy & manual save") {
        FeatureRow("Saving", save.isSaving.toString())
        FeatureRow("Last stored", save.lastStoredPhoto?.fileName ?: "N/A")
        FeatureRow("Last error", save.lastError ?: "N/A")
        FeatureChoiceRow(
            options = CaptureStorageMode.entries.toList(),
            selected = config.storageMode,
            label = { it.name },
            onSelect = { onConfigChange(config.copy(storageMode = it)) },
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureChoiceRow(
            options = PhotoStorageTarget.entries.toList(),
            selected = config.storageTarget,
            label = { it.name },
            enabled = { it in session.photoStorage.supportedTargets },
            onSelect = { onConfigChange(config.copy(storageTarget = it)) },
        )
        FeatureActionButton(
            text = "Manual savePhoto()",
            onClick = {
                photo?.let {
                    scope.launch {
                        session.captureController.savePhoto(it, config.storageTarget)
                    }
                }
            },
            enabled = photo != null,
        )
    }
}

@Composable
private fun AnalysisFeaturePage(
    states: CameraTestStates,
    config: CameraTestConfig,
    onConfigChange: (CameraTestConfig) -> Unit,
) {
    val analysis = states.analysisState
    val frame = analysis.lastFrame
    FeatureSection("Frame analysis") {
        FeatureRow("Available", analysis.isAvailable.toString())
        FeatureRow("Frames", analysis.frameCount.toString())
        FeatureRow("FPS", formatDecimal(analysis.fps, 1))
        FeatureRow(
            "Last frame",
            frame?.let { "${it.width}x${it.height}, ${it.rotationDegrees} deg" } ?: "N/A",
        )
        FeatureRow("Luminance", frame?.let { formatDecimal(it.averageLuminance) } ?: "N/A")
        FeatureSwitchRow(
            label = "Luminance analyzer (addAnalyzer)",
            checked = config.analyzerEnabled,
            onCheckedChange = { onConfigChange(config.copy(analyzerEnabled = it)) },
        )
        FeatureSwitchRow(
            label = "Raw RGBA analyzer (addRawFrameAnalyzer)",
            checked = config.rawAnalyzerEnabled,
            onCheckedChange = { onConfigChange(config.copy(rawAnalyzerEnabled = it)) },
        )
        Text(
            text = "Each enabled callback receives every analyzed frame and prints its size; " +
                "state above is tracked by the analysis module even when callbacks are off.",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun StorageFeaturePage(
    session: CameraTestSession,
    states: CameraTestStates,
) {
    val scope = rememberCoroutineScope()
    val storage = session.photoStorage
    var target by remember { mutableStateOf(PhotoStorageTarget.AppInternal) }
    var message by remember { mutableStateOf("No storage operation yet") }
    var stored by remember { mutableStateOf<List<StoredPhoto>>(emptyList()) }

    FeatureSection("PhotoStorage CRUD") {
        FeatureRow("Supported targets", storage.supportedTargets.joinToString { it.name })
        FeatureChoiceRow(
            options = PhotoStorageTarget.entries.toList(),
            selected = target,
            label = { it.name },
            enabled = { it in storage.supportedTargets },
            onSelect = { target = it },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("List") {
                scope.launch {
                    message = when (val result = storage.list(target)) {
                        is PhotoListResult.Success -> {
                            stored = result.photos
                            "List: ${result.photos.size} photo(s)"
                        }
                        is PhotoListResult.Failure -> "List failed: ${result.message}"
                    }
                }
            }
            FeatureActionButton("Save") {
                val photo = states.captureState.lastPhoto
                if (photo == null) {
                    message = "Capture a photo first"
                } else {
                    scope.launch {
                        message = when (
                            val result = storage.save(
                                PhotoSaveRequest(
                                    bytes = photo.bytes,
                                    mimeType = photo.mimeType,
                                    target = target,
                                )
                            )
                        ) {
                            is PhotoSaveResult.Success -> {
                                stored = stored + result.photo
                                "Saved: ${result.photo.fileName} (${result.photo.sizeBytes} B)"
                            }
                            is PhotoSaveResult.Failure -> "Save failed: ${result.message}"
                        }
                    }
                }
            }
            FeatureActionButton("Read") {
                val first = stored.firstOrNull()
                if (first == null) {
                    message = "List or save a photo first"
                } else {
                    scope.launch {
                        message = when (val result = storage.read(first)) {
                            is PhotoReadResult.Success ->
                                "Read: ${result.content.fileName}, ${result.content.bytes.size} B"
                            is PhotoReadResult.Failure -> "Read failed: ${result.message}"
                        }
                    }
                }
            }
            FeatureActionButton("Delete") {
                val first = stored.firstOrNull()
                if (first == null) {
                    message = "List or save a photo first"
                } else {
                    scope.launch {
                        message = when (val result = storage.delete(first)) {
                            PhotoDeleteResult.Success -> {
                                stored = stored - first
                                "Deleted: ${first.fileName}"
                            }
                            is PhotoDeleteResult.Failure -> "Delete failed: ${result.message}"
                        }
                    }
                }
            }
        }
        FeatureRow("Result", message)
        FeatureRow("Entries", stored.size.toString())
        stored.take(8).forEach { photo ->
            FeatureRow(photo.fileName, "${photo.target.name}, ${photo.sizeBytes} B")
            FeatureRow("URI", photo.uri ?: "N/A")
        }
    }

    val videoStorage = session.videoStorage
    var videoTarget by remember { mutableStateOf(VideoStorageTarget.AppInternal) }
    var videoMessage by remember { mutableStateOf("No storage operation yet") }
    var storedVideos by remember { mutableStateOf<List<StoredVideo>>(emptyList()) }

    FeatureSection("VideoStorage CRUD") {
        FeatureRow("Supported targets", videoStorage.supportedTargets.joinToString { it.name })
        FeatureChoiceRow(
            options = VideoStorageTarget.entries.toList(),
            selected = videoTarget,
            label = { it.name },
            enabled = { it in videoStorage.supportedTargets },
            onSelect = { videoTarget = it },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FeatureActionButton("List") {
                scope.launch {
                    videoMessage = when (val result = videoStorage.list(videoTarget)) {
                        is VideoListResult.Success -> {
                            storedVideos = result.videos
                            "List: ${result.videos.size} video(s)"
                        }
                        is VideoListResult.Failure -> "List failed: ${result.message}"
                    }
                }
            }
            FeatureActionButton("Save") {
                val video = states.recordState.lastVideo
                if (video == null) {
                    videoMessage = "Record a video first"
                } else {
                    scope.launch {
                        videoMessage = when (
                            val result = videoStorage.save(
                                VideoSaveRequest(
                                    bytes = video.bytes,
                                    mimeType = video.mimeType,
                                    target = videoTarget,
                                )
                            )
                        ) {
                            is VideoSaveResult.Success -> {
                                storedVideos = storedVideos + result.video
                                "Saved: ${result.video.fileName} (${result.video.sizeBytes} B)"
                            }
                            is VideoSaveResult.Failure -> "Save failed: ${result.message}"
                        }
                    }
                }
            }
            FeatureActionButton("Read") {
                val first = storedVideos.firstOrNull()
                if (first == null) {
                    videoMessage = "List or save a video first"
                } else {
                    scope.launch {
                        videoMessage = when (val result = videoStorage.read(first)) {
                            is VideoReadResult.Success ->
                                "Read: ${result.content.fileName}, ${result.content.bytes.size} B"
                            is VideoReadResult.Failure -> "Read failed: ${result.message}"
                        }
                    }
                }
            }
            FeatureActionButton("Delete") {
                val first = storedVideos.firstOrNull()
                if (first == null) {
                    videoMessage = "List or save a video first"
                } else {
                    scope.launch {
                        videoMessage = when (val result = videoStorage.delete(first)) {
                            VideoDeleteResult.Success -> {
                                storedVideos = storedVideos - first
                                "Deleted: ${first.fileName}"
                            }
                            is VideoDeleteResult.Failure -> "Delete failed: ${result.message}"
                        }
                    }
                }
            }
        }
        FeatureRow("Result", videoMessage)
        FeatureRow("Entries", storedVideos.size.toString())
        storedVideos.take(8).forEach { video ->
            FeatureRow(video.fileName, "${video.target.name}, ${video.sizeBytes} B")
            FeatureRow("URI", video.uri ?: "N/A")
        }
    }
}

@Composable
private fun LogsFeaturePage(
    states: CameraTestStates,
    logLevel: LogLevel,
    onLogLevelChange: (LogLevel) -> Unit,
) {
    FeatureSection("Diagnostics & CameraLogger") {
        FeatureRow("Platform", getPlatform().name)
        FeatureRow("Preview overlay", getPlatform().supportsPreviewOverlay.toString())
        FeatureRow("Log level", logLevel.name)
        FeatureChoiceRow(
            options = LogLevel.entries.toList(),
            selected = logLevel,
            label = { it.name },
            onSelect = onLogLevelChange,
        )
        FeatureActionButton("Clear logs", onClick = CameraLogger::clearLogs)
        FeatureRow("Entries", states.logs.size.toString())
    }
    FeatureSection("Recent logs") {
        val recent = states.logs.takeLast(20).asReversed()
        if (recent.isEmpty()) {
            Text(
                text = "No logs yet",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
            )
        }
        recent.forEach { entry ->
            Text(
                text = entry,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun FeatureSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title.uppercase(),
            color = CameraAccent,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        content()
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.12f)),
        )
        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun FeatureRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.weight(0.45f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.55f),
        )
    }
}

@Composable
private fun FeatureActionButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 32.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (highlighted) CameraAccent else Color.White.copy(alpha = 0.12f),
            contentColor = if (highlighted) Color.Black else Color.White,
            disabledContainerColor = Color.White.copy(alpha = 0.06f),
            disabledContentColor = Color.White.copy(alpha = 0.35f),
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun <T> FeatureChoiceRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: (T) -> Boolean = { true },
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            FeatureActionButton(
                text = label(option),
                onClick = { onSelect(option) },
                enabled = enabled(option),
                highlighted = option == selected,
            )
        }
    }
}

@Composable
private fun FeatureSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun FeatureSlider(
    label: String,
    value: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    val sliderState = rememberSliderState(value = value, trackRange = 0f..1f)
    LaunchedEffect(value, sliderState.isDragging) {
        if (!sliderState.isDragging) {
            sliderState.value = value
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.5f),
        )
        Slider(
            state = sliderState,
            enabled = enabled,
            colors = cameraSliderColors(),
            onValueChange = { newValue ->
                sliderState.value = newValue
                onValueChange(newValue)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PreviewTransformSettings(
    settings: CameraSettings,
    onAspectRatioChange: (PreviewAspectRatio) -> Unit,
    onScaleChange: (PreviewScale) -> Unit,
    onRotationChange: (PreviewRotation) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Aspect ratio",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureChoiceRow(
            options = PreviewAspectRatio.options,
            selected = settings.previewAspectRatio,
            label = { it.displayName },
            onSelect = onAspectRatioChange,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Preview scale",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureChoiceRow(
            options = PreviewScale.options,
            selected = settings.previewScale,
            label = { it.displayName },
            onSelect = onScaleChange,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Preview rotation",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.6f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        FeatureChoiceRow(
            options = PreviewRotation.options,
            selected = settings.previewRotation,
            label = { it.displayName },
            onSelect = onRotationChange,
        )
    }
}

@Composable
private fun ResolutionSelector(
    previewResolution: PreviewResolution,
    onPreviewResolutionChange: (PreviewResolution) -> Unit,
) {
    var resolutionMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.AspectRatio,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Resolution",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.width(86.dp),
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.12f),
                contentColor = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Select preview resolution",
                        onClick = { resolutionMenuExpanded = true },
                    )
                    .semantics {
                        contentDescription = "Preview resolution ${previewResolution.displayName}"
                    },
            ) {
                Row(
                    modifier = Modifier.padding(
                        start = 12.dp,
                        end = 6.dp,
                        top = 8.dp,
                        bottom = 8.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = previewResolution.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            DropdownMenu(
                expanded = resolutionMenuExpanded,
                onDismissRequest = { resolutionMenuExpanded = false },
            ) {
                PreviewResolution.options.forEach { resolution ->
                    DropdownMenuItem(
                        text = { Text(resolution.displayName) },
                        onClick = {
                            resolutionMenuExpanded = false
                            onPreviewResolutionChange(resolution)
                        },
                        leadingIcon = {
                            if (resolution == previewResolution) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Spacer(modifier = Modifier.size(18.dp))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraSliderRow(
    icon: ImageVector,
    label: String,
    sliderState: SliderState,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(86.dp),
        )
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            enabled = enabled,
            colors = cameraSliderColors(),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CameraGridOverlay() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val lineColor = Color.White.copy(alpha = 0.35f)
        val strokeWidth = 1.dp.toPx()
        val thirdWidth = size.width / 3f
        val thirdHeight = size.height / 3f

        drawLine(lineColor, Offset(thirdWidth, 0f), Offset(thirdWidth, size.height), strokeWidth)
        drawLine(lineColor, Offset(thirdWidth * 2f, 0f), Offset(thirdWidth * 2f, size.height), strokeWidth)
        drawLine(lineColor, Offset(0f, thirdHeight), Offset(size.width, thirdHeight), strokeWidth)
        drawLine(lineColor, Offset(0f, thirdHeight * 2f), Offset(size.width, thirdHeight * 2f), strokeWidth)
    }
}

@Composable
private fun CameraTopBar(
    torchState: TorchState,
    previewActive: Boolean,
    controlsPanelVisible: Boolean,
    onToggleTorch: () -> Unit,
    onTogglePreview: () -> Unit,
    onToggleControlsPanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.3f))
                .clickable(
                    enabled = torchState != TorchState.Unavailable,
                    role = Role.Button,
                    onClickLabel = torchDescription(torchState),
                    onClick = onToggleTorch,
                )
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .semantics { contentDescription = torchDescription(torchState) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (torchState == TorchState.On) {
                    Icons.Filled.FlashOn
                } else {
                    Icons.Filled.FlashOff
                },
                contentDescription = null,
                tint = when {
                    torchState == TorchState.On -> CameraAccent
                    torchState == TorchState.Unavailable -> Color.White.copy(alpha = 0.35f)
                    else -> Color.White
                },
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = when (torchState) {
                    TorchState.On -> "On"
                    TorchState.Off -> "Off"
                    TorchState.Unavailable -> "N/A"
                },
                color = if (torchState == TorchState.Unavailable) {
                    Color.White.copy(alpha = 0.35f)
                } else {
                    Color.White
                },
                style = MaterialTheme.typography.labelSmall,
            )
        }

        Text(
            text = "HDR",
            modifier = Modifier
                .align(Alignment.Center)
                .semantics { contentDescription = "HDR placeholder" },
            color = Color.White.copy(alpha = 0.75f),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CameraIconButton(
                icon = if (previewActive) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                description = if (previewActive) {
                    "Stop camera preview"
                } else {
                    "Start camera preview"
                },
                onClick = onTogglePreview,
            )

            CameraIconButton(
                icon = Icons.Filled.Settings,
                description = if (controlsPanelVisible) {
                    "Close camera controls"
                } else {
                    "Open camera controls"
                },
                onClick = onToggleControlsPanel,
                highlighted = controlsPanelVisible,
            )
        }
    }
}

@Composable
private fun CameraBottomPanel(
    statusMessage: String?,
    lens: CameraLens,
    captureState: CaptureState,
    onSwitchLens: () -> Unit,
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        if (statusMessage != null) {
            Text(
                text = statusMessage,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        CameraModePlaceholderRow()

        Spacer(modifier = Modifier.height(6.dp))

        CameraBottomControls(
            cameraLens = lens,
            captureState = captureState,
            onSwitchLens = onSwitchLens,
            onCapture = onCapture,
        )
    }
}

@Composable
private fun CameraModePlaceholderRow() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CameraModePlaceholderChip(label = "Video")
        Spacer(modifier = Modifier.width(24.dp))
        CameraModePlaceholderChip(label = "Photo", selected = true)
        Spacer(modifier = Modifier.width(24.dp))
        CameraModePlaceholderChip(label = "Portrait")
    }
}

@Composable
private fun CameraModePlaceholderChip(
    label: String,
    selected: Boolean = false,
) {
    Text(
        text = label.uppercase(),
        color = if (selected) CameraAccent else Color.White.copy(alpha = 0.7f),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier.semantics {
            contentDescription = "$label mode placeholder"
        },
    )
}

@Composable
private fun CameraBottomControls(
    cameraLens: CameraLens,
    captureState: CaptureState,
    onSwitchLens: () -> Unit,
    onCapture: () -> Unit,
) {
    val captureEnabled = captureState.isAvailable && !captureState.isCapturing
    val lastPhoto = captureState.lastPhoto

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.12f))
                .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (lastPhoto != null) {
                Image(
                    bitmap = lastPhoto.image,
                    contentDescription = "Captured photo preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = "Gallery placeholder",
                    tint = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(68.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = captureEnabled,
                    role = Role.Button,
                    onClickLabel = "Take photo",
                    onClick = onCapture,
                )
                .border(
                    width = 4.dp,
                    color = Color.White.copy(alpha = if (captureEnabled) 1f else 0.4f),
                    shape = CircleShape,
                )
                .padding(6.dp)
                .background(
                    color = Color.White.copy(alpha = if (captureEnabled) 0.85f else 0.35f),
                    shape = CircleShape,
                )
                .semantics { contentDescription = "Shutter button" },
            contentAlignment = Alignment.Center,
        ) {
            if (captureState.isCapturing) {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = CameraAccent,
                    strokeWidth = 2.dp,
                )
            }
        }

        CameraIconButton(
            icon = Icons.Filled.Cameraswitch,
            description = if (cameraLens == CameraLens.BACK) {
                "Switch to front camera"
            } else {
                "Switch to back camera"
            },
            onClick = onSwitchLens,
            modifier = Modifier.align(Alignment.CenterEnd),
            buttonSize = 48.dp,
            backgroundAlpha = 0.35f,
        )
    }
}

@Composable
private fun CameraIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    buttonSize: Dp = 44.dp,
    backgroundAlpha: Float = 0.45f,
) {
    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(
                if (highlighted) CameraAccent else Color.Black.copy(alpha = backgroundAlpha)
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> Color.White.copy(alpha = 0.35f)
                highlighted -> Color.Black
                else -> Color.White
            },
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun cameraSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = CameraAccent,
    activeTrackColor = CameraAccent,
    inactiveTrackColor = Color.White.copy(alpha = 0.35f),
    disabledThumbColor = Color.White.copy(alpha = 0.25f),
    disabledActiveTrackColor = Color.White.copy(alpha = 0.25f),
    disabledInactiveTrackColor = Color.White.copy(alpha = 0.15f),
)

private fun torchDescription(state: TorchState): String = when (state) {
    TorchState.On -> "Turn torch off"
    TorchState.Off -> "Turn torch on"
    TorchState.Unavailable -> "Torch unavailable"
}

private fun cameraStatusMessage(state: CameraPreviewState): String? = when (state) {
    CameraPreviewState.Active -> null
    CameraPreviewState.Starting -> "Starting camera..."
    CameraPreviewState.Idle -> "Preview stopped"
    is CameraPreviewState.Failed -> state.message
}

private fun cameraPreviewStateLabel(state: CameraPreviewState): String = when (state) {
    CameraPreviewState.Active -> "Active"
    CameraPreviewState.Starting -> "Starting"
    CameraPreviewState.Idle -> "Idle"
    is CameraPreviewState.Failed -> "Failed: ${state.message}"
}

@Composable
private fun CameraPreviewPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF202024)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Camera Preview",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.7f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun CameraPreviewLayoutPreview() {
    MaterialTheme {
        CameraPreviewLayout(
            cameraState = CameraState(
                lens = CameraLens.BACK,
                previewState = CameraPreviewState.Active,
            ),
            lens = CameraLens.BACK,
            torchState = TorchState.Off,
            captureState = CaptureState(isAvailable = true),
            overlayControls = true,
            showGrid = true,
            onStart = {},
            onStop = {},
            onSwitchLens = {},
            onToggleTorch = {},
            onCapture = {},
            previewContent = { CameraPreviewPlaceholder() },
            featurePanel = { modifier ->
                Surface(modifier = modifier.fillMaxWidth(), color = Color(0xF218181C)) {
                    Text("Feature test pages", color = Color.White)
                }
            },
        )
    }
}

private fun formatExposure(ev: Float): String {
    val tenths = (ev * 10f).roundToInt()
    val sign = when {
        tenths > 0 -> "+"
        tenths < 0 -> "-"
        else -> ""
    }
    val absolute = abs(tenths)
    return "$sign${absolute / 10}.${absolute % 10}"
}

private fun formatDecimal(value: Float, decimals: Int = 2): String {
    val factor = if (decimals == 1) 10 else 100
    val scaled = (value * factor).roundToInt()
    val absolute = abs(scaled)
    val sign = if (scaled < 0) "-" else ""
    val fraction = (absolute % factor).toString().padStart(if (decimals == 1) 1 else 2, '0')
    return "$sign${absolute / factor}.$fraction"
}
