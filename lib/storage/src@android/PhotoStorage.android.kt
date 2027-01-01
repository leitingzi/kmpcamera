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
actual fun rememberPhotoStorage(): PhotoStorage {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) { AndroidPhotoStorage(appContext) }
}

internal actual fun currentEpochMillis(): Long = System.currentTimeMillis()

private class AndroidPhotoStorage(
    private val context: Context,
) : PhotoStorage {
    override val supportedTargets: Set<PhotoStorageTarget> = setOf(
        PhotoStorageTarget.AppInternal,
        PhotoStorageTarget.Gallery,
    )

    override suspend fun save(request: PhotoSaveRequest): PhotoSaveResult = withContext(Dispatchers.IO) {
        try {
            val stored = when (request.target) {
                PhotoStorageTarget.AppInternal -> saveAppInternal(request)
                PhotoStorageTarget.Gallery -> saveGallery(request)
                else -> return@withContext PhotoSaveResult.Failure(
                    "Unsupported photo storage target on Android: ${request.target}"
                )
            }
            PhotoSaveResult.Success(stored)
        } catch (throwable: Throwable) {
            PhotoSaveResult.Failure("Failed to save photo: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: PhotoSaveRequest): StoredPhoto {
        val directory = File(context.filesDir, "photos").apply {
            if (!exists() && !mkdirs()) {
                throw IllegalStateException("Failed to create photos directory")
            }
        }
        val fileName = uniqueFileName(request.resolvedFileName()) { File(directory, it).exists() }
        val file = File(directory, fileName)
        file.outputStream().use { output -> output.write(request.bytes) }
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = fileName,
            target = PhotoStorageTarget.AppInternal,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }

    private fun saveGallery(request: PhotoSaveRequest): StoredPhoto {
        val fileName = request.resolvedFileName()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveGalleryMediaStore(fileName, request)
        } else {
            saveGalleryLegacy(fileName, request)
        }
    }

    private fun saveGalleryMediaStore(fileName: String, request: PhotoSaveRequest): StoredPhoto {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, request.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/kmpcamera")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create media gallery entry")
        try {
            resolver.openOutputStream(uri)?.use { output -> output.write(request.bytes) }
                ?: throw IllegalStateException("Failed to open media gallery output stream")
            val completed = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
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
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = fileName,
            target = PhotoStorageTarget.Gallery,
            uri = uri.toString(),
            sizeBytes = request.bytes.size,
        )
    }

    @Suppress("DEPRECATION")
    private fun saveGalleryLegacy(fileName: String, request: PhotoSaveRequest): StoredPhoto {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "kmpcamera",
        ).apply {
            if (!exists() && !mkdirs()) {
                throw IllegalStateException("Failed to create pictures directory")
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
            // The photo is already written; media scanner notification is best effort.
        }
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = uniqueName,
            target = PhotoStorageTarget.Gallery,
            uri = file.absolutePath,
            sizeBytes = request.bytes.size,
        )
    }
}
