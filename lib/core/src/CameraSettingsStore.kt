import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import types.PreviewResolution

/**
 * Persistent camera preferences.
 *
 * [previewResolution] defaults to [PreviewResolution.DEFAULT] (`P720`, 1280×720) and is
 * validated when loaded or updated.
 */
data class CameraSettings(
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
) {
    init {
        require(previewResolution.isValid) {
            "Unsupported preview resolution: $previewResolution"
        }
    }
}

/** Minimal key-value persistent storage used by [CameraSettingsStore]. */
interface SettingsStorage {
    fun getString(key: String): String?

    fun putString(key: String, value: String)

    fun remove(key: String)
}

/**
 * Loads, validates and persists [CameraSettings].
 *
 * Writes are persisted immediately so a changed setting survives page reloads / app restarts.
 * A missing, unknown or invalid stored value falls back to the default setting.
 */
class CameraSettingsStore(
    private val storage: SettingsStorage,
) {
    val settings: StateFlow<CameraSettings>
        field = MutableStateFlow(load())

    fun setPreviewResolution(resolution: PreviewResolution) {
        require(resolution.isValid) {
            "Unsupported preview resolution: $resolution"
        }

        val current = settings.value
        if (current.previewResolution == resolution) {
            CameraLogger.debug("Preview resolution unchanged: $resolution")
            return
        }

        val updated = current.copy(previewResolution = resolution)
        persist(updated)
        settings.value = updated

        CameraLogger.info("Preview resolution updated: $resolution")
    }

    /** Re-reads the persisted settings from [storage]. */
    fun reload() {
        settings.value = load()
    }

    private fun load(): CameraSettings {
        val raw = runCatching {
            storage.getString(KEY_PREVIEW_RESOLUTION)
        }.onFailure {
            CameraLogger.warn("Failed to read camera settings: ${it.message}", it)
        }.getOrNull()

        val resolution = PreviewResolution.fromNameOrNull(raw)
        if (raw != null && resolution == null) {
            CameraLogger.warn("Ignoring invalid stored preview resolution: $raw")
        }

        return CameraSettings(previewResolution = resolution ?: PreviewResolution.DEFAULT)
    }

    private fun persist(settings: CameraSettings) {
        runCatching {
            storage.putString(KEY_PREVIEW_RESOLUTION, settings.previewResolution.name)
        }.onFailure {
            CameraLogger.error("Failed to persist camera settings: ${it.message}", it)
        }
    }

    companion object {
        const val KEY_PREVIEW_RESOLUTION = "preview_resolution"
    }
}

/** Creates a [CameraSettingsStore] backed by the platform's persistent storage. */
@Composable
expect fun rememberCameraSettingsStore(): CameraSettingsStore
