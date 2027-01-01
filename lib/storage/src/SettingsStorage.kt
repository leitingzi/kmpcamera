import androidx.compose.runtime.Composable

/**
 * Minimal typed key-value persistent storage.
 *
 * Implementations only have to provide the string primitives ([getString], [putString] and
 * [remove]); the typed accessors default to string conversion and can be overridden with
 * native storage types when the platform supports them. Every getter returns `null` when the
 * key is missing or the stored value cannot be represented as the requested type.
 *
 * List accessors also default to string conversion: elements are joined with `,` and each
 * element escapes `\` as `\\`, `,` as `\,` and uses `\e` as the marker for an empty element,
 * so any `List<String>` round-trips losslessly. A list getter returns `null` when any element
 * cannot be represented as the requested element type.
 */
interface SettingsStorage {
    fun remove(key: String)

    fun getString(key: String): String?

    fun putString(key: String, value: String)

    fun getBoolean(key: String): Boolean? {
        return when (getString(key)?.trim()?.lowercase()) {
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

    fun getStringList(key: String): List<String>? {
        val raw = getString(key) ?: return null
        return decodeStringList(raw)
    }

    fun putStringList(key: String, value: List<String>) {
        putString(key, encodeStringList(value))
    }

    fun getIntList(key: String): List<Int>? {
        return getStringList(key)?.map { element -> element.trim().toIntOrNull() ?: return null }
    }

    fun putIntList(key: String, value: List<Int>) {
        putStringList(key, value.map(Int::toString))
    }

    fun getLongList(key: String): List<Long>? {
        return getStringList(key)?.map { element -> element.trim().toLongOrNull() ?: return null }
    }

    fun putLongList(key: String, value: List<Long>) {
        putStringList(key, value.map(Long::toString))
    }

    fun getFloatList(key: String): List<Float>? {
        return getStringList(key)?.map { element -> element.trim().toFloatOrNull() ?: return null }
    }

    fun putFloatList(key: String, value: List<Float>) {
        putStringList(key, value.map(Float::toString))
    }

    fun getDoubleList(key: String): List<Double>? {
        return getStringList(key)?.map { element -> element.trim().toDoubleOrNull() ?: return null }
    }

    fun putDoubleList(key: String, value: List<Double>) {
        putStringList(key, value.map(Double::toString))
    }

    fun getBooleanList(key: String): List<Boolean>? {
        return getStringList(key)?.map { element ->
            when (element.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> return null
            }
        }
    }

    fun putBooleanList(key: String, value: List<Boolean>) {
        putStringList(key, value.map(Boolean::toString))
    }
}

private const val EMPTY_LIST_ELEMENT_MARKER = "\\e"

/** Encodes a [List] of strings as a single storable string (see [SettingsStorage] docs). */
private fun encodeStringList(elements: List<String>): String {
    if (elements.isEmpty()) {
        return ""
    }
    return elements.joinToString(",") { element ->
        if (element.isEmpty()) {
            EMPTY_LIST_ELEMENT_MARKER
        } else {
            buildString {
                for (char in element) {
                    when (char) {
                        '\\' -> append("\\\\")
                        ',' -> append("\\,")
                        else -> append(char)
                    }
                }
            }
        }
    }
}

/**
 * Decodes a string produced by [encodeStringList] into a list of strings, or `null` when the
 * string is malformed (for example a trailing or unknown escape sequence).
 */
private fun decodeStringList(raw: String): List<String>? {
    if (raw.isEmpty()) {
        return emptyList()
    }

    val elements = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    for (char in raw) {
        if (escaped) {
            when (char) {
                '\\' -> current.append('\\')
                ',' -> current.append(',')
                'e' -> Unit
                else -> return null
            }
            escaped = false
        } else {
            when (char) {
                '\\' -> escaped = true
                ',' -> {
                    elements.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(char)
            }
        }
    }
    if (escaped) {
        return null
    }
    elements.add(current.toString())
    return elements
}

/** Creates a [SettingsStorage] backed by the platform's persistent storage. */
@Composable
expect fun rememberSettingsStorage(): SettingsStorage
