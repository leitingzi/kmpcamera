import type.CameraFrame
import type.FrameAnalysisState

/**
 * Tracks frame count and a smoothed FPS estimate shared by platform frame analyzers.
 *
 * Platform implementations call [snapshot] on their analysis thread for each frame.
 */
internal class FrameAnalysisTracker {
    private var frameCount = 0L
    private var lastTimestampMillis = -1L
    private var smoothedFps = 0f

    fun snapshot(frame: CameraFrame): FrameAnalysisState {
        val timestamp = frame.timestampMillis
        frameCount++
        val previous = lastTimestampMillis
        if (previous >= 0L && timestamp > previous) {
            val instant = 1000f / (timestamp - previous).toFloat()
            smoothedFps = if (smoothedFps <= 0f) {
                instant
            } else {
                smoothedFps * 0.8f + instant * 0.2f
            }
        }
        lastTimestampMillis = timestamp

        return FrameAnalysisState(
            isAvailable = true,
            frameCount = frameCount,
            fps = smoothedFps,
            lastFrame = frame.toInfo(),
        )
    }

    fun reset() {
        frameCount = 0L
        lastTimestampMillis = -1L
        smoothedFps = 0f
    }
}
