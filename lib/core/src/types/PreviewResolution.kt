package types

/**
 * Target preview resolution.
 *
 * [AUTO] lets the platform choose a resolution (no width/height constraint).
 * Every fixed preset is landscape, uses even dimensions and stays within
 * [MIN_WIDTH]×[MIN_HEIGHT] .. [MAX_WIDTH]×[MAX_HEIGHT].
 */
enum class PreviewResolution(
    val width: Int?,
    val height: Int?,
    val type: String,
) {
    AUTO(null, null, "Auto"),

    // VGA
    P360(640, 360, "nHD"),
    P480(640, 480, "VGA"),
    P540(960, 540, "qHD"),

    // HD
    P720(1280, 720, "HD"),
    P768(1366, 768, "WXGA"),

    // Full HD
    P900(1600, 900, "HD+"),
    P1080(1920, 1080, "Full HD"),

    // 2K
    P1440(2560, 1440, "QHD"),
    P1600(2560, 1600, "WQXGA"),

    // 4K
    P2160(3840, 2160, "4K UHD"),

    // 5K
    P2880(5120, 2880, "5K"),

    // 8K
    P4320(7680, 4320, "8K UHD");

    init {
        require(isValid) {
            "Invalid preview resolution $name: width=$width, height=$height"
        }
    }

    /** True when this preset delegates the resolution choice to the platform. */
    val isAuto: Boolean
        get() = width == null && height == null

    /** Human readable label for UI, e.g. `1280 × 720 (HD)` or `Auto`. */
    val displayName: String
        get() = if (width == null || height == null) type else "$width × $height ($type)"

    /**
     * Validation rules:
     * - [AUTO] must not define width or height.
     * - Fixed presets must define both dimensions.
     * - Dimensions must be positive, even, landscape (`width >= height`) and within
     *   [MIN_WIDTH]×[MIN_HEIGHT] .. [MAX_WIDTH]×[MAX_HEIGHT].
     */
    val isValid: Boolean
        get() {
            val w = width
            val h = height
            if (w == null || h == null) {
                return w == null && h == null
            }
            return w > 0 &&
                h > 0 &&
                w % 2 == 0 &&
                h % 2 == 0 &&
                w >= h &&
                w in MIN_WIDTH..MAX_WIDTH &&
                h in MIN_HEIGHT..MAX_HEIGHT
        }

    companion object {
        const val MIN_WIDTH = 640
        const val MIN_HEIGHT = 360
        const val MAX_WIDTH = 7680
        const val MAX_HEIGHT = 4320

        val RECOMMENDED = P720

        /** Resolution used when no preference is stored or the stored value is invalid. */
        val DEFAULT = RECOMMENDED

        /** All selectable options, in enum declaration order. */
        val options: List<PreviewResolution>
            get() = entries

        /** Parses a stored enum name, returning `null` when it is missing or unknown. */
        fun fromNameOrNull(name: String?): PreviewResolution? {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return entries.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        }

        /** Parses a stored enum name, falling back to [DEFAULT] for unknown values. */
        fun fromName(name: String?): PreviewResolution = fromNameOrNull(name) ?: DEFAULT
    }
}
