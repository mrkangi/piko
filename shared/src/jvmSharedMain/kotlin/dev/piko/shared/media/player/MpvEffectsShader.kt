package dev.piko.shared.media.player

import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 播放器画面效果的用户着色器。
 *
 * 挂 `MAINPRESUB`：在字幕叠加前、线性化前处理视频平面。SDR 下这里仍是源传递函数编码，
 * 与磨皮/美白算法假设的 gamma 空间一致；HDR 由后端在片源加载后禁用美颜。
 *
 * 两条参数下发路径与 VR 着色器一致：
 * - `vo=gpu-next`：`//!PARAM` + `glsl-shader-opts`，拖动滑块只更新 uniform，不重编译。
 * - `vo=gpu` / `vo=libmpv`：`//!TEXTURE` 把参数编码进 `16x1 rgba8`，每次更新轮转一份着色器文件。
 *
 * 美颜需要额外两遍半分辨率高斯模糊；关闭美颜时不生成这两遍，避免普通调色为它付费。
 */
object MpvEffectsShader {
    const val FILE_PREFIX = "piko_fx_"
    const val FILE_SUFFIX = ".glsl"
    /** 分屏位置 1 表示不分割；界面用 0.05..0.95 表达可见的 A/B 分界。 */
    const val SPLIT_OFF = 1f
    const val SPLIT_MIN = 0.05f
    const val SPLIT_MAX = 0.95f

    private const val TEXTURE_NAME = "PIKO_FX_PARAMS"
    private const val TEXTURE_WIDTH = 16

    private data class ShaderInput(
        val effects: VideoEffects,
        val split: Float,
    ) {
        val splitActive: Boolean get() = split < SPLIT_OFF - 1e-4f
    }

    /** 参数按固定顺序编码；着色器解码顺序与此完全一致。 */
    private data class ParamSpec(
        val name: String,
        val min: Float,
        val max: Float,
        val desc: String,
        val value: (ShaderInput) -> Float,
    )

    private val params = listOf(
        ParamSpec("piko_temperature", -1f, 1f, "White balance temperature") { it.effects.temperature },
        ParamSpec("piko_tint", -1f, 1f, "White balance tint") { it.effects.tint },
        ParamSpec("piko_vibrance", -1f, 1f, "Vibrance") { it.effects.vibrance },
        ParamSpec("piko_lift", -1f, 1f, "Shadow lift") { it.effects.lift },
        ParamSpec("piko_gain", -1f, 1f, "Highlight gain") { it.effects.gain },
        ParamSpec("piko_vignette", 0f, 1f, "Vignette") { it.effects.vignette },
        ParamSpec("piko_grain", 0f, 1f, "Film grain") { it.effects.grain },
        ParamSpec("piko_sharpen", 0f, 1f, "Sharpen") { it.effects.sharpen },
        ParamSpec("piko_beauty_smooth", 0f, 1f, "Skin smoothing") { it.effects.beauty.smooth },
        ParamSpec("piko_beauty_whiten", 0f, 1f, "Skin whitening") { it.effects.beauty.whiten },
        ParamSpec("piko_beauty_rosy", 0f, 1f, "Skin rosy") { it.effects.beauty.rosy },
        // 分屏时 mpv 的均衡器会被清零，基础调色改由着色器执行；不分屏时这些参数恒为 0，
        // 避免和 mpv 自带的 brightness/contrast/saturation/gamma/hue 叠加。
        ParamSpec("piko_brightness", -1f, 1f, "Brightness when comparing") {
            if (it.splitActive) it.effects.brightness else 0f
        },
        ParamSpec("piko_contrast", -1f, 1f, "Contrast when comparing") {
            if (it.splitActive) it.effects.contrast else 0f
        },
        ParamSpec("piko_saturation", -1f, 1f, "Saturation when comparing") {
            if (it.splitActive) it.effects.saturation else 0f
        },
        ParamSpec("piko_gamma", -1f, 1f, "Gamma when comparing") {
            if (it.splitActive) it.effects.gamma else 0f
        },
        ParamSpec("piko_hue", -1f, 1f, "Hue when comparing") {
            if (it.splitActive) it.effects.hue else 0f
        },
        ParamSpec("piko_split", 0f, 1f, "A/B split position") { it.split },
    )

