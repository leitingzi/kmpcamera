internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    val details = throwable?.let { "\n${it.stackTraceToString()}" }.orEmpty()
    val entry = "[${level.name}] $tag: $message$details"
    if (level == LogLevel.WARN || level == LogLevel.ERROR) {
        System.err.println(entry)
    } else {
        println(entry)
    }
}