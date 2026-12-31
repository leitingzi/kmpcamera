package type

/**
 * State of the camera exposure compensation.
 *
 * Compensation values are in EV (exposure value) stops relative to the camera's automatic
 * exposure, where `0f` means no compensation.
 *
 * [isAvailable] is false when the current platform, device or bound camera cannot control
 * exposure. Callers should disable their exposure UI in that case.
 */
data class ExposureState(
    val exposureCompensation: Float,
    val minExposureCompensation: Float,
    val maxExposureCompensation: Float,
) {
    /** Whether the bound camera supports exposure compensation. */
    val isAvailable: Boolean
        get() = maxExposureCompensation > minExposureCompensation

    /** Normalized exposure compensation in `0f..1f`, mapping the supported EV range for slider UIs. */
    val linearExposure: Float
        get() = if (!isAvailable) {
            0.5f
        } else {
            ((exposureCompensation - minExposureCompensation) /
                (maxExposureCompensation - minExposureCompensation)).coerceIn(0f, 1f)
        }

    companion object {
        val Unavailable = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = 0f,
            maxExposureCompensation = 0f,
        )
    }
}
