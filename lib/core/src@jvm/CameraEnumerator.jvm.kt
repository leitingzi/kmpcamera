import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bytedeco.opencv.opencv_videoio.VideoCapture
import types.CameraDeviceInfo
import types.CameraLens

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
actual class CameraEnumerator {
    actual suspend fun enumerate(): List<CameraDeviceInfo> =
        withContext(Dispatchers.IO) { enumerateJvmCameras() }
}

@Composable
actual fun rememberCameraEnumerator(): CameraEnumerator = remember { CameraEnumerator() }

/** Probes OpenCV camera indices and returns the available desktop cameras. */
internal fun enumerateJvmCameras(): List<CameraDeviceInfo> {
    val cameras = mutableListOf<CameraDeviceInfo>()
    for (index in 0 until JVM_MAX_CAMERA_INDEX) {
        if (!isJvmCameraAvailable(index)) continue
        cameras += CameraDeviceInfo(
            id = index.toString(),
            displayName = "Camera $index",
            lens = when (index) {
                0 -> CameraLens.BACK
                1 -> CameraLens.FRONT
                else -> null
            },
        )
    }
    return cameras
}

internal fun isJvmCameraAvailable(index: Int): Boolean {
    var capture: VideoCapture? = null
    return try {
        capture = VideoCapture(index)
        capture.isOpened()
    } catch (throwable: Throwable) {
        CameraLogger.debug("Camera probe failed at index $index: ${throwable.message}", throwable)
        false
    } finally {
        runCatching {
            capture?.release()
        }.onFailure {
            CameraLogger.debug("Ignoring camera probe release error: ${it.message}", it)
        }
    }
}

internal const val JVM_MAX_CAMERA_INDEX = 5
