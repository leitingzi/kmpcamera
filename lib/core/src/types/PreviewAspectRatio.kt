package types

/**
 * Target aspect ratio of the camera preview.
 *
 * [AUTO] lets the camera and preview viewport use their natural aspect ratio (fill the
 * available space). Fixed ratios constrain the preview viewport to that ratio, centered
 * inside its container; the viewfinder content is then scaled by [PreviewScale].
 *
 * [displayRatio] reports the viewport ratio in the displayed orientation, which swaps
 * width and height for quarter turns of [PreviewRotation].
 */
enum class PreviewAspectRatio(
    val widthRatio: Int,
    val heightRatio: Int,
    val type: String,
) {
    AUTO(0, 0, "Auto"),

    RATIO_4_3(4, 3, "4:3"),
    RATIO_16_9(16, 9, "16:9"),
    RATIO_1_1(1, 1, "1:1"),
    RATIO_3_4(3, 4, "3:4"),
    RATIO_9_16(9, 16, "9:16");

    init {
        require(isValid) {
            "Invalid preview aspect ratio $name: widthRatio=$widthRatio, heightRatio=$heightRatio"
        }
    }

    /** True when this option delegates the aspect ratio choice to the platform. */
    val isAuto: Boolean
        get() = widthRatio == 0 && heightRatio == 0

    /**
     * Validation rules:
     * - [AUTO] must not define width or height ratios.
     * - Fixed ratios must define both as positive integers.
     */
    val isValid: Boolean
        get() {
            if (widthRatio == 0 && heightRatio == 0) return true
            return widthRatio > 0 && heightRatio > 0
        }

    /** Width / height of the fixed ratio, or `null` for [AUTO]. */
    val ratio: Float?
        get() = if (isAuto) null else widthRatio.toFloat() / heightRatio.toFloat()

    /** Landscape normalized ratio (width >= height), or `null` for [AUTO]. */
    val landscapeRatio: Float?
        get() = ratio?.let { if (it >= 1f) it else 1f / it }

    /** Human readable label for UI, e.g. `16:9` or `Auto`. */
    val displayName: String
        get() = type

    /**
     * Aspect ratio of the preview viewport in the displayed orientation. Quarter turns of
     * [rotation] swap width and height, so a `16:9` preview rotated by 90° is displayed in a
     * `9:16` viewport.
     */
    fun displayRatio(rotation: PreviewRotation = PreviewRotation.DEFAULT): Float? {
        val current = ratio ?: return null
        return if (rotation.isQuarterTurn) 1f / current else current
    }

    /**
     * Returns even, landscape stream dimensions fitting within [width]×[height] with this
     * aspect ratio, or `null` for [AUTO]. Used by platforms that request a concrete stream
     * size from the camera instead of relying only on the display viewport.
     */
    fun fitStreamSize(width: Int, height: Int): Pair<Int, Int>? {
        if (isAuto || width <= 0 || height <= 0) return null
        val landscapeWidthRatio = if (widthRatio >= heightRatio) widthRatio else heightRatio
        val landscapeHeightRatio = if (widthRatio >= heightRatio) heightRatio else widthRatio

        val maxWidthFromHeight = (height.toLong() * landscapeWidthRatio / landscapeHeightRatio).toInt()
        val targetWidth = minOf(width, maxWidthFromHeight)
        val targetHeight = (targetWidth.toLong() * landscapeHeightRatio / landscapeWidthRatio).toInt()

        var streamWidth = targetWidth.coerceAtLeast(2)
        var streamHeight = targetHeight.coerceAtLeast(2)
        if (streamWidth % 2 != 0) streamWidth -= 1
        if (streamHeight % 2 != 0) streamHeight -= 1
        return streamWidth.coerceAtLeast(2) to streamHeight.coerceAtLeast(2)
    }

    companion object {
        val DEFAULT = AUTO

        /** All selectable options, in enum declaration order. */
        val options: List<PreviewAspectRatio>
            get() = entries

        /** Parses a stored enum name or display label, returning `null` when unknown. */
        fun fromNameOrNull(name: String?): PreviewAspectRatio? {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return entries.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true) ||
                    it.type.equals(trimmed, ignoreCase = true)
            }
        }

        /** Parses a stored enum name, falling back to [DEFAULT] for unknown values. */
        fun fromName(name: String?): PreviewAspectRatio = fromNameOrNull(name) ?: DEFAULT
    }
}
