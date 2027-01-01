@file:OptIn(ExperimentalWasmJsInterop::class)

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64

@Composable
actual fun rememberPhotoStorage(): PhotoStorage {
    return remember { WebPhotoStorage() }
}

internal actual fun currentEpochMillis(): Long = jsNow().toLong()

@JsFun("() => Date.now()")
private external fun jsNow(): Double

private class WebPhotoStorage : PhotoStorage {
    private val saveDialogSupported: Boolean = isSaveDialogSupported()

    override val supportedTargets: Set<PhotoStorageTarget> = buildSet {
        add(PhotoStorageTarget.AppInternal)
        if (saveDialogSupported) add(PhotoStorageTarget.SaveDialog)
        add(PhotoStorageTarget.Download)
    }

    override suspend fun save(request: PhotoSaveRequest): PhotoSaveResult {
        return try {
            val fileName = request.resolvedFileName()
            when (request.target) {
                PhotoStorageTarget.AppInternal -> saveToBrowserStorage(fileName, request)
                PhotoStorageTarget.SaveDialog -> saveWithDialog(fileName, request)
                PhotoStorageTarget.Download -> saveAsDownload(fileName, request)
                else -> PhotoSaveResult.Failure(
                    "Unsupported photo storage target on web: ${request.target}"
                )
            }
        } catch (throwable: Throwable) {
            PhotoSaveResult.Failure("Failed to save photo: ${throwable.message}", throwable)
        }
    }

    override suspend fun read(photo: StoredPhoto): PhotoReadResult {
        if (photo.target != PhotoStorageTarget.AppInternal) {
            return PhotoReadResult.Failure(
                "Unsupported photo storage target for reading on web: ${photo.target}"
            )
        }
        return when (val result = readBrowserRecord(photo.id)) {
            is JsOperationResult.Failure -> PhotoReadResult.Failure(result.message)
            is JsOperationResult.Success -> {
                try {
                    val record = result.value
                    val fileName = record.fileName.ifBlank { photo.fileName }
                    val mimeType = record.mimeType.ifBlank { mimeTypeForFileName(fileName) }
                    PhotoReadResult.Success(
                        PhotoContent(
                            bytes = Base64.decode(record.base64),
                            mimeType = mimeType,
                            fileName = fileName,
                        )
                    )
                } catch (throwable: Throwable) {
                    PhotoReadResult.Failure("Failed to read photo: ${throwable.message}", throwable)
                }
            }
        }
    }

    override suspend fun delete(photo: StoredPhoto): PhotoDeleteResult {
        if (photo.target != PhotoStorageTarget.AppInternal) {
            return PhotoDeleteResult.Failure(
                "Unsupported photo storage target for deleting on web: ${photo.target}"
            )
        }
        val error = runJsOperation { onSuccess, onError ->
            deleteFromIndexedDb(photo.id, onSuccess, onError)
        }
        return if (error != null) {
            PhotoDeleteResult.Failure(error)
        } else {
            PhotoDeleteResult.Success
        }
    }

    override suspend fun list(target: PhotoStorageTarget): PhotoListResult {
        if (target != PhotoStorageTarget.AppInternal) {
            return PhotoListResult.Failure(
                "Unsupported photo storage target for listing on web: $target"
            )
        }
        return when (val result = listBrowserPhotos()) {
            is JsOperationResult.Failure -> PhotoListResult.Failure(result.message)
            is JsOperationResult.Success -> PhotoListResult.Success(result.value)
        }
    }

    private suspend fun saveToBrowserStorage(fileName: String, request: PhotoSaveRequest): PhotoSaveResult {
        val id = generatePhotoId()
        val encoded = Base64.encode(request.bytes)
        val error = runJsOperation { onSuccess, onError ->
            saveToIndexedDb(id, fileName, request.mimeType, encoded, onSuccess, onError)
        }
        return if (error != null) {
            PhotoSaveResult.Failure(error)
        } else {
            PhotoSaveResult.Success(
                StoredPhoto(
                    id = id,
                    fileName = fileName,
                    target = PhotoStorageTarget.AppInternal,
                    uri = "indexeddb://kmpcamera_photos/$id",
                    sizeBytes = request.bytes.size,
                )
            )
        }
    }

    private suspend fun saveWithDialog(fileName: String, request: PhotoSaveRequest): PhotoSaveResult {
        if (!saveDialogSupported) {
            return PhotoSaveResult.Failure("Save dialog is not supported by this browser; use Download instead")
        }
        val encoded = Base64.encode(request.bytes)
        val extension = extensionForMimeType(request.mimeType)
        val error = runJsOperation { onSuccess, onError ->
            saveWithFilePicker(fileName, request.mimeType, extension, encoded, onSuccess, onError)
        }
        return if (error != null) {
            PhotoSaveResult.Failure(error)
        } else {
            PhotoSaveResult.Success(
                StoredPhoto(
                    id = generatePhotoId(),
                    fileName = fileName,
                    target = PhotoStorageTarget.SaveDialog,
                    uri = null,
                    sizeBytes = request.bytes.size,
                )
            )
        }
    }

