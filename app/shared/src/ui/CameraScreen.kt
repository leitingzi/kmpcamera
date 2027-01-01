package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import org.example.kmpcamera.getPlatform
import rememberCameraPreviewScope
import rememberCameraSettingsStore
import rememberCaptureController
import rememberExposureController
import rememberFrameAnalysisController
import rememberTorchController
import rememberZoomController
import toggle
import type.CaptureState
import type.CaptureStorageMode
import type.CaptureStoragePolicy
import type.ExposureState
import type.FrameAnalyzer
import type.TorchState
import type.ZoomState
import types.CameraLens
import types.CameraPreviewState
import types.CameraStartConfig
import types.CameraState
import types.PreviewResolution
import kotlin.math.abs
import kotlin.math.roundToInt

private val CameraAccent = Color(0xFFF5D600)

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
    var lens by remember { mutableStateOf(CameraLens.BACK) }
    val overlayControls = remember { getPlatform().supportsPreviewOverlay }

    val startConfig = remember(settings.previewResolution, lens, settings.mirrorPreview) {
        CameraStartConfig(
            lens = lens,
            previewFps = IntRange(15, 24),
            previewResolution = settings.previewResolution,
            mirrorPreview = settings.mirrorPreview,
        )
    }
    val camera = rememberCameraPreviewScope(startConfig = startConfig)
    val cameraState by camera.state.collectAsStateWithLifecycle()

    val torchController = rememberTorchController(camera.controller)
    val torchState by torchController.state.collectAsStateWithLifecycle()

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

    val captureController = rememberCaptureController(
        previewController = camera.controller,
        storagePolicy = CaptureStoragePolicy(mode = CaptureStorageMode.Device),
    )
    val captureState by captureController.state.collectAsStateWithLifecycle()

    rememberFrameAnalysisController(
        previewController = camera.controller,
        analyzer = FrameAnalyzer { frame ->
            println("Frame size: ${frame.width}x${frame.height}")
        },
    )

    CameraPreviewLayout(
        cameraState = cameraState,
        lens = lens,
        previewResolution = settings.previewResolution,
        onPreviewResolutionChange = settingsStore::setPreviewResolution,
        mirrorPreview = settings.mirrorPreview,
        onMirrorPreviewChange = settingsStore::setMirrorPreview,
        torchState = torchState,
        zoomState = zoomState,
        zoomSliderState = zoomSliderState,
        exposureState = exposureState,
        exposureSliderState = exposureSliderState,
        captureState = captureState,
        overlayControls = overlayControls,
        onStart = camera::start,
        onStop = camera::stop,
        onSwitchLens = {
            lens = if (lens == CameraLens.BACK) CameraLens.FRONT else CameraLens.BACK
        },
        onToggleTorch = torchController::toggle,
        onZoomChange = { value ->
            zoomSliderState.value = value
            zoomController.setLinearZoom(value)
        },
        onExposureChange = { value ->
            exposureSliderState.value = value
            exposureController.setLinearExposure(value)
        },
        onCapture = captureController::capture,
        previewContent = {
            CameraPreviewScreen(
                scope = camera,
                modifier = Modifier.fillMaxSize()
            )
        },
    )
}

