@file:OptIn(ExperimentalWasmJsInterop::class)

package log

import kotlin.JsFun

internal actual fun platformLog(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
    val details = throwable?.let { "\n${it.stackTraceToString()}" }.orEmpty()
    val entry = "[${level.name}] $tag: $message$details"
    when (level) {
        LogLevel.DEBUG -> consoleDebug(entry)
        LogLevel.INFO -> consoleInfo(entry)
        LogLevel.WARN -> consoleWarn(entry)
        LogLevel.ERROR -> consoleError(entry)
    }
}

@JsFun("(message) => console.debug(message)")
private external fun consoleDebug(message: String)

@JsFun("(message) => console.info(message)")
private external fun consoleInfo(message: String)

@JsFun("(message) => console.warn(message)")
private external fun consoleWarn(message: String)

@JsFun("(message) => console.error(message)")
private external fun consoleError(message: String)
