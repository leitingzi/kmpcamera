package log

abstract class Logger {
    var level = LogLevel.DEBUG
    open var defaultTag = "Logger"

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

    private fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        if (level.priority < this.level.priority) {
            return
        }

        platformLog(level, tag, message, throwable)
    }
}

internal expect fun platformLog(level: LogLevel, tag: String, message: String, throwable: Throwable?)
