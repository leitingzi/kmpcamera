package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
import type.TorchState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import rememberCameraPreviewScope
import rememberTorchController
import rememberZoomController
import toggle
import types.CameraLens
import types.CameraStartConfig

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

    Scaffold(
        modifier = Modifier.fillMaxSize()
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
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
                    Button(onClick = camera::start) {
                        Text("Start Camera")
                    }

                    Button(onClick = camera::stop) {
                        Text("Close Camera")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = torchController::toggle,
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
                    value = zoomState.linearZoom,
                    onValueChange = zoomController::setLinearZoom,
                    enabled = zoomState.isAvailable,
                    valueRange = 0f..1f,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            CameraPreviewScreen(
                scope = camera,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}