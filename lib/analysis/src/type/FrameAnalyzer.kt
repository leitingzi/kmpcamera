package type

/**
 * Receives each analyzed camera frame.
 *
 * Invoked on the platform analysis thread (the main thread on Web); implementations should be
 * fast and avoid blocking, or hand frames off to their own worker.
 */
fun interface FrameAnalyzer {
    fun onFrame(frame: CameraFrame)
}
