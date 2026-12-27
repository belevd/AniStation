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
    fun `mode parsing and step-down fallback behave deterministically`() {
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.fromStored(null))
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.fromStored("unknown"))
        assertEquals(VideoEnhanceMode.CAS_DEBAND, VideoEnhanceMode.fromStored("cas_deband"))
        assertEquals(VideoEnhanceMode.ANIME4K_FAST, VideoEnhanceMode.fromStored("ANIME4K_FAST"))
        assertEquals(VideoEnhanceMode.FSR_UPSCALE, VideoEnhanceMode.fromStored("fsr"))

        assertEquals(VideoEnhanceMode.CAS_DEBAND, VideoEnhanceMode.FSR_UPSCALE.stepDownMode())
        assertEquals(VideoEnhanceMode.CAS_DEBAND, VideoEnhanceMode.ANIME4K_FAST.stepDownMode())
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.CAS_DEBAND.stepDownMode())
        assertEquals(VideoEnhanceMode.OFF, VideoEnhanceMode.OFF.stepDownMode())
    }

    @Test
    fun `default UP_TO_720P threshold processes sub-720p and skips 1080p, cinemascope 1080p, 2K, and 4K`() {
        val gate = VideoEnhanceMaxSource.UP_TO_720P

        // Standard SD / HD sources should be processed
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(640, 360, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(854, 480, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(640, 480, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(1280, 720, gate))
        assertTrue(VideoEnhanceLogic.shouldProcessDimensions(960, 720, gate))

        // High-quality sources MUST be left untouched
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1920, 1080, gate))
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1440, 1080, gate)) // 4:3 1080p remaster
        assertFalse(VideoEnhanceLogic.shouldProcessDimensions(1920, 800, gate)) // 2.39:1 1080p movie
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

        val anime720Gate = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ANIME4K_FAST,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
        )
        // Fixed 720p stream -> attach GL effect
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(anime720Gate, stream720, availableStreamsCount = 2))
        // Fixed 1080p stream -> keep zero-copy native SurfaceView!
        assertFalse(VideoEnhanceLogic.shouldAttachGlEffect(anime720Gate, stream1080, availableStreamsCount = 2))
        // Single adaptive HLS master without pinned high track -> attach so shader can dynamically engage on 720p drops
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(anime720Gate, adaptiveMaster, availableStreamsCount = 1))
        // Adaptive HLS with user explicitly pinned to 1080p track -> keep zero-copy!
        assertFalse(
            VideoEnhanceLogic.shouldAttachGlEffect(
                anime720Gate,
                adaptiveMaster,
                availableStreamsCount = 1,
                selectedHlsTrackHeight = 1080,
            ),
        )
        // Switching threshold to UP_TO_1080P attaches GL effect for 1080p streams too
        val anime1080Gate = anime720Gate.copy(maxSource = VideoEnhanceMaxSource.UP_TO_1080P)
        assertTrue(VideoEnhanceLogic.shouldAttachGlEffect(anime1080Gate, stream1080, availableStreamsCount = 2))
    }

    @Test
    fun `computeOutputDimensions upscales sub-1080p proportionally up to 1080p cap only for upscale modes`() {
        val animeCfg = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ANIME4K_FAST,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
        )
        // 16:9 720p -> 1920x1080
        assertEquals(1920 to 1080, VideoEnhanceLogic.computeOutputDimensions(1280, 720, animeCfg))
        // 4:3 480p -> 1440x1080 (exact 4:3 ratio preserved)
        assertEquals(1440 to 1080, VideoEnhanceLogic.computeOutputDimensions(640, 480, animeCfg))
        // 1080p under UP_TO_720P -> untouched native 1920x1080
        assertEquals(1920 to 1080, VideoEnhanceLogic.computeOutputDimensions(1920, 1080, animeCfg))
        // 4K -> never downscaled or altered
        assertEquals(3840 to 2160, VideoEnhanceLogic.computeOutputDimensions(3840, 2160, animeCfg))

        // CAS_DEBAND stays at native resolution (no FBO upscale cost)
        val casCfg = VideoEnhanceConfig(
            mode = VideoEnhanceMode.CAS_DEBAND,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
        )
        assertEquals(1280 to 720, VideoEnhanceLogic.computeOutputDimensions(1280, 720, casCfg))
    }

    @Test
    fun `effectiveShaderModeIdFor returns 0 on OFF, compare original, or high-quality source`() {
        val cfg = VideoEnhanceConfig(
            mode = VideoEnhanceMode.ANIME4K_FAST,
            intensityPercent = 70,
            maxSource = VideoEnhanceMaxSource.UP_TO_720P,
            bypassCompareOriginal = false,
        )
        assertEquals(VideoEnhanceMode.ANIME4K_FAST.shaderModeId, cfg.effectiveShaderModeIdFor(1280, 720))
        // 1080p automatically bypassed inside shader
        assertEquals(0, cfg.effectiveShaderModeIdFor(1920, 1080))
        // A/B compare bypasses even on 720p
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
                mode = VideoEnhanceMode.ANIME4K_FAST,
                intensityPercent = 60,
                maxSource = VideoEnhanceMaxSource.UP_TO_720P,
            ),
            activeVideoWidth = 1280,
            activeVideoHeight = 720,
        )
        assertEquals(VideoEnhanceLogic.RuntimeState.ACTIVE, active720.state)
        assertTrue(active720.panelBadgeText.contains("720p→1080p"))
        assertTrue(active720.debugHudText.contains("60%"))

        val skipped1080 = VideoEnhanceLogic.resolveRuntimeStatus(
            config = VideoEnhanceConfig(
                mode = VideoEnhanceMode.ANIME4K_FAST,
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
                mode = VideoEnhanceMode.FSR_UPSCALE,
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

        // Drops during warmup are ignored
        assertFalse(watchdog.recordDrops(30, nowMs = 3_500L))

        // Drops spread across different windows don't accumulate
        assertFalse(watchdog.recordDrops(10, nowMs = 6_000L))
        assertFalse(watchdog.recordDrops(12, nowMs = 13_000L)) // new window

        // Sustained drops within the same window trigger once and reset
        assertTrue(watchdog.recordDrops(10, nowMs = 15_000L)) // 12 + 10 = 22 >= 20
        assertFalse(watchdog.recordDrops(5, nowMs = 16_000L))
    }
}
