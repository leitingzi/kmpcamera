import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.util.prefs.Preferences

@Composable
actual fun rememberSettingsStorage(): SettingsStorage {
    return remember {
        PreferencesSettingsStorage()
    }
}

private class PreferencesSettingsStorage : SettingsStorage {
    private val packageName = "org.example.kmpcamera"
    private val preferenceFileName = "settings"
    private val preferencesName = packageName.replace('.', '/') + "/$preferenceFileName"
    private val preferences: Preferences = Preferences.userRoot().node(preferencesName)

    override fun remove(key: String) {
        preferences.remove(key)
        preferences.flush()
    }

    override fun getString(key: String): String? {
        return preferences.get(key, null)
    }

    override fun putString(key: String, value: String) {
        preferences.put(key, value)
        preferences.flush()
    }

    override fun getBoolean(key: String): Boolean? {
        return when (getString(key)?.trim()?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    override fun putBoolean(key: String, value: Boolean) {
        preferences.putBoolean(key, value)
        preferences.flush()
    }

    override fun getInt(key: String): Int? {
        return getString(key)?.trim()?.toIntOrNull()
    }

    override fun putInt(key: String, value: Int) {
        preferences.putInt(key, value)
        preferences.flush()
    }

    override fun getLong(key: String): Long? {
        return getString(key)?.trim()?.toLongOrNull()
    }

    override fun putLong(key: String, value: Long) {
        preferences.putLong(key, value)
        preferences.flush()
    }

    override fun getFloat(key: String): Float? {
        return getString(key)?.trim()?.toFloatOrNull()
    }

    override fun putFloat(key: String, value: Float) {
        preferences.putFloat(key, value)
        preferences.flush()
    }

    override fun getDouble(key: String): Double? {
        return getString(key)?.trim()?.toDoubleOrNull()
    }

    override fun putDouble(key: String, value: Double) {
        // Preferences has no double type, so doubles are stored as plain strings.
        preferences.put(key, value.toString())
        preferences.flush()
    }
}
