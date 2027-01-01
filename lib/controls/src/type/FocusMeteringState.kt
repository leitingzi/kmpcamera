package type

/**
 * A normalized point in the camera preview used for focus and metering.
 *
 * `(0f, 0f)` is the top-left corner of the preview and `(1f, 1f)` the bottom-right, matching the
 * coordinates of a tap in the preview content.
 */
data class FocusMeteringPoint(
    val x: Float,
    val y: Float,
)

/**
 * State of the camera focus & metering control.
 *
 * [focusSupported] and [meteringSupported] report whether the bound camera can focus and meter at
 * a point of interest. [isAvailable] is false when the camera is stopped or supports neither.
 * [point] is the normalized preview point last requested, or `null` when the default continuous
 * auto focus/metering configuration is active.
 *
 * [manualFocusSupported] reports whether the lens can be locked at a manual focus position.
 * [linearFocus] is normalized `0f..1f`, where `0f` is the closest focus and `1f` the farthest
 * (infinity-like) focus. [minFocusDistance]/[maxFocusDistance] are the platform-reported focus
 * distances in metres, or `0f` when the platform does not report them.
 */
data class FocusMeteringState(
    val focusSupported: Boolean = false,
    val meteringSupported: Boolean = false,
    val point: FocusMeteringPoint? = null,
    val manualFocusSupported: Boolean = false,
    val isManualFocus: Boolean = false,
    val linearFocus: Float = 1f,
    val minFocusDistance: Float = 0f,
    val maxFocusDistance: Float = 0f,
) {
    /** Whether the bound camera supports focus or metering at a point of interest. */
    val isAvailable: Boolean
        get() = focusSupported || meteringSupported

    companion object {
        val Unavailable = FocusMeteringState()
    }
}
