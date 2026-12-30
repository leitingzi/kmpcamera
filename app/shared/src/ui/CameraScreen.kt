package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
import CameraPreviewViewModel
import TorchState
import rememberCameraPreviewController
import rememberTorchController
import toggle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
    val viewModel = viewModel { CameraPreviewViewModel() }
    val controller = rememberCameraPreviewController()
    val torchController = rememberTorchController(controller)
    val torchState by torchController.state.collectAsStateWithLifecycle()
    val startConfig = CameraStartConfig(
        previewFps = IntRange(15, 24)
    )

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

                val state by viewModel.state.collectAsStateWithLifecycle()

                Text(
                    text = "Camera State: $state",
                    style = MaterialTheme.typography.bodyLarge
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Button(
                        onClick = { viewModel.start() }
                    ) {
                        Text("Start Camera")
                    }

                    Button(
                        onClick = { viewModel.stop() }
                    ) {
                        Text("Close Camera")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = { torchController.toggle() },
                    enabled = torchState != TorchState.Unavailable
                ) {
                    Text("Torch: $torchState")
                }
            }

            CameraPreviewScreen(
                viewModel = viewModel,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                startConfig = startConfig,
                controller = controller
            )
        }
    }
}