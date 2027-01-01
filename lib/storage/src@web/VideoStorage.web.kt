@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64

@Composable
actual fun rememberVideoStorage(): VideoStorage {
    return remember { WebVideoStorage() }
}

private class WebVideoStorage : VideoStorage {
    private val saveDialogSupported: Boolean = VideoIsSaveDialogSupported()

    override val supportedTargets: Set<VideoStorageTarget> = buildSet {
        add(VideoStorageTarget.AppInternal)
        if (saveDialogSupported) add(VideoStorageTarget.SaveDialog)
        add(VideoStorageTarget.Download)
    }

    override suspend fun save(request: VideoSaveRequest): VideoSaveResult {
        return try {
            val fileName = request.resolvedVideoFileName()
            when (request.target) {
                VideoStorageTarget.AppInternal -> saveToBrowserStorage(fileName, request)
                VideoStorageTarget.SaveDialog -> saveWithDialog(fileName, request)
                VideoStorageTarget.Download -> saveAsDownload(fileName, request)
                else -> VideoSaveResult.Failure(
                    "Unsupported video storage target on web: ${request.target}"
                )
            }
        } catch (throwable: Throwable) {
            VideoSaveResult.Failure("Failed to save video: ${throwable.message}", throwable)
        }
    }

    override suspend fun read(video: StoredVideo): VideoReadResult {
        if (video.target != VideoStorageTarget.AppInternal) {
            return VideoReadResult.Failure(
                "Unsupported video storage target for reading on web: ${video.target}"
            )
        }
        return when (val result = VideoReadBrowserRecord(video.id)) {
            is VideoJsOperationResult.Failure -> VideoReadResult.Failure(result.message)
            is VideoJsOperationResult.Success -> {
                try {
                    val record = result.value
                    val fileName = record.fileName.ifBlank { video.fileName }
                    val mimeType = record.mimeType.ifBlank { mimeTypeForVideoFileName(fileName) }
                    VideoReadResult.Success(
                        VideoContent(
                            bytes = Base64.decode(record.base64),
                            mimeType = mimeType,
                            fileName = fileName,
                        )
                    )
                } catch (throwable: Throwable) {
                    VideoReadResult.Failure("Failed to read video: ${throwable.message}", throwable)
                }
            }
        }
    }

    override suspend fun delete(video: StoredVideo): VideoDeleteResult {
        if (video.target != VideoStorageTarget.AppInternal) {
            return VideoDeleteResult.Failure(
                "Unsupported video storage target for deleting on web: ${video.target}"
            )
        }
        val error = VideoRunJsOperation { onSuccess, onError ->
            deleteFromIndexedDb(video.id, onSuccess, onError)
        }
        return if (error != null) {
            VideoDeleteResult.Failure(error)
        } else {
            VideoDeleteResult.Success
        }
    }

    override suspend fun list(target: VideoStorageTarget): VideoListResult {
        if (target != VideoStorageTarget.AppInternal) {
            return VideoListResult.Failure(
                "Unsupported video storage target for listing on web: $target"
            )
        }
        return when (val result = VideoListBrowserVideos()) {
            is VideoJsOperationResult.Failure -> VideoListResult.Failure(result.message)
            is VideoJsOperationResult.Success -> VideoListResult.Success(result.value)
        }
    }

    private suspend fun saveToBrowserStorage(fileName: String, request: VideoSaveRequest): VideoSaveResult {
        val id = generateVideoId()
        val encoded = Base64.encode(request.bytes)
        val error = VideoRunJsOperation { onSuccess, onError ->
            saveToIndexedDb(id, fileName, request.mimeType, encoded, onSuccess, onError)
        }
        return if (error != null) {
            VideoSaveResult.Failure(error)
        } else {
            VideoSaveResult.Success(
                StoredVideo(
                    id = id,
                    fileName = fileName,
                    target = VideoStorageTarget.AppInternal,
                    uri = "indexeddb://kmpcamera_videos/$id",
                    sizeBytes = request.bytes.size,
                )
            )
        }
    }

