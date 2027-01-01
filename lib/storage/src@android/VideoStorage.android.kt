import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
actual fun rememberVideoStorage(): VideoStorage {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) { AndroidVideoStorage(appContext) }
}

private class AndroidVideoStorage(
    private val context: Context,
) : VideoStorage {
    override val supportedTargets: Set<VideoStorageTarget> = setOf(
        VideoStorageTarget.AppInternal,
        VideoStorageTarget.Gallery,
    )

    override suspend fun save(request: VideoSaveRequest): VideoSaveResult = withContext(Dispatchers.IO) {
        try {
            val stored = when (request.target) {
                VideoStorageTarget.AppInternal -> saveAppInternal(request)
                VideoStorageTarget.Gallery -> saveGallery(request)
                else -> return@withContext VideoSaveResult.Failure(
                    "Unsupported video storage target on Android: ${request.target}"
                )
            }
            VideoSaveResult.Success(stored)
        } catch (throwable: Throwable) {
            VideoSaveResult.Failure("Failed to save video: ${throwable.message}", throwable)
        }
    }

    override suspend fun read(video: StoredVideo): VideoReadResult = withContext(Dispatchers.IO) {
        try {
            when (video.target) {
                VideoStorageTarget.AppInternal -> readAppInternal(video)
                VideoStorageTarget.Gallery -> readGallery(video)
                else -> VideoReadResult.Failure(
                    "Unsupported video storage target on Android: ${video.target}"
                )
            }
        } catch (throwable: Throwable) {
            VideoReadResult.Failure("Failed to read video: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(video: StoredVideo): VideoDeleteResult = withContext(Dispatchers.IO) {
        try {
            when (video.target) {
                VideoStorageTarget.AppInternal -> deleteAppInternal(video)
                VideoStorageTarget.Gallery -> deleteGallery(video)
                else -> VideoDeleteResult.Failure(
                    "Unsupported video storage target on Android: ${video.target}"
                )
            }
        } catch (throwable: Throwable) {
            VideoDeleteResult.Failure("Failed to delete video: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: VideoStorageTarget): VideoListResult = withContext(Dispatchers.IO) {
        try {
            when (target) {
                VideoStorageTarget.AppInternal -> listAppInternal()
                VideoStorageTarget.Gallery -> listGallery()
                else -> VideoListResult.Failure(
                    "Unsupported video storage target on Android: $target"
                )
            }
        } catch (throwable: Throwable) {
            VideoListResult.Failure("Failed to list videos: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: VideoSaveRequest): StoredVideo {
        val directory = ensureAppPrivateVideosDirectory()
        val fileName = uniqueFileName(request.resolvedVideoFileName()) { File(directory, it).exists() }
        val file = File(directory, fileName)
        file.outputStream().use { output -> output.write(request.bytes) }
        return StoredVideo(
            id = generateVideoId(),
            fileName = fileName,
            target = VideoStorageTarget.AppInternal,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }

    private fun readAppInternal(video: StoredVideo): VideoReadResult {
        val file = resolveAppInternalFile(video)
        if (!file.exists() || !file.isFile) {
            return VideoReadResult.Failure("Video not found: ${video.fileName}")
        }
        return VideoReadResult.Success(
            VideoContent(
                bytes = file.readBytes(),
                mimeType = mimeTypeForVideoFileName(file.name),
                fileName = file.name,
            )
        )
    }

    private fun deleteAppInternal(video: StoredVideo): VideoDeleteResult {
        val file = resolveAppInternalFile(video)
        return when {
            !file.exists() -> VideoDeleteResult.Failure("Video not found: ${video.fileName}")
            !file.delete() -> VideoDeleteResult.Failure("Failed to delete video: ${video.fileName}")
            else -> VideoDeleteResult.Success
        }
    }

    private fun readGallery(video: StoredVideo): VideoReadResult {
        val location = video.uri
            ?: return VideoReadResult.Failure("Missing video location: ${video.fileName}")
        return if (location.startsWith("content://")) {
            val uri = Uri.parse(location)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input -> input.readBytes() }
                ?: return VideoReadResult.Failure("Video not found: ${video.fileName}")
            val mimeType = context.contentResolver.getType(uri) ?: mimeTypeForVideoFileName(video.fileName)
            VideoReadResult.Success(VideoContent(bytes = bytes, mimeType = mimeType, fileName = video.fileName))
        } else {
            val file = File(location)
            if (!file.exists() || !file.isFile) {
                return VideoReadResult.Failure("Video not found: ${video.fileName}")
            }
            VideoReadResult.Success(
                VideoContent(
                    bytes = file.readBytes(),
                    mimeType = mimeTypeForVideoFileName(file.name),
                    fileName = file.name,
                )
            )
        }
    }

    private fun deleteGallery(video: StoredVideo): VideoDeleteResult {
        val location = video.uri
            ?: return VideoDeleteResult.Failure("Missing video location: ${video.fileName}")
        return if (location.startsWith("content://")) {
            val uri = Uri.parse(location)
            val deleted = context.contentResolver.delete(uri, null, null)
            if (deleted <= 0) {
                VideoDeleteResult.Failure("Video not found: ${video.fileName}")
            } else {
                VideoDeleteResult.Success
            }
        } else {
            val file = File(location)
            when {
                !file.exists() -> VideoDeleteResult.Failure("Video not found: ${video.fileName}")
                !file.delete() -> VideoDeleteResult.Failure("Failed to delete video: ${video.fileName}")
                else -> {
                    try {
                        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    } catch (_: Throwable) {
                        // The video is already removed; media scanner notification is best effort.
                    }
                    VideoDeleteResult.Success
                }
            }
        }
    }

    private fun listAppInternal(): VideoListResult {
        return VideoListResult.Success(
            listDirectoryVideos(appPrivateVideosDirectory(), VideoStorageTarget.AppInternal)
        )
    }

    private fun listGallery(): VideoListResult {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listGalleryMediaStore()
        } else {
            VideoListResult.Success(
                listDirectoryVideos(legacyGalleryDirectory(), VideoStorageTarget.Gallery)
            )
        }
    }

    private fun listGalleryMediaStore(): VideoListResult {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
        )
        val relativePath = "${Environment.DIRECTORY_MOVIES}/kmpcamera"
        val selection = "${MediaStore.Video.Media.RELATIVE_PATH} IN (?, ?)"
        val selectionArgs = arrayOf("$relativePath/", relativePath)
        val videos = mutableListOf<StoredVideo>()
        resolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            while (cursor.moveToNext()) {
                val fileName = cursor.getString(nameIndex) ?: continue
                val uri = ContentUris.withAppendedId(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idIndex),
                )
                videos += StoredVideo(
                    id = generateVideoId(),
                    fileName = fileName,
                    target = VideoStorageTarget.Gallery,
                    uri = uri.toString(),
                    sizeBytes = cursor.getLong(sizeIndex).toInt(),
                )
            }
        }
        return VideoListResult.Success(videos)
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

    private fun appPrivateVideosDirectory(): File = File(context.filesDir, "videos")

    private fun ensureAppPrivateVideosDirectory(): File {
        val directory = appPrivateVideosDirectory()
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Failed to create videos directory")
        }
        return directory
    }

    private fun resolveAppInternalFile(video: StoredVideo): File {
        val directory = appPrivateVideosDirectory()
        val candidateName = video.uri?.let { File(it).name }?.takeIf { it.isNotBlank() } ?: video.fileName
        return File(directory, File(candidateName).name)
    }

    @Suppress("DEPRECATION")
    private fun legacyGalleryDirectory(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
        "kmpcamera",
    )

    private fun saveGallery(request: VideoSaveRequest): StoredVideo {
        val fileName = request.resolvedVideoFileName()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveGalleryMediaStore(fileName, request)
        } else {
            saveGalleryLegacy(fileName, request)
        }
    }

    private fun saveGalleryMediaStore(fileName: String, request: VideoSaveRequest): StoredVideo {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, request.mimeType)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/kmpcamera")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create media gallery entry")
        try {
            resolver.openOutputStream(uri)?.use { output -> output.write(request.bytes) }
                ?: throw IllegalStateException("Failed to open media gallery output stream")
            val completed = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, completed, null, null)
        } catch (throwable: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
                // Best effort cleanup of the pending media entry.
            }
            throw throwable
        }
        return StoredVideo(
            id = generateVideoId(),
            fileName = fileName,
            target = VideoStorageTarget.Gallery,
            uri = uri.toString(),
            sizeBytes = request.bytes.size,
        )
    }

    @Suppress("DEPRECATION")
    private fun saveGalleryLegacy(fileName: String, request: VideoSaveRequest): StoredVideo {
        val directory = legacyGalleryDirectory().apply {
            if (!exists() && !mkdirs()) {
                throw IllegalStateException("Failed to create movies directory")
            }
        }
        val uniqueName = uniqueFileName(fileName) { File(directory, it).exists() }
        val file = File(directory, uniqueName)
        file.outputStream().use { output -> output.write(request.bytes) }
        try {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                arrayOf(request.mimeType),
                null,
            )
        } catch (_: Throwable) {
            // The video is already written; media scanner notification is best effort.
        }
        return StoredVideo(
            id = generateVideoId(),
            fileName = uniqueName,
            target = VideoStorageTarget.Gallery,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }
}
