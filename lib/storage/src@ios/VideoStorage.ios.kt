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
actual fun rememberVideoStorage(): VideoStorage {
    return remember { IosVideoStorage() }
}

private class IosVideoStorage : VideoStorage {
    override val supportedTargets: Set<VideoStorageTarget> = setOf(
        VideoStorageTarget.AppInternal,
        VideoStorageTarget.Gallery,
    )

    override suspend fun save(request: VideoSaveRequest): VideoSaveResult {
        return try {
            val stored = when (request.target) {
                VideoStorageTarget.AppInternal -> saveAppInternal(request)
                VideoStorageTarget.Gallery -> saveGallery(request)
                else -> return VideoSaveResult.Failure(
                    "Unsupported video storage target on iOS: ${request.target}"
                )
            }
            VideoSaveResult.Success(stored)
        } catch (throwable: Throwable) {
            VideoSaveResult.Failure("Failed to save video: ${throwable.message}", throwable)
        }
    }

    override suspend fun read(video: StoredVideo): VideoReadResult {
        return try {
            when (video.target) {
                VideoStorageTarget.AppInternal -> readAppInternal(video)
                VideoStorageTarget.Gallery -> readGallery(video)
                else -> VideoReadResult.Failure(
                    "Unsupported video storage target on iOS: ${video.target}"
                )
            }
        } catch (throwable: Throwable) {
            VideoReadResult.Failure("Failed to read video: ${throwable.message}", throwable)
        }
    }

    override suspend fun delete(video: StoredVideo): VideoDeleteResult {
        return try {
            when (video.target) {
                VideoStorageTarget.AppInternal -> deleteAppInternal(video)
                VideoStorageTarget.Gallery -> deleteGallery(video)
                else -> VideoDeleteResult.Failure(
                    "Unsupported video storage target on iOS: ${video.target}"
                )
            }
        } catch (throwable: Throwable) {
            VideoDeleteResult.Failure("Failed to delete video: ${throwable.message}", throwable)
        }
    }

    override suspend fun list(target: VideoStorageTarget): VideoListResult {
        return try {
            when (target) {
                VideoStorageTarget.AppInternal -> listAppInternal()
                VideoStorageTarget.Gallery -> listGallery()
                else -> VideoListResult.Failure(
                    "Unsupported video storage target on iOS: $target"
                )
            }
        } catch (throwable: Throwable) {
            VideoListResult.Failure("Failed to list videos: ${throwable.message}", throwable)
        }
    }

    private fun saveAppInternal(request: VideoSaveRequest): StoredVideo {
        val directory = ensureVideosDirectory()
        val fileManager = NSFileManager.defaultManager
        val fileName = uniqueFileName(request.resolvedVideoFileName()) { candidate ->
            fileManager.fileExistsAtPath("$directory/$candidate")
        }
        val path = "$directory/$fileName"
        val data = request.bytes.toNSData()
        if (!data.writeToFile(path, atomically = true)) {
            throw IllegalStateException("Failed to write video file")
        }
        return StoredVideo(
            id = generateVideoId(),
            fileName = fileName,
            target = VideoStorageTarget.AppInternal,
            uri = path,
            sizeBytes = request.bytes.size,
        )
    }

    private fun readAppInternal(video: StoredVideo): VideoReadResult {
        val fileName = video.fileName.substringAfterLast('/')
        val path = "${videosDirectoryPath()}/$fileName"
        val data = NSData.dataWithContentsOfFile(path)
            ?: return VideoReadResult.Failure("Video not found: $fileName")
        return VideoReadResult.Success(
            VideoContent(
                bytes = data.toByteArray(),
                mimeType = mimeTypeForVideoFileName(fileName),
                fileName = fileName,
            )
        )
    }

    private fun deleteAppInternal(video: StoredVideo): VideoDeleteResult {
        val fileName = video.fileName.substringAfterLast('/')
        val path = "${videosDirectoryPath()}/$fileName"
        val fileManager = NSFileManager.defaultManager
        return when {
            !fileManager.fileExistsAtPath(path) ->
                VideoDeleteResult.Failure("Video not found: $fileName")

            !fileManager.removeItemAtPath(path, error = null) ->
                VideoDeleteResult.Failure("Failed to delete video: $fileName")

            else -> VideoDeleteResult.Success
        }
    }

    private fun listAppInternal(): VideoListResult {
        val directory = videosDirectoryPath()
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(directory)) {
            return VideoListResult.Success(emptyList())
        }
        val videos = fileManager.contentsOfDirectoryAtPath(directory, error = null)
            .orEmpty()
            .filterIsInstance<String>()
            .filter { isVideoFileName(it) }
            .mapNotNull { name ->
                val path = "$directory/$name"
                val attributes = fileManager.attributesOfItemAtPath(path, error = null)
                val size = (attributes?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
                val modified = (attributes?.get(NSFileModificationDate) as? NSDate)
                    ?.timeIntervalSince1970 ?: 0.0
                modified to StoredVideo(
                    id = generateVideoId(),
                    fileName = name,
                    target = VideoStorageTarget.AppInternal,
                    uri = path,
                    sizeBytes = size.toInt(),
                )
            }
            .sortedByDescending { it.first }
            .map { it.second }
        return VideoListResult.Success(videos)
    }