    private suspend fun saveWithDialog(fileName: String, request: VideoSaveRequest): VideoSaveResult {
        if (!saveDialogSupported) {
            return VideoSaveResult.Failure("Save dialog is not supported by this browser; use Download instead")
        }
        val encoded = Base64.encode(request.bytes)
        val extension = extensionForVideoMimeType(request.mimeType)
        val error = VideoRunJsOperation { onSuccess, onError ->
            VideoSaveWithFilePicker(fileName, request.mimeType, extension, encoded, onSuccess, onError)
        }
        return if (error != null) {
            VideoSaveResult.Failure(error)
        } else {
            VideoSaveResult.Success(
                StoredVideo(
                    id = generateVideoId(),
                    fileName = fileName,
                    target = VideoStorageTarget.SaveDialog,
                    uri = null,
                    sizeBytes = request.bytes.size,
                )
            )
        }
    }

    private fun saveAsDownload(fileName: String, request: VideoSaveRequest): VideoSaveResult {
        val encoded = Base64.encode(request.bytes)
        VideoTriggerDownload(fileName, request.mimeType, encoded)
        return VideoSaveResult.Success(
            StoredVideo(
                id = generateVideoId(),
                fileName = fileName,
                target = VideoStorageTarget.Download,
                uri = null,
                sizeBytes = request.bytes.size,
            )
        )
    }
}

private sealed interface VideoJsOperationResult<out T> {
    data class Success<T>(val value: T) : VideoJsOperationResult<T>

    data class Failure(val message: String) : VideoJsOperationResult<Nothing>
}

private data class VideoBrowserVideoRecord(
    val base64: String,
    val mimeType: String,
    val fileName: String,
)

private suspend fun VideoReadBrowserRecord(id: String): VideoJsOperationResult<VideoBrowserVideoRecord> =
    suspendCancellableCoroutine { continuation ->
        val onSuccess: (String, String, String) -> Unit = { base64, mimeType, fileName ->
            if (continuation.isActive) {
                continuation.resume(
                    VideoJsOperationResult.Success(
                        VideoBrowserVideoRecord(
                            base64 = base64,
                            mimeType = mimeType,
                            fileName = fileName,
                        )
                    )
                )
            }
        }
        val onError: (String) -> Unit = { message ->
            if (continuation.isActive) {
                continuation.resume(VideoJsOperationResult.Failure(message))
            }
        }
        try {
            readFromIndexedDb(id, onSuccess, onError)
        } catch (throwable: Throwable) {
            if (continuation.isActive) {
                continuation.resume(
                    VideoJsOperationResult.Failure(throwable.message ?: "IndexedDB read failed")
                )
            }
        }
    }

private suspend fun VideoListBrowserVideos(): VideoJsOperationResult<List<StoredVideo>> =
    suspendCancellableCoroutine { continuation ->
        val onSuccess: (String) -> Unit = { raw ->
            if (continuation.isActive) {
                continuation.resume(VideoJsOperationResult.Success(parseStoredVideos(raw)))
            }
        }
        val onError: (String) -> Unit = { message ->
            if (continuation.isActive) {
                continuation.resume(VideoJsOperationResult.Failure(message))
            }
        }
        try {
            listFromIndexedDb(onSuccess, onError)
        } catch (throwable: Throwable) {
            if (continuation.isActive) {
                continuation.resume(
                    VideoJsOperationResult.Failure(throwable.message ?: "IndexedDB list failed")
                )
            }
        }
    }

