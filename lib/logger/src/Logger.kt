import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

abstract class Logger {
    var level = LogLevel.DEBUG

    open var defaultTag = "Logger"

    private val _logs = MutableStateFlow<List<String>>(emptyList())

    open val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun debug(message: String, throwable: Throwable? = null) {
        emit(LogLevel.DEBUG, defaultTag, message, throwable)
    }

    fun info(message: String, throwable: Throwable? = null) {
        emit(LogLevel.INFO, defaultTag, message, throwable)
    }

    fun warn(message: String, throwable: Throwable? = null) {
        emit(LogLevel.WARN, defaultTag, message, throwable)
    }

    fun error(message: String, throwable: Throwable? = null) {
        emit(LogLevel.ERROR, defaultTag, message, throwable)
    }

    fun log(level: LogLevel, message: String, throwable: Throwable? = null) {
        emit(level, defaultTag, message, throwable)
    }

    fun clearLogs() {
        _logs.update { emptyList() }
    }

    protected open fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        if (level.priority < this.level.priority) {
            return
        }

        record(level, tag, message, throwable)
        platformLog(level, tag, message, throwable)
    }

    protected open fun record(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val details = throwable?.let { "\n${it.stackTraceToString()}" }.orEmpty()
        val entry = "[${level.name}] $tag: $message$details"
        _logs.update { it + entry }
    }
}