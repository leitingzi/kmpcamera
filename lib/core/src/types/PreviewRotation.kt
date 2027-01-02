package types

/**
 * Clockwise rotation applied to the preview image, in 90° steps.
 *
 * Quarter turns ([DEGREES_90], [DEGREES_270]) swap the viewport width and height so the
 * rotated image still fills the preview area.
 */
enum class PreviewRotation(val degrees: Int) {
    DEGREES_0(0),
    DEGREES_90(90),
    DEGREES_180(180),
    DEGREES_270(270);

    /** Human readable label for UI, e.g. `90°`. */
    val displayName: String
        get() = "$degrees°"

    /** True for 90° and 270°, which swap the viewport dimensions. */
    val isQuarterTurn: Boolean
        get() = degrees % 180 == 90

    companion object {
        val DEFAULT = DEGREES_0

        /** All selectable options, in enum declaration order. */
        val options: List<PreviewRotation>
            get() = entries

        /** Normalizes [degrees] to `0..359` and looks up the matching option. */
        fun fromDegreesOrNull(degrees: Int?): PreviewRotation? {
            if (degrees == null) return null
            val normalized = ((degrees % 360) + 360) % 360
            return entries.firstOrNull { it.degrees == normalized }
        }

        /** Normalizes [degrees], falling back to [DEFAULT] for unsupported values. */
        fun fromDegrees(degrees: Int): PreviewRotation = fromDegreesOrNull(degrees) ?: DEFAULT

        /**
         * Parses a stored enum name (`DEGREES_90`) or angle (`90`, `90°`, `90deg`) and
         * returns `null` when the value is missing or unknown.
         */
        fun fromNameOrNull(name: String?): PreviewRotation? {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            entries.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let { return it }
            val angle = trimmed
                .removeSuffix("°")
                .removeSuffix("deg")
                .trim()
                .toIntOrNull()
            return fromDegreesOrNull(angle)
        }

        /** Parses a stored value, falling back to [DEFAULT] when it is missing or unknown. */
        fun fromName(name: String?): PreviewRotation = fromNameOrNull(name) ?: DEFAULT
    }
}
