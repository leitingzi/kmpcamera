package type

/** Whether white balance is driven by the camera or by a manual color temperature. */
enum class WhiteBalanceMode {
    Auto,
    Manual,
}

/**
 * State of the camera exposure control.
 *
 * Compensation values are in EV (exposure value) stops relative to the camera's automatic
 * exposure, where `0f` means no compensation.
 *
 * [isAvailable] is false when the current platform, device or bound camera cannot control
 * exposure compensation. Callers should disable their compensation UI in that case.
 *
 * Manual controls are reported separately: [manualExposureSupported], [isoSupported] and
 * [whiteBalanceSupported]. [exposureTimeMs] is the exposure duration in milliseconds, [iso] the
 * ISO 12232 sensitivity and [colorTemperature] the white balance temperature in Kelvin. Ranges
 * are `0`/equal when the bound camera does not expose the corresponding control. On some
 * platforms (notably iOS) exposure duration and ISO are locked together, so setting either one
 * switches both to manual mode.
 */
data class ExposureState(
    val exposureCompensation: Float,
    val minExposureCompensation: Float,
    val maxExposureCompensation: Float,
    val isManualExposure: Boolean = false,
    val exposureTimeMs: Float = 0f,
    val minExposureTimeMs: Float = 0f,
    val maxExposureTimeMs: Float = 0f,
    val iso: Int = 0,
    val minIso: Int = 0,
    val maxIso: Int = 0,
    val whiteBalanceMode: WhiteBalanceMode = WhiteBalanceMode.Auto,
    val colorTemperature: Int = 0,
    val minColorTemperature: Int = 0,
    val maxColorTemperature: Int = 0,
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

    /** Whether the bound camera supports a manually locked exposure duration. */
    val manualExposureSupported: Boolean
        get() = maxExposureTimeMs > minExposureTimeMs

    /** Normalized exposure duration in `0f..1f`, mapping the supported duration range. */
    val linearExposureTime: Float
        get() = if (!manualExposureSupported) {
            0.5f
        } else {
            ((exposureTimeMs - minExposureTimeMs) /
                (maxExposureTimeMs - minExposureTimeMs)).coerceIn(0f, 1f)
        }

    /** Whether the bound camera supports a manually locked ISO sensitivity. */
    val isoSupported: Boolean
        get() = maxIso > minIso

    /** Normalized ISO in `0f..1f`, mapping the supported ISO range. */
    val linearIso: Float
        get() = if (!isoSupported) {
            0.5f
        } else {
            ((iso - minIso).toFloat() / (maxIso - minIso).toFloat()).coerceIn(0f, 1f)
        }

    /** Whether the bound camera supports a manual white balance color temperature. */
    val whiteBalanceSupported: Boolean
        get() = maxColorTemperature > minColorTemperature

    /** Normalized color temperature in `0f..1f`, mapping the supported Kelvin range. */
    val linearWhiteBalance: Float
        get() = if (!whiteBalanceSupported) {
            0.5f
        } else {
            ((colorTemperature - minColorTemperature).toFloat() /
                (maxColorTemperature - minColorTemperature).toFloat()).coerceIn(0f, 1f)
        }

    companion object {
        val Unavailable = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = 0f,
            maxExposureCompensation = 0f,
        )
    }
}
