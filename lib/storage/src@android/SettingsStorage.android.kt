import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit

private const val PREFS_NAME = "kmp_camera_settings"

@Composable
actual fun rememberSettingsStorage(): SettingsStorage {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) {
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        SharedPreferencesSettingsStorage(preferences)
    }
}

private class SharedPreferencesSettingsStorage(
    private val preferences: SharedPreferences,
) : SettingsStorage {

    override fun remove(key: String) {
        preferences.edit {
            remove(key)
        }
    }

    override fun getString(key: String): String? {
        return preferences.getString(key, null)
    }

    override fun putString(key: String, value: String) {
        preferences.edit {
            putString(key, value)
        }
    }

    override fun getBoolean(key: String): Boolean? {
        return when (val value = preferences.all[key]) {
            is Boolean -> value
            is String -> when (value.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> null
            }
            else -> null
        }
    }

    override fun putBoolean(key: String, value: Boolean) {
        preferences.edit {
            putBoolean(key, value)
        }
    }

    override fun getInt(key: String): Int? {
        return when (val value = preferences.all[key]) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    override fun putInt(key: String, value: Int) {
        preferences.edit {
            putInt(key, value)
        }
    }

    override fun getLong(key: String): Long? {
        return when (val value = preferences.all[key]) {
            is Long -> value
            is Int -> value.toLong()
            is String -> value.trim().toLongOrNull()
            else -> null
        }
    }

    override fun putLong(key: String, value: Long) {
        preferences.edit {
            putLong(key, value)
        }
    }

    override fun getFloat(key: String): Float? {
        return when (val value = preferences.all[key]) {
            is Float -> value
            is Int -> value.toFloat()
            is Long -> value.toFloat()
            is String -> value.trim().toFloatOrNull()
            else -> null
        }
    }

    override fun putFloat(key: String, value: Float) {
        preferences.edit {
            putFloat(key, value)
        }
    }

    // SharedPreferences has no double type, so doubles are stored as plain strings.
    override fun getDouble(key: String): Double? {
        return when (val value = preferences.all[key]) {
            is Float -> value.toDouble()
            is Int -> value.toDouble()
            is Long -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }
    }

    override fun putDouble(key: String, value: Double) {
        preferences.edit {
            putString(key, value.toString())
        }
    }
}
