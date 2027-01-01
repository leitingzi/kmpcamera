internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    val entry = formatEntry(level, tag, message, throwable)
    if (level == LogLevel.WARN || level == LogLevel.ERROR) {
        System.err.println(entry)
    } else {
        println(entry)
    }
}