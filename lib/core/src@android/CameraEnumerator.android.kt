import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import types.CameraDeviceInfo
import types.CameraLens

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraEnumerator(private val appContext: Context) {
    actual suspend fun enumerate(): List<CameraDeviceInfo> {
        val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: run {
                CameraLogger.warn("CameraManager unavailable")
                return emptyList()
            }

        return runCatching { manager.cameraIdList }.getOrElse { throwable ->
            CameraLogger.error("Failed to enumerate camera IDs: ${throwable.message}", throwable)
            emptyArray()
        }.map { id ->
            val lens = cameraLensForId(appContext, id)
            CameraDeviceInfo(
                id = id,
                displayName = when (lens) {
                    CameraLens.BACK -> "Back camera ($id)"
                    CameraLens.FRONT -> "Front camera ($id)"
                    null -> "Camera $id"
                },
                lens = lens,
            )
        }
    }
}

@Composable
actual fun rememberCameraEnumerator(): CameraEnumerator {
    val context = LocalContext.current.applicationContext
    return remember(context) { CameraEnumerator(context) }
}

/** Resolves the facing direction of a Camera2 camera ID, or null when unknown / external. */
internal fun cameraLensForId(context: Context, cameraId: String): CameraLens? {
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
    val facing = runCatching {
        manager.getCameraCharacteristics(cameraId).get(CameraCharacteristics.LENS_FACING)
    }.onFailure {
        CameraLogger.warn("Failed to read camera characteristics for $cameraId: ${it.message}", it)
    }.getOrNull()
    return when (facing) {
        CameraMetadata.LENS_FACING_BACK -> CameraLens.BACK
        CameraMetadata.LENS_FACING_FRONT -> CameraLens.FRONT
        else -> null
    }
}
