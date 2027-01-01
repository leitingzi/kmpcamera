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

    override suspend fun read(photo: StoredPhoto): PhotoReadResult = withContext(Dispatchers.IO) {
        try {
            val file = resolvePhotoFile(photo)
            if (!file.exists() || !file.isFile) {
                return@withContext PhotoReadResult.Failure("Photo not found: ${photo.fileName}")
            }
            PhotoReadResult.Success(
                PhotoContent(
                    bytes = file.readBytes(),
                    mimeType = mimeTypeForFileName(file.name),
                    fileName = file.name,
                )
            )
        } catch (throwable: Throwable) {
            PhotoReadResult.Failure("Failed to read photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(photo: StoredPhoto): PhotoDeleteResult = withContext(Dispatchers.IO) {
        try {
            val file = resolvePhotoFile(photo)
            when {
                !file.exists() -> PhotoDeleteResult.Failure("Photo not found: ${photo.fileName}")
                !file.delete() -> PhotoDeleteResult.Failure("Failed to delete photo: ${photo.fileName}")
                else -> PhotoDeleteResult.Success
            }
        } catch (throwable: Throwable) {
            PhotoDeleteResult.Failure("Failed to delete photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: PhotoStorageTarget): PhotoListResult = withContext(Dispatchers.IO) {
        try {
            val directory = directoryFor(target)
                ?: return@withContext PhotoListResult.Failure(
                    "Unsupported photo storage target on JVM: $target"
                )
            PhotoListResult.Success(listDirectoryPhotos(directory, target))
        } catch (throwable: Throwable) {
            PhotoListResult.Failure("Failed to list photos: ${throwable.message}", throwable)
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

    private fun directoryFor(target: PhotoStorageTarget): File? = when (target) {
        PhotoStorageTarget.AppInternal -> appPrivatePhotosDir()
        PhotoStorageTarget.Gallery -> systemPicturesDir()
        else -> null
    }

    private fun resolvePhotoFile(photo: StoredPhoto): File {
        val directory = directoryFor(photo.target)
            ?: throw UnsupportedOperationException("Unsupported photo storage target on JVM: ${photo.target}")
        val directoryCanonical = directory.canonicalFile
        val candidate = photo.uri?.takeIf { it.isNotBlank() }?.let(::File) ?: File(directoryCanonical, photo.fileName)
        val candidateCanonical = candidate.canonicalFile
        return if (candidateCanonical.parentFile == directoryCanonical) {
            candidateCanonical
        } else {
            File(directoryCanonical, candidate.name)
        }
    }

    private fun listDirectoryPhotos(directory: File, target: PhotoStorageTarget): List<StoredPhoto> {
        if (!directory.exists() || !directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.filter { it.isFile && isImageFileName(it.name) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                StoredPhoto(
                    id = generatePhotoId(),
                    fileName = file.name,
                    target = target,
                    uri = file.absolutePath,
                    sizeBytes = file.length().toInt(),
                )
            }
            .orEmpty()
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
