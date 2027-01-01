@file:OptIn(ExperimentalForeignApi::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.BetaInteropApi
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

    override suspend fun read(photo: StoredPhoto): PhotoReadResult {
        return try {
            when (photo.target) {
                PhotoStorageTarget.AppInternal -> readAppInternal(photo)
                PhotoStorageTarget.Gallery -> readGallery(photo)
                else -> PhotoReadResult.Failure(
                    "Unsupported photo storage target on iOS: ${photo.target}"
                )
            }
        } catch (throwable: Throwable) {
            PhotoReadResult.Failure("Failed to read photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(photo: StoredPhoto): PhotoDeleteResult {
        return try {
            when (photo.target) {
                PhotoStorageTarget.AppInternal -> deleteAppInternal(photo)
                PhotoStorageTarget.Gallery -> deleteGallery(photo)
                else -> PhotoDeleteResult.Failure(
                    "Unsupported photo storage target on iOS: ${photo.target}"
                )
            }
        } catch (throwable: Throwable) {
            PhotoDeleteResult.Failure("Failed to delete photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: PhotoStorageTarget): PhotoListResult {
        return try {
            when (target) {
                PhotoStorageTarget.AppInternal -> listAppInternal()
                PhotoStorageTarget.Gallery -> listGallery()
                else -> PhotoListResult.Failure(
                    "Unsupported photo storage target on iOS: $target"
                )
            }
        } catch (throwable: Throwable) {
            PhotoListResult.Failure("Failed to list photos: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: PhotoSaveRequest): StoredPhoto {
        val directory = ensurePhotosDirectory()
        val fileManager = NSFileManager.defaultManager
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

    private fun readAppInternal(photo: StoredPhoto): PhotoReadResult {
        val fileName = photo.fileName.substringAfterLast('/')
        val path = "${photosDirectoryPath()}/$fileName"
        val data = NSData.dataWithContentsOfFile(path)
            ?: return PhotoReadResult.Failure("Photo not found: $fileName")
        return PhotoReadResult.Success(
            PhotoContent(
                bytes = data.toByteArray(),
                mimeType = mimeTypeForFileName(fileName),
                fileName = fileName,
            )
        )
    }

    private fun deleteAppInternal(photo: StoredPhoto): PhotoDeleteResult {
        val fileName = photo.fileName.substringAfterLast('/')
        val path = "${photosDirectoryPath()}/$fileName"
        val fileManager = NSFileManager.defaultManager
        return when {
            !fileManager.fileExistsAtPath(path) ->
                PhotoDeleteResult.Failure("Photo not found: $fileName")

            !fileManager.removeItemAtPath(path, error = null) ->
                PhotoDeleteResult.Failure("Failed to delete photo: $fileName")

            else -> PhotoDeleteResult.Success
        }
    }

    private fun listAppInternal(): PhotoListResult {
        val directory = photosDirectoryPath()
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(directory)) {
            return PhotoListResult.Success(emptyList())
        }
        val photos = fileManager.contentsOfDirectoryAtPath(directory, error = null)
            .orEmpty()
            .filterIsInstance<String>()
            .filter { isImageFileName(it) }
            .mapNotNull { name ->
                val path = "$directory/$name"
                val attributes = fileManager.attributesOfItemAtPath(path, error = null)
                val size = (attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
                val modified = (attributes?.get(NSFileModificationDate) as? NSDate)
                    ?.timeIntervalSince1970 ?: 0.0
                modified to StoredPhoto(
                    id = generatePhotoId(),
                    fileName = name,
                    target = PhotoStorageTarget.AppInternal,
                    uri = path,
                    sizeBytes = size.toInt(),
                )
            }
            .sortedByDescending { it.first }
            .map { it.second }
        return PhotoListResult.Success(photos)
    }

    private suspend fun readGallery(photo: StoredPhoto): PhotoReadResult {
        val identifier = galleryAssetIdentifier(photo)
            ?: return PhotoReadResult.Failure("Missing photo identifier: ${photo.fileName}")
        val asset = findGalleryAsset(identifier)
            ?: return PhotoReadResult.Failure("Photo not found in gallery: ${photo.fileName}")
        val imageData = requestAssetImageData(asset)
            ?: return PhotoReadResult.Failure("Failed to load photo data: ${photo.fileName}")
        val resource = primaryAssetResource(asset)
        val fileName = resource?.originalFilename?.takeIf { it.isNotBlank() } ?: photo.fileName
        val mimeType = mimeTypeForUniformTypeIdentifier(imageData.second)
            ?: mimeTypeForFileName(fileName)
        return PhotoReadResult.Success(
            PhotoContent(
                bytes = imageData.first,
                mimeType = mimeType,
                fileName = fileName,
            )
        )
    }

    private suspend fun deleteGallery(photo: StoredPhoto): PhotoDeleteResult {
        val identifier = galleryAssetIdentifier(photo)
            ?: return PhotoDeleteResult.Failure("Missing photo identifier: ${photo.fileName}")
        val fetchResult = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(identifier), null)
        if (fetchResult.count == 0uL) {
            return PhotoDeleteResult.Failure("Photo not found in gallery: ${photo.fileName}")
        }
        val error: NSError? = suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                {
                    PHAssetChangeRequest.deleteAssets(fetchResult)
                },
            ) { success, error ->
                if (continuation.isActive) {
                    continuation.resume(if (success) null else error)
                }
            }
        }
        return if (error != null) {
            PhotoDeleteResult.Failure("Failed to delete photo: ${error.localizedDescription}")
        } else {
            PhotoDeleteResult.Success
        }
    }

    private fun listGallery(): PhotoListResult {
        val fetchResult = PHAsset.fetchAssetsWithMediaType(PHAssetMediaTypeImage, null)
        val photos = mutableListOf<StoredPhoto>()
        for (index in 0uL until fetchResult.count) {
            val asset = fetchResult.objectAtIndex(index) as? PHAsset ?: continue
            val resource = primaryAssetResource(asset)
            val identifier = asset.localIdentifier
            val fileName = resource?.originalFilename?.takeIf { it.isNotBlank() }
                ?: "$identifier.jpg"
            val size = resource?.dataSize?.longLongValue
                ?.coerceAtMost(Int.MAX_VALUE.toLong())
                ?.toInt() ?: 0
            photos += StoredPhoto(
                id = identifier,
                fileName = fileName,
                target = PhotoStorageTarget.Gallery,
                uri = identifier,
                sizeBytes = size,
            )
        }
        return PhotoListResult.Success(photos)
    }

    private fun galleryAssetIdentifier(photo: StoredPhoto): String? {
        return photo.uri?.takeIf { it.isNotBlank() }
            ?: photo.id.takeIf { it.isNotBlank() }
    }

    private fun findGalleryAsset(identifier: String): PHAsset? {
        val fetchResult = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(identifier), null)
        return fetchResult.firstObject as? PHAsset
    }

    private fun primaryAssetResource(asset: PHAsset): PHAssetResource? {
        return PHAssetResource.assetResourcesForAsset(asset).firstOrNull() as? PHAssetResource
    }

    private suspend fun requestAssetImageData(asset: PHAsset): Pair<ByteArray, String?>? =
        suspendCancellableCoroutine<Pair<ByteArray, String?>?> { continuation ->
            val options = PHImageRequestOptions().apply {
                networkAccessAllowed = true
                version = PHImageRequestOptionsVersionCurrent
                deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
            }
            PHImageManager.defaultManager().requestImageDataAndOrientationForAsset(asset, options) {
                    imageData,
                    dataUti,
                    _,
                    _,
                ->
                if (!continuation.isActive) return@requestImageDataAndOrientationForAsset
                if (imageData != null) {
                    continuation.resume(imageData.toByteArray() to dataUti)
                } else {
                    continuation.resume(null)
                }
            }
        }

    private suspend fun saveGallery(request: PhotoSaveRequest): StoredPhoto {
        val fileName = request.resolvedFileName()
        val data = request.bytes.toNSData()
        var localIdentifier: String? = null
        val error: NSError? = suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                {
                    val creationRequest = PHAssetCreationRequest.creationRequestForAsset()
                    val options = PHAssetResourceCreationOptions().apply {
                        originalFilename = fileName
                    }
                    creationRequest.addResourceWithType(
                        type = PHAssetResourceTypePhoto,
                        data = data,
                        options = options,
                    )
                    localIdentifier = creationRequest.placeholderForCreatedAsset?.localIdentifier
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
            id = localIdentifier ?: generatePhotoId(),
            fileName = fileName,
            target = PhotoStorageTarget.Gallery,
            uri = localIdentifier,
            sizeBytes = request.bytes.size,
        )
    }

    private fun photosDirectoryPath(): String {
        val documents = NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: throw IllegalStateException("Documents directory is unavailable")
        return "$documents/photos"
    }

    private fun ensurePhotosDirectory(): String {
        val directory = photosDirectoryPath()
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
        return directory
    }
}

private fun mimeTypeForUniformTypeIdentifier(identifier: String?): String? = when (identifier) {
    "public.jpeg" -> "image/jpeg"
    "public.png" -> "image/png"
    "public.heic" -> "image/heic"
    "public.heif" -> "image/heif"
    "org.webmproject.webp", "public.webp" -> "image/webp"
    "com.compuserve.gif" -> "image/gif"
    "com.microsoft.bmp" -> "image/bmp"
    else -> null
}

@OptIn(BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size <= 0) return ByteArray(0)
    return ByteArray(size).also { bytes ->
        bytes.usePinned { pinned -> getBytes(pinned.addressOf(0), length) }
    }
}
