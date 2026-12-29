package com.anistation.tv.player

import com.anistation.tv.domain.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEnhanceLogicTest {

    @Test
    fun `intensity sanitization clamps and rounds to 10 percent steps`() {
        assertEquals(10, VideoEnhanceMode.sanitizeIntensity(-50))
        assertEquals(10, VideoEnhanceMode.sanitizeIntensity(0))
        assertEquals(10, VideoEnhanceMode.sanitizeIntensity(14))
        assertEquals(20, VideoEnhanceMode.sanitizeIntensity(15))
        assertEquals(50, VideoEnhanceMode.sanitizeIntensity(50))
        assertEquals(80, VideoEnhanceMode.sanitizeIntensity(77))
        assertEquals(100, VideoEnhanceMode.sanitizeIntensity(140))

        assertEquals(60, VideoEnhanceMode.stepIntensity(50, +1))
        assertEquals(40, VideoEnhanceMode.stepIntensity(50, -1))
        assertEquals(10, VideoEnhanceMode.stepIntensity(10, -1))
        assertEquals(100, VideoEnhanceMode.stepIntensity(100, +1))
    }

    @Test
    fun `mode parsing migrates legacy shader keys to ON and toggles cleanly`() {
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.fromStored(null))
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.fromStored("off"))
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.fromStored("unknown"))

        assertEquals(VideoEnhanceMode.ON, VideoEnhanceMode.fromStored("on"))
        assertEquals(VideoEnhanceMode.ON, VideoEnhanceMode.fromStored("cas_deband"))
        assertEquals(VideoEnhanceMode.ON, VideoEnhanceMode.fromStored("ANIME4K_FAST"))
        assertEquals(VideoEnhanceMode.ON, VideoEnhanceMode.fromStored("fsr"))

        assertEquals(VideoEnhanceMode.ON, VideoEnhanceMode.OFF.toggle())
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.ON.toggle())
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.ON.stepDownMode())
        assertEquals("Выкл", VideoEnhanceMode.formatSummary(VideoEnhanceMode.OFF, 50))
        assertEquals("Вкл • 60%", VideoEnhanceMode.formatSummary(VideoEnhanceMode.ON, 60))
    }

    @Test
    fun `default UP_TO_720P threshold processes sub-720p and skips 1080p, cinemascope 1080p, 2K, and 4K`() {
        val gate = VideoEnhanceMaxSource.UP_TO_720P

        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(640, 360, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(854, 480, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(640, 480, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1280, 720, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(960, 720, gate))

        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1920, 1080, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1440, 1080, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1920, 800, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(2560, 1440, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(3840, 2160, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(0, 0, gate))
    }

    @Test
    fun `UP_TO_1080P threshold allows 1080p but still protects 2K and 4K`() {
        val gate = VideoEnhanceMaxSource.UP_TO_1080P

        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1280, 720, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1920, 1080, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1920, 800, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1440, 1080, gate))

        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(2560, 1440, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(3840, 2160, gate))
    }

    @Test
    fun `shouldAttachGlEffect keeps zero-copy path for OFF and fixed high-quality streams`() {
        val stream720 = VideoStream(qualityLabel = "720p", qualityRank = 720, url = "https://cdn.test/720.m3u8")
        val stream1080 = VideoStream(qualityLabel = "1080p", qualityRank = 1080, url = "https://cdn.test/1080.m3u8")
        val adaptiveMaster = VideoStream(qualityLabel = "1080p", qualityRank = 1080, url = "https://cdn.test/master.m3u8", isHls = true)

        val offConfig = VideoEnhanceConfig(mode = VideoEnhanceMode.OFF)
        assertFalse(VideoEnhanceLogic.shouldAttachGlEffect(offConfig, stream720, availableStreamsCount = 2))

        val on720Gate = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ON,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
        )
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(on720Gate, stream720, availableStreamsCount = 2))
        assertFalse(VideoEnhanceLogic.shouldAttachGlEffect(on720Gate, stream1080, availableStreamsCount = 2))
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(on720Gate, adaptiveMaster, availableStreamsCount = 1))
        assertFalse(
            VideoEnhanceLogic.shouldAttachGlEffect(
                on720Gate,
                adaptiveMaster,
                availableStreamsCount = 1,
                selectedHlsTrackHeight = 1080,
            ),
        )
        val on1080Gate = on720Gate.copy(maxSource = VideoEnhanceMaxSource.UP_TO_1080P)
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(on1080Gate, stream1080, availableStreamsCount = 2))
    }

    @Test
    fun `computeOutputDimensions always stays at native resolution for TV GPU smoothness`() {
        val onCfg = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ON,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
        )
        assertEquals(1280 to 720, VideoEnhanceLogic.computeOutputDimensions(1280, 720, onCfg))
        assertEquals(640 to 480, VideoEnhanceLogic.computeOutputDimensions(640, 480, onCfg))
        assertEquals(1920 to 1080, VideoEnhanceLogic.computeOutputDimensions(1920, 1080, onCfg))
        assertEquals(3840 to 2160, VideoEnhanceLogic.computeOutputDimensions(3840, 2160, onCfg))
    }

    @Test
    fun `effectiveShaderModeIdFor returns 0 on OFF, compare original, or high-quality source`() {
        val cfg = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ON,
            intensityPercent = 70,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
            bypassCompareOriginal = false,
        )
        assertEquals(VideoEnhanceMode.ON.shaderModeId, cfg.effectiveShaderModeIdFor(1280, 720))
        assertEquals(0, cfg.effectiveShaderModeIdFor(1920, 1080))
        assertEquals(0, cfg.copy(bypassCompareOriginal = true).effectiveShaderModeIdFor(1280, 720))
    }

    @Test
    fun `resolveRuntimeStatus reports clear Russian states for active, auto-skipped, compare, and off`() {
        val off = VideoEnhanceLogic.resolveRuntimeStatus(
            config = VideoEnhanceConfig(mode = VideoEnhanceMode.OFF),
            activeVideoWidth = 1280,
            activeVideoHeight = 720,
        )
        assertEquals(VideoEnhanceLogic.RuntimeState.OFF, off.state)
        assertEquals("Выкл", off.debugHudText)

        val active720 = VideoEnhanceLogic.resolveRuntimeStatus(
            config = VideoEnhanceConfig(
                mode = VideoEnhanceMode.ON,
                intensityPercent = 60,
                maxSource = VideoEnhanceMaxSource.UP_TO_720P,
            ),
            activeVideoWidth = 1280,
            activeVideoHeight = 720,
        )
        assertEquals(VideoEnhanceLogic.RuntimeState.ACTIVE, active720.state)
        assertEquals("Вкл • 60%", active720.settingsRowSubtitle)
        assertTrue(active720.panelBadgeText.contains("60%"))
        assertTrue(active720.debugHudText.contains("60%"))

        val skipped1080 = VideoEnhanceLogic.resolveRuntimeStatus(
            config = VideoEnhanceConfig(
                mode = VideoEnhanceMode.ON,
                intensityPercent = 60,
                maxSource = VideoEnhanceMaxSource.UP_TO_720P,
            ),
            activeVideoWidth = 1920,
            activeVideoHeight = 1080,
        )
        assertEquals(VideoEnhanceLogic.RuntimeState.AUTO_SKIPPED_HIGH_QUALITY, skipped1080.state)
        assertTrue(skipped1080.panelBadgeText.contains("Автопропуск"))
        assertTrue(skipped1080.panelBadgeText.contains("1080p"))

        val compare = VideoEnhanceLogic.resolveRuntimeStatus(
            config = VideoEnhanceConfig(
                mode = VideoEnhanceMode.ON,
                intensityPercent = 50,
                maxSource = VideoEnhanceMaxSource.UP_TO_720P,
                bypassCompareOriginal = true,
            ),
            activeVideoWidth = 1280,
            activeVideoHeight = 720,
        )
        assertEquals(VideoEnhanceLogic.RuntimeState.COMPARE_ORIGINAL, compare.state)
    }

    @Test
    fun `watchdog ignores warmup drops and triggers only on sustained rolling drops`() {
        val watchdog = VideoEnhanceWatchdog(
            warmupMs = 4_000L,
            windowMs = 6_000L,
            dropThreshold = 20,
        )
        watchdog.reset(nowMs = 1_000L)

        assertFalse(watchdog.recordDrops(30, nowMs = 3_500L))
        assertFalse(watchdog.recordDrops(10, nowMs = 6_000L))
        assertFalse(watchdog.recordDrops(12, nowMs = 13_000L))
        assertTrue(watchdog.recordDrops(10, nowMs = 15_000L))
        assertFalse(watchdog.recordDrops(5, nowMs = 16_000L))
    }
}
