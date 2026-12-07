package dev.piko.shared.media.player

data class EffectsApplyRequest(
    val effects: VideoEffects,
    val refreshOutput: Boolean,
    val split: Float,
)

/**
 * 把高频滑块更新压成单线程上的最新完整状态。执行期间到来的请求不会丢失，
 * 窗口尺寸/换文件这类输出刷新标志也不会被后续滑块覆盖。
 */
class EffectsApplyQueue(
    private val execute: (() -> Unit) -> Unit,
    private val stopped: () -> Boolean,
    private val apply: (EffectsApplyRequest) -> Unit,
) {
    /**
     * 最近一次分屏位置。后续只改画面效果的提交默认沿用这里，
     * 避免换文件/刷新输出时把用户正在拖动的 A/B 分屏重置掉。
     */
    @Volatile
    var split: Float = VideoEffects.SPLIT_OFF

    private val lock = Any()
    private var pending: EffectsApplyRequest? = null
    private var scheduled = false

    fun submit(
        effects: VideoEffects,
        refreshOutput: Boolean = false,
        split: Float = this.split,
    ) {
        val safeSplit = split.coerceIn(0f, 1f)
        this.split = safeSplit
        synchronized(lock) {
            val refresh = refreshOutput || pending?.refreshOutput == true
            pending = EffectsApplyRequest(effects, refresh, safeSplit)
            if (scheduled) return
            scheduled = true
        }
        execute(::drain)
    }

    private fun drain() {
        while (!stopped()) {
            val request = synchronized(lock) {
                val next = pending
                if (next == null) {
                    scheduled = false
                    return
                }
                pending = null
                next
            }
            apply(request)
        }
        synchronized(lock) {
            pending = null
            scheduled = false
        }
    }
}
