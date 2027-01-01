import androidx.compose.runtime.Composable
import kotlin.random.Random

/** Where a photo should be stored. */
enum class PhotoStorageTarget {
    /**
     * App-private storage: Android `filesDir/photos`, iOS `Documents/photos`, JVM app data
     * directory, and on the web the browser's IndexedDB (`kmpcamera_photos` database).
     */
    AppInternal,

    /**
     * User-visible photo location: Android media gallery (MediaStore), iOS Photos library,
     * and on the JVM the system Pictures directory. Not available on the web, where [Download]
     * or [SaveDialog] can be used instead.
     */
    Gallery,

    /** Browser save-file dialog (File System Access API). Web only. */
    SaveDialog,

    /** Browser file download. Web only. */
    Download,
}

/** A photo to store along with the requested [PhotoSaveRequest.target]. */
data class PhotoSaveRequest(
    val bytes: ByteArray,
    val mimeType: String = "image/jpeg",
    val fileName: String? = null,
    val target: PhotoStorageTarget = PhotoStorageTarget.AppInternal,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as PhotoSaveRequest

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

/** Result of a successful save: where and how the photo was stored. */
data class StoredPhoto(
    val id: String,
    val fileName: String,
    val target: PhotoStorageTarget,
    /** Platform-specific locator (file path, content URI, IndexedDB key, ...); may be null. */
    val uri: String?,
    val sizeBytes: Int,
)

/** Outcome of a [PhotoStorage.save] call. */
sealed interface PhotoSaveResult {
    data class Success(val photo: StoredPhoto) : PhotoSaveResult

    data class Failure(val message: String, val cause: Throwable? = null) : PhotoSaveResult
}

/** Saves photo bytes to platform storage. */
interface PhotoStorage {
    /** Targets that this platform implementation can actually store to. */
    val supportedTargets: Set<PhotoStorageTarget>

    suspend fun save(request: PhotoSaveRequest): PhotoSaveResult
}

/** Creates a [PhotoStorage] backed by the platform's photo storage capabilities. */
@Composable
expect fun rememberPhotoStorage(): PhotoStorage

internal expect fun currentEpochMillis(): Long

internal fun generatePhotoId(): String = "${currentEpochMillis()}_${Random.nextInt(100_000, 999_999)}"

internal fun extensionForMimeType(mimeType: String): String = when (mimeType.trim().lowercase()) {
    "image/jpeg", "image/jpg" -> "jpg"
    "image/png" -> "png"
    "image/webp" -> "webp"
    "image/heic" -> "heic"
    "image/heif" -> "heif"
    "image/gif" -> "gif"
    "image/bmp" -> "bmp"
    else -> "jpg"
}

internal fun PhotoSaveRequest.resolvedFileName(): String {
    val extension = extensionForMimeType(mimeType)
    val requested = fileName?.trim().orEmpty()
    if (requested.isEmpty()) {
        return "photo_${currentEpochMillis()}.$extension"
    }

    val sanitized = requested.map { character ->
        if (character.isLetterOrDigit() || character == '.' || character == '-' || character == '_') character else '_'
    }.joinToString(separator = "").trim('.')
    val safe = sanitized.ifEmpty { "photo_${currentEpochMillis()}" }
    return if (safe.contains('.')) safe else "$safe.$extension"
}

internal fun uniqueFileName(fileName: String, exists: (String) -> Boolean): String {
    if (!exists(fileName)) return fileName
    val dot = fileName.lastIndexOf('.')
    val stem = if (dot > 0) fileName.substring(0, dot) else fileName
    val extension = if (dot > 0) fileName.substring(dot) else ""
    var index = 1
    while (true) {
        val candidate = "${stem}_$index$extension"
        if (!exists(candidate)) return candidate
        index += 1
    }
}
