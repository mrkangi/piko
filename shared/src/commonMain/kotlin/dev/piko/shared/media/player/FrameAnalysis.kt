package dev.piko.shared.media.player

import kotlin.math.roundToInt

/**
 * 一帧画面的亮度统计。后端截帧后在这里算一次，预设缩略图与推荐强度共用同一份数据。
 *
 * [histogram] 固定 16 个桶，按 0..1 的亮度等宽切分；桶值已按样本数归一化，界面可以直接画条形图。
 */
data class FrameLumaStats(
    val mean: Float,
    val p5: Float,
    val p95: Float,
    /** 亮度不高于 0.02 的像素占比。 */
    val shadowClip: Float,
    /** 亮度不低于 0.98 的像素占比。 */
    val highlightClip: Float,
    val histogram: List<Float>,
) {
    val dynamicRange: Float get() = (p95 - p5).coerceIn(0f, 1f)

    companion object {
        const val HISTOGRAM_BINS = 16

        /** [luma] 是 0..1 的亮度样本。样本为空时返回 null，调用方回退到默认推荐。 */
        fun fromLuma(luma: FloatArray): FrameLumaStats? {
            if (luma.isEmpty()) return null
            val sorted = FloatArray(luma.size) { luma[it].coerceIn(0f, 1f) }
            sorted.sort()
            var sum = 0.0
            var shadow = 0
            var highlight = 0
            val bins = IntArray(HISTOGRAM_BINS)
            sorted.forEach { value ->
                sum += value
                if (value <= 0.02f) shadow++
                if (value >= 0.98f) highlight++
                val bin = (value * (HISTOGRAM_BINS - 1)).roundToInt().coerceIn(0, HISTOGRAM_BINS - 1)
                bins[bin]++
            }
            val count = sorted.size.toFloat()
            return FrameLumaStats(
                mean = (sum / sorted.size).toFloat(),
                p5 = quantile(sorted, 0.05f),
                p95 = quantile(sorted, 0.95f),
                shadowClip = shadow / count,
                highlightClip = highlight / count,
                histogram = bins.map { it / count },
            )
        }

        private fun quantile(sorted: FloatArray, fraction: Float): Float {
            val index = ((sorted.size - 1) * fraction).roundToInt().coerceIn(0, sorted.lastIndex)
            return sorted[index]
        }
    }
}

/**
 * 截帧结果。[imageUri] 是后端缓存目录里的 PNG 路径，界面用 Coil 直接加载；
 * [stats] 来自原片帧，不包含当前用户着色器，因此适合用来推荐「相对原片」的强度。
 */
data class PlayerFrameSnapshot(
    val imageUri: String,
    val stats: FrameLumaStats,
)

/** 同一轮截取的原片与效果帧，供画面面板里的左右双预览使用。 */
data class PlayerFramePair(
    val original: PlayerFrameSnapshot,
    val processed: PlayerFrameSnapshot,
)

/**
 * 根据原片帧的亮度分布给出当前风格的推荐强度。
 *
 * 规则刻意保守：
 * - 高光已经贴顶时压低强度，避免预设再把亮部推爆；
 * - 暗部大面积压死时略微回退，避免对比/暗角进一步吞细节；
 * - 动态范围很窄（灰蒙蒙）时可以适当加强；
 * - 每种风格自身再给一个很小的偏移，Vivid 这类强风格比 Natural 更克制。
 *
 * 只做建议，不自动改用户参数；界面把结果做成一个可点的「采用推荐」。
 */
object PresetAdvisor {
    fun recommendedIntensity(stats: FrameLumaStats, preset: GradePreset): Float? {
        if (preset == GradePreset.Original || preset == GradePreset.Custom) return null
        var target = 0.85f
        val range = stats.dynamicRange
        target += when {
            range < 0.30f -> 0.10f
            range < 0.45f -> 0.05f
            range > 0.78f -> -0.10f
            range > 0.62f -> -0.05f
            else -> 0f
        }
        target += when {
            stats.mean > 0.72f -> -0.08f
            stats.mean < 0.28f -> -0.06f
            else -> 0f
        }
        if (stats.highlightClip > 0.04f) {
            target -= (0.06f + stats.highlightClip).coerceAtMost(0.18f)
        }
        if (stats.shadowClip > 0.06f) target -= 0.05f
        target += when (preset) {
            GradePreset.Natural -> 0.06f
            GradePreset.Vivid -> -0.05f
            GradePreset.Cinematic -> -0.04f
            GradePreset.Warm, GradePreset.Cool -> -0.02f
            GradePreset.Vintage -> -0.06f
            GradePreset.Mono -> 0.04f
            GradePreset.Original, GradePreset.Custom -> 0f
        }
        return (target * 100f).roundToInt().coerceIn(20, 100) / 100f
    }
}
