package type

/**
 * Receives each analyzed camera frame as packed RGBA_8888 pixels.
 *
 * Invoked on the platform analysis thread (the main thread on Web) after the luminance
 * analyzers for the same frame; implementations should be fast and avoid blocking, or hand
 * frames off to their own worker.
 */
fun interface RawFrameAnalyzer {
    fun onFrame(frame: RawCameraFrame)
}
