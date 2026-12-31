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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import rememberCameraPreviewScope
import rememberTorchController
import rememberZoomController
import toggle
import type.TorchState
import type.ZoomState
import types.CameraLens
import types.CameraPreviewState
import types.CameraStartConfig
import types.CameraState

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
    val startConfig = remember {
        CameraStartConfig(
            lens = CameraLens.BACK,
            previewFps = IntRange(15, 24),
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

    CameraPreviewLayout(
        cameraState = cameraState,
        torchState = torchState,
        zoomState = zoomState,
        zoomSliderState = zoomSliderState,
        onStart = camera::start,
        onStop = camera::stop,
        onToggleTorch = torchController::toggle,
        onZoomChange = { value ->
            zoomSliderState.value = value
            zoomController.setLinearZoom(value)
        },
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
    torchState: TorchState,
    zoomState: ZoomState,
    zoomSliderState: SliderState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onToggleTorch: () -> Unit,
    onZoomChange: (Float) -> Unit,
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

    MaterialTheme {
        CameraPreviewLayout(
            cameraState = CameraState(
                lens = CameraLens.BACK,
                previewState = CameraPreviewState.Active,
            ),
            torchState = TorchState.Off,
            zoomState = zoomState,
            zoomSliderState = zoomSliderState,
            onStart = {},
            onStop = {},
            onToggleTorch = {},
            onZoomChange = { zoomSliderState.value = it },
            previewContent = { CameraPreviewPlaceholder() },
        )
    }
}
