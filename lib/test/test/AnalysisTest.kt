import type.CameraFrame
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tests for [CameraFrame.averageLuminance] — the luminance math that every frame analyzer
 * downstream depends on. Unsigned-byte handling and the normalization to 0..1 are the parts
 * that silently break real analyzers when wrong.
 */
class CameraFrameTest {

    @Test
    fun emptyLuminanceYieldsZeroAverage() {
        val frame = CameraFrame(
            width = 2,
            height = 2,
            rotationDegrees = 0,
            timestampMillis = 0L,
            luminance = ByteArray(0),
        )

        assertEquals(0f, frame.averageLuminance)
    }

    @Test
    fun allBlackFrameHasZeroAverage() {
        val frame = frameOf(ByteArray(4) { 0 })

        assertEquals(0f, frame.averageLuminance)
    }

    @Test
    fun allWhiteFrameHasUnitAverage() {
        // 255 as an unsigned byte value is stored as -1 in a ByteArray.
        val frame = frameOf(ByteArray(4) { 255.toByte() })

        assertEquals(1f, frame.averageLuminance)
    }

    @Test
    fun halfWhiteFrameAveragesToHalf() {
        val frame = frameOf(byteArrayOf(0, 0, 255.toByte(), 255.toByte()))

        assertEquals(0.5f, frame.averageLuminance)
    }

    @Test
    fun unsignedByteValuesAreNotInterpretedAsNegative() {
        // 0x80 = 128 unsigned (would be -128 signed); 0x7F = 127.
        val frame = frameOf(byteArrayOf(0x80.toByte(), 0x7F))

        val expected = (128 + 127) / (2 * 255f)
        assertEquals(expected, frame.averageLuminance)
    }

    @Test
    fun mixedValuesAverageCorrectly() {
        val frame = frameOf(byteArrayOf(10, 20))

        assertEquals(30f / 510f, frame.averageLuminance)
    }

    private fun frameOf(luminance: ByteArray): CameraFrame = CameraFrame(
        width = 2,
        height = 2,
        rotationDegrees = 0,
        timestampMillis = 0L,
        luminance = luminance,
    )
}
