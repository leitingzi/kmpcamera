package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
import CameraPreviewViewModel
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

    Scaffold(
        modifier = Modifier.fillMaxSize()
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
        ) {
            CameraPreviewScreen(
                viewModel = viewModel,
                modifier = Modifier.fillMaxSize(),
                startConfig = CameraStartConfig()
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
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
            }
        }
    }
}