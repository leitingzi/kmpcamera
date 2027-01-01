import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSUserDefaults

@Composable
actual fun rememberSettingsStorage(): SettingsStorage {
    return remember {
        UserDefaultsSettingsStorage()
    }
}

private class UserDefaultsSettingsStorage : SettingsStorage {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun remove(key: String) {
        defaults.removeObjectForKey(key)
    }

    override fun getString(key: String): String? {
        return defaults.stringForKey(key)
    }

    override fun putString(key: String, value: String) {
        defaults.setObject(value, forKey = key)
    }

    override fun getBoolean(key: String): Boolean? {
        if (defaults.objectForKey(key) == null) {
            return null
        }

        defaults.stringForKey(key)?.let { raw ->
            return when (raw.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> null
            }
        }

        return defaults.boolForKey(key)
    }

    override fun putBoolean(key: String, value: Boolean) {
        defaults.setBool(value, forKey = key)
    }

    override fun getInt(key: String): Int? {
        if (defaults.objectForKey(key) == null) {
            return null
        }

        defaults.stringForKey(key)?.let {
            return it.trim().toIntOrNull()
        }

        return defaults.integerForKey(key).toInt()
    }

    override fun putInt(key: String, value: Int) {
        defaults.setInteger(value.toLong(), forKey = key)
    }

    override fun getLong(key: String): Long? {
        if (defaults.objectForKey(key) == null) {
            return null
        }

        defaults.stringForKey(key)?.let {
            return it.trim().toLongOrNull()
        }

        return defaults.integerForKey(key)
    }

    override fun putLong(key: String, value: Long) {
        defaults.setInteger(value, forKey = key)
    }

    override fun getFloat(key: String): Float? {
        if (defaults.objectForKey(key) == null) {
            return null
        }

        defaults.stringForKey(key)?.let {
            return it.trim().toFloatOrNull()
        }

        return defaults.floatForKey(key)
    }

    override fun putFloat(key: String, value: Float) {
        defaults.setFloat(value, forKey = key)
    }

    override fun getDouble(key: String): Double? {
        if (defaults.objectForKey(key) == null) {
            return null
        }

        defaults.stringForKey(key)?.let {
            return it.trim().toDoubleOrNull()
        }

        return defaults.doubleForKey(key)
    }

    override fun putDouble(key: String, value: Double) {
        defaults.setDouble(value, forKey = key)
    }
}
