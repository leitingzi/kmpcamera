import kotlin.concurrent.Volatile

object CameraLogger: Logger() {
    @Volatile
    private var delegate: Logger? = null

    @Volatile
    override var defaultTag = "Camera"

    init {
        level = LogLevel.INFO
    }

    fun changeLogger(logger: Logger?) {
        delegate = logger
    }

    override fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
        val logger = delegate
        if (logger != null) {
            logger.log(level, tag, message, throwable)
        } else {
            super.emit(level, tag, message, throwable)
        }
    }
}