@Composable
private fun CameraPreviewLayout(
    cameraState: CameraState,
    lens: CameraLens,
    previewResolution: PreviewResolution,
    onPreviewResolutionChange: (PreviewResolution) -> Unit,
    mirrorPreview: Boolean,
    onMirrorPreviewChange: (Boolean) -> Unit,
    torchState: TorchState,
    zoomState: ZoomState,
    zoomSliderState: SliderState,
    exposureState: ExposureState,
    exposureSliderState: SliderState,
    captureState: CaptureState,
    overlayControls: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSwitchLens: () -> Unit,
    onToggleTorch: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onExposureChange: (Float) -> Unit,
    onCapture: () -> Unit,
    previewContent: @Composable () -> Unit,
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

                CameraGridOverlay()

                AnimatedVisibility(
                    visible = controlsPanelVisible,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(start = 12.dp, end = 12.dp, top = 62.dp),
                    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                ) {
                    CameraControlsPanel(
                        previewResolution = previewResolution,
                        onPreviewResolutionChange = onPreviewResolutionChange,
                        mirrorPreview = mirrorPreview,
                        onMirrorPreviewChange = onMirrorPreviewChange,
                        zoomState = zoomState,
                        zoomSliderState = zoomSliderState,
                        exposureState = exposureState,
                        exposureSliderState = exposureSliderState,
                        onZoomChange = onZoomChange,
                        onExposureChange = onExposureChange,
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                    CameraControlsPanel(
                        previewResolution = previewResolution,
                        onPreviewResolutionChange = onPreviewResolutionChange,
                        mirrorPreview = mirrorPreview,
                        onMirrorPreviewChange = onMirrorPreviewChange,
                        zoomState = zoomState,
                        zoomSliderState = zoomSliderState,
                        exposureState = exposureState,
                        exposureSliderState = exposureSliderState,
                        onZoomChange = onZoomChange,
                        onExposureChange = onExposureChange,
                        modifier = Modifier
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
                    CameraGridOverlay()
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
private fun CameraControlsPanel(
    previewResolution: PreviewResolution,
    onPreviewResolutionChange: (PreviewResolution) -> Unit,
    mirrorPreview: Boolean,
    onMirrorPreviewChange: (Boolean) -> Unit,
    zoomState: ZoomState,
    zoomSliderState: SliderState,
    exposureState: ExposureState,
    exposureSliderState: SliderState,
    onZoomChange: (Float) -> Unit,
    onExposureChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var resolutionMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        color = Color(0xF218181C),
        contentColor = Color.White,
        tonalElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            CameraSliderRow(
                icon = Icons.Filled.ZoomIn,
                label = if (zoomState.isAvailable) {
                    "Zoom ${zoomState.zoomRatio}x"
                } else {
                    "Zoom N/A"
                },
                sliderState = zoomSliderState,
                enabled = zoomState.isAvailable,
                onValueChange = onZoomChange,
            )

            CameraSliderRow(
                icon = Icons.Filled.Exposure,
                label = if (exposureState.isAvailable) {
                    "EV ${formatExposure(exposureState.exposureCompensation)}"
                } else {
                    "Exposure N/A"
                },
                sliderState = exposureSliderState,
                enabled = exposureState.isAvailable,
                onValueChange = onExposureChange,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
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
                                contentDescription =
                                    "Preview resolution ${previewResolution.displayName}"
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Flip,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Mirror",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = mirrorPreview,
                    onCheckedChange = onMirrorPreviewChange,
                    modifier = Modifier.semantics {
                        contentDescription = if (mirrorPreview) {
                            "Preview mirror on"
                        } else {
                            "Preview mirror off"
                        }
                    },
                )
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
    val zoomState = remember {
        ZoomState(
            zoomRatio = 1.5f,
            minZoomRatio = 1f,
            maxZoomRatio = 4f,
        )
    }
    val zoomSliderState = rememberSliderState(
        value = zoomState.linearZoom,
        trackRange = 0f..1f,
    )
    val exposureState = remember {
        ExposureState(
            exposureCompensation = 0.5f,
            minExposureCompensation = -2f,
            maxExposureCompensation = 2f,
        )
    }
    val exposureSliderState = rememberSliderState(
        value = exposureState.linearExposure,
        trackRange = 0f..1f,
    )

    MaterialTheme {
        CameraPreviewLayout(
            cameraState = CameraState(
                lens = CameraLens.BACK,
                previewState = CameraPreviewState.Active,
            ),
            lens = CameraLens.BACK,
            previewResolution = PreviewResolution.RECOMMENDED,
            onPreviewResolutionChange = {},
            mirrorPreview = false,
            onMirrorPreviewChange = {},
            torchState = TorchState.Off,
            zoomState = zoomState,
            zoomSliderState = zoomSliderState,
            exposureState = exposureState,
            exposureSliderState = exposureSliderState,
            captureState = CaptureState(isAvailable = true),
            overlayControls = true,
            onStart = {},
            onStop = {},
            onSwitchLens = {},
            onToggleTorch = {},
            onZoomChange = { zoomSliderState.value = it },
            onExposureChange = { exposureSliderState.value = it },
            onCapture = {},
            previewContent = { CameraPreviewPlaceholder() },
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
