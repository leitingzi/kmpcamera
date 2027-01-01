import type.CaptureQuality
import type.CaptureState
import type.PhotoResolution
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for the high-resolution capture state derived by the platform controllers. */
class CaptureStateTest {

    @Test
    fun unavailableStateDefaultsToStandardCapture() {
        val state = CaptureState.Unavailable

        assertFalse(state.isAvailable)
        assertFalse(state.isHighResSupported)
        assertFalse(state.isHighResEnabled)
        assertEquals(CaptureQuality.Standard, state.captureQuality)
        assertNull(state.targetResolution)
        assertNull(state.lastPhoto)
    }

    @Test
    fun highResIsEnabledOnlyWhenSupportedAndSelected() {
        assertFalse(
            CaptureState(isHighResSupported = false, captureQuality = CaptureQuality.HighResolution)
                .isHighResEnabled
        )
        assertFalse(CaptureState(isHighResSupported = true).isHighResEnabled)
        assertTrue(
            CaptureState(isHighResSupported = true, captureQuality = CaptureQuality.HighResolution)
                .isHighResEnabled
        )
    }

    @Test
    fun stateKeepsResolutionAndQualityIndependent() {
        val state = CaptureState(
            isAvailable = true,
            isHighResSupported = true,
            captureQuality = CaptureQuality.HighResolution,
            targetResolution = PhotoResolution(4000, 3000),
        )

        assertTrue(state.isHighResEnabled)
        assertEquals("4000 × 3000", state.targetResolution?.displayName)
        assertFalse(state.copy(captureQuality = CaptureQuality.Standard).isHighResEnabled)
        assertTrue(state.copy(isHighResSupported = false).targetResolution != null)
    }
}

class PhotoResolutionTest {

    @Test
    fun displayNameAndPixelCount() {
        val resolution = PhotoResolution(3840, 2160)

        assertEquals("3840 × 2160", resolution.displayName)
        assertEquals(3840L * 2160L, resolution.pixelCount)
    }

    @Test
    fun pixelCountDoesNotOverflowForLargeStills() {
        assertEquals(Int.MAX_VALUE.toLong() * Int.MAX_VALUE, PhotoResolution(Int.MAX_VALUE, Int.MAX_VALUE).pixelCount)
    }

    @Test
    fun dimensionsMustBePositive() {
        assertFailsWith<IllegalArgumentException> { PhotoResolution(0, 1080) }
        assertFailsWith<IllegalArgumentException> { PhotoResolution(1920, -1) }
    }
}
