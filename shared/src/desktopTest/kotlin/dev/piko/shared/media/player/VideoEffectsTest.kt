package dev.piko.shared.media.player

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class VideoEffectsTest {
    @Test
    fun normalizedClampsAndDropsNaN() {
        val state = VideoEffects(
            brightness = 10f,
            contrast = Float.NaN,
            saturation = -10f,
            gamma = Float.POSITIVE_INFINITY,
            temperature = 2f,
            vignette = -1f,
            beauty = BeautyState(smooth = 3f, whiten = Float.NaN),
        ).normalized()

        assertEquals(1f, state.brightness)
        assertEquals(0f, state.contrast)
        assertEquals(-1f, state.saturation)
        assertEquals(0f, state.gamma)
        assertEquals(1f, state.temperature)
        assertEquals(0f, state.vignette)
        assertEquals(1f, state.beauty.smooth)
        assertEquals(0f, state.beauty.whiten)
    }

    @Test
    fun disablingMakesEverythingNeutral() {
        val state = VideoEffects(
            enabled = false,
            brightness = 0.5f,
            temperature = 0.4f,
            beauty = BeautyState(enabled = true, smooth = 0.8f),
        ).effective()

        assertEquals(0f, state.brightness)
        assertEquals(0f, state.temperature)
        assertFalse(state.beauty.active)
        assertFalse(state.needsShader)
    }

    @Test
    fun presetsExpandAndCustomKeepsValues() {
        val vivid = VideoEffects().withPreset(GradePreset.Vivid)
        assertEquals(GradePreset.Vivid, vivid.preset)
        assertTrue(vivid.enabled)
        assertTrue(vivid.saturation > 0f)

        val custom = vivid.custom()
        assertEquals(GradePreset.Custom, custom.preset)
        assertEquals(vivid.saturation, custom.saturation)
    }

    @Test
    fun monoPresetDesaturates() {
        val mono = VideoEffects().withPreset(GradePreset.Mono, intensity = 1f)
        assertEquals(-1f, mono.saturation)
    }

    @Test
    fun presetIntensityScalesAllParameters() {
        val full = VideoEffects().withPreset(GradePreset.Vivid, intensity = 1f)
        val half = VideoEffects().withPreset(GradePreset.Vivid, intensity = 0.5f)
        assertTrue(abs(full.saturation / 2f - half.saturation) < 1e-4f)
        assertTrue(abs(full.vibrance / 2f - half.vibrance) < 1e-4f)
        assertTrue(abs(full.sharpen / 2f - half.sharpen) < 1e-4f)
    }

    @Test
    fun presetIntensityAdjustsCurrentPresetOnly() {
        val cinematic = VideoEffects().withPreset(GradePreset.Cinematic, intensity = 0.8f)
        val updated = cinematic.withPresetIntensity(0.4f)
        assertEquals(GradePreset.Cinematic, updated.preset)
        assertTrue(abs(updated.presetIntensity - 0.4f) < 1e-4f)
        assertTrue(abs(cinematic.contrast / 2f - updated.contrast) < 1e-4f)

        val custom = cinematic.custom()
        assertEquals(custom, custom.withPresetIntensity(0.1f))
    }

    @Test
    fun codecRoundTrips() {
        val state = VideoEffects(
            enabled = true,
            preset = GradePreset.Custom,
            brightness = 0.12f,
            temperature = -0.3f,
            beauty = BeautyState(enabled = true, smooth = 0.7f, whiten = 0.2f),
            deband = true,
        )
        val decoded = VideoEffectsCodec.decode(VideoEffectsCodec.encode(state))
        assertNotNull(decoded)
        assertEquals(state, decoded)
    }

    @Test
    fun codecRejectsGarbage() {
        assertEquals(null, VideoEffectsCodec.decode("{not json"))
    }

    @Test
    fun shaderWithoutBeautyHasOnePassAndNoBlur() {
        val source = MpvEffectsShader.shaderSourceOf(
            effects = VideoEffects(enabled = true, temperature = 0.2f),
            passWidth = 1920,
            passHeight = 1080,
            uniformParams = true,
        )
        assertEquals(1, source.split("//!HOOK MAINPRESUB").size - 1)
        assertFalse(source.contains("PIKO_FX_BLUR"))
        assertTrue(source.contains("//!PARAM piko_temperature"))
        assertTrue(source.contains("//!WIDTH 1920"))
        assertFalse(source.contains("vf="))
    }

    @Test
    fun shaderWithBeautyKeepsSinglePassAndInlineLowPass() {
        val source = MpvEffectsShader.shaderSourceOf(
            effects = VideoEffects(
                enabled = true,
                temperature = 0.2f,
                beauty = BeautyState(enabled = true, smooth = 0.6f),
            ),
            passWidth = 1280,
            passHeight = 720,
            uniformParams = false,
        )
        assertEquals(1, source.split("//!HOOK MAINPRESUB").size - 1)
        assertFalse(source.contains("PIKO_FX_BLUR"))
        assertTrue(source.contains("//!SIZE 16 1"))
        assertTrue(source.contains("piko_bilateral_sample(vec2(r2, r2)"))
        assertTrue(source.contains("piko_bilateral_sample(vec2(r1, 0.0)"))
    }

    @Test
    fun shaderMetadataAlwaysPrecedesCode() {
        val source = MpvEffectsShader.shaderSourceOf(
            effects = VideoEffects(
                enabled = true,
                temperature = 0.2f,
                beauty = BeautyState(enabled = true, smooth = 0.6f),
            ),
            passWidth = 1280,
            passHeight = 720,
            uniformParams = true,
        )
        // 每个 pass 的 //! 元数据必须在第一行非元数据代码之前，否则 mpv 会把后面的
        // //!WIDTH 当成着色器正文。
        val blocks = source.split("//!HOOK ").drop(1)
        for (block in blocks) {
            val lines = ("//!HOOK " + block).lines()
            val firstCode = lines.indexOfFirst { line ->
                val trimmed = line.trim()
                trimmed.isNotEmpty() && !trimmed.startsWith("//!")
            }
            assertTrue(firstCode > 0, "pass has no code: $block")
            val laterMetadata = lines.drop(firstCode).any { it.trim().startsWith("//!") }
            assertFalse(laterMetadata, "metadata after code: $block")
        }
    }

    @Test
    fun encodedParamsAreFixedSizeAndDecodeBack() {
        val state = VideoEffects(
            enabled = true,
            temperature = -0.5f,
            tint = 0.25f,
            vibrance = 0.75f,
            lift = -0.1f,
            gain = 0.1f,
            vignette = 0.3f,
            grain = 0.2f,
            sharpen = 0.4f,
            beauty = BeautyState(enabled = true, smooth = 0.6f, whiten = 0.3f, rosy = 0.1f),
        )
        val hex = MpvEffectsShader.encodeParamsHex(state)
        assertEquals(128, hex.length)
        val decoded = decodeHex(hex)
        val expected = listOf(
            -0.5f, 0.25f, 0.75f, -0.1f, 0.1f, 0.3f, 0.2f, 0.4f, 0.6f, 0.3f, 0.1f,
        )
        expected.forEachIndexed { index, value ->
            val actual = decoded[index]
            assertTrue(kotlin.math.abs(actual - value) < 0.001f, "param $index: $actual != $value")
        }
    }

    @Test
    fun shaderOptsCoverEveryParam() {
        val opts = MpvEffectsShader.shaderOptsOf(VideoEffects(enabled = true, sharpen = 0.5f))
        assertTrue(opts.contains("piko_sharpen=0.50000"))
        assertEquals(17, opts.split(',').size)
        val prefixed = MpvEffectsShader.shaderOptsOf(
            VideoEffects(enabled = true, sharpen = 0.5f),
            shaderName = "piko_fx_1",
        )
        assertTrue(prefixed.contains("piko_fx_1/piko_sharpen=0.50000"))
    }

    @Test
    fun splitTurnsOnShaderBasicGradingOnlyWhileComparing() {
        val effects = VideoEffects(enabled = true, brightness = 0.2f, contrast = 0.3f)
        val off = MpvEffectsShader.shaderOptsOf(effects)
        assertTrue(off.contains("piko_split=1.00000"))
        assertTrue(off.contains("piko_brightness=0.00000"))
        assertTrue(off.contains("piko_contrast=0.00000"))

        val split = MpvEffectsShader.shaderOptsOf(effects, split = 0.4f)
        assertTrue(split.contains("piko_split=0.40000"))
        assertTrue(split.contains("piko_brightness=0.20000"))
        assertTrue(split.contains("piko_contrast=0.30000"))
    }

    @Test
    fun shaderScaleUsesFloatLiteral() {
        val source = MpvEffectsShader.shaderSourceOf(
            effects = VideoEffects(enabled = true, temperature = 0.2f),
            passWidth = 1280,
            passHeight = 720,
            uniformParams = true,
        )
        // GLSL 不做 float / int 隐式转换；这里回归曾经导致整份着色器编译失败的问题。
        assertTrue(source.contains("HOOKED_size.x / 1280.0"))
        assertFalse(Regex("""HOOKED_size\.x / \d+[,)]""").containsMatchIn(source))
    }

    private fun decodeHex(hex: String): FloatArray {
        val names = listOf(
            -1f to 1f, -1f to 1f, -1f to 1f, -1f to 1f, -1f to 1f,
            0f to 1f, 0f to 1f, 0f to 1f, 0f to 1f, 0f to 1f, 0f to 1f,
        )
        return FloatArray(names.size) { index ->
            val offset = index * 4
            val hi = hex.substring(offset, offset + 2).toInt(16)
            val lo = hex.substring(offset + 2, offset + 4).toInt(16)
            val packed = hi * 256 + lo
            val (min, max) = names[index]
            min + (packed / 65535f) * (max - min)
        }
    }
}
