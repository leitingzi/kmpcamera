import types.CameraStartConfig
import types.PreviewAspectRatio
import types.PreviewRotation
import types.PreviewScale
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private class PreviewTransformThrowingStorage : SettingsStorage {
    override fun getString(key: String): String? = throw IllegalStateException("backend down")
    override fun putString(key: String, value: String) = throw IllegalStateException("backend down")
    override fun remove(key: String) = throw IllegalStateException("backend down")
}

private class PreviewTransformSilentLogger : Logger() {
    override fun emit(level: LogLevel, tag: String, message: String, throwable: Throwable?) = Unit
}

class PreviewTransformTest {

    @BeforeTest
    fun silencePlatformLogSink() {
        CameraLogger.changeLogger(PreviewTransformSilentLogger())
    }

    @AfterTest
    fun restorePlatformLogSink() {
        CameraLogger.changeLogger(null)
    }

    @Test
    fun everyPresetAspectRatioIsValid() {
        for (aspectRatio in PreviewAspectRatio.entries) {
            assertTrue(aspectRatio.isValid, "$aspectRatio should be valid")
            assertNotNull(aspectRatio.displayName)
        }
        assertSame(PreviewAspectRatio.AUTO, PreviewAspectRatio.DEFAULT)
        assertEquals(PreviewAspectRatio.entries.toList(), PreviewAspectRatio.options)
    }

    @Test
    fun autoAspectRatioHasNoRatioConstraint() {
        val auto = PreviewAspectRatio.AUTO

        assertTrue(auto.isAuto)
        assertNull(auto.ratio)
        assertNull(auto.landscapeRatio)
        assertNull(auto.displayRatio())
        assertNull(auto.fitStreamSize(1280, 720))
    }

    @Test
    fun fixedAspectRatiosExposeWidthOverHeight() {
        assertEquals(16f / 9f, PreviewAspectRatio.RATIO_16_9.ratio)
        assertEquals(4f / 3f, PreviewAspectRatio.RATIO_4_3.ratio)
        assertEquals(1f, PreviewAspectRatio.RATIO_1_1.ratio)
        assertEquals(4f / 3f, PreviewAspectRatio.RATIO_3_4.landscapeRatio)
        assertEquals(16f / 9f, PreviewAspectRatio.RATIO_9_16.landscapeRatio)
        assertEquals("16:9", PreviewAspectRatio.RATIO_16_9.displayName)
        assertEquals("Auto", PreviewAspectRatio.AUTO.displayName)
    }

    @Test
    fun quarterTurnsSwapTheDisplayedAspectRatio() {
        val wide = PreviewAspectRatio.RATIO_16_9

        assertEquals(16f / 9f, wide.displayRatio(PreviewRotation.DEGREES_0))
        assertTrue(abs(wide.displayRatio(PreviewRotation.DEGREES_90)!! - 9f / 16f) < 0.0001f)
        assertEquals(16f / 9f, wide.displayRatio(PreviewRotation.DEGREES_180))
        assertTrue(abs(wide.displayRatio(PreviewRotation.DEGREES_270)!! - 9f / 16f) < 0.0001f)
    }

    @Test
    fun fitStreamSizeMatchesRatioWithinBounds() {
        assertEquals(1280 to 720, PreviewAspectRatio.RATIO_16_9.fitStreamSize(1280, 720))
        assertEquals(960 to 720, PreviewAspectRatio.RATIO_4_3.fitStreamSize(1280, 720))
        assertEquals(720 to 720, PreviewAspectRatio.RATIO_1_1.fitStreamSize(1280, 720))
        assertEquals(1280 to 720, PreviewAspectRatio.RATIO_9_16.fitStreamSize(1280, 720))
        assertEquals(640 to 480, PreviewAspectRatio.RATIO_4_3.fitStreamSize(640, 480))

        for (entry in PreviewAspectRatio.entries) {
            if (entry.isAuto) continue
            val (width, height) = entry.fitStreamSize(1920, 1080)!!
            assertEquals(0, width % 2, "$entry width must stay even")
            assertEquals(0, height % 2, "$entry height must stay even")
            assertTrue(width >= height, "$entry stream dimensions must be landscape")
            assertTrue(width <= 1920 && height <= 1080, "$entry must fit within the bounds")
        }
    }

    @Test
    fun aspectRatioParsingIsCaseAndLabelTolerant() {
        assertSame(PreviewAspectRatio.RATIO_16_9, PreviewAspectRatio.fromNameOrNull("RATIO_16_9"))
        assertSame(PreviewAspectRatio.RATIO_16_9, PreviewAspectRatio.fromNameOrNull(" ratio_16_9 "))
        assertSame(PreviewAspectRatio.RATIO_16_9, PreviewAspectRatio.fromNameOrNull("16:9"))
        assertSame(PreviewAspectRatio.AUTO, PreviewAspectRatio.fromNameOrNull("auto"))
        assertNull(PreviewAspectRatio.fromNameOrNull(null))
        assertNull(PreviewAspectRatio.fromNameOrNull("  "))
        assertNull(PreviewAspectRatio.fromNameOrNull("21:9"))
        assertSame(PreviewAspectRatio.DEFAULT, PreviewAspectRatio.fromName("21:9"))
    }