    private fun saveAsDownload(fileName: String, request: PhotoSaveRequest): PhotoSaveResult {
        val encoded = Base64.encode(request.bytes)
        triggerDownload(fileName, request.mimeType, encoded)
        return PhotoSaveResult.Success(
            StoredPhoto(
                id = generatePhotoId(),
                fileName = fileName,
                target = PhotoStorageTarget.Download,
                uri = null,
                sizeBytes = request.bytes.size,
            )
        )
    }
}

private sealed interface JsOperationResult<out T> {
    data class Success<T>(val value: T) : JsOperationResult<T>

    data class Failure(val message: String) : JsOperationResult<Nothing>
}

private data class BrowserPhotoRecord(
    val base64: String,
    val mimeType: String,
    val fileName: String,
)

private suspend fun readBrowserRecord(id: String): JsOperationResult<BrowserPhotoRecord> =
    suspendCancellableCoroutine { continuation ->
        val onSuccess: (String, String, String) -> Unit = { base64, mimeType, fileName ->
            if (continuation.isActive) {
                continuation.resume(
                    JsOperationResult.Success(
                        BrowserPhotoRecord(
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
                continuation.resume(JsOperationResult.Failure(message))
            }
        }
        try {
            readFromIndexedDb(id, onSuccess, onError)
        } catch (throwable: Throwable) {
            if (continuation.isActive) {
                continuation.resume(
                    JsOperationResult.Failure(throwable.message ?: "IndexedDB read failed")
                )
            }
        }
    }

private suspend fun listBrowserPhotos(): JsOperationResult<List<StoredPhoto>> =
    suspendCancellableCoroutine { continuation ->
        val onSuccess: (String) -> Unit = { raw ->
            if (continuation.isActive) {
                continuation.resume(JsOperationResult.Success(parseStoredPhotos(raw)))
            }
        }
        val onError: (String) -> Unit = { message ->
            if (continuation.isActive) {
                continuation.resume(JsOperationResult.Failure(message))
            }
        }
        try {
            listFromIndexedDb(onSuccess, onError)
        } catch (throwable: Throwable) {
            if (continuation.isActive) {
                continuation.resume(
                    JsOperationResult.Failure(throwable.message ?: "IndexedDB list failed")
                )
            }
        }
    }

private fun parseStoredPhotos(raw: String): List<StoredPhoto> {
    if (raw.isBlank()) return emptyList()
    return raw.split('\n').mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val parts = line.split('\t')
        if (parts.size < 3) return@mapNotNull null
        val id = parts[0]
        if (id.isBlank()) return@mapNotNull null
        val fileName = parts[1].ifBlank { "photo_$id.jpg" }
        val size = parts[2].toIntOrNull() ?: 0
        StoredPhoto(
            id = id,
            fileName = fileName,
            target = PhotoStorageTarget.AppInternal,
            uri = "indexeddb://kmpcamera_photos/$id",
            sizeBytes = size,
        )
    }
}

private suspend fun runJsOperation(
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
private external fun isSaveDialogSupported(): Boolean

@JsFun(
    """(id, name, mimeType, base64, onSuccess, onError) => {
    try {
        var request = indexedDB.open('kmpcamera_photos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('photos')) {
                db.createObjectStore('photos', { keyPath: 'id' });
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
                var transaction = db.transaction('photos', 'readwrite');
                var store = transaction.objectStore('photos');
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
        var request = indexedDB.open('kmpcamera_photos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('photos')) {
                db.createObjectStore('photos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('photos', 'readonly');
                var getRequest = transaction.objectStore('photos').get(id);
                getRequest.onsuccess = function () {
                    var record = getRequest.result;
                    db.close();
                    if (!record) {
                        onError('Photo not found: ' + id);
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
        var request = indexedDB.open('kmpcamera_photos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('photos')) {
                db.createObjectStore('photos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('photos', 'readwrite');
                var store = transaction.objectStore('photos');
                var getRequest = store.get(id);
                var missing = false;
                getRequest.onsuccess = function () {
                    if (!getRequest.result) {
                        missing = true;
                        db.close();
                        onError('Photo not found: ' + id);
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
        var request = indexedDB.open('kmpcamera_photos', 1);
        request.onupgradeneeded = function () {
            var db = request.result;
            if (!db.objectStoreNames.contains('photos')) {
                db.createObjectStore('photos', { keyPath: 'id' });
            }
        };
        request.onerror = function () {
            onError(String(request.error || 'IndexedDB open failed'));
        };
        request.onsuccess = function () {
            var db = request.result;
            try {
                var transaction = db.transaction('photos', 'readonly');
                var getAllRequest = transaction.objectStore('photos').getAll();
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
            types: [{ description: 'Image', accept: accept }]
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
private external fun saveWithFilePicker(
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
private external fun triggerDownload(name: String, mimeType: String, base64: String)
