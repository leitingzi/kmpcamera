package org.example.kmpcamera

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class CameraPermissionHandler(
    private val activity: ComponentActivity,
    private val onPermissionResult: (Boolean) -> Unit
) {
    private val permission = Manifest.permission.CAMERA

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        onPermissionResult(isGranted)
    }

    fun requestPermission() {
        if (hasPermission()) {
            onPermissionResult(true)
            return
        }

        if (ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
            Log.w("Camera", "Need to explain why camera permission is needed")
        }

        permissionLauncher.launch(permission)
    }

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED
    }
}