    /** 参数纹理只用到前 9 个 texel（每个 texel 装两个 16-bit 参数）。 */
    private val usedTexels = (params.size + 1) / 2

    /**
     * 生成完整着色器。
     *
     * [passWidth]/[passHeight] 是最终调色 pass 的渲染尺寸；为空时按源分辨率跑。
     * [uniformParams] 为 true 时生成 `//!PARAM` 版本，否则把当前参数写进纹理。
     */
    fun shaderSourceOf(
        effects: VideoEffects,
        passWidth: Int? = null,
        passHeight: Int? = null,
        uniformParams: Boolean,
        split: Float = SPLIT_OFF,
    ): String {
        val input = ShaderInput(effects.effective(), split.coerceIn(0f, 1f))
        val beauty = input.effects.beauty.active
        return buildString(8192) {
            if (uniformParams) {
                append(paramDeclarations(input))
            } else {
                append(textureBlock(input))
                append("\n")
            }
            append(compositePass(beauty, passWidth, passHeight, uniformParams))
        }
    }

    /**
     * `glsl-shader-opts` 的值。[shaderName] 非空时加 `<shaderName>/` 前缀，
     * 避免同一串参数被下发给另一份着色器。
     */
    fun shaderOptsOf(
        effects: VideoEffects,
        shaderName: String? = null,
        split: Float = SPLIT_OFF,
    ): String {
        val input = ShaderInput(effects.effective(), split.coerceIn(0f, 1f))
        val prefix = shaderName?.let { "$it/" } ?: ""
        return params.joinToString(",") { spec ->
            "${prefix}${spec.name}=${format(spec.value(input))}"
        }
    }

