import platform.Foundation.NSLog

internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    val details = throwable?.let { "\n${it.stackTraceToString()}" }.orEmpty()
    NSLog("%@", "[${level.name}] $tag: $message$details")
}