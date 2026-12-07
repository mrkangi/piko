package dev.piko.shared.media.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 播放器画面效果：基础调色、滤镜与美颜。
 *
 * 亮度、对比度、饱和度、伽马、色相直接交给 mpv 的视频均衡器属性（GPU 色彩矩阵执行，
 * 不打断硬解）；色温、色调、暗角、颗粒、锐化与美颜走自定义用户着色器。
 *
 * 所有滑块在界面层以 -1f..1f（或 0f..1f）表达，后端再换算成 mpv 的 -100..100 或着色器参数。
 */
@Serializable
data class VideoEffects(
    val enabled: Boolean = false,
    val preset: GradePreset = GradePreset.Original,
    /** 当前预设的应用强度；拖动「强度」滑块时按它缩放预设参数。 */
    val presetIntensity: Float = 1f,
    // Tier A：mpv 自带均衡器，UI 上显示为 -100..100
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val gamma: Float = 0f,
    val hue: Float = 0f,
    // Tier B：用户着色器
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val vibrance: Float = 0f,
    val lift: Float = 0f,
    val gain: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val sharpen: Float = 0f,
    val beauty: BeautyState = BeautyState(),
    val deband: Boolean = false,
) {
    fun normalized(): VideoEffects = copy(
        brightness = brightness.safeUnit(),
        contrast = contrast.safeUnit(),
        saturation = saturation.safeUnit(),
        gamma = gamma.safeUnit(),
        hue = hue.safeUnit(),
        temperature = temperature.safeUnit(),
        tint = tint.safeUnit(),
        vibrance = vibrance.safeUnit(),
        lift = lift.safeUnit(),
        gain = gain.safeUnit(),
        vignette = vignette.safePositive(),
        grain = grain.safePositive(),
        sharpen = sharpen.safePositive(),
        beauty = beauty.normalized(),
        presetIntensity = presetIntensity.safePositive(),
    )

    /** 总开关关闭时，所有参数都按中性值执行；保留参数本身，下次打开不用重调。 */
    fun effective(): VideoEffects = if (enabled) normalized() else NEUTRAL

    /** 是否需要用户着色器。只看 Tier B 与美颜；Tier A 由 mpv 属性完成。 */
    val needsShader: Boolean
        get() {
            val e = effective()
            return e.temperature != 0f || e.tint != 0f || e.vibrance != 0f ||
                e.lift != 0f || e.gain != 0f || e.vignette > 0f || e.grain > 0f ||
                e.sharpen > 0f || e.beauty.active
        }

    /**
     * 选预设时按 [intensity] 展开该预设的参数；用户随后拖滑块会切到 [GradePreset.Custom]。
     * 从「原片」切到某个风格时默认给 85%，避免一上来就过重。
     */
    fun withPreset(preset: GradePreset, intensity: Float? = null): VideoEffects {
        if (preset == GradePreset.Custom) return copy(preset = preset, enabled = true)
        val strength = when {
            preset == GradePreset.Original -> 0f
            intensity != null -> intensity.safePositive()
            this.preset == GradePreset.Original -> DEFAULT_PRESET_INTENSITY
            else -> presetIntensity.safePositive()
        }
        val base = preset.parameters.scaledBy(strength)
        return base.copy(
            preset = preset,
            presetIntensity = strength,
            enabled = strength > 0f || beauty.active,
            beauty = beauty,
            deband = deband,
        )
    }

    /** 只调整当前风格的强度；自定义状态下不再按预设重算。 */
    fun withPresetIntensity(intensity: Float): VideoEffects =
        if (preset == GradePreset.Custom || preset == GradePreset.Original) {
            this
        } else {
            withPreset(preset, intensity)
        }

    /** 拖动任一滑块后调用：保留当前参数，只是不再属于某个预设。 */
    fun custom(): VideoEffects = copy(preset = GradePreset.Custom, enabled = true)

    private fun VideoEffects.scaledBy(strength: Float): VideoEffects = copy(
        presetIntensity = strength,
        brightness = brightness * strength,
        contrast = contrast * strength,
        saturation = saturation * strength,
        gamma = gamma * strength,
        hue = hue * strength,
        temperature = temperature * strength,
        tint = tint * strength,
        vibrance = vibrance * strength,
        lift = lift * strength,
        gain = gain * strength,
        vignette = vignette * strength,
        grain = grain * strength,
        sharpen = sharpen * strength,
    )

    companion object {
        val NEUTRAL = VideoEffects()
        const val DEFAULT_PRESET_INTENSITY = 0.85f
        /** A/B 分屏关闭。 */
        const val SPLIT_OFF = 1f
    }
}