    /** 把参数编码成 `16x1 rgba8` 的 64 字节（128 个十六进制字符）。 */
    fun encodeParamsHex(effects: VideoEffects, split: Float = SPLIT_OFF): String {
        val input = ShaderInput(effects.effective(), split.coerceIn(0f, 1f))
        val bytes = ByteArray(TEXTURE_WIDTH * 4)
        params.forEachIndexed { index, spec ->
            val packed = packU16(spec.value(input), spec.min, spec.max)
            val offset = index * 2
            bytes[offset] = (packed ushr 8).toByte()
            bytes[offset + 1] = packed.toByte()
        }
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun paramDeclarations(input: ShaderInput): String = buildString {
        params.forEach { spec ->
            append("//!PARAM ").append(spec.name).append('\n')
            append("//!DESC ").append(spec.desc).append('\n')
            append("//!TYPE float\n")
            append("//!MINIMUM ").append(format(spec.min)).append('\n')
            append("//!MAXIMUM ").append(format(spec.max)).append('\n')
            append(format(spec.value(input))).append("\n\n")
        }
    }

    private fun textureBlock(input: ShaderInput): String = buildString {
        append("//!TEXTURE ").append(TEXTURE_NAME).append('\n')
        append("//!SIZE ").append(TEXTURE_WIDTH).append(" 1\n")
        append("//!FORMAT rgba8\n")
        append("//!FILTER NEAREST\n")
        append("//!BORDER CLAMP\n")
        append(encodeParamsHex(input.effects, input.split)).append("\n")
    }

    private fun paramGlobals(): String = buildString {
        params.forEach { append("float ").append(it.name).append(";\n") }
    }

    private fun textureDecode(): String = buildString {
        append(
            """
            float piko_decode_u16(float hi, float lo, float min_v, float max_v) {
                float u = floor(hi * 255.0 + 0.5) * 256.0 + floor(lo * 255.0 + 0.5);
                return min_v + (u / 65535.0) * (max_v - min_v);
            }
            """.trimIndent(),
        )
        append("\n\nvoid piko_load_params() {\n")
        repeat(usedTexels) { texel ->
            val u = (texel + 0.5f) / TEXTURE_WIDTH
            append("    vec4 t").append(texel).append(" = texture(").append(TEXTURE_NAME)
            append(", vec2(").append(format(u)).append(", 0.5));\n")
        }
        params.forEachIndexed { index, spec ->
            val texel = index / 2
            val channels = if (index % 2 == 0) "r, t${texel}.g" else "b, t${texel}.a"
            append("    ").append(spec.name).append(" = piko_decode_u16(t").append(texel).append('.')
            append(channels)
            append(", ").append(format(spec.min)).append(", ").append(format(spec.max)).append(");\n")
        }
        append("}\n")
    }

    private fun helpers(passWidth: Int?): String = """
        float piko_scale() {
            ${if (passWidth != null && passWidth > 0) "return max(HOOKED_size.x / $passWidth.0, 1.0);" else "return 1.0;"}
        }

        float piko_luma(vec3 c) {
            return dot(c, vec3(0.299, 0.587, 0.114));
        }

        vec3 piko_hue_rotate(vec3 c, float angle) {
            vec3 axis = vec3(0.57735027);
            float cos_a = cos(angle);
            float sin_a = sin(angle);
            return c * cos_a + cross(axis, c) * sin_a + axis * dot(axis, c) * (1.0 - cos_a);
        }

        float piko_soft_window(float x, float lo, float hi, float band) {
            float t0 = clamp((x - (lo - band)) / (2.0 * band), 0.0, 1.0);
            float s0 = t0 * t0 * (3.0 - 2.0 * t0);
            float t1 = clamp((x - (hi - band)) / (2.0 * band), 0.0, 1.0);
            float s1 = t1 * t1 * (3.0 - 2.0 * t1);
            return s0 * (1.0 - s1);
        }

        float piko_skin_mask(vec3 c) {
            float cb = -0.168736 * c.r - 0.331264 * c.g + 0.5 * c.b + 0.5;
            float cr = 0.5 * c.r - 0.418688 * c.g - 0.081312 * c.b + 0.5;
            float skin = piko_soft_window(cb, 0.24, 0.56, 0.06) *
                         piko_soft_window(cr, 0.46, 0.74, 0.06);
            // 肤色窗口在 HDR/偏色片源上可能整体偏移，用中间调 + 有彩度区域兜底，
            // 避免美颜在这些片源上完全找不到可处理的像素。
            float luma = piko_luma(c);
            float midtone = smoothstep(0.10, 0.30, luma) *
                            (1.0 - smoothstep(0.82, 0.98, luma));
            float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
            float fallback = midtone * smoothstep(0.03, 0.15, chroma) * 0.35;
            return clamp(max(skin, fallback), 0.0, 1.0);
        }

        vec3 piko_bilateral_sample(vec2 off, float luma0, float inv_two_sigma2, inout float wsum) {
            vec3 s = HOOKED_texOff(off).rgb;
            float dl = piko_luma(s) - luma0;
            float w = exp(-(dl * dl) * inv_two_sigma2);
            wsum += w;
            return s * w;
        }
    """.trimIndent()

    private fun compositePass(
        beauty: Boolean,
        passWidth: Int?,
        passHeight: Int?,
        uniformParams: Boolean,
    ): String = buildString {
        append("//!HOOK MAINPRESUB\n")
        append("//!BIND HOOKED\n")
        if (!uniformParams) {
            append("//!BIND ").append(TEXTURE_NAME).append('\n')
        }
        append(outputSizeLines(passWidth, passHeight))
        append("//!DESC Piko color grade")
        if (beauty) append(" + beauty")
        append('\n')
        if (uniformParams) {
            append("void piko_load_params() {}\n\n")
        } else {
            append(paramGlobals())
            append('\n')
            append(textureDecode())
            append('\n')
        }
        append(helpers(passWidth))
        append('\n')
        append(
            """
            vec4 hook() {
                piko_load_params();
                vec4 src = HOOKED_tex(HOOKED_pos);
                vec3 c0 = src.rgb;
                vec3 c = c0;

                // 分屏关闭时这些参数恒为 0；用 uniform 分支跳过，普通播放不为 A/B 付逐像素代价。
                if (piko_split < 0.999) {
                    c += piko_brightness * 0.25;
                    c = (c - 0.5) * (1.0 + piko_contrast) + 0.5;
                    c = mix(vec3(piko_luma(c)), c, clamp(1.0 + piko_saturation, 0.0, 2.0));
                    c = pow(max(c, vec3(0.0)), vec3(1.0 / clamp(1.0 + piko_gamma, 0.5, 2.0)));
                    c = piko_hue_rotate(c, piko_hue * 3.14159265);
                }
            """.trimIndent(),
        )
        append('\n')
        if (beauty) {
            append(
                """
                    vec3 beauty_base = c;
                    float s = piko_scale();
                    float luma0 = piko_luma(c0);
                    float sigma = mix(0.06, 0.18, piko_beauty_smooth);
                    float inv_two_sigma2 = 1.0 / (2.0 * sigma * sigma);
                    float wsum = 1.0;
                    vec3 acc = beauty_base;
                    float r1 = 2.5 * s;
                    float r2 = 6.0 * s;
                    float r3 = 11.0 * s;
                    acc += piko_bilateral_sample(vec2(r1, 0.0), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(-r1, 0.0), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(0.0, r1), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(0.0, -r1), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(r2, r2), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(-r2, r2), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(r2, -r2), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(-r2, -r2), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(r3, 0.0), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(-r3, 0.0), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(0.0, r3), luma0, inv_two_sigma2, wsum);
                    acc += piko_bilateral_sample(vec2(0.0, -r3), luma0, inv_two_sigma2, wsum);
                    vec3 smoothed = acc / wsum;
                    float mask = piko_skin_mask(c0);
                    float smooth_mix = clamp(mask * piko_beauty_smooth * 0.92, 0.0, 0.92);
                    c = mix(beauty_base, smoothed, smooth_mix);
                    vec3 lifted = pow(max(c, vec3(0.0)), vec3(0.68)) * vec3(1.02, 1.03, 1.05);
                    c = mix(c, lifted, clamp(mask * piko_beauty_whiten * 0.75, 0.0, 0.85));
                    float rosy_mid = smoothstep(0.12, 0.40, piko_luma(c)) * (1.0 - smoothstep(0.78, 0.96, piko_luma(c)));
                    c += vec3(0.14, -0.02, 0.03) * piko_beauty_rosy * mask * rosy_mid;
                """.trimIndent(),
            )
            append('\n')
        }
        append(
            """
                c.r *= 1.0 + piko_temperature * 0.25 + piko_tint * 0.05;
                c.g *= 1.0 - piko_tint * 0.10;
                c.b *= 1.0 - piko_temperature * 0.25 + piko_tint * 0.05;
                c = c * (1.0 + piko_gain * 0.5) + piko_lift * 0.25 * (1.0 - c);

                float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
                float chroma = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));
                float vibrance = clamp(1.0 + piko_vibrance * (1.0 - chroma) * 1.5, 0.0, 2.0);
                c = mix(vec3(luma), c, vibrance);

                vec2 p = HOOKED_pos - 0.5;
                float aspect = target_size.x / max(target_size.y, 1.0);
                float radius = length(vec2(p.x * aspect, p.y));
                c *= 1.0 - piko_vignette * smoothstep(0.35, 0.85, radius);

                float spot = piko_scale();
                vec3 around = (
                    HOOKED_texOff(vec2(spot, 0.0)).rgb +
                    HOOKED_texOff(vec2(-spot, 0.0)).rgb +
                    HOOKED_texOff(vec2(0.0, spot)).rgb +
                    HOOKED_texOff(vec2(0.0, -spot)).rgb
                ) * 0.25;
                c += (c - around) * piko_sharpen * 2.0;

                float noise = fract(sin(dot(
                    HOOKED_pos * target_size + vec2(float(frame), 0.0),
                    vec2(12.9898, 78.233)
                )) * 43758.5453);
                c += (noise - 0.5) * piko_grain * 0.15;

                vec3 graded = clamp(c, 0.0, 1.0);
                if (piko_split >= 0.999) {
                    return vec4(graded, src.a);
                }
                float feather = 0.004;
                float original_mask = 1.0 - smoothstep(
                    piko_split - feather,
                    piko_split + feather,
                    HOOKED_pos.x
                );
                return vec4(mix(graded, clamp(c0, 0.0, 1.0), original_mask), src.a);
            }
            """.trimIndent(),
        )
    }

    private fun outputSizeLines(passWidth: Int?, passHeight: Int?): String =
        if (passWidth != null && passHeight != null && passWidth > 0 && passHeight > 0) {
            "//!WIDTH $passWidth\n//!HEIGHT $passHeight\n"
        } else {
            ""
        }

    private fun format(value: Float): String = String.format(Locale.ROOT, "%.5f", value)

    private fun packU16(value: Float, min: Float, max: Float): Int {
        val normalized = ((value - min) / (max - min)).coerceIn(0f, 1f)
        return (normalized * 65535f).roundToInt().coerceIn(0, 65535)
    }
}

/**
 * 管理单个播放器实例的效果着色器文件轮转。
 *
 * `vo=gpu` 与 `vo=libmpv` 会按路径缓存已读过的着色器内容，同一路径写新内容不会触发重读；
 * 因此每次更新生成新的序号文件，并保留最近几份，防止渲染线程异步读取时撞上文件被删。
 * `vo=gpu-next` 参数路径只在结构变化（美颜开关、pass 尺寸）时写文件，拖动滑块不写盘。
 */
class MpvEffectsShaderSession(private val dir: File) {
    private val recentFiles = ArrayDeque<File>(RETAINED_FILES + 1)
    private var sequence = 0L

