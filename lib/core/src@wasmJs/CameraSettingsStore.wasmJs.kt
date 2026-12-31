import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.browser.window

@Composable
actual fun rememberCameraSettingsStore(): CameraSettingsStore {
    return remember {
        CameraSettingsStore(LocalStorageSettingsStorage())
    }
}

private class LocalStorageSettingsStorage : SettingsStorage {
    override fun getString(key: String): String? {
        return try {
            window.localStorage.getItem(key)
        } catch (_: Throwable) {
            null
        }
    }

    override fun putString(key: String, value: String) {
        window.localStorage.setItem(key, value)
    }

    override fun remove(key: String) {
        window.localStorage.removeItem(key)
    }
}
