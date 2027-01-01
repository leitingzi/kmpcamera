import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import types.PreviewResolution

/**
 * JVM-specific storage backed by java.util.prefs, mirroring the real
 * PreferencesSettingsStorage used by lib/storage on the desktop target.
 *
 * This test lives in test@jvm because java.util.prefs only exists on the JVM.
 */
class JvmPreferencesSettingsStorage : SettingsStorage {
    private val preferences = Preferences.userRoot().node("kmpcamera/test/settings")

    override fun getString(key: String): String? = preferences.get(key, null)

    override fun putString(key: String, value: String) {
        preferences.put(key, value)
        preferences.flush()
    }

    override fun remove(key: String) {
        preferences.remove(key)
        preferences.flush()
    }

    fun clearAll() {
        preferences.clear()
        preferences.flush()
    }
}

class JvmPreferencesSettingsStorageTest {

    private val storage = JvmPreferencesSettingsStorage()

    @AfterTest
    fun cleanUp() {
        storage.clearAll()
    }

    @Test
    fun missingKeysReturnNull() {
        assertNull(storage.getString("kmpcamera-test-missing"))
    }

    @Test
    fun stringsRoundTripThroughPreferences() {
        storage.putString("kmpcamera-test-string", "value-42")

        assertEquals("value-42", storage.getString("kmpcamera-test-string"))
    }

    @Test
    fun typedAccessorsWorkOnTopOfPreferences() {
        storage.putBoolean("kmpcamera-test-bool", true)
        storage.putInt("kmpcamera-test-int", 7)
        storage.putDouble("kmpcamera-test-double", 1.25)

        assertTrue(storage.getBoolean("kmpcamera-test-bool") == true)
        assertEquals(7, storage.getInt("kmpcamera-test-int"))
        assertEquals(1.25, storage.getDouble("kmpcamera-test-double"))
    }

    @Test
    fun removeDeletesPreferencesEntries() {
        storage.putString("kmpcamera-test-removal", "value")
        storage.remove("kmpcamera-test-removal")

        assertNull(storage.getString("kmpcamera-test-removal"))
    }
}

class JvmCameraSettingsStoreTest {

    private val storage = JvmPreferencesSettingsStorage()

    @AfterTest
    fun cleanUp() {
        storage.clearAll()
    }

    @Test
    fun settingsPersistAcrossStoreInstances() {
        CameraSettingsStore(storage).apply {
            setPreviewResolution(PreviewResolution.P540)
            setMirrorPreview(true)
        }

        val restarted = CameraSettingsStore(storage)

        assertEquals(PreviewResolution.P540, restarted.settings.value.previewResolution)
        assertTrue(restarted.settings.value.mirrorPreview)
    }

    @Test
    fun mirrorPersistsAsATypedBoolean() {
        val store = CameraSettingsStore(storage)

        store.setMirrorPreview(true)

        // Preferences stores a native boolean, not the string "true"; the typed
        // accessor must still read it back.
        assertEquals(true, storage.getBoolean(CameraSettingsStore.KEY_MIRROR_PREVIEW))
        assertFalse(storage.getString(CameraSettingsStore.KEY_MIRROR_PREVIEW) == null)
    }

    @Test
    fun changedResolutionIsVisibleToReadersAfterReload() {
        val writer = CameraSettingsStore(storage)
        val reader = CameraSettingsStore(storage)

        writer.setPreviewResolution(PreviewResolution.P2880)

        // Stores only read at construction; readers must reload to see the new value.
        assertEquals(PreviewResolution.P720, reader.settings.value.previewResolution)
        reader.reload()
        assertEquals(PreviewResolution.P2880, reader.settings.value.previewResolution)
    }
}
