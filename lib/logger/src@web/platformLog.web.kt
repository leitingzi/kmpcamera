internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    val entry = formatEntry(level, tag, message, throwable)
    when (level) {
        LogLevel.DEBUG -> consoleDebug(entry)
        LogLevel.INFO -> consoleInfo(entry)
        LogLevel.WARN -> consoleWarn(entry)
        LogLevel.ERROR -> consoleError(entry)
    }
}