    val isAvailable: Boolean = runCatching {
        if (!dir.exists()) dir.mkdirs()
        dir.isDirectory && dir.canWrite()
    }.getOrDefault(false)

    init {
        cleanupStaleFiles()
    }

    @Synchronized
    fun write(
        effects: VideoEffects,
        passWidth: Int?,
        passHeight: Int?,
        uniformParams: Boolean,
        split: Float = MpvEffectsShader.SPLIT_OFF,
    ): String? {
        if (!isAvailable) return null
        val nextSeq = ++sequence
        val file = File(dir, "${MpvEffectsShader.FILE_PREFIX}${nextSeq}${MpvEffectsShader.FILE_SUFFIX}")
        val source = MpvEffectsShader.shaderSourceOf(effects, passWidth, passHeight, uniformParams, split)
        runCatching { file.writeText(source) }.onFailure { return null }
        recentFiles.addLast(file)
        while (recentFiles.size > RETAINED_FILES) {
            runCatching { recentFiles.removeFirst().delete() }
        }
        return file.absolutePath
    }

    @Synchronized
    fun clear() {
        while (recentFiles.isNotEmpty()) {
            runCatching { recentFiles.removeFirst().delete() }
        }
    }

    private fun cleanupStaleFiles() {
        runCatching {
            // 同一缓存目录可能同时有多个播放器窗口。只清理一天前的遗留文件，
            // 不碰其他实例正在使用的着色器。
            val cutoff = System.currentTimeMillis() - STALE_FILE_MILLIS
            dir.listFiles { file ->
                file.isFile &&
                    file.name.startsWith(MpvEffectsShader.FILE_PREFIX) &&
                    file.name.endsWith(MpvEffectsShader.FILE_SUFFIX) &&
                    file.lastModified() < cutoff
            }?.forEach { it.delete() }
        }
    }

    private companion object {
        const val RETAINED_FILES = 8
        const val STALE_FILE_MILLIS = 24L * 60L * 60L * 1000L
    }
}
