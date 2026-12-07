package dev.piko.shared.media.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrameAnalysisTest {
    @Test
    fun statsCaptureRangeAndClipping() {
        val luma = floatArrayOf(
            0f, 0f, 0.01f,
            0.25f, 0.5f, 0.75f,
            0.99f, 1f, 1f, 1f,
        )
        val stats = assertNotNull(FrameLumaStats.fromLuma(luma))
        assertEquals(0.3f, stats.shadowClip, 0.001f)
        assertEquals(0.4f, stats.highlightClip, 0.001f)
        assertEquals(0f, stats.p5, 0.001f)
        assertTrue(stats.p95 >= 0.99f)
        assertEquals(FrameLumaStats.HISTOGRAM_BINS, stats.histogram.size)
        assertEquals(1f, stats.histogram.sum(), 0.001f)
    }

    @Test
    fun emptySamplesHaveNoStats() {
        assertNull(FrameLumaStats.fromLuma(FloatArray(0)))
    }

    @Test
    fun advisorLowersStrengthForClippedHighlights() {
        val clean = FrameLumaStats(
            mean = 0.5f,
            p5 = 0.1f,
            p95 = 0.9f,
            shadowClip = 0f,
            highlightClip = 0f,
            histogram = List(FrameLumaStats.HISTOGRAM_BINS) { 0.0625f },
        )
        val clipped = clean.copy(highlightClip = 0.25f)
        val cleanRecommendation = assertNotNull(PresetAdvisor.recommendedIntensity(clean, GradePreset.Vivid))
        val clippedRecommendation = assertNotNull(PresetAdvisor.recommendedIntensity(clipped, GradePreset.Vivid))
        assertTrue(clippedRecommendation < cleanRecommendation)
        assertTrue(clippedRecommendation >= 0.2f)
    }

    @Test
    fun advisorRaisesStrengthForFlatLowRange() {
        val flat = FrameLumaStats(
            mean = 0.5f,
            p5 = 0.35f,
            p95 = 0.55f,
            shadowClip = 0f,
            highlightClip = 0f,
            histogram = List(FrameLumaStats.HISTOGRAM_BINS) { 0.0625f },
        )
        val wide = flat.copy(p5 = 0.02f, p95 = 0.98f)
        val flatRecommendation = assertNotNull(PresetAdvisor.recommendedIntensity(flat, GradePreset.Natural))
        val wideRecommendation = assertNotNull(PresetAdvisor.recommendedIntensity(wide, GradePreset.Natural))
        assertTrue(flatRecommendation > wideRecommendation)
    }

    @Test
    fun advisorSkipsOriginalAndCustom() {
        val stats = FrameLumaStats(
            mean = 0.5f,
            p5 = 0.1f,
            p95 = 0.9f,
            shadowClip = 0f,
            highlightClip = 0f,
            histogram = List(FrameLumaStats.HISTOGRAM_BINS) { 0.0625f },
        )
        assertNull(PresetAdvisor.recommendedIntensity(stats, GradePreset.Original))
        assertNull(PresetAdvisor.recommendedIntensity(stats, GradePreset.Custom))
    }
}
