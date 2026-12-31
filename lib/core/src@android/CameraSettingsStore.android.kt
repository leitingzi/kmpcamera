import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private const val PREFS_NAME = "kmp_camera_settings"

@Composable
actual fun rememberCameraSettingsStore(): CameraSettingsStore {
    val appContext = LocalContext.current.applicationContext
    return remember(appContext) {
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        CameraSettingsStore(SharedPreferencesSettingsStorage(preferences))
    }
}

private class SharedPreferencesSettingsStorage(
    private val preferences: SharedPreferences,
) : SettingsStorage {
    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }
}
