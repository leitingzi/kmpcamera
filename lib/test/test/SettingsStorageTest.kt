import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** In-memory SettingsStorage used as a test double for cross-platform contract tests. */
class InMemorySettingsStorage : SettingsStorage {
    private val values = mutableMapOf<String, String>()

    override fun getString(key: String): String? = values[key]

    override fun putString(key: String, value: String) {
        values[key] = value
    }

    override fun remove(key: String) {
        values.remove(key)
    }

    fun put(key: String, value: String) {
        values[key] = value
    }

    fun snapshot(): Map<String, String> = values.toMap()
}

class SettingsStorageContractTest {

    @Test
    fun missingKeysReturnNull() {
        val storage = InMemorySettingsStorage()

        assertNull(storage.getString("missing"))
        assertNull(storage.getBoolean("missing"))
        assertNull(storage.getInt("missing"))
        assertNull(storage.getLong("missing"))
        assertNull(storage.getFloat("missing"))
        assertNull(storage.getDouble("missing"))
    }

    @Test
    fun stringsRoundTrip() {
        val storage = InMemorySettingsStorage()

        storage.putString("key", "value")

        assertEquals("value", storage.getString("key"))
    }

    @Test
    fun removeDeletesEntries() {
        val storage = InMemorySettingsStorage()

        storage.putString("key", "value")
        storage.remove("key")

        assertNull(storage.getString("key"))
    }

    @Test
    fun booleansRoundTripThroughStringPrimitives() {
        val storage = InMemorySettingsStorage()

        storage.putBoolean("on", true)
        storage.putBoolean("off", false)

        assertEquals(true, storage.getBoolean("on"))
        assertEquals(false, storage.getBoolean("off"))
        assertEquals("true", storage.getString("on"))
    }

    @Test
    fun unknownBooleanStringsAreNull() {
        val storage = InMemorySettingsStorage()
        storage.put("key", "yes")

        assertNull(storage.getBoolean("key"))
    }

    @Test
    fun booleansAreCaseAndWhitespaceTolerant() {
        val storage = InMemorySettingsStorage()
        storage.put("upper", "TRUE")
        storage.put("padded", "  false  ")

        assertEquals(true, storage.getBoolean("upper"))
        assertEquals(false, storage.getBoolean("padded"))
    }

    @Test
    fun intsLongsFloatsAndDoublesRoundTrip() {
        val storage = InMemorySettingsStorage()

        storage.putInt("int", 42)
        storage.putLong("long", 9_000_000_000L)
        storage.putFloat("float", 3.5f)
        storage.putDouble("double", 2.718281828)

        assertEquals(42, storage.getInt("int"))
        assertEquals(9_000_000_000L, storage.getLong("long"))
        assertEquals(3.5f, storage.getFloat("float"))
        assertEquals(2.718281828, storage.getDouble("double"))
    }

    @Test
    fun malformedNumericValuesAreNull() {
        val storage = InMemorySettingsStorage()
        storage.put("not-a-number", "abc")
        storage.put("whitespace-number", " 7 ")

        assertNull(storage.getInt("not-a-number"))
        assertEquals(7, storage.getInt("whitespace-number"))
    }

    @Test
    fun listsRoundTripThroughStringPrimitives() {
        val storage = InMemorySettingsStorage()

        storage.putStringList("strings", listOf("a", "b,c", "", "d\\e", " comma,"))
        storage.putIntList("ints", listOf(1, -2, 42))
        storage.putLongList("longs", listOf(9_000_000_000L, 0L))
        storage.putFloatList("floats", listOf(3.5f, -0.25f))
        storage.putDoubleList("doubles", listOf(2.718281828, 0.0))
        storage.putBooleanList("booleans", listOf(true, false, true))

        assertEquals(listOf("a", "b,c", "", "d\\e", " comma,"), storage.getStringList("strings"))
        assertEquals(listOf(1, -2, 42), storage.getIntList("ints"))
        assertEquals(listOf(9_000_000_000L, 0L), storage.getLongList("longs"))
        assertEquals(listOf(3.5f, -0.25f), storage.getFloatList("floats"))
        assertEquals(listOf(2.718281828, 0.0), storage.getDoubleList("doubles"))
        assertEquals(listOf(true, false, true), storage.getBooleanList("booleans"))
    }

    @Test
    fun missingListsAreNullAndEmptyListsAreStorable() {
        val storage = InMemorySettingsStorage()

        assertNull(storage.getStringList("missing"))
        assertNull(storage.getIntList("missing"))

        storage.putStringList("empty", emptyList())
        assertEquals(emptyList(), storage.getStringList("empty"))
        assertEquals("", storage.getString("empty"))
    }

    @Test
    fun malformedListValuesAreNull() {
        val storage = InMemorySettingsStorage()
        storage.put("bad-escape", "a\\x")
        storage.put("dangling-escape", "a\\")
        storage.put("bad-int", "1,two")
        storage.put("bad-boolean", "true,maybe")

        assertNull(storage.getStringList("bad-escape"))
        assertNull(storage.getStringList("dangling-escape"))
        assertNull(storage.getIntList("bad-int"))
        assertNull(storage.getBooleanList("bad-boolean"))
    }
}
