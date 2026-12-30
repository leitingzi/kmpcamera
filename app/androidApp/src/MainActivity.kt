package org.example.kmpcamera

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {

    private lateinit var cameraPermissionHandler: CameraPermissionHandler

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        cameraPermissionHandler = CameraPermissionHandler(this) { isGranted ->
            if (isGranted) {
                Log.i("Camera", "Camera permission granted successfully")
            } else {
                Log.e("Camera", "User denied camera permission")
            }
        }

        setContent {
            App()
        }
    }
}
