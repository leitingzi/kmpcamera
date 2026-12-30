internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    val details = throwable?.let { "\n${it.stackTraceToString()}" }.orEmpty()
    val entry = "[${level.name}] $tag: $message$details"
    when (level) {
        LogLevel.DEBUG -> consoleDebug(entry)
        LogLevel.INFO -> consoleInfo(entry)
        LogLevel.WARN -> consoleWarn(entry)
        LogLevel.ERROR -> consoleError(entry)
    }
}