package types

/**
 * How the camera image is scaled into the preview viewport.
 *
 * [FILL] crops the image to cover the whole viewport, [FIT] letterboxes it so the complete
 * frame stays visible.
 */
enum class PreviewScale(val type: String) {
    FIT("Fit"),
    FILL("Fill");

    /** Human readable label for UI. */
    val displayName: String
        get() = type

    companion object {
        val DEFAULT = FILL

        /** All selectable options, in enum declaration order. */
        val options: List<PreviewScale>
            get() = entries

        /** Parses a stored enum name or display label, returning `null` when unknown. */
        fun fromNameOrNull(name: String?): PreviewScale? {
            val trimmed = name?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return entries.firstOrNull {
                it.name.equals(trimmed, ignoreCase = true) ||
                    it.type.equals(trimmed, ignoreCase = true)
            }
        }

        /** Parses a stored enum name, falling back to [DEFAULT] for unknown values. */
        fun fromName(name: String?): PreviewScale = fromNameOrNull(name) ?: DEFAULT
    }
}
