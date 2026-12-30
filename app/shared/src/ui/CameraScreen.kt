package org.example.kmpcamera.ui

import CameraPreviewScreen
import CameraPreviewViewModel
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun CameraScreen() {
    CameraPreviewScreen(
        viewModel = viewModel { CameraPreviewViewModel() },
        modifier = Modifier.fillMaxSize()
    )
}