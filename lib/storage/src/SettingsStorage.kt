import androidx.compose.runtime.Composable

/**
 * Minimal typed key-value persistent storage.
 *
 * Implementations only have to provide the string primitives ([getString], [putString] and
 * [remove]); the typed accessors default to string conversion and can be overridden with
 * native storage types when the platform supports them. Every getter returns `null` when the
 * key is missing or the stored value cannot be represented as the requested type.
 */
interface SettingsStorage {
    fun remove(key: String)

    fun getString(key: String): String?

    fun putString(key: String, value: String)

    fun getBoolean(key: String): Boolean? {
        val boolString = getString(key)?.trim()?.lowercase()
        return when (boolString) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    fun putBoolean(key: String, value: Boolean) {
        putString(key, value.toString())
    }

    fun getInt(key: String): Int? {
        return getString(key)?.trim()?.toIntOrNull()
    }

    fun putInt(key: String, value: Int) {
        putString(key, value.toString())
    }

    fun getLong(key: String): Long? {
        return getString(key)?.trim()?.toLongOrNull()
    }

    fun putLong(key: String, value: Long) {
        putString(key, value.toString())
    }

    fun getFloat(key: String): Float? {
        return getString(key)?.trim()?.toFloatOrNull()
    }

    fun putFloat(key: String, value: Float) {
        putString(key, value.toString())
    }

    fun getDouble(key: String): Double? {
        return getString(key)?.trim()?.toDoubleOrNull()
    }

    fun putDouble(key: String, value: Double) {
        putString(key, value.toString())
    }
}

/** Creates a [SettingsStorage] backed by the platform's persistent storage. */
@Composable
expect fun rememberSettingsStorage(): SettingsStorage
