package org.example.kmpcamera

import CameraPreviewScreen
import CameraPreviewViewModel
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Log.i("Camera", "Camera permission granted successfully")
        } else {
            Log.e("Camera", "User denied camera permission")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        requestCameraPermission()

        setContent {
            CameraPreviewScreen()
        }
    }

    fun requestCameraPermission() {
        val permission = Manifest.permission.CAMERA

        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            Log.i("Camera", "Camera permission already granted")
            return
        }

        if (shouldShowRequestPermissionRationale(permission)) {
            Log.w("Camera", "Need to explain why camera permission is needed")
        }

        cameraPermissionLauncher.launch(permission)
    }
}
