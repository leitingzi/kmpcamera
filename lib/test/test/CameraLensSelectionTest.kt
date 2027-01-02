import types.CameraDeviceInfo
import types.CameraLens
import types.CameraLensInfo
import types.CameraLensType
import types.CameraStartConfig
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Common state transitions for physical (multi-camera) lens selection.
 *
 * Platform discovery/binding is covered by the android/ios test suites; here we verify the
 * shared config validation and that [CameraPreviewViewModel] keeps
 * [types.CameraState.physicalLensId] in sync with camera selection.
 */
class CameraLensSelectionTest {

    private var previousLogLevel = LogLevel.DEBUG

    @BeforeTest
    fun silenceLogger() {
        previousLogLevel = CameraLogger.level
        CameraLogger.level = LogLevel.ERROR
    }

    @AfterTest
    fun restoreLogger() {
        CameraLogger.level = previousLogLevel
    }

    @Test
    fun `camera device info exposes physical lenses when present`() {
        val lens = CameraLensInfo("2", "Ultra-wide lens", CameraLensType.ULTRA_WIDE)
        val device = CameraDeviceInfo("0", "Back camera", CameraLens.BACK, listOf(lens))

        assertEquals(listOf(lens), device.lenses)
        assertTrue(CameraDeviceInfo("1", "Single camera").lenses.isEmpty())
    }

    @Test
    fun `physical lens id is accepted in start config`() {
        assertEquals("lens-2", CameraStartConfig(physicalLensId = "lens-2").physicalLensId)
    }

    @Test
    fun `blank physical lens id is rejected`() {
        val failure = assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(physicalLensId = "  ")
        }
        assertTrue("blank" in failure.message.orEmpty())
    }

    @Test
    fun `initial state reflects physical lens id`() {
        val viewModel = CameraPreviewViewModel(
            initialConfig = CameraStartConfig(cameraId = "0", physicalLensId = "2")
        )

        assertEquals("2", viewModel.state.value.physicalLensId)
        assertEquals("0", viewModel.state.value.cameraId)
    }

    @Test
    fun `setPhysicalLens updates and clears selection`() {
        val viewModel = CameraPreviewViewModel()
        val lens = CameraLensInfo("2", "Ultra-wide lens", CameraLensType.ULTRA_WIDE)

        viewModel.setPhysicalLens(lens)
        assertEquals("2", viewModel.state.value.physicalLensId)

        viewModel.setPhysicalLens(null)
        assertNull(viewModel.state.value.physicalLensId)
    }

    @Test
    fun `setPhysicalLensId updates selection`() {
        val viewModel = CameraPreviewViewModel()

        viewModel.setPhysicalLensId("3")
        assertEquals("3", viewModel.state.value.physicalLensId)

        viewModel.setPhysicalLensId(null)
        assertNull(viewModel.state.value.physicalLensId)
    }

    @Test
    fun `setCamera selects camera and physical lens together`() {
        val viewModel = CameraPreviewViewModel()
        val device = CameraDeviceInfo("0", "Back camera", CameraLens.BACK)
        val lens = CameraLensInfo("2", "Ultra-wide lens", CameraLensType.ULTRA_WIDE)

        viewModel.setCamera(device, lens)

        assertEquals("0", viewModel.state.value.cameraId)
        assertEquals("2", viewModel.state.value.physicalLensId)
        assertEquals(CameraLens.BACK, viewModel.state.value.lens)
    }

    @Test
    fun `setCamera without lens clears previous physical lens`() {
        val viewModel = CameraPreviewViewModel(
            initialConfig = CameraStartConfig(cameraId = "0", physicalLensId = "2")
        )

        viewModel.setCamera(CameraDeviceInfo("1", "Front camera", CameraLens.FRONT))

        assertEquals("1", viewModel.state.value.cameraId)
        assertEquals(CameraLens.FRONT, viewModel.state.value.lens)
        assertNull(viewModel.state.value.physicalLensId)
    }

    @Test
    fun `setLens clears camera and physical lens selection`() {
        val viewModel = CameraPreviewViewModel(
            initialConfig = CameraStartConfig(cameraId = "0", physicalLensId = "2")
        )

        viewModel.setLens(CameraLens.FRONT)

        assertNull(viewModel.state.value.cameraId)
        assertNull(viewModel.state.value.physicalLensId)
        assertEquals(CameraLens.FRONT, viewModel.state.value.lens)
    }

    @Test
    fun `setCameraId clears physical lens selection`() {
        val viewModel = CameraPreviewViewModel(
            initialConfig = CameraStartConfig(cameraId = "0", physicalLensId = "2")
        )

        viewModel.setCameraId("1")

        assertEquals("1", viewModel.state.value.cameraId)
        assertNull(viewModel.state.value.physicalLensId)

        viewModel.setCameraId(null)

        assertNull(viewModel.state.value.cameraId)
        assertNull(viewModel.state.value.physicalLensId)
    }

    @Test
    fun `setStartConfig updates physical lens id`() {
        val viewModel = CameraPreviewViewModel()

        viewModel.setStartConfig(CameraStartConfig(cameraId = "0", physicalLensId = "2"))

        assertEquals("2", viewModel.state.value.physicalLensId)
        assertEquals("0", viewModel.state.value.cameraId)
    }
}
