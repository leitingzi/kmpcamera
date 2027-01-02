import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Maps the shared [Permission] values to Android runtime permissions. */
object PermissionHandler {

    fun androidPermissions(permission: Permission): List<String> = when (permission) {
        Permission.Camera -> listOf(Manifest.permission.CAMERA)
        Permission.Microphone -> listOf(Manifest.permission.RECORD_AUDIO)
        Permission.PhotoLibrary -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        Permission.Location -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        // Before API 33 notifications do not need a runtime permission.
        Permission.Notifications -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            emptyList()
        }
    }

    fun isSupported(context: Context, permission: Permission): Boolean {
        if (!isDeclared(context, permission)) {
            CameraLogger.warn("$permission is not declared in the AndroidManifest.xml")
            return false
        }

        return if (permission == Permission.Camera) {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            manager.cameraIdList.isNotEmpty()
        } else {
            true
        }
    }

    fun hasPermission(context: Context, permission: Permission): Boolean =
        androidPermissions(permission).all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun isDeclared(context: Context, permission: Permission): Boolean {
        val requested = try {
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
        } catch (t: Throwable) {
            CameraLogger.warn("Failed to read declared permissions: ${t.message}")
            return true
        }

        val declared = requested.orEmpty()
        return androidPermissions(permission).all { declared.contains(it) }
    }
}
