import types.PreviewResolution
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PreviewResolutionTest {

    @Test
    fun everyPresetIsValid() {
        for (resolution in PreviewResolution.entries) {
            assertTrue(resolution.isValid, "$resolution should satisfy its own validation rules")
        }
    }

    @Test
    fun autoDelegatesTheChoiceToThePlatform() {
        val auto = PreviewResolution.AUTO

        assertNull(auto.width)
        assertNull(auto.height)
        assertTrue(auto.isAuto)
        assertEquals("Auto", auto.displayName)
    }

    @Test
    fun fixedPresetsAreLandscapeEvenAndWithinBounds() {
        for (resolution in PreviewResolution.entries) {
            val width = resolution.width ?: continue
            val height = resolution.height ?: continue

            assertTrue(width > 0 && height > 0, "$resolution must be positive")
            assertEquals(0, width % 2, "$resolution width must be even")
            assertEquals(0, height % 2, "$resolution height must be even")
            assertTrue(width >= height, "$resolution must be landscape")
            assertTrue(width >= PreviewResolution.MIN_WIDTH, "$resolution width below minimum")
            assertTrue(width <= PreviewResolution.MAX_WIDTH, "$resolution width above maximum")
            assertTrue(height >= PreviewResolution.MIN_HEIGHT, "$resolution height below minimum")
            assertTrue(height <= PreviewResolution.MAX_HEIGHT, "$resolution height above maximum")
            assertFalse(resolution.isAuto, "$resolution must not be auto")
        }
    }

    @Test
    fun displayNameFormatsDimensionsAndType() {
        assertEquals("1280 × 720 (HD)", PreviewResolution.P720.displayName)
        assertEquals("1920 × 1080 (Full HD)", PreviewResolution.P1080.displayName)
        assertEquals("Auto", PreviewResolution.AUTO.displayName)
    }

    @Test
    fun recommendedEqualsDefault() {
        assertSame(PreviewResolution.RECOMMENDED, PreviewResolution.DEFAULT)
        assertSame(PreviewResolution.P720, PreviewResolution.DEFAULT)
    }

    @Test
    fun fromNameOrNullParsesCaseInsensitiveTrimmedNames() {
        assertSame(PreviewResolution.P1080, PreviewResolution.fromNameOrNull("P1080"))
        assertSame(PreviewResolution.P1080, PreviewResolution.fromNameOrNull("p1080"))
        assertSame(PreviewResolution.P480, PreviewResolution.fromNameOrNull("  p480  "))
    }

    @Test
    fun fromNameOrNullReturnsNullForMissingOrUnknownNames() {
        assertNull(PreviewResolution.fromNameOrNull(null))
        assertNull(PreviewResolution.fromNameOrNull(""))
        assertNull(PreviewResolution.fromNameOrNull("   "))
        assertNull(PreviewResolution.fromNameOrNull("ULTRA8K"))
    }

    @Test
    fun fromNameFallsBackToDefault() {
        assertSame(PreviewResolution.DEFAULT, PreviewResolution.fromName("unknown"))
        assertSame(PreviewResolution.DEFAULT, PreviewResolution.fromName(null))
        assertSame(PreviewResolution.P720, PreviewResolution.fromName("nope"))
    }

    @Test
    fun optionsMatchDeclarationOrder() {
        assertEquals(PreviewResolution.entries.toList(), PreviewResolution.options)
    }
}
