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
