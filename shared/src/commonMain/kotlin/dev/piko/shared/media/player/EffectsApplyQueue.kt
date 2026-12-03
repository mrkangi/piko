package dev.piko.shared.media.player

data class EffectsApplyRequest(
    val effects: VideoEffects,
    val refreshOutput: Boolean,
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
    private val lock = Any()
    private var pending: EffectsApplyRequest? = null
    private var scheduled = false

    fun submit(effects: VideoEffects, refreshOutput: Boolean = false) {
        synchronized(lock) {
            val refresh = refreshOutput || pending?.refreshOutput == true
            pending = EffectsApplyRequest(effects, refresh)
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
