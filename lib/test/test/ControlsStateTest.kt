import type.ExposureState
import type.FlashMode
import type.FlashState
import type.FocusMeteringState
import type.WhiteBalanceMode
import type.ZoomState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for the computed logic inside the control states — availability derivation, range
 * normalization and clamping — which the UI sliders and platform controllers depend on.
 * Plain default-value/copy/equality assertions of the data classes are intentionally not
 * tested here.
 */
class ExposureStateTest {

    @Test
    fun compensationIsAvailableWhenRangeIsSpanned() {
        val state = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = -2f,
            maxExposureCompensation = 2f,
        )

        assertTrue(state.isAvailable)
    }

    @Test
    fun compensationIsUnavailableForDegenerateRanges() {
        assertFalse(ExposureState.Unavailable.isAvailable)
        assertFalse(ExposureState(0f, minExposureCompensation = 1f, maxExposureCompensation = 1f).isAvailable)
    }

    @Test
    fun linearExposureMapsTheCompensationRange() {
        val min = ExposureState(-2f, -2f, 2f)
        val mid = ExposureState(0f, -2f, 2f)
        val max = ExposureState(2f, -2f, 2f)

        assertEquals(0f, min.linearExposure)
        assertEquals(0.5f, mid.linearExposure)
        assertEquals(1f, max.linearExposure)
    }

    @Test
    fun linearExposureClampsOutOfRangeCompensation() {
        val above = ExposureState(5f, -2f, 2f)
        val below = ExposureState(-5f, -2f, 2f)

        assertEquals(1f, above.linearExposure)
        assertEquals(0f, below.linearExposure)
    }

    @Test
    fun linearExposureIsCenteredWhenUnavailable() {
        assertEquals(0.5f, ExposureState.Unavailable.linearExposure)
    }

    @Test
    fun manualExposureTimeIsReportedAndNormalized() {
        val state = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = 0f,
            maxExposureCompensation = 0f,
            isManualExposure = true,
            exposureTimeMs = 10f,
            minExposureTimeMs = 1f,
            maxExposureTimeMs = 101f,
        )

        assertTrue(state.manualExposureSupported)
        assertEquals(9f / 100f, state.linearExposureTime)
    }

    @Test
    fun manualIsoIsReportedAndNormalized() {
        val state = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = 0f,
            maxExposureCompensation = 0f,
            iso = 100,
            minIso = 50,
            maxIso = 200,
        )

        assertTrue(state.isoSupported)
        assertEquals(50f / 150f, state.linearIso)
    }

    @Test
    fun manualWhiteBalanceIsReportedAndNormalized() {
        val state = ExposureState(
            exposureCompensation = 0f,
            minExposureCompensation = 0f,
            maxExposureCompensation = 0f,
            whiteBalanceMode = WhiteBalanceMode.Manual,
            colorTemperature = 5000,
            minColorTemperature = 2500,
            maxColorTemperature = 7500,
        )

        assertTrue(state.whiteBalanceSupported)
        assertEquals(WhiteBalanceMode.Manual, state.whiteBalanceMode)
        assertEquals(2500f / 5000f, state.linearWhiteBalance)
    }

    @Test
    fun degenerateManualRangesReportCenteredSliders() {
        val state = ExposureState.Unavailable

        assertFalse(state.manualExposureSupported)
        assertFalse(state.isoSupported)
        assertFalse(state.whiteBalanceSupported)
        assertEquals(0.5f, state.linearExposureTime)
        assertEquals(0.5f, state.linearIso)
        assertEquals(0.5f, state.linearWhiteBalance)
    }
}

class ZoomStateTest {

    @Test
    fun zoomIsAvailableWhenMaxExceedsMin() {
        assertTrue(ZoomState(1f, 1f, 4f).isAvailable)
        assertFalse(ZoomState.Unavailable.isAvailable)
    }

    @Test
    fun linearZoomMapsTheRatioRange() {
        assertEquals(0f, ZoomState(1f, 1f, 4f).linearZoom)
        assertEquals(1 / 3f, ZoomState(2f, 1f, 4f).linearZoom)
        assertEquals(1f, ZoomState(4f, 1f, 4f).linearZoom)
    }

    @Test
    fun linearZoomClampsOutOfRangeRatios() {
        assertEquals(1f, ZoomState(8f, 1f, 4f).linearZoom)
        assertEquals(0f, ZoomState(0.5f, 1f, 4f).linearZoom)
    }

    @Test
    fun linearZoomIsZeroWhenUnavailable() {
        assertEquals(0f, ZoomState.Unavailable.linearZoom)
    }
}

class FlashStateTest {

    @Test
    fun flashIsAvailableWithMoreThanOneSupportedMode() {
        assertTrue(FlashState(FlashMode.On, setOf(FlashMode.Off, FlashMode.On, FlashMode.Auto)).isAvailable)
        assertFalse(FlashState(FlashMode.Off, setOf(FlashMode.Off)).isAvailable)
        assertFalse(FlashState.Unavailable.isAvailable)
    }
}

class FocusMeteringStateTest {

    @Test
    fun availableWhenFocusOrMeteringIsSupported() {
        assertTrue(FocusMeteringState(focusSupported = true).isAvailable)
        assertTrue(FocusMeteringState(meteringSupported = true).isAvailable)
        assertFalse(FocusMeteringState.Unavailable.isAvailable)
    }
}