private fun parseStoredVideos(raw: String): List<StoredVideo> {
    if (raw.isBlank()) return emptyList()
    return raw.split('\n').mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val parts = line.split('\t')
        if (parts.size < 3) return@mapNotNull null
        val id = parts[0]
        if (id.isBlank()) return@mapNotNull null
        val fileName = parts[1].ifBlank { "video_$id.mp4" }
        val size = parts[2].toIntOrNull() ?: 0
        StoredVideo(
            id = id,
            fileName = fileName,
            target = VideoStorageTarget.AppInternal,
            uri = "indexeddb://kmpcamera_videos/$id",
            sizeBytes = size,
        )
    }
}

private suspend fun VideoRunJsOperation(
    start: (onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit,
): String? = suspendCancellableCoroutine { continuation ->
    val onSuccess: () -> Unit = {
        if (continuation.isActive) {
            continuation.resume(null)
        }
    }
    val onError: (String) -> Unit = { message ->
        if (continuation.isActive) {
            continuation.resume(message)
        }
    }
    try {
        start(onSuccess, onError)
    } catch (throwable: Throwable) {
        if (continuation.isActive) {
            continuation.resume(throwable.message ?: "Browser storage operation failed")
        }
    }
}

@JsFun("() => typeof window !== 'undefined' && typeof window.showSaveFilePicker === 'function'")
private external fun VideoIsSaveDialogSupported(): Boolean

@JsFun(
    """(id, name, mimeType, base64, onSuccess, onError) => {
    try {
        var request = indexedDB.open('kmpcamera_videos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('videos')) {
                db.createObjectStore('videos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var binary = atob(base64);
                var bytes = new Uint8Array(binary.length);
                for (var i = 0; i < binary.length; i++) {
                    bytes[i] = binary.charCodeAt(i);
                }
                var transaction = db.transaction('videos', 'readwrite');
                var store = transaction.objectStore('videos');
                store.put({
                    id: id,
                    name: name,
                    mimeType: mimeType,
                    size: bytes.length,
                    data: bytes,
                    createdAt: Date.now()
                });
                transaction.oncomplete = function () {
                    db.close();
                    onSuccess();
                };
                transaction.onerror = function () {
                    db.close();
                    onError(String(transaction.error || 'IndexedDB write failed'));
                };
            } catch (error) {
                db.close();
                onError(String(error));
            }
        };
    } catch (error) {
        onError(String(error));
    }
}"""
)
private external fun saveToIndexedDb(
    id: String,
    name: String,
    mimeType: String,
    base64: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
)

@JsFun(
    """(id, onSuccess, onError) => {
    try {
        var request = indexedDB.open('kmpcamera_videos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('videos')) {
                db.createObjectStore('videos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('videos', 'readonly');
                var getRequest = transaction.objectStore('videos').get(id);
                getRequest.onsuccess = function () {
                    var record = getRequest.result;
                    db.close();
                    if (!record) {
                        onError('Video not found: ' + id);
                        return;
                    }
                    var source = record.data;
                    var bytes = source instanceof Uint8Array ? source : new Uint8Array(source || []);
                    var binary = '';
                    var chunkSize = 0x8000;
                    for (var offset = 0; offset < bytes.length; offset += chunkSize) {
                        var chunk = bytes.subarray(offset, Math.min(offset + chunkSize, bytes.length));
                        binary += String.fromCharCode.apply(null, chunk);
                    }
                    onSuccess(btoa(binary), record.mimeType || '', record.name || '');
                };
                getRequest.onerror = function () {
                    db.close();
                    onError(String(getRequest.error || 'IndexedDB read failed'));
                };
            } catch (error) {
                db.close();
                onError(String(error));
            }
        };
    } catch (error) {
        onError(String(error));
    }
}"""
)
private external fun readFromIndexedDb(
    id: String,
    onSuccess: (String, String, String) -> Unit,
    onError: (String) -> Unit,
)

@JsFun(
    """(id, onSuccess, onError) => {
    try {
        var request = indexedDB.open('kmpcamera_videos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('videos')) {
                db.createObjectStore('videos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('videos', 'readwrite');
                var store = transaction.objectStore('videos');
                var getRequest = store.get(id);
                var missing = false;
                getRequest.onsuccess = function () {
                    if (!getRequest.result) {
                        missing = true;
                        db.close();
                        onError('Video not found: ' + id);
                        return;
                    }
                    store.delete(id);
                };
                getRequest.onerror = function () {
                    missing = true;
                    db.close();
                    onError(String(getRequest.error || 'IndexedDB read failed'));
                };
                transaction.oncomplete = function () {
                    if (!missing) {
                        db.close();
                        onSuccess();
                    }
                };
                transaction.onerror = function () {
                    if (!missing) {
                        db.close();
                        onError(String(transaction.error || 'IndexedDB delete failed'));
                    }
                };
            } catch (error) {
                db.close();
                onError(String(error));
            }
        };
    } catch (error) {
        onError(String(error));
    }
}"""
)
private external fun deleteFromIndexedDb(
    id: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
)

@JsFun(
    """(onSuccess, onError) => {
    try {
        var request = indexedDB.open('kmpcamera_videos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('videos')) {
                db.createObjectStore('videos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('videos', 'readonly');
                var getAllRequest = transaction.objectStore('videos').getAll();
                getAllRequest.onsuccess = function () {
                    var records = getAllRequest.result || [];
                    records.sort(function (a, b) {
                        return (b.createdAt || 0) - (a.createdAt || 0);
                    });
                    var lines = [];
                    for (var i = 0; i < records.length; i++) {
                        var record = records[i];
                        var size = record.size;
                        if (typeof size !== 'number') {
                            var data = record.data;
                            size = data && typeof data.length === 'number' ? data.length : 0;
                        }
                        lines.push(String(record.id) + '\t' + String(record.name || '') + '\t' + String(size));
                    }
                    db.close();
                    onSuccess(lines.join('\n'));
                };
                getAllRequest.onerror = function () {
                    db.close();
                    onError(String(getAllRequest.error || 'IndexedDB list failed'));
                };
            } catch (error) {
                db.close();
                onError(String(error));
            }
        };
    } catch (error) {
        onError(String(error));
    }
}"""
)
private external fun listFromIndexedDb(
    onSuccess: (String) -> Unit,
    onError: (String) -> Unit,
)

@JsFun(
    """(name, mimeType, extension, base64, onSuccess, onError) => {
    try {
        if (typeof window.showSaveFilePicker !== 'function') {
            onError('Save dialog is not supported by this browser');
            return;
        }
        var accept = {};
        accept[mimeType] = ['.' + extension];
        window.showSaveFilePicker({
            suggestedName: name,
            types: [{ description: 'Video', accept: accept }]
        }).then(function (handle) {
            return handle.createWritable().then(function (writable) {
                var binary = atob(base64);
                var bytes = new Uint8Array(binary.length);
                for (var i = 0; i < binary.length; i++) {
                    bytes[i] = binary.charCodeAt(i);
                }
                return writable.write(bytes).then(function () {
                    return writable.close();
                });
            });
        }).then(function () {
            onSuccess();
        }).catch(function (error) {
            if (error && error.name === 'AbortError') {
                onError('Save cancelled');
            } else {
                onError(String(error));
            }
        });
    } catch (error) {
        onError(String(error));
    }
}"""
)
private external fun VideoSaveWithFilePicker(
    name: String,
    mimeType: String,
    extension: String,
    base64: String,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
)

@JsFun(
    """(name, mimeType, base64) => {
    var binary = atob(base64);
    var bytes = new Uint8Array(binary.length);
    for (var i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i);
    }
    var blob = new Blob([bytes], { type: mimeType });
    var url = URL.createObjectURL(blob);
    var anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = name;
    document.body.appendChild(anchor);
    anchor.click();
    document.body.removeChild(anchor);
    setTimeout(function () {
        URL.revokeObjectURL(url);
    }, 1000);
}"""
)
private external fun VideoTriggerDownload(name: String, mimeType: String, base64: String)
