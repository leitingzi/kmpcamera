package org.example.kmpcamera

import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSLog
import platform.UIKit.UIViewController

@Suppress("unused", "FunctionName")
fun ViewController(): UIViewController {

    CameraPermissionHandler.requestPermission { isGranted ->
        if (isGranted) {
            NSLog("Camera permission granted successfully")
        } else {
            NSLog("User denied camera permission")
        }
    }

    return ComposeUIViewController {
        App()
    }
}
