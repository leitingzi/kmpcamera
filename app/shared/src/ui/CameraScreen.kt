package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import rememberCameraPreviewScope
import rememberCameraSettingsStore
import rememberExposureController
import rememberTorchController
import rememberZoomController
import toggle
import type.ExposureState
import type.TorchState
import type.ZoomState
import types.CameraLens
import types.CameraPreviewState
import types.CameraStartConfig
import types.CameraState
import types.PreviewResolution
import kotlin.math.abs
import kotlin.math.roundToInt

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
    var showSettings by remember { mutableStateOf(false) }

    val startConfig = remember(settings.previewResolution) {
        CameraStartConfig(
            lens = CameraLens.BACK,
            previewFps = IntRange(15, 24),
            previewResolution = settings.previewResolution,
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

    CameraPreviewLayout(
        cameraState = cameraState,
        previewResolution = settings.previewResolution,
        torchState = torchState,
        zoomState = zoomState,
        zoomSliderState = zoomSliderState,
        exposureState = exposureState,
        exposureSliderState = exposureSliderState,
        onStart = camera::start,
        onStop = camera::stop,
        onOpenSettings = { showSettings = true },
        onToggleTorch = torchController::toggle,
        onZoomChange = { value ->
            zoomSliderState.value = value
            zoomController.setLinearZoom(value)
        },
        onExposureChange = { value ->
            exposureSliderState.value = value
            exposureController.setLinearExposure(value)
        },
        previewContent = {
            CameraPreviewScreen(
                scope = camera,
                modifier = Modifier.fillMaxSize()
            )
        },
    )

    if (showSettings) {
        PreviewResolutionSettingsDialog(
            selectedResolution = settings.previewResolution,
            onSelectResolution = settingsStore::setPreviewResolution,
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun CameraPreviewLayout(
    cameraState: CameraState,
    previewResolution: PreviewResolution,
    torchState: TorchState,
    zoomState: ZoomState,
    zoomSliderState: SliderState,
    exposureState: ExposureState,
    exposureSliderState: SliderState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleTorch: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onExposureChange: (Float) -> Unit,
    previewContent: @Composable () -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize()
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp)
            ) {
                Text(
                    text = "Camera State: $cameraState",
                    style = MaterialTheme.typography.bodyLarge
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(onClick = onStart) {
                        Text("Start Camera")
                    }

                    Button(onClick = onStop) {
                        Text("Close Camera")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Text("Camera Settings")
                    }

                    Text(
                        text = "Preview Resolution: ${previewResolution.displayName}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onToggleTorch,
                    enabled = torchState != TorchState.Unavailable
                ) {
                    Text("Torch: $torchState")
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (zoomState.isAvailable) {
                        "Zoom: ${zoomState.zoomRatio}x"
                    } else {
                        "Zoom: Unavailable"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                Slider(
                    state = zoomSliderState,
                    onValueChange = onZoomChange,
                    enabled = zoomState.isAvailable,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = if (exposureState.isAvailable) {
                        "Exposure: ${formatExposure(exposureState.exposureCompensation)} EV"
                    } else {
                        "Exposure: Unavailable"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                Slider(
                    state = exposureSliderState,
                    onValueChange = onExposureChange,
                    enabled = exposureState.isAvailable,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
            ) {
                previewContent()
            }
        }
    }
}

@Composable
private fun CameraPreviewPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Camera Preview",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            previewResolution = PreviewResolution.RECOMMENDED,
            torchState = TorchState.Off,
            zoomState = zoomState,
            zoomSliderState = zoomSliderState,
            exposureState = exposureState,
            exposureSliderState = exposureSliderState,
            onStart = {},
            onStop = {},
            onOpenSettings = {},
            onToggleTorch = {},
            onZoomChange = { zoomSliderState.value = it },
            onExposureChange = { exposureSliderState.value = it },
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
