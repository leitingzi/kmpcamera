package org.example.kmpcamera

import androidx.compose.ui.window.ComposeViewport

fun main() {
    CameraPermissionHandler.requestPermission { isGranted ->
        if (isGranted) {
            println("Camera permission granted successfully")
        } else {
            println("User denied camera permission")
        }
    }

    ComposeViewport {
        App()
    }
}
