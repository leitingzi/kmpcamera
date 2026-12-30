package types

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

    companion object {
        val RECOMMENDED = P720
    }
}