    @Test
    fun previewScaleDefaultsToFillAndParsesLabels() {
        assertSame(PreviewScale.FILL, PreviewScale.DEFAULT)
        assertEquals(PreviewScale.entries.toList(), PreviewScale.options)
        assertSame(PreviewScale.FIT, PreviewScale.fromNameOrNull("FIT"))
        assertSame(PreviewScale.FIT, PreviewScale.fromNameOrNull("fit"))
        assertSame(PreviewScale.FILL, PreviewScale.fromNameOrNull(" Fill "))
        assertNull(PreviewScale.fromNameOrNull(null))
        assertNull(PreviewScale.fromNameOrNull("stretch"))
        assertSame(PreviewScale.DEFAULT, PreviewScale.fromName("stretch"))
        assertEquals("Fit", PreviewScale.FIT.displayName)
        assertEquals("Fill", PreviewScale.FILL.displayName)
    }

    @Test
    fun previewRotationNormalizesDegreesAndParsesLabels() {
        assertSame(PreviewRotation.DEGREES_0, PreviewRotation.DEFAULT)
        assertEquals(PreviewRotation.entries.toList(), PreviewRotation.options)
        assertFalse(PreviewRotation.DEGREES_0.isQuarterTurn)
        assertTrue(PreviewRotation.DEGREES_90.isQuarterTurn)
        assertFalse(PreviewRotation.DEGREES_180.isQuarterTurn)
        assertTrue(PreviewRotation.DEGREES_270.isQuarterTurn)
        assertEquals("90°", PreviewRotation.DEGREES_90.displayName)

        assertSame(PreviewRotation.DEGREES_0, PreviewRotation.fromDegreesOrNull(360))
        assertSame(PreviewRotation.DEGREES_90, PreviewRotation.fromDegreesOrNull(450))
        assertSame(PreviewRotation.DEGREES_270, PreviewRotation.fromDegreesOrNull(-90))
        assertNull(PreviewRotation.fromDegreesOrNull(45))
        assertNull(PreviewRotation.fromDegreesOrNull(null))
        assertSame(PreviewRotation.DEFAULT, PreviewRotation.fromDegrees(45))

        assertSame(PreviewRotation.DEGREES_90, PreviewRotation.fromNameOrNull("DEGREES_90"))
        assertSame(PreviewRotation.DEGREES_180, PreviewRotation.fromNameOrNull("degrees_180"))
        assertSame(PreviewRotation.DEGREES_90, PreviewRotation.fromNameOrNull("90"))
        assertSame(PreviewRotation.DEGREES_270, PreviewRotation.fromNameOrNull("270°"))
        assertSame(PreviewRotation.DEGREES_90, PreviewRotation.fromNameOrNull("90deg"))
        assertNull(PreviewRotation.fromNameOrNull("45"))
        assertNull(PreviewRotation.fromNameOrNull(""))
        assertSame(PreviewRotation.DEFAULT, PreviewRotation.fromName("45"))
    }

    @Test
    fun startConfigDefaultsPreserveExistingPreviewBehavior() {
        val config = CameraStartConfig()

        assertSame(PreviewAspectRatio.AUTO, config.previewAspectRatio)
        assertSame(PreviewScale.FILL, config.previewScale)
        assertSame(PreviewRotation.DEGREES_0, config.previewRotation)

        val custom = CameraStartConfig(
            previewAspectRatio = PreviewAspectRatio.RATIO_9_16,
            previewScale = PreviewScale.FIT,
            previewRotation = PreviewRotation.DEGREES_270,
        )
        assertSame(PreviewAspectRatio.RATIO_9_16, custom.previewAspectRatio)
        assertSame(PreviewScale.FIT, custom.previewScale)
        assertSame(PreviewRotation.DEGREES_270, custom.previewRotation)
    }

    @Test
    fun settingsStoreUsesDefaultPreviewTransformValues() {
        val store = CameraSettingsStore(InMemorySettingsStorage())

        assertSame(PreviewAspectRatio.AUTO, store.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FILL, store.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_0, store.settings.value.previewRotation)
    }

