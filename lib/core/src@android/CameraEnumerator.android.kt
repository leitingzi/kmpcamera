import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraLensInfo
import types.CameraLensType
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.hypot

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
                lenses = physicalLensesForId(appContext, id),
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

/**
 * Lists the physical camera IDs of a logical multi-camera on Android 9+. Returns an empty set
 * for single-lens cameras, on older Android versions, and when characteristics cannot be read.
 */
internal fun physicalCameraIdsForId(context: Context, cameraId: String): Set<String> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptySet()
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptySet()
    return runCatching {
        manager.getCameraCharacteristics(cameraId).physicalCameraIds
    }.onFailure {
        CameraLogger.warn("Failed to read physical camera IDs for $cameraId: ${it.message}", it)
    }.getOrNull()?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
}

/**
 * Enumerates the physical lenses of a logical multi-camera. Each lens type is derived from its
 * diagonal field of view (focal length + physical sensor size); lenses are ordered widest first.
 */
internal fun physicalLensesForId(context: Context, cameraId: String): List<CameraLensInfo> {
    val physicalIds = physicalCameraIdsForId(context, cameraId)
    if (physicalIds.isEmpty()) return emptyList()
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyList()

    return physicalIds
        .mapNotNull { id ->
            val fov = runCatching {
                manager.getCameraCharacteristics(id).let(::diagonalFovDegrees)
            }.onFailure {
                CameraLogger.warn("Failed to read physical lens $id: ${it.message}", it)
            }.getOrNull()
            val type = classifyPhysicalLensFov(fov)
            val info = CameraLensInfo(
                id = id,
                displayName = "${physicalLensLabel(type)} ($id)",
                type = type,
            )
            Triple(id, fov, info)
        }
        .sortedWith(
            compareByDescending<Triple<String, Float?, CameraLensInfo>> { it.second ?: -1f }
                .thenBy { it.first }
        )
        .map { it.third }
}

internal fun physicalLensLabel(type: CameraLensType): String = when (type) {
    CameraLensType.ULTRA_WIDE -> "Ultra-wide lens"
    CameraLensType.WIDE -> "Wide lens"
    CameraLensType.TELEPHOTO -> "Telephoto lens"
    CameraLensType.UNKNOWN -> "Lens"
}

internal const val ULTRA_WIDE_DIAGONAL_FOV_DEGREES = 95f
internal const val TELEPHOTO_DIAGONAL_FOV_DEGREES = 55f

/**
 * Classifies a physical lens by its diagonal field of view. Typical diagonal fields of view:
 * main wide cameras are roughly 60°–90°, ultra-wide lenses about 95°–120°, and telephoto lenses
 * below roughly 55°.
 */
internal fun classifyPhysicalLensFov(fovDegrees: Float?): CameraLensType = when {
    fovDegrees == null || fovDegrees <= 0f -> CameraLensType.UNKNOWN
    fovDegrees >= ULTRA_WIDE_DIAGONAL_FOV_DEGREES -> CameraLensType.ULTRA_WIDE
    fovDegrees <= TELEPHOTO_DIAGONAL_FOV_DEGREES -> CameraLensType.TELEPHOTO
    else -> CameraLensType.WIDE
}

/** Diagonal field of view in degrees from focal length and physical sensor size, or null if unknown. */
internal fun diagonalFovDegrees(characteristics: CameraCharacteristics): Float? {
    val focalLength = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        ?.filter { it > 0f }
        ?.minOrNull()
        ?: return null
    val sensorSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        ?: return null
    val sensorWidth = sensorSize.width
    val sensorHeight = sensorSize.height
    if (sensorWidth <= 0f || sensorHeight <= 0f) return null
    val diagonal = hypot(sensorWidth.toDouble(), sensorHeight.toDouble())
    return (2.0 * atan(diagonal / (2.0 * focalLength)) * 180.0 / PI).toFloat()
}
