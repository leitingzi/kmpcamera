package org.example.kmpcamera

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

@Suppress("unused", "FunctionName")
fun ViewController(): UIViewController {
    return ComposeUIViewController {
        App()
    }
}