    @Test
    fun settingsStoreUpdatesAndPersistsPreviewTransformValues() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)

        store.setPreviewAspectRatio(PreviewAspectRatio.RATIO_4_3)
        store.setPreviewScale(PreviewScale.FIT)
        store.setPreviewRotation(PreviewRotation.DEGREES_90)

        assertSame(PreviewAspectRatio.RATIO_4_3, store.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, store.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_90, store.settings.value.previewRotation)
        val snapshot = storage.snapshot()
        assertEquals("RATIO_4_3", snapshot[CameraSettingsStore.KEY_PREVIEW_ASPECT_RATIO])
        assertEquals("FIT", snapshot[CameraSettingsStore.KEY_PREVIEW_SCALE])
        assertEquals("DEGREES_90", snapshot[CameraSettingsStore.KEY_PREVIEW_ROTATION])
    }

    @Test
    fun settingTheSamePreviewTransformDoesNotRewriteStorage() {
        val storage = InMemorySettingsStorage()
        val store = CameraSettingsStore(storage)
        store.setPreviewAspectRatio(PreviewAspectRatio.RATIO_16_9)
        store.setPreviewScale(PreviewScale.FIT)
        store.setPreviewRotation(PreviewRotation.DEGREES_180)
        val snapshotBefore = storage.snapshot()

        store.setPreviewAspectRatio(PreviewAspectRatio.RATIO_16_9)
        store.setPreviewScale(PreviewScale.FIT)
        store.setPreviewRotation(PreviewRotation.DEGREES_180)

        assertEquals(snapshotBefore, storage.snapshot())
    }

    @Test
    fun persistedPreviewTransformSettingsSurviveANewStoreInstance() {
        val storage = InMemorySettingsStorage()
        CameraSettingsStore(storage).apply {
            setPreviewAspectRatio(PreviewAspectRatio.RATIO_16_9)
            setPreviewScale(PreviewScale.FIT)
            setPreviewRotation(PreviewRotation.DEGREES_270)
        }

        val reloaded = CameraSettingsStore(storage)

        assertSame(PreviewAspectRatio.RATIO_16_9, reloaded.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, reloaded.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_270, reloaded.settings.value.previewRotation)
    }

    @Test
    fun invalidStoredPreviewTransformValuesFallBackToDefaults() {
        val storage = InMemorySettingsStorage()
        storage.put(CameraSettingsStore.KEY_PREVIEW_ASPECT_RATIO, "21:9")
        storage.put(CameraSettingsStore.KEY_PREVIEW_SCALE, "stretch")
        storage.put(CameraSettingsStore.KEY_PREVIEW_ROTATION, "33")

        val store = CameraSettingsStore(storage)

        assertSame(PreviewAspectRatio.AUTO, store.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FILL, store.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_0, store.settings.value.previewRotation)
    }

    @Test
    fun storedPreviewTransformValuesAreCaseInsensitive() {
        val storage = InMemorySettingsStorage()
        storage.put(CameraSettingsStore.KEY_PREVIEW_ASPECT_RATIO, "ratio_9_16")
        storage.put(CameraSettingsStore.KEY_PREVIEW_SCALE, "fit")
        storage.put(CameraSettingsStore.KEY_PREVIEW_ROTATION, "270")

        val store = CameraSettingsStore(storage)

        assertSame(PreviewAspectRatio.RATIO_9_16, store.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, store.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_270, store.settings.value.previewRotation)
    }

    @Test
    fun failingSettingsBackendDoesNotCrashPreviewTransformValues() {
        val store = CameraSettingsStore(PreviewTransformThrowingStorage())

        assertSame(PreviewAspectRatio.AUTO, store.settings.value.previewAspectRatio)
        store.setPreviewAspectRatio(PreviewAspectRatio.RATIO_1_1)
        store.setPreviewScale(PreviewScale.FIT)
        store.setPreviewRotation(PreviewRotation.DEGREES_180)

        assertSame(PreviewAspectRatio.RATIO_1_1, store.settings.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, store.settings.value.previewScale)
        assertSame(PreviewRotation.DEGREES_180, store.settings.value.previewRotation)
    }

    @Test
    fun viewModelInitialStateReflectsPreviewTransformConfig() {
        val config = CameraStartConfig(
            previewAspectRatio = PreviewAspectRatio.RATIO_3_4,
            previewScale = PreviewScale.FIT,
            previewRotation = PreviewRotation.DEGREES_90,
        )
        val viewModel = CameraPreviewViewModel(initialConfig = config)

        assertSame(PreviewAspectRatio.RATIO_3_4, viewModel.state.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, viewModel.state.value.previewScale)
        assertSame(PreviewRotation.DEGREES_90, viewModel.state.value.previewRotation)
    }

    @Test
    fun viewModelPreviewTransformSettersUpdateState() {
        val viewModel = CameraPreviewViewModel()
        viewModel.setPreviewAspectRatio(PreviewAspectRatio.RATIO_16_9)
        viewModel.setPreviewScale(PreviewScale.FIT)
        viewModel.setPreviewRotation(PreviewRotation.DEGREES_270)

        assertSame(PreviewAspectRatio.RATIO_16_9, viewModel.state.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, viewModel.state.value.previewScale)
        assertSame(PreviewRotation.DEGREES_270, viewModel.state.value.previewRotation)
        viewModel.stop()
    }

    @Test
    fun viewModelSetStartConfigSyncsPreviewTransformState() {
        val viewModel = CameraPreviewViewModel(initialConfig = CameraStartConfig())
        viewModel.setStartConfig(
            CameraStartConfig(
                previewAspectRatio = PreviewAspectRatio.RATIO_1_1,
                previewScale = PreviewScale.FIT,
                previewRotation = PreviewRotation.DEGREES_180,
            )
        )

        assertSame(PreviewAspectRatio.RATIO_1_1, viewModel.state.value.previewAspectRatio)
        assertSame(PreviewScale.FIT, viewModel.state.value.previewScale)
        assertSame(PreviewRotation.DEGREES_180, viewModel.state.value.previewRotation)
        viewModel.stop()
    }
}
