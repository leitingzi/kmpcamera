import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
actual fun rememberPhotoStorage(): PhotoStorage {
    return remember { JvmPhotoStorage() }
}

internal actual fun currentEpochMillis(): Long = System.currentTimeMillis()

private class JvmPhotoStorage : PhotoStorage {
    override val supportedTargets: Set<PhotoStorageTarget> = setOf(
        PhotoStorageTarget.AppInternal,
        PhotoStorageTarget.Gallery,
    )

    override suspend fun save(request: PhotoSaveRequest): PhotoSaveResult = withContext(Dispatchers.IO) {
        try {
            val directory = when (request.target) {
                PhotoStorageTarget.AppInternal -> appPrivatePhotosDir()
                PhotoStorageTarget.Gallery -> systemPicturesDir()
                else -> return@withContext PhotoSaveResult.Failure(
                    "Unsupported photo storage target on JVM: ${request.target}"
                )
            }
            PhotoSaveResult.Success(saveToDirectory(directory, request))
        } catch (throwable: Throwable) {
            PhotoSaveResult.Failure("Failed to save photo: ${throwable.message}", throwable)
        }
    }

    private fun saveToDirectory(directory: File, request: PhotoSaveRequest): StoredPhoto {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Failed to create photos directory: ${directory.absolutePath}")
        }
        val fileName = uniqueFileName(request.resolvedFileName()) { File(directory, it).exists() }
        val file = File(directory, fileName)
        FileOutputStream(file).use { output -> output.write(request.bytes) }
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = fileName,
            target = request.target,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }
}

private fun appPrivatePhotosDir(): File {
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val home = System.getProperty("user.home") ?: "."
    val appDataRoot = when {
        osName.contains("win") -> {
            val appData = System.getenv("APPDATA")
            File(appData ?: File(home, "AppData/Roaming").path, "kmpcamera")
        }

        osName.contains("mac") || osName.contains("darwin") -> {
            File(home, "Library/Application Support/kmpcamera")
        }

        else -> {
            val dataHome = System.getenv("XDG_DATA_HOME")
            File(dataHome ?: File(home, ".local/share").path, "kmpcamera")
        }
    }
    return File(appDataRoot, "photos")
}

private fun systemPicturesDir(): File {
    val home = System.getProperty("user.home") ?: "."
    return File(home, "Pictures")
}