@Serializable
data class BeautyState(
    val enabled: Boolean = false,
    val smooth: Float = 0.72f,
    val whiten: Float = 0.48f,
    val rosy: Float = 0.05f,
    val quality: BeautyQuality = BeautyQuality.Auto,
) {
    fun normalized(): BeautyState = copy(
        smooth = smooth.safePositive(),
        whiten = whiten.safePositive(),
        rosy = rosy.safePositive(),
    )

    /** 只有开关打开且至少一项强度不为 0 时才需要跑美颜 pass。 */
    val active: Boolean get() = enabled && (smooth > 0f || whiten > 0f || rosy > 0f)
}

enum class BeautyQuality { Auto, PowerSaver, Standard, High }

/** 画面效果的后端着色器状态，用于在面板里给用户一个明确的反馈。 */
enum class VideoEffectsStatus { Off, Active, Fallback, Failed }

enum class GradePreset {
    Original,
    Natural,
    Vivid,
    Cinematic,
    Warm,
    Cool,
    Vintage,
    Mono,
    Custom,
    ;

    /**
     * 预设参数。数值以 mpv 均衡器的 -100..100 为量纲，换算成这里的 -1f..1f；
     * 风格化项（色温、暗角、颗粒、锐化）走着色器。
     */
    val parameters: VideoEffects
        get() = when (this) {
            Original -> VideoEffects(preset = Original)
            Natural -> VideoEffects(
                preset = Natural,
                brightness = 0.02f,
                contrast = 0.05f,
                saturation = 0.06f,
            )
            Vivid -> VideoEffects(
                preset = Vivid,
                brightness = 0.04f,
                contrast = 0.12f,
                saturation = 0.18f,
                vibrance = 0.20f,
                sharpen = 0.15f,
            )
            Cinematic -> VideoEffects(
                preset = Cinematic,
                brightness = -0.04f,
                contrast = 0.16f,
                saturation = -0.08f,
                gamma = -0.04f,
                temperature = -0.05f,
                vignette = 0.15f,
                grain = 0.05f,
            )
            Warm -> VideoEffects(
                preset = Warm,
                brightness = 0.04f,
                contrast = 0.04f,
                saturation = 0.06f,
                gamma = 0.03f,
                hue = 0.06f,
                temperature = 0.25f,
            )
            Cool -> VideoEffects(
                preset = Cool,
                contrast = 0.06f,
                saturation = 0.02f,
                hue = -0.05f,
                temperature = -0.20f,
            )
            Vintage -> VideoEffects(
                preset = Vintage,
                brightness = 0.03f,
                contrast = -0.06f,
                saturation = -0.14f,
                gamma = 0.06f,
                hue = 0.03f,
                temperature = 0.12f,
                grain = 0.12f,
                vignette = 0.10f,
            )
            Mono -> VideoEffects(
                preset = Mono,
                contrast = 0.08f,
                saturation = -1f,
            )
            Custom -> VideoEffects(preset = Custom)
        }
}

/** 预设之外的快捷美颜强度。 */
enum class BeautyPreset(val smooth: Float, val whiten: Float, val rosy: Float) {
    Natural(0.50f, 0.30f, 0.03f),
    Standard(0.78f, 0.55f, 0.10f),
    Strong(1.00f, 0.70f, 0.18f),
}

object VideoEffectsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(effects: VideoEffects): String = json.encodeToString(effects.normalized())

    fun decode(raw: String): VideoEffects? =
        runCatching { json.decodeFromString<VideoEffects>(raw).normalized() }.getOrNull()
}

private fun Float.safeUnit(): Float = if (isFinite()) coerceIn(-1f, 1f) else 0f

private fun Float.safePositive(): Float = if (isFinite()) coerceIn(0f, 1f) else 0f
