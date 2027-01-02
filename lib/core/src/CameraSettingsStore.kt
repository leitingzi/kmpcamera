import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import types.PreviewAspectRatio
import types.PreviewResolution
import types.PreviewRotation
import types.PreviewScale

/**
 * Persistent camera preferences.
 *
 * [previewResolution] defaults to [PreviewResolution.DEFAULT] (`P720`, 1280×720) and is
 * validated when loaded or updated. [mirrorPreview] defaults to `false` (forward/normal
 * orientation) and is persisted as a boolean. [previewAspectRatio], [previewScale] and
 * [previewRotation] default to `AUTO`, [PreviewScale.FILL] and `0°` respectively.
 */
data class CameraSettings(
    val previewResolution: PreviewResolution = PreviewResolution.DEFAULT,
    val mirrorPreview: Boolean = false,
    val previewAspectRatio: PreviewAspectRatio = PreviewAspectRatio.DEFAULT,
    val previewScale: PreviewScale = PreviewScale.DEFAULT,
    val previewRotation: PreviewRotation = PreviewRotation.DEFAULT,
) {
    init {
        require(previewResolution.isValid) {
            "Unsupported preview resolution: $previewResolution"
        }
        require(previewAspectRatio.isValid) {
            "Unsupported preview aspect ratio: $previewAspectRatio"
        }
    }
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

    fun setMirrorPreview(mirrored: Boolean) {
        val current = settings.value
        if (current.mirrorPreview == mirrored) {
            CameraLogger.debug("Preview mirror unchanged: $mirrored")
            return
        }

        val updated = current.copy(mirrorPreview = mirrored)
        persist(updated)
        settings.value = updated

        CameraLogger.info("Preview mirror updated: $mirrored")
    }

    fun setPreviewAspectRatio(aspectRatio: PreviewAspectRatio) {
        require(aspectRatio.isValid) {
            "Unsupported preview aspect ratio: $aspectRatio"
        }

        val current = settings.value
        if (current.previewAspectRatio == aspectRatio) {
            CameraLogger.debug("Preview aspect ratio unchanged: $aspectRatio")
            return
        }

        val updated = current.copy(previewAspectRatio = aspectRatio)
        persist(updated)
        settings.value = updated

        CameraLogger.info("Preview aspect ratio updated: $aspectRatio")
    }

    fun setPreviewScale(scale: PreviewScale) {
        val current = settings.value
        if (current.previewScale == scale) {
            CameraLogger.debug("Preview scale unchanged: $scale")
            return
        }

        val updated = current.copy(previewScale = scale)
        persist(updated)
        settings.value = updated

        CameraLogger.info("Preview scale updated: $scale")
    }

    fun setPreviewRotation(rotation: PreviewRotation) {
        val current = settings.value
        if (current.previewRotation == rotation) {
            CameraLogger.debug("Preview rotation unchanged: $rotation")
            return
        }

        val updated = current.copy(previewRotation = rotation)
        persist(updated)
        settings.value = updated

        CameraLogger.info("Preview rotation updated: $rotation")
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

        val mirror = loadBoolean(KEY_MIRROR_PREVIEW) ?: false

        val aspectRatioRaw = loadString(KEY_PREVIEW_ASPECT_RATIO)
        val aspectRatio = PreviewAspectRatio.fromNameOrNull(aspectRatioRaw)
        if (aspectRatioRaw != null && aspectRatio == null) {
            CameraLogger.warn("Ignoring invalid stored preview aspect ratio: $aspectRatioRaw")
        }

        val scaleRaw = loadString(KEY_PREVIEW_SCALE)
        val scale = PreviewScale.fromNameOrNull(scaleRaw)
        if (scaleRaw != null && scale == null) {
            CameraLogger.warn("Ignoring invalid stored preview scale: $scaleRaw")
        }

        val rotationRaw = loadString(KEY_PREVIEW_ROTATION)
        val rotation = PreviewRotation.fromNameOrNull(rotationRaw)
        if (rotationRaw != null && rotation == null) {
            CameraLogger.warn("Ignoring invalid stored preview rotation: $rotationRaw")
        }

        return CameraSettings(
            previewResolution = resolution ?: PreviewResolution.DEFAULT,
            mirrorPreview = mirror,
            previewAspectRatio = aspectRatio ?: PreviewAspectRatio.DEFAULT,
            previewScale = scale ?: PreviewScale.DEFAULT,
            previewRotation = rotation ?: PreviewRotation.DEFAULT,
        )
    }

    private fun loadString(key: String): String? = runCatching {
        storage.getString(key)
    }.onFailure {
        CameraLogger.warn("Failed to read camera settings: ${it.message}", it)
    }.getOrNull()

    /**
     * Reads a boolean setting, falling back to a legacy string value when the typed read is
     * unavailable, so settings persisted before the typed storage existed keep their value.
     */
    private fun loadBoolean(key: String): Boolean? {
        val typed = runCatching {
            storage.getBoolean(key)
        }.onFailure {
            CameraLogger.warn("Failed to read camera settings: ${it.message}", it)
        }.getOrNull()
        if (typed != null) {
            return typed
        }

        val raw = runCatching {
            storage.getString(key)
        }.onFailure {
            CameraLogger.warn("Failed to read camera settings: ${it.message}", it)
        }.getOrNull()

        return when (raw?.trim()?.lowercase()) {
            null -> null
            "true" -> true
            "false" -> false
            else -> {
                CameraLogger.warn("Ignoring invalid stored preview mirror: $raw")
                null
            }
        }
    }

    private fun persist(settings: CameraSettings) {
        runCatching {
            storage.putString(KEY_PREVIEW_RESOLUTION, settings.previewResolution.name)
            storage.putBoolean(KEY_MIRROR_PREVIEW, settings.mirrorPreview)
            storage.putString(KEY_PREVIEW_ASPECT_RATIO, settings.previewAspectRatio.name)
            storage.putString(KEY_PREVIEW_SCALE, settings.previewScale.name)
            storage.putString(KEY_PREVIEW_ROTATION, settings.previewRotation.name)
        }.onFailure {
            CameraLogger.error("Failed to persist camera settings: ${it.message}", it)
        }
    }

    companion object {
        const val KEY_PREVIEW_RESOLUTION = "preview_resolution"
        const val KEY_MIRROR_PREVIEW = "preview_mirror"
        const val KEY_PREVIEW_ASPECT_RATIO = "preview_aspect_ratio"
        const val KEY_PREVIEW_SCALE = "preview_scale"
        const val KEY_PREVIEW_ROTATION = "preview_rotation"
    }
}

/** Creates a [CameraSettingsStore] backed by the platform's persistent storage. */
@Composable
expect fun rememberCameraSettingsStore(): CameraSettingsStore
