import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import type.CameraFrame
import type.FrameAnalysisState
import type.FrameAnalyzer
import type.RawCameraFrame
import type.RawFrameAnalyzer

/**
 * Shared frame-analysis state and analyzer registry used by all platform controllers.
 *
 * Analyzer lists are stored as immutable snapshots in [MutableStateFlow], so analyzers can be
 * added or removed from the UI thread while the analysis thread dispatches frames. Each
 * analyzer invocation is isolated so a failing analyzer never prevents the remaining analyzers
 * from receiving the frame.
 */
internal class FrameAnalysisPipeline {
    val state = MutableStateFlow(FrameAnalysisState.Unavailable)

    private val tracker = FrameAnalysisTracker()
    private val analyzers = MutableStateFlow<List<FrameAnalyzer>>(emptyList())
    private val rawAnalyzers = MutableStateFlow<List<RawFrameAnalyzer>>(emptyList())

    /** True while at least one raw analyzer is registered; lets platforms skip RGBA extraction. */
    val hasRawAnalyzers: Boolean
        get() = rawAnalyzers.value.isNotEmpty()

    fun markAttached() {
        tracker.reset()
        state.value = FrameAnalysisState(isAvailable = true)
    }

    fun markDetached() {
        tracker.reset()
        state.value = FrameAnalysisState.Unavailable
    }

    fun setAnalyzer(analyzer: FrameAnalyzer?) {
        analyzers.value = listOfNotNull(analyzer)
    }

    fun addAnalyzer(analyzer: FrameAnalyzer) {
        analyzers.update { current ->
            if (analyzer in current) current else current + analyzer
        }
    }

    fun removeAnalyzer(analyzer: FrameAnalyzer) {
        analyzers.update { current -> current - analyzer }
    }

    fun addRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        rawAnalyzers.update { current ->
            if (analyzer in current) current else current + analyzer
        }
    }

    fun removeRawFrameAnalyzer(analyzer: RawFrameAnalyzer) {
        rawAnalyzers.update { current -> current - analyzer }
    }

    fun clearAnalyzers() {
        analyzers.value = emptyList()
        rawAnalyzers.value = emptyList()
    }

    /**
     * Updates [state] with [frame] metadata and delivers [frame] (and [rawFrame] when present)
     * to the registered analyzers. [rawFrame] is null when no raw analyzer is registered.
     */
    fun process(frame: CameraFrame, rawFrame: RawCameraFrame?) {
        state.value = tracker.snapshot(frame)
        for (analyzer in analyzers.value) {
            try {
                analyzer.onFrame(frame)
            } catch (throwable: Throwable) {
                CameraLogger.error("Frame analyzer failed: ${throwable.message}", throwable)
            }
        }
        if (rawFrame != null) {
            for (analyzer in rawAnalyzers.value) {
                try {
                    analyzer.onFrame(rawFrame)
                } catch (throwable: Throwable) {
                    CameraLogger.error("Raw frame analyzer failed: ${throwable.message}", throwable)
                }
            }
        }
    }
}
