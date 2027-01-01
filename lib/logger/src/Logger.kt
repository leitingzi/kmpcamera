import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

abstract class Logger {
    @Volatile
    var level = LogLevel.DEBUG

    @Volatile
    open var defaultTag = "Logger"

    private val _logs = MutableStateFlow<List<String>>(emptyList())

    open val logs: StateFlow<List<String>> = _logs.asStateFlow()

    @Volatile
    var maxLogEntries = DEFAULT_MAX_LOG_ENTRIES
        set(value) {
            val limit = value.coerceAtLeast(0)
            field = limit
            _logs.update { it.takeLast(limit) }
        }

    @Volatile
    var maxStackTraceLines = DEFAULT_MAX_STACK_TRACE_LINES
        set(value) {
            field = value.coerceAtLeast(1)
        }

    fun debug(message: String, throwable: Throwable? = null) {
        dispatch(LogLevel.DEBUG, defaultTag, message, throwable)
    }

    fun info(message: String, throwable: Throwable? = null) {
        dispatch(LogLevel.INFO, defaultTag, message, throwable)
    }

    fun warn(message: String, throwable: Throwable? = null) {
        dispatch(LogLevel.WARN, defaultTag, message, throwable)
    }

    fun error(message: String, throwable: Throwable? = null) {
        dispatch(LogLevel.ERROR, defaultTag, message, throwable)
    }

    fun log(level: LogLevel, message: String, throwable: Throwable? = null) {
        dispatch(level, defaultTag, message, throwable)
    }

    fun log(level: LogLevel, tag: String, message: String, throwable: Throwable? = null) {
        dispatch(level, tag, message, throwable)
    }

    inline fun debug(throwable: Throwable? = null, message: () -> String) {
        log(LogLevel.DEBUG, throwable, message)
    }

    inline fun info(throwable: Throwable? = null, message: () -> String) {
        log(LogLevel.INFO, throwable, message)
    }

    inline fun warn(throwable: Throwable? = null, message: () -> String) {
        log(LogLevel.WARN, throwable, message)
    }

    inline fun error(throwable: Throwable? = null, message: () -> String) {
        log(LogLevel.ERROR, throwable, message)
    }

    inline fun log(level: LogLevel, throwable: Throwable? = null, message: () -> String) {
        if (isEnabled(level)) {
            log(level, message(), throwable)
        }
    }

    @PublishedApi
    internal fun isEnabled(level: LogLevel): Boolean = level.priority >= this.level.priority

    fun clearLogs() {
        _logs.update { emptyList() }
    }

    private fun dispatch(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        if (!isEnabled(level)) {
            return
        }

        record(level, tag, message, throwable)
        emit(level, tag, message, throwable)
    }

    protected open fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        platformLog(level, tag, message, throwable)
    }

    protected open fun record(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val limit = maxLogEntries
        if (limit <= 0) {
            return
        }

        val entry = formatEntry(level, tag, message, throwable, maxStackTraceLines)
        _logs.update { current -> appendBounded(current, entry, limit) }
    }

    companion object {
        const val DEFAULT_MAX_LOG_ENTRIES = 500
        const val DEFAULT_MAX_STACK_TRACE_LINES = 20
    }
}

internal fun formatEntry(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?,
    maxStackTraceLines: Int = Int.MAX_VALUE,
): String {
    val details = throwable?.let { formatDetails(it, maxStackTraceLines) }.orEmpty()
    return "[${level.name}] $tag: $message$details"
}

private fun formatDetails(throwable: Throwable, maxLines: Int): String {
    val trace = throwable.stackTraceToString()
    if (maxLines == Int.MAX_VALUE) {
        return "\n$trace"
    }

    val lines = trace.lines()
    if (lines.size <= maxLines) {
        return "\n$trace"
    }
    return "\n" + lines.take(maxLines).joinToString("\n") + "\n... (truncated)"
}

private fun appendBounded(current: List<String>, entry: String, limit: Int): List<String> {
    val from = (current.size - limit + 1).coerceAtLeast(0)
    return ArrayList<String>(current.size - from + 1).apply {
        for (i in from until current.size) {
            add(current[i])
        }
        add(entry)
    }
}