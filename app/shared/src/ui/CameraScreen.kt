package org.example.kmpcamera.ui

import CameraPermissionInterceptor
import CameraPreviewScreen
import CameraPreviewViewModel
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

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

    CameraPreviewScreen(
        viewModel = viewModel,
        modifier = Modifier.fillMaxSize()
    )
}