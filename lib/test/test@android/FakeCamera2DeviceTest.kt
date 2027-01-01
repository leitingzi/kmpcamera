import android.Manifest
import android.app.Application
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.runBlocking
import types.CameraLens
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager

/**
 * Fake-camera tests for the Android backend, at the Camera2 layer that CameraX sits on.
 *
 * Robolectric's [ShadowCameraManager] registers synthetic camera devices with controlled
 * [CameraCharacteristics], so camera capability handling is exercised deterministically on a
 * plain JVM — no emulator or physical device required. Pixel-producing behaviour still needs
 * real hardware (run the app module on a device for that).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FakeCamera2DeviceTest {

    private fun cameraManager(): CameraManager =
        RuntimeEnvironment.getApplication()
            .getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private fun shadowCameraManager(): ShadowCameraManager =
        Shadows.shadowOf(cameraManager())

    /** Registers a fake camera device with the given facing and sensor orientation. */
    private fun addFakeCamera(id: String, facing: Int, sensorOrientation: Int): CameraCharacteristics {
        val characteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        Shadow.extract<ShadowCameraCharacteristics>(characteristics).apply {
            set(CameraCharacteristics.LENS_FACING, facing)
            set(CameraCharacteristics.SENSOR_ORIENTATION, sensorOrientation)
        }
        shadowCameraManager().addCamera(id, characteristics)
        return characteristics
    }

    @Test
    fun `fake cameras are enumerated with their capabilities`() {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)
        addFakeCamera("1", CameraMetadata.LENS_FACING_FRONT, sensorOrientation = 270)

        assertArrayEquals(arrayOf("0", "1"), cameraManager().cameraIdList)

        val back = cameraManager().getCameraCharacteristics("0")
        assertEquals(CameraMetadata.LENS_FACING_BACK, back.get(CameraCharacteristics.LENS_FACING))
        assertEquals(90, back.get(CameraCharacteristics.SENSOR_ORIENTATION))

        val front = cameraManager().getCameraCharacteristics("1")
        assertEquals(CameraMetadata.LENS_FACING_FRONT, front.get(CameraCharacteristics.LENS_FACING))
        assertEquals(270, front.get(CameraCharacteristics.SENSOR_ORIENTATION))
    }

    @Test
    fun `torch mode of a fake camera can be controlled and observed`() {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)

        val shadow = shadowCameraManager()
        // The shadow only records torch state once setTorchMode is called.
        cameraManager().setTorchMode("0", true)
        assertTrue("torch must be enabled after setTorchMode(true)", shadow.getTorchMode("0"))
        cameraManager().setTorchMode("0", false)
        assertTrue("torch must be disabled after setTorchMode(false)", !shadow.getTorchMode("0"))
    }

    @Test
    fun `fake camera can be opened and closed`() {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)

        Shadows.shadowOf(RuntimeEnvironment.getApplication() as Application)
            .grantPermissions(Manifest.permission.CAMERA)

        val opened = CountDownLatch(1)
        var openedDevice: CameraDevice? = null
        val callback = object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                openedDevice = device
                opened.countDown()
            }

            override fun onDisconnected(device: CameraDevice) = Unit

            override fun onError(device: CameraDevice, error: Int) = Unit
        }

        cameraManager().openCamera("0", callback, Handler(Looper.getMainLooper()))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("onOpened must fire for the fake camera", opened.await(5, TimeUnit.SECONDS))
        openedDevice!!.close()
    }

    @Test
    fun `removed fake cameras disappear from enumeration`() {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)
        addFakeCamera("1", CameraMetadata.LENS_FACING_FRONT, sensorOrientation = 270)
        assertEquals(2, cameraManager().cameraIdList.size)

        shadowCameraManager().removeCamera("1")
        assertArrayEquals(arrayOf("0"), cameraManager().cameraIdList)
    }

    @Test
    fun `camera enumerator lists fake cameras with facing and display names`() = runBlocking {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)
        addFakeCamera("1", CameraMetadata.LENS_FACING_FRONT, sensorOrientation = 270)
        addFakeCamera("2", CameraMetadata.LENS_FACING_EXTERNAL, sensorOrientation = 0)

        val cameras = CameraEnumerator(RuntimeEnvironment.getApplication()).enumerate()

        assertEquals(3, cameras.size)
        assertEquals(listOf("0", "1", "2"), cameras.map { it.id })
        assertEquals(listOf(CameraLens.BACK, CameraLens.FRONT, null), cameras.map { it.lens })
        assertEquals(
            listOf("Back camera (0)", "Front camera (1)", "Camera 2"),
            cameras.map { it.displayName },
        )
    }

    @Test
    fun `camera enumerator reflects removed fake cameras`() = runBlocking {
        addFakeCamera("0", CameraMetadata.LENS_FACING_BACK, sensorOrientation = 90)
        addFakeCamera("1", CameraMetadata.LENS_FACING_FRONT, sensorOrientation = 270)
        val enumerator = CameraEnumerator(RuntimeEnvironment.getApplication())

        assertEquals(2, enumerator.enumerate().size)

        shadowCameraManager().removeCamera("1")
        assertEquals(listOf("0"), enumerator.enumerate().map { it.id })
    }
}
