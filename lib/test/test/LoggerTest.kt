import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Logger subclass that captures what reaches the emit stage. */
private class RecordingLogger(tag: String = "Test") : Logger() {
    val emitted = mutableListOf<String>()

    init {
        defaultTag = tag
    }

    override fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val details = throwable?.let { " (${it.message})" }.orEmpty()
        emitted += "[${level.name}] $tag: $message$details"
    }
}

class LoggerTest {

    private val logger = RecordingLogger()

    @AfterTest
    fun restoreGlobalLogger() {
        CameraLogger.changeLogger(null)
    }

    @Test
    fun allLevelsAreRecordedAndEmittedByDefault() {
        logger.debug("d")
        logger.info("i")
        logger.warn("w")
        logger.error("e")

        assertEquals(listOf("[DEBUG] Test: d", "[INFO] Test: i", "[WARN] Test: w", "[ERROR] Test: e"), logger.emitted)
        assertEquals(4, logger.logs.value.size)
    }

    @Test
    fun levelThresholdFiltersWeakerLevels() {
        logger.level = LogLevel.WARN

        logger.debug("d")
        logger.info("i")
        logger.warn("w")
        logger.error("e")

        assertEquals(listOf("[WARN] Test: w", "[ERROR] Test: e"), logger.emitted)
        assertEquals(2, logger.logs.value.size)
    }

    @Test
    fun highestLevelOnlyLetsErrorsThrough() {
        logger.level = LogLevel.ERROR

        logger.info("i")
        logger.warn("w")
        logger.error("e")

        assertEquals(listOf("[ERROR] Test: e"), logger.logs.value)
    }

    @Test
    fun lazyMessageLambdaIsNotEvaluatedWhenFiltered() {
        logger.level = LogLevel.ERROR
        var evaluated = false

        logger.debug(throwable = null) {
            evaluated = true
            "expensive"
        }
        logger.error { "boom" }

        assertFalse(evaluated)
        assertEquals(listOf("[ERROR] Test: boom"), logger.emitted)
    }

    @Test
    fun taggedLogOverridesDefaultTag() {
        logger.log(LogLevel.INFO, "Custom", "tagged")

        assertEquals(listOf("[INFO] Custom: tagged"), logger.emitted)
    }

    @Test
    fun throwableDetailsAreForwardedToEmit() {
        val failure = IllegalStateException("disk full")
        logger.error("save failed", failure)

        assertEquals(listOf("[ERROR] Test: save failed (disk full)"), logger.emitted)
    }

    @Test
    fun logsAreBoundedByMaxLogEntries() {
        logger.maxLogEntries = 3

        repeat(5) { index -> logger.info("entry-$index") }

        val entries = logger.logs.value
        assertEquals(3, entries.size)
        assertTrue(entries.all { "entry-" in it })
        assertTrue("entry-4" in entries.last())
        assertFalse("entry-0" in entries.joinToString())
    }

    @Test
    fun zeroMaxLogEntriesDisablesRecording() {
        logger.maxLogEntries = 0

        logger.info("invisible")

        assertTrue(logger.logs.value.isEmpty())
        // The entry still reaches the emit stage for the platform sink.
        assertEquals(listOf("[INFO] Test: invisible"), logger.emitted)
    }

    @Test
    fun negativeMaxLogEntriesIsClampedToZero() {
        logger.maxLogEntries = -10

        logger.info("x")

        assertTrue(logger.logs.value.isEmpty())
    }

    @Test
    fun clearLogsEmptiesTheHistory() {
        logger.info("one")
        logger.info("two")

        logger.clearLogs()

        assertTrue(logger.logs.value.isEmpty())
    }

    @Test
    fun customTagIsUsed() {
        logger.defaultTag = "Camera"

        logger.info("hello")

        assertEquals(listOf("[INFO] Camera: hello"), logger.emitted)
    }
}

class CameraLoggerTest {

    @AfterTest
    fun restoreGlobalLogger() {
        CameraLogger.changeLogger(null)
    }

    @Test
    fun delegatesToTheConfiguredLogger() {
        val delegate = RecordingLogger(tag = "Delegate")
        CameraLogger.changeLogger(delegate)

        try {
            CameraLogger.warn("routed")
        } finally {
            CameraLogger.changeLogger(null)
        }

        assertTrue(delegate.emitted.any { it == "[WARN] Camera: routed" })
        assertTrue(delegate.logs.value.any { "routed" in it })
    }

    @Test
    fun withoutDelegateStillRecordsHistory() {
        // With no delegate the entry goes to the platform sink (android.util.Log,
        // System.err, NSLog, ...). Host-side Android unit tests stub android.util.Log
        // with throwing methods, so tolerate the throw; the in-memory history must
        // always be recorded.
        runCatching { CameraLogger.info("self recorded") }

        assertTrue(CameraLogger.logs.value.any { "self recorded" in it })
    }

    @Test
    fun defaultTagIsCamera() {
        assertEquals("Camera", CameraLogger.defaultTag)
    }

    @Test
    fun defaultLevelIsInfo() {
        assertEquals(LogLevel.INFO, CameraLogger.level)
    }
}

class LogLevelTest {

    @Test
    fun prioritiesAreStrictlyIncreasing() {
        assertEquals(0, LogLevel.DEBUG.priority)
        assertEquals(1, LogLevel.INFO.priority)
        assertEquals(2, LogLevel.WARN.priority)
        assertEquals(3, LogLevel.ERROR.priority)
        assertTrue(LogLevel.DEBUG.priority < LogLevel.INFO.priority)
        assertTrue(LogLevel.INFO.priority < LogLevel.WARN.priority)
        assertTrue(LogLevel.WARN.priority < LogLevel.ERROR.priority)
    }
}
