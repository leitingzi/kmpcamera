package type

/**
 * State of the camera zoom.
 *
 * [isAvailable] is false when the current platform, device or bound camera cannot zoom.
 * Callers should disable their zoom UI in that case.
 */
data class ZoomState(
    val zoomRatio: Float,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
) {
    /** Whether the bound camera supports zooming, i.e. the max ratio is above the min ratio. */
    val isAvailable: Boolean
        get() = maxZoomRatio > minZoomRatio

    /** Normalized zoom in `0f..1f`, mapping the supported ratio range for slider UIs. */
    val linearZoom: Float
        get() = if (!isAvailable) {
            0f
        } else {
            ((zoomRatio - minZoomRatio) / (maxZoomRatio - minZoomRatio)).coerceIn(0f, 1f)
        }

    companion object {
        val Unavailable = ZoomState(
            zoomRatio = 1f,
            minZoomRatio = 1f,
            maxZoomRatio = 1f,
        )
    }
}
