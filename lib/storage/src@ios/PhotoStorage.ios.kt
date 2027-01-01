@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.Photos.*
import kotlin.coroutines.resume

@Composable
actual fun rememberPhotoStorage(): PhotoStorage {
    return remember { IosPhotoStorage() }
}

internal actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

private class IosPhotoStorage : PhotoStorage {
    override val supportedTargets: Set<PhotoStorageTarget> = setOf(
        PhotoStorageTarget.AppInternal,
        PhotoStorageTarget.Gallery,
    )

    override suspend fun save(request: PhotoSaveRequest): PhotoSaveResult {
        return try {
            val stored = when (request.target) {
                PhotoStorageTarget.AppInternal -> saveAppInternal(request)
                PhotoStorageTarget.Gallery -> saveGallery(request)
                else -> return PhotoSaveResult.Failure(
                    "Unsupported photo storage target on iOS: ${request.target}"
                )
            }
            PhotoSaveResult.Success(stored)
        } catch (throwable: Throwable) {
            PhotoSaveResult.Failure("Failed to save photo: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: PhotoSaveRequest): StoredPhoto {
        val documents = NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: throw IllegalStateException("Documents directory is unavailable")
        val directory = "$documents/photos"
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(directory)) {
            val created = fileManager.createDirectoryAtPath(
                directory,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
            if (!created) {
                throw IllegalStateException("Failed to create photos directory")
            }
        }

        val fileName = uniqueFileName(request.resolvedFileName()) { candidate ->
            fileManager.fileExistsAtPath("$directory/$candidate")
        }
        val path = "$directory/$fileName"
        val data = request.bytes.toNSData()
        if (!data.writeToFile(path, atomically = true)) {
            throw IllegalStateException("Failed to write photo file")
        }
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = fileName,
            target = PhotoStorageTarget.AppInternal,
            uri = path,
            sizeBytes = request.bytes.size,
        )
    }

    private suspend fun saveGallery(request: PhotoSaveRequest): StoredPhoto {
        val fileName = request.resolvedFileName()
        val data = request.bytes.toNSData()
        val error: NSError? = suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                {
                    val creationRequest = PHAssetCreationRequest.creationRequestForAsset()
                    val options = PHAssetResourceCreationOptions().apply {
                        originalFilename = fileName
                    }
                    creationRequest.addResourceWithType(
                        type = PHAssetResourceType.PHAssetResourceTypePhoto,
                        data = data,
                        options = options,
                    )
                },
            ) { success, error ->
                if (continuation.isActive) {
                    continuation.resume(if (success) null else error)
                }
            }
        }
        if (error != null) {
            throw IllegalStateException(error.localizedDescription)
        }
        return StoredPhoto(
            id = generatePhotoId(),
            fileName = fileName,
            target = PhotoStorageTarget.Gallery,
            uri = null,
            sizeBytes = request.bytes.size,
        )
    }
}

private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }
}
