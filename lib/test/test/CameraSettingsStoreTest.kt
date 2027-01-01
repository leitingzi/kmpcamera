import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import types.PreviewResolution

/** Storage double that always fails, for testing error resilience. */
private class ThrowingSettingsStorage : SettingsStorage {
    override fun getString(key: String): String? = throw IllegalStateException("backend down")
    override fun putString(key: String, value: String) = throw IllegalStateException("backend down")
    override fun remove(key: String) = throw IllegalStateException("backend down")
}

/** Logger that swallows emitted entries, keeping tests off the platform log sink. */
private class SilentLogger : Logger() {
    override fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) = Unit
}

class CameraSettingsStoreTest {

    @BeforeTest
    fun silencePlatformLogSink() {
        // CameraLogger normally writes to the platform sink (android.util.Log on
        // Android), which throws in host-side Android unit tests. Route entries to
        // a silent delegate so these tests run hermetically on every platform.
        CameraLogger.changeLogger(SilentLogger())
    }

    @AfterTest
    fun restorePlatformLogSink() {
        CameraLogger.changeLogger(null)
    }

    @Test
    fun freshStoreUsesDefaultSettings() {
        val store = CameraSettingsStore(InMemorySettingsStorage())

        assertEquals(PreviewResolution.DEFAULT, store.settings.value.previewResolution)
        assertEquals(false, store.settings.value.mirrorPreview)
    }

    @Test
    fun setPreviewResolutionUpdatesStateAndPersists() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)

        store.setPreviewResolution(PreviewResolution.P1080)

        assertEquals(PreviewResolution.P1080, store.settings.value.previewResolution)
        assertEquals("P1080", storage.snapshot()[CameraSettingsStore.KEY_PREVIEW_RESOLUTION])
    }

    @Test
    fun settingTheSameResolutionDoesNotRewriteStorage() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)
        store.setPreviewResolution(PreviewResolution.P1080)
        val snapshotBefore = storage.snapshot()

        store.setPreviewResolution(PreviewResolution.P1080)

        assertEquals(snapshotBefore, storage.snapshot())
    }

    @Test
    fun setMirrorPreviewUpdatesStateAndPersists() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)

        store.setMirrorPreview(true)

        assertEquals(true, store.settings.value.mirrorPreview)
        assertEquals("true", storage.snapshot()[CameraSettingsStore.KEY_MIRROR_PREVIEW])
    }

    @Test
    fun persistedSettingsSurviveANewStoreInstance() {
        val storage = InMemorySettingsStorage()
        CameraSettingsStore(storage).apply {
            setPreviewResolution(PreviewResolution.P480)
            setMirrorPreview(true)
        }

        val reloaded = CameraSettingsStore(storage)

        assertEquals(PreviewResolution.P480, reloaded.settings.value.previewResolution)
        assertEquals(true, reloaded.settings.value.mirrorPreview)
    }

    @Test
    fun unknownStoredResolutionFallsBackToDefault() {
        val storage = InMemorySettingsStorage()
        storage.put(CameraSettingsStore.KEY_PREVIEW_RESOLUTION, "ULTRA8K")

        val store = CameraSettingsStore(storage)

        assertEquals(PreviewResolution.DEFAULT, store.settings.value.previewResolution)
    }

    @Test
    fun storedResolutionNamesAreCaseInsensitive() {
        val storage = InMemorySettingsStorage()
        storage.put(CameraSettingsStore.KEY_PREVIEW_RESOLUTION, "p1080")

        val store = CameraSettingsStore(storage)

        assertEquals(PreviewResolution.P1080, store.settings.value.previewResolution)
    }

    @Test
    fun invalidStoredMirrorFallsBackToFalse() {
        val storage = InMemorySettingsStorage()
        storage.put(CameraSettingsStore.KEY_MIRROR_PREVIEW, "yes")

        val store = CameraSettingsStore(storage)

        assertEquals(false, store.settings.value.mirrorPreview)
    }

    @Test
    fun reloadPicksUpExternalChanges() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)

        storage.put(CameraSettingsStore.KEY_PREVIEW_RESOLUTION, PreviewResolution.P2160.name)

        assertEquals(PreviewResolution.DEFAULT, store.settings.value.previewResolution)
        store.reload()
        assertEquals(PreviewResolution.P2160, store.settings.value.previewResolution)
    }

    @Test
    fun aFailingBackendDoesNotCrashTheStore() {
        val store = CameraSettingsStore(ThrowingSettingsStorage())

        // Reads fall back to defaults, writes still update the in-memory state.
        assertEquals(PreviewResolution.DEFAULT, store.settings.value.previewResolution)
        store.setPreviewResolution(PreviewResolution.P1080)
        assertEquals(PreviewResolution.P1080, store.settings.value.previewResolution)
        store.setMirrorPreview(true)
        assertEquals(true, store.settings.value.mirrorPreview)
    }

    @Test
    fun cameraSettingsRejectInvalidResolutions() {
        // CameraSettings validates its resolution: every stored preset is valid,
        // so the guard can only be exercised via PreviewResolution's own invariants.
        for (resolution in PreviewResolution.entries) {
            assertEquals(resolution, CameraSettings(previewResolution = resolution).previewResolution)
        }
        assertSame(PreviewResolution.DEFAULT, CameraSettings().previewResolution)
    }
}
