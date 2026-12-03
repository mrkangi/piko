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

    private const val TEXTURE_NAME = "PIKO_FX_PARAMS"
    private const val BLUR_H_NAME = "PIKO_FX_BLUR_H"
    private const val BLUR_NAME = "PIKO_FX_BLUR"
    private const val TEXTURE_WIDTH = 16

    /** 参数按固定顺序编码；着色器解码顺序与此完全一致。 */
    private data class ParamSpec(
        val name: String,
        val min: Float,
        val max: Float,
        val desc: String,
        val value: (VideoEffects) -> Float,
    )

    private val params = listOf(
        ParamSpec("piko_temperature", -1f, 1f, "White balance temperature") { it.temperature },
        ParamSpec("piko_tint", -1f, 1f, "White balance tint") { it.tint },
        ParamSpec("piko_vibrance", -1f, 1f, "Vibrance") { it.vibrance },
        ParamSpec("piko_lift", -1f, 1f, "Shadow lift") { it.lift },
        ParamSpec("piko_gain", -1f, 1f, "Highlight gain") { it.gain },
        ParamSpec("piko_vignette", 0f, 1f, "Vignette") { it.vignette },
        ParamSpec("piko_grain", 0f, 1f, "Film grain") { it.grain },
        ParamSpec("piko_sharpen", 0f, 1f, "Sharpen") { it.sharpen },
        ParamSpec("piko_beauty_smooth", 0f, 1f, "Skin smoothing") { it.beauty.smooth },
        ParamSpec("piko_beauty_whiten", 0f, 1f, "Skin whitening") { it.beauty.whiten },
        ParamSpec("piko_beauty_rosy", 0f, 1f, "Skin rosy") { it.beauty.rosy },
    )

    /** 参数纹理只用到前 6 个 texel（每个 texel 装两个 16-bit 参数）。 */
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
    ): String {
        val state = effects.effective()
        val beauty = state.beauty.active
        return buildString(8192) {
            if (uniformParams) {
                append(paramDeclarations(state))
                append("\n")
                append("void piko_load_params() {}\n\n")
            } else {
                append(textureBlock(effects))
                append("\n")
                append(paramGlobals())
                append("\n")
                append(textureDecode(state))
                append("\n")
            }
            append(helpers(passWidth))
            append("\n")
            if (beauty) {
                append(blurPass(horizontal = true, passWidth = passWidth, passHeight = passHeight))
                append("\n")
                append(blurPass(horizontal = false, passWidth = passWidth, passHeight = passHeight))
                append("\n")
            }
            append(compositePass(beauty, passWidth, passHeight))
        }
    }

    /**
     * `glsl-shader-opts` 的值。[shaderName] 非空时加 `<shaderName>/` 前缀，
     * 避免同一串参数被下发给另一份着色器。
     */
    fun shaderOptsOf(effects: VideoEffects, shaderName: String? = null): String {
        val state = effects.effective()
        val prefix = shaderName?.let { "$it/" } ?: ""
        return params.joinToString(",") { spec ->
            "${prefix}${spec.name}=${format(spec.value(state))}"
        }
    }

    /** 把参数编码成 `16x1 rgba8` 的 64 字节（128 个十六进制字符）。 */
    fun encodeParamsHex(effects: VideoEffects): String {
        val state = effects.effective()
        val bytes = ByteArray(TEXTURE_WIDTH * 4)
        params.forEachIndexed { index, spec ->
            val packed = packU16(spec.value(state), spec.min, spec.max)
            val offset = index * 2
            bytes[offset] = (packed ushr 8).toByte()
            bytes[offset + 1] = packed.toByte()
        }
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun paramDeclarations(effects: VideoEffects): String = buildString {
        params.forEach { spec ->
            append("//!PARAM ").append(spec.name).append('\n')
            append("//!DESC ").append(spec.desc).append('\n')
            append("//!TYPE float\n")
            append("//!MINIMUM ").append(format(spec.min)).append('\n')
            append("//!MAXIMUM ").append(format(spec.max)).append('\n')
            append(format(spec.value(effects))).append("\n\n")
        }
    }

    private fun textureBlock(effects: VideoEffects): String = buildString {
        append("//!TEXTURE ").append(TEXTURE_NAME).append('\n')
        append("//!SIZE ").append(TEXTURE_WIDTH).append(" 1\n")
        append("//!FORMAT rgba8\n")
        append("//!FILTER NEAREST\n")
        append("//!BORDER CLAMP\n")
        append(encodeParamsHex(effects)).append("\n")
    }

    private fun paramGlobals(): String = buildString {
        params.forEach { append("float ").append(it.name).append(";\n") }
    }

    private fun textureDecode(effects: VideoEffects): String = buildString {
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
            ${if (passWidth != null && passWidth > 0) "return max(HOOKED_size.x / $passWidth, 1.0);" else "return 1.0;"}
        }

        float piko_luma(vec3 c) {
            return dot(c, vec3(0.299, 0.587, 0.114));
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
            return piko_soft_window(cb, 0.301961, 0.498039, 0.03) *
                   piko_soft_window(cr, 0.521569, 0.678431, 0.03);
        }

        float piko_edge() {
            float s = piko_scale();
            float l00 = piko_luma(HOOKED_texOff(vec2(-s, -s)).rgb);
            float l01 = piko_luma(HOOKED_texOff(vec2(0.0, -s)).rgb);
            float l02 = piko_luma(HOOKED_texOff(vec2(s, -s)).rgb);
            float l10 = piko_luma(HOOKED_texOff(vec2(-s, 0.0)).rgb);
            float l12 = piko_luma(HOOKED_texOff(vec2(s, 0.0)).rgb);
            float l20 = piko_luma(HOOKED_texOff(vec2(-s, s)).rgb);
            float l21 = piko_luma(HOOKED_texOff(vec2(0.0, s)).rgb);
            float l22 = piko_luma(HOOKED_texOff(vec2(s, s)).rgb);
            float gx = (l02 + 2.0 * l12 + l22) - (l00 + 2.0 * l10 + l20);
            float gy = (l20 + 2.0 * l21 + l22) - (l00 + 2.0 * l01 + l02);
            return clamp(sqrt(gx * gx + gy * gy) * 10.0, 0.0, 1.0);
        }
    """.trimIndent()

    private fun blurPass(
        horizontal: Boolean,
        passWidth: Int?,
        passHeight: Int?,
    ): String = buildString {
        append("//!HOOK MAINPRESUB\n")
        append("//!BIND HOOKED\n")
        if (horizontal) {
            append("//!SAVE ").append(BLUR_H_NAME).append('\n')
        } else {
            append("//!BIND ").append(BLUR_H_NAME).append('\n')
            append("//!SAVE ").append(BLUR_NAME).append('\n')
        }
        append(halfSizeLines(passWidth, passHeight))
        append("//!DESC Piko beauty blur ").append(if (horizontal) "H" else "V").append('\n')
        append("vec4 hook() {\n")
        append("    piko_load_params();\n")
        append("    if (piko_beauty_smooth <= 0.001) return ")
        if (horizontal) append("HOOKED_tex(HOOKED_pos);\n") else append(BLUR_H_NAME).append("_tex(HOOKED_pos);\n")
        append("    float r = 8.0 * piko_scale();\n")
        if (horizontal) {
            append("    vec2 o = vec2(r, 0.0);\n")
            append("    vec4 c = HOOKED_tex(HOOKED_pos) * 0.258;\n")
            append("    c += (HOOKED_texOff(o) + HOOKED_texOff(-o)) * 0.207;\n")
            append("    c += (HOOKED_texOff(2.0 * o) + HOOKED_texOff(-2.0 * o)) * 0.120;\n")
            append("    c += (HOOKED_texOff(3.0 * o) + HOOKED_texOff(-3.0 * o)) * 0.044;\n")
        } else {
            append("    vec2 o = vec2(0.0, r);\n")
            append("    vec4 c = ").append(BLUR_H_NAME).append("_tex(HOOKED_pos) * 0.258;\n")
            append("    c += (").append(BLUR_H_NAME).append("_texOff(o) + ")
            append(BLUR_H_NAME).append("_texOff(-o)) * 0.207;\n")
            append("    c += (").append(BLUR_H_NAME).append("_texOff(2.0 * o) + ")
            append(BLUR_H_NAME).append("_texOff(-2.0 * o)) * 0.120;\n")
            append("    c += (").append(BLUR_H_NAME).append("_texOff(3.0 * o) + ")
            append(BLUR_H_NAME).append("_texOff(-3.0 * o)) * 0.044;\n")
        }
        append("    return c;\n")
        append("}\n")
    }

    private fun compositePass(
        beauty: Boolean,
        passWidth: Int?,
        passHeight: Int?,
    ): String = buildString {
        append("//!HOOK MAINPRESUB\n")
        append("//!BIND HOOKED\n")
        if (beauty) {
            append("//!BIND ").append(BLUR_NAME).append('\n')
        }
        append(outputSizeLines(passWidth, passHeight))
        append("//!DESC Piko color grade")
        if (beauty) append(" + beauty")
        append('\n')
        append(
            """
            vec4 hook() {
                piko_load_params();
                vec4 src = HOOKED_tex(HOOKED_pos);
                vec3 c0 = src.rgb;
                vec3 c = c0;
            """.trimIndent(),
        )
        append('\n')
        if (beauty) {
            append(
                """
                    vec3 low = PIKO_FX_BLUR_tex(HOOKED_pos).rgb;
                    float mask = piko_skin_mask(c0);
                    float edge = piko_edge();
                    float atten = mask * (1.0 - edge) * piko_beauty_smooth;
                    c = low + (c0 - low) * (1.0 - atten);
                    float white_gamma = 1.0 + (0.52 - 1.0) * piko_beauty_whiten;
                    vec3 lifted = pow(max(c, vec3(0.0)), vec3(white_gamma));
                    c = mix(c, lifted, mask * piko_beauty_whiten);
                    c += vec3(0.08, 0.01, 0.03) * piko_beauty_rosy * mask;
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

                return vec4(clamp(c, 0.0, 1.0), src.a);
            }
            """.trimIndent(),
        )
    }

    private fun halfSizeLines(passWidth: Int?, passHeight: Int?): String =
        if (passWidth != null && passHeight != null && passWidth > 0 && passHeight > 0) {
            val width = (passWidth + 1) / 2
            val height = (passHeight + 1) / 2
            "//!WIDTH $width\n//!HEIGHT $height\n"
        } else {
            "//!WIDTH HOOKED.w 2 /\n//!HEIGHT HOOKED.h 2 /\n"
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
    ): String? {
        if (!isAvailable) return null
        val nextSeq = ++sequence
        val file = File(dir, "${MpvEffectsShader.FILE_PREFIX}${nextSeq}${MpvEffectsShader.FILE_SUFFIX}")
        val source = MpvEffectsShader.shaderSourceOf(effects, passWidth, passHeight, uniformParams)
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
