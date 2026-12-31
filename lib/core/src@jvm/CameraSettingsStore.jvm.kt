import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.util.prefs.Preferences

@Composable
actual fun rememberCameraSettingsStore(): CameraSettingsStore {
    return remember {
        CameraSettingsStore(PreferencesSettingsStorage())
    }
}

private class PreferencesSettingsStorage : SettingsStorage {
    private val preferences: Preferences = Preferences.userRoot().node("org/example/kmpcamera/settings")

    override fun getString(key: String): String? {
        return preferences.get(key, null)
    }

    override fun putString(key: String, value: String) {
        preferences.put(key, value)
        preferences.flush()
    }

    override fun remove(key: String) {
        preferences.remove(key)
        preferences.flush()
    }
}