    private suspend fun readGallery(video: StoredVideo): VideoReadResult {
        val identifier = galleryAssetIdentifier(video)
            ?: return VideoReadResult.Failure("Missing video identifier: ${video.fileName}")
        val asset = findGalleryAsset(identifier)
            ?: return VideoReadResult.Failure("Video not found in gallery: ${video.fileName}")
        val resource = primaryAssetResource(asset)
            ?: return VideoReadResult.Failure("Failed to load video data: ${video.fileName}")
        val videoData = requestAssetVideoData(resource)
            ?: return VideoReadResult.Failure("Failed to load video data: ${video.fileName}")
        val fileName = resource.originalFilename?.takeIf { it.isNotBlank() } ?: video.fileName
        return VideoReadResult.Success(
            VideoContent(
                bytes = videoData.toByteArray(),
                mimeType = mimeTypeForVideoFileName(fileName),
                fileName = fileName,
            )
        )
    }

    private suspend fun deleteGallery(video: StoredVideo): VideoDeleteResult {
        val identifier = galleryAssetIdentifier(video)
            ?: return VideoDeleteResult.Failure("Missing video identifier: ${video.fileName}")
        val fetchResult = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(identifier), null)
        if (fetchResult.count == 0uL) {
            return VideoDeleteResult.Failure("Video not found in gallery: ${video.fileName}")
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
            VideoDeleteResult.Failure("Failed to delete video: ${error.localizedDescription}")
        } else {
            VideoDeleteResult.Success
        }
    }

    private fun listGallery(): VideoListResult {
        val fetchResult = PHAsset.fetchAssetsWithMediaType(PHAssetMediaTypeVideo, null)
        val videos = mutableListOf<StoredVideo>()
        for (index in 0uL until fetchResult.count) {
            val asset = fetchResult.objectAtIndex(index) as? PHAsset ?: continue
            val resource = primaryAssetResource(asset)
            val identifier = asset.localIdentifier
            val fileName = resource?.originalFilename?.takeIf { it.isNotBlank() }
                ?: "$identifier.mov"
            val size = resource?.dataSize?.longLongValue
                ?.coerceAtMost(Int.MAX_VALUE.toLong())
                ?.toInt() ?: 0
            videos += StoredVideo(
                id = identifier,
                fileName = fileName,
                target = VideoStorageTarget.Gallery,
                uri = identifier,
                sizeBytes = size,
            )
        }
        return VideoListResult.Success(videos)
    }

    private fun galleryAssetIdentifier(video: StoredVideo): String? {
        return video.uri?.takeIf { it.isNotBlank() }
            ?: video.id.takeIf { it.isNotBlank() }
    }

    private fun findGalleryAsset(identifier: String): PHAsset? {
        val fetchResult = PHAsset.fetchAssetsWithLocalIdentifiers(listOf(identifier), null)
        return fetchResult.firstObject as? PHAsset
    }

    private fun primaryAssetResource(asset: PHAsset): PHAssetResource? {
        val resources = PHAssetResource.assetResourcesForAsset(asset)
            .filterIsInstance<PHAssetResource>()
        return resources.firstOrNull { it.type == PHAssetResourceTypeVideo }
            ?: resources.firstOrNull()
    }

    private suspend fun requestAssetVideoData(resource: PHAssetResource): NSData? =
        suspendCancellableCoroutine { continuation ->
            val options = PHAssetResourceRequestOptions().apply {
                networkAccessAllowed = true
            }
            val buffer = NSMutableData()
            PHAssetResourceManager.defaultManager().requestDataForAssetResource(
                resource,
                options,
                { data -> data?.let { buffer.appendData(it) } },
            ) { error ->
                if (!continuation.isActive) return@requestDataForAssetResource
                if (error != null) {
                    continuation.resume(null)
                } else {
                    continuation.resume(buffer)
                }
            }
        }

    private suspend fun saveGallery(request: VideoSaveRequest): StoredVideo {
        val fileName = request.resolvedVideoFileName()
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
                        type = PHAssetResourceTypeVideo,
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
        return StoredVideo(
            id = localIdentifier ?: generateVideoId(),
            fileName = fileName,
            target = VideoStorageTarget.Gallery,
            uri = localIdentifier,
            sizeBytes = request.bytes.size,
        )
    }

    private fun videosDirectoryPath(): String {
        val documents = NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true,
        ).firstOrNull() as? String ?: throw IllegalStateException("Documents directory is unavailable")
        return "$documents/videos"
    }

    private fun ensureVideosDirectory(): String {
        val directory = videosDirectoryPath()
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(directory)) {
            val created = fileManager.createDirectoryAtPath(
                directory,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
            if (!created) {
                throw IllegalStateException("Failed to create videos directory")
            }
        }
        return directory
    }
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
