import androidx.compose.runtime.Composable
import kotlin.random.Random

/** Where a recorded video should be stored. */
enum class VideoStorageTarget {
    /**
     * App-private storage: Android `filesDir/videos`, iOS `Documents/videos`, JVM app data
     * directory, and on the web the browser's IndexedDB (`kmpcamera_videos` database).
     */
    AppInternal,

    /**
     * User-visible video location: Android media gallery (MediaStore), iOS Photos library,
     * and on the JVM the system Movies directory. Not available on the web, where [Download]
     * or [SaveDialog] can be used instead.
     */
    Gallery,

    /** Browser save-file dialog (File System Access API). Web only. */
    SaveDialog,

    /** Browser file download. Web only. */
    Download,
}

/** A video to store along with the requested [VideoSaveRequest.target]. */
data class VideoSaveRequest(
    val bytes: ByteArray,
    val mimeType: String = "video/mp4",
    val fileName: String? = null,
    val target: VideoStorageTarget = VideoStorageTarget.AppInternal,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as VideoSaveRequest

        if (!bytes.contentEquals(other.bytes)) return false
        if (mimeType != other.mimeType) return false
        if (fileName != other.fileName) return false
        if (target != other.target) return false

        return true
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + target.hashCode()
        return result
    }
}

/** Result of a successful save: where and how the video was stored. */
data class StoredVideo(
    val id: String,
    val fileName: String,
    val target: VideoStorageTarget,
    /** Platform-specific locator (file path, content URI, IndexedDB key, ...); may be null. */
    val uri: String?,
    val sizeBytes: Int,
)

/** Outcome of a [VideoStorage.save] call. */
sealed interface VideoSaveResult {
    data class Success(val video: StoredVideo) : VideoSaveResult

    data class Failure(val message: String, val cause: Throwable? = null) : VideoSaveResult
}

/** Metadata and bytes of a video read back from storage. */
data class VideoContent(
    val bytes: ByteArray,
    /** MIME type of [bytes], taken from stored metadata or derived from the file extension. */
    val mimeType: String,
    val fileName: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as VideoContent

        if (!bytes.contentEquals(other.bytes)) return false
        if (mimeType != other.mimeType) return false
        if (fileName != other.fileName) return false

        return true
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + fileName.hashCode()
        return result
    }
}

/** Outcome of a [VideoStorage.read] call. */
sealed interface VideoReadResult {
    data class Success(val content: VideoContent) : VideoReadResult

    data class Failure(val message: String, val cause: Throwable? = null) : VideoReadResult
}

/** Outcome of a [VideoStorage.delete] call. */
sealed interface VideoDeleteResult {
    data object Success : VideoDeleteResult

    data class Failure(val message: String, val cause: Throwable? = null) : VideoDeleteResult
}

/** Outcome of a [VideoStorage.list] call. */
sealed interface VideoListResult {
    data class Success(val videos: List<StoredVideo>) : VideoListResult

    data class Failure(val message: String, val cause: Throwable? = null) : VideoListResult
}

/** Saves, reads, deletes and lists video bytes using platform storage. */
interface VideoStorage {
    /** Targets that this platform implementation can actually store to. */
    val supportedTargets: Set<VideoStorageTarget>

    suspend fun save(request: VideoSaveRequest): VideoSaveResult

    /**
     * Reads back the bytes of a video previously returned by [save] or [list].
     *
     * Whether a target supports reading depends on the platform:
     * Android, iOS and JVM support [VideoStorageTarget.AppInternal] and [VideoStorageTarget.Gallery];
     * Web supports [VideoStorageTarget.AppInternal] only.
     */
    suspend fun read(video: StoredVideo): VideoReadResult

    /**
     * Deletes a video previously returned by [save] or [list].
     *
     * Whether a target supports deleting depends on the platform:
     * Android, iOS and JVM support [VideoStorageTarget.AppInternal] and [VideoStorageTarget.Gallery];
     * Web supports [VideoStorageTarget.AppInternal] only.
     */
    suspend fun delete(video: StoredVideo): VideoDeleteResult

    /**
     * Lists videos stored in [target].
     *
     * Whether a target supports listing depends on the platform:
     * Android, iOS and JVM support [VideoStorageTarget.AppInternal] and [VideoStorageTarget.Gallery];
     * Web supports [VideoStorageTarget.AppInternal] only. On iOS, gallery entries have
     * [StoredVideo.sizeBytes] set from asset resource metadata when available.
     */
    suspend fun list(target: VideoStorageTarget = VideoStorageTarget.AppInternal): VideoListResult
}

/** Creates a [VideoStorage] backed by the platform's video storage capabilities. */
@Composable
expect fun rememberVideoStorage(): VideoStorage

internal fun generateVideoId(): String = "${currentEpochMillis()}_${Random.nextInt(100_000, 999_999)}"

internal fun extensionForVideoMimeType(mimeType: String): String = when (mimeType.trim().lowercase()) {
    "video/mp4", "video/mp4v-es", "video/avc" -> "mp4"
    "video/webm" -> "webm"
    "video/quicktime" -> "mov"
    "video/x-msvideo", "video/avi" -> "avi"
    "video/x-matroska" -> "mkv"
    "video/3gpp" -> "3gp"
    "video/3gpp2" -> "3g2"
    "video/mpeg" -> "mpeg"
    else -> "mp4"
}

internal fun VideoSaveRequest.resolvedVideoFileName(): String {
    val extension = extensionForVideoMimeType(mimeType)
    val requested = fileName?.trim().orEmpty()
    if (requested.isEmpty()) {
        return "video_${currentEpochMillis()}.$extension"
    }

    val sanitized = requested.map { character ->
        if (character.isLetterOrDigit() || character == '.' || character == '-' || character == '_') character else '_'
    }.joinToString(separator = "").trim('.')
    val safe = sanitized.ifEmpty { "video_${currentEpochMillis()}" }
    return if (safe.contains('.')) safe else "$safe.$extension"
}

private val videoFileExtensions = setOf("mp4", "m4v", "webm", "mov", "avi", "mkv", "3gp", "3g2", "mpeg", "mpg")

internal fun isVideoFileName(fileName: String): Boolean {
    val dot = fileName.lastIndexOf('.')
    if (dot <= 0 || dot == fileName.lastIndex) return false
    return fileName.substring(dot + 1).lowercase() in videoFileExtensions
}

internal fun mimeTypeForVideoFileName(fileName: String): String =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "mkv" -> "video/x-matroska"
        "3gp" -> "video/3gpp"
        "3g2" -> "video/3gpp2"
        "mpeg", "mpg" -> "video/mpeg"
        else -> "application/octet-stream"
    }
