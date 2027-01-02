package types

/**
 * Optical type of a physical lens in a multi-camera system.
 *
 * Reported by platforms that can classify physical lenses. [UNKNOWN] is used when the lens
 * cannot be classified (for example, a manual physical lens ID without focal length metadata).
 */
enum class CameraLensType {
    ULTRA_WIDE,
    WIDE,
    TELEPHOTO,
    UNKNOWN,
}
