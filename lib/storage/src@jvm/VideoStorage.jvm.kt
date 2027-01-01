import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
actual fun rememberVideoStorage(): VideoStorage {
    return remember { JvmVideoStorage() }
}

private class JvmVideoStorage : VideoStorage {
    override val supportedTargets: Set<VideoStorageTarget> = setOf(
        VideoStorageTarget.AppInternal,
        VideoStorageTarget.Gallery,
    )

    override suspend fun save(request: VideoSaveRequest): VideoSaveResult = withContext(Dispatchers.IO) {
        try {
            val directory = when (request.target) {
                VideoStorageTarget.AppInternal -> appPrivateVideosDir()
                VideoStorageTarget.Gallery -> systemMoviesDir()
                else -> return@withContext VideoSaveResult.Failure(
                    "Unsupported video storage target on JVM: ${request.target}"
                )
            }
            VideoSaveResult.Success(saveToDirectory(directory, request))
        } catch (throwable: Throwable) {
            VideoSaveResult.Failure("Failed to save video: ${throwable.message}", throwable)
        }
    }

    override suspend fun read(video: StoredVideo): VideoReadResult = withContext(Dispatchers.IO) {
        try {
            val file = resolveVideoFile(video)
            if (!file.exists() || !file.isFile) {
                return@withContext VideoReadResult.Failure("Video not found: ${video.fileName}")
            }
            VideoReadResult.Success(
                VideoContent(
                    bytes = file.readBytes(),
                    mimeType = mimeTypeForVideoFileName(file.name),
                    fileName = file.name,
                )
            )
        } catch (throwable: Throwable) {
            VideoReadResult.Failure("Failed to read video: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(video: StoredVideo): VideoDeleteResult = withContext(Dispatchers.IO) {
        try {
            val file = resolveVideoFile(video)
            when {
                !file.exists() -> VideoDeleteResult.Failure("Video not found: ${video.fileName}")
                !file.delete() -> VideoDeleteResult.Failure("Failed to delete video: ${video.fileName}")
                else -> VideoDeleteResult.Success
            }
        } catch (throwable: Throwable) {
            VideoDeleteResult.Failure("Failed to delete video: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: VideoStorageTarget): VideoListResult = withContext(Dispatchers.IO) {
        try {
            val directory = directoryFor(target)
                ?: return@withContext VideoListResult.Failure(
                    "Unsupported video storage target on JVM: $target"
                )
            VideoListResult.Success(listDirectoryVideos(directory, target))
        } catch (throwable: Throwable) {
            VideoListResult.Failure("Failed to list videos: ${throwable.message}", throwable)
        }
    }

    private fun saveToDirectory(directory: File, request: VideoSaveRequest): StoredVideo {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Failed to create videos directory: ${directory.absolutePath}")
        }
        val fileName = uniqueFileName(request.resolvedVideoFileName()) { File(directory, it).exists() }
        val file = File(directory, fileName)
        FileOutputStream(file).use { output -> output.write(request.bytes) }
        return StoredVideo(
            id = generateVideoId(),
            fileName = fileName,
            target = request.target,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }

    private fun directoryFor(target: VideoStorageTarget): File? = when (target) {
        VideoStorageTarget.AppInternal -> appPrivateVideosDir()
        VideoStorageTarget.Gallery -> systemMoviesDir()
        else -> null
    }

    private fun resolveVideoFile(video: StoredVideo): File {
        val directory = directoryFor(video.target)
            ?: throw UnsupportedOperationException("Unsupported video storage target on JVM: ${video.target}")
        val directoryCanonical = directory.canonicalFile
        val candidate = video.uri?.takeIf { it.isNotBlank() }?.let(::File) ?: File(directoryCanonical, video.fileName)
        val candidateCanonical = candidate.canonicalFile
        return if (candidateCanonical.parentFile == directoryCanonical) {
            candidateCanonical
        } else {
            File(directoryCanonical, candidate.name)
        }
    }

    private fun listDirectoryVideos(directory: File, target: VideoStorageTarget): List<StoredVideo> {
        if (!directory.exists() || !directory.isDirectory) return emptyList()
        return directory.listFiles()
            ?.filter { it.isFile && isVideoFileName(it.name) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                StoredVideo(
                    id = generateVideoId(),
                    fileName = file.name,
                    target = target,
                    uri = file.absolutePath,
                    sizeBytes = file.length().toInt(),
                )
            }
            .orEmpty()
    }
}

private fun appPrivateVideosDir(): File {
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
    return File(appDataRoot, "videos")
}

private fun systemMoviesDir(): File {
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val home = System.getProperty("user.home") ?: "."
    val moviesName = if (osName.contains("mac") || osName.contains("darwin")) "Movies" else "Videos"
    return File(home, moviesName)
}
