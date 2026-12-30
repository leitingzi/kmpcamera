package org.example.kmpcamera

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import org.example.kmpcamera.ui.CameraScreen
import org.jetbrains.compose.reload.DevelopmentEntryPoint

@Composable
@DevelopmentEntryPoint
fun App() {
    MaterialTheme {
        CameraScreen()
    }
}
