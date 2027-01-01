import platform.Foundation.NSLog

internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
) {
    NSLog("%@", formatEntry(level, tag, message, throwable))
}