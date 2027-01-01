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

    override suspend fun read(photo: StoredPhoto): PhotoReadResult = withContext(Dispatchers.IO) {
        try {
            when (photo.target) {
                PhotoStorageTarget.AppInternal -> readAppInternal(photo)
                PhotoStorageTarget.Gallery -> readGallery(photo)
                else -> PhotoReadResult.Failure(
                    "Unsupported photo storage target on Android: ${photo.target}"
                )
            }
        } catch (throwable: Throwable) {
            PhotoReadResult.Failure("Failed to read photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(photo: StoredPhoto): PhotoDeleteResult = withContext(Dispatchers.IO) {
        try {
            when (photo.target) {
                PhotoStorageTarget.AppInternal -> deleteAppInternal(photo)
                PhotoStorageTarget.Gallery -> deleteGallery(photo)
                else -> PhotoDeleteResult.Failure(
                    "Unsupported photo storage target on Android: ${photo.target}"
                )
            }
        } catch (throwable: Throwable) {
            PhotoDeleteResult.Failure("Failed to delete photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: PhotoStorageTarget): PhotoListResult = withContext(Dispatchers.IO) {
        try {
            when (target) {
                PhotoStorageTarget.AppInternal -> listAppInternal()
                PhotoStorageTarget.Gallery -> listGallery()
                else -> PhotoListResult.Failure(
                    "Unsupported photo storage target on Android: $target"
                )
            }
        } catch (throwable: Throwable) {
            PhotoListResult.Failure("Failed to list photos: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: PhotoSaveRequest): StoredPhoto {
        val directory = ensureAppPrivatePhotosDirectory()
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

    private fun readAppInternal(photo: StoredPhoto): PhotoReadResult {
        val file = resolveAppInternalFile(photo)
        if (!file.exists() || !file.isFile) {
            return PhotoReadResult.Failure("Photo not found: ${photo.fileName}")
        }
        return PhotoReadResult.Success(
            PhotoContent(
                bytes = file.readBytes(),
                mimeType = mimeTypeForFileName(file.name),
                fileName = file.name,
            )
        )
    }

    private fun deleteAppInternal(photo: StoredPhoto): PhotoDeleteResult {
        val file = resolveAppInternalFile(photo)
        return when {
            !file.exists() -> PhotoDeleteResult.Failure("Photo not found: ${photo.fileName}")
            !file.delete() -> PhotoDeleteResult.Failure("Failed to delete photo: ${photo.fileName}")
            else -> PhotoDeleteResult.Success
        }
    }

    private fun readGallery(photo: StoredPhoto): PhotoReadResult {
        val location = photo.uri
            ?: return PhotoReadResult.Failure("Missing photo location: ${photo.fileName}")
        return if (location.startsWith("content://")) {
            val uri = Uri.parse(location)
            val bytes = context.contentResolver.openInputStream(uri)?.use { input -> input.readBytes() }
                ?: return PhotoReadResult.Failure("Photo not found: ${photo.fileName}")
            val mimeType = context.contentResolver.getType(uri) ?: mimeTypeForFileName(photo.fileName)
            PhotoReadResult.Success(PhotoContent(bytes = bytes, mimeType = mimeType, fileName = photo.fileName))
        } else {
            val file = File(location)
            if (!file.exists() || !file.isFile) {
                return PhotoReadResult.Failure("Photo not found: ${photo.fileName}")
            }
            PhotoReadResult.Success(
                PhotoContent(
                    bytes = file.readBytes(),
                    mimeType = mimeTypeForFileName(file.name),
                    fileName = file.name,
                )
            )
        }
    }

    private fun deleteGallery(photo: StoredPhoto): PhotoDeleteResult {
        val location = photo.uri
            ?: return PhotoDeleteResult.Failure("Missing photo location: ${photo.fileName}")
        return if (location.startsWith("content://")) {
            val uri = Uri.parse(location)
            val deleted = context.contentResolver.delete(uri, null, null)
            if (deleted <= 0) {
                PhotoDeleteResult.Failure("Photo not found: ${photo.fileName}")
            } else {
                PhotoDeleteResult.Success
            }
        } else {
            val file = File(location)
            when {
                !file.exists() -> PhotoDeleteResult.Failure("Photo not found: ${photo.fileName}")
                !file.delete() -> PhotoDeleteResult.Failure("Failed to delete photo: ${photo.fileName}")
                else -> {
                    try {
                        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    } catch (_: Throwable) {
                        // The photo is already removed; media scanner notification is best effort.
                    }
                    PhotoDeleteResult.Success
                }
            }
        }
    }

    private fun listAppInternal(): PhotoListResult {
        return PhotoListResult.Success(
            listDirectoryPhotos(appPrivatePhotosDirectory(), PhotoStorageTarget.AppInternal)
        )
    }

    private fun listGallery(): PhotoListResult {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listGalleryMediaStore()
        } else {
            PhotoListResult.Success(
                listDirectoryPhotos(legacyGalleryDirectory(), PhotoStorageTarget.Gallery)
            )
        }
    }

    private fun listGalleryMediaStore(): PhotoListResult {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
        )
        val relativePath = "${Environment.DIRECTORY_PICTURES}/kmpcamera"
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} IN (?, ?)"
        val selectionArgs = arrayOf("$relativePath/", relativePath)
        val photos = mutableListOf<StoredPhoto>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            while (cursor.moveToNext()) {
                val fileName = cursor.getString(nameIndex) ?: continue
                val uri = ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idIndex),
                )
                photos += StoredPhoto(
                    id = generatePhotoId(),
                    fileName = fileName,
                    target = PhotoStorageTarget.Gallery,
                    uri = uri.toString(),
                    sizeBytes = cursor.getLong(sizeIndex).toInt(),
                )
            }
        }
        return PhotoListResult.Success(photos)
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

    private fun appPrivatePhotosDirectory(): File = File(context.filesDir, "photos")

    private fun ensureAppPrivatePhotosDirectory(): File {
        val directory = appPrivatePhotosDirectory()
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Failed to create photos directory")
        }
        return directory
    }

    private fun resolveAppInternalFile(photo: StoredPhoto): File {
        val directory = appPrivatePhotosDirectory()
        val candidateName = photo.uri?.let { File(it).name }?.takeIf { it.isNotBlank() } ?: photo.fileName
        return File(directory, File(candidateName).name)
    }

    @Suppress("DEPRECATION")
    private fun legacyGalleryDirectory(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        "kmpcamera",
    )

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
        val directory = legacyGalleryDirectory().apply {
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
