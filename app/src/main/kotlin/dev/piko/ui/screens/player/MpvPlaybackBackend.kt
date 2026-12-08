package dev.piko.ui.screens.player

import dev.piko.shared.i18n.tr

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.jdtech.mpv.MPVLib
import dev.jdtech.mpv.MPVLib.MpvEvent
import dev.jdtech.mpv.MPVLib.MpvFormat
import dev.piko.shared.log.LogLevel
import dev.piko.shared.log.PikoLog
import dev.piko.shared.media.player.BeautyQuality
import dev.piko.shared.media.player.EffectsApplyQueue
import dev.piko.shared.media.player.EffectsApplyRequest
import dev.piko.shared.media.player.ExternalSubtitle
import dev.piko.shared.media.player.FrameLumaStats
import dev.piko.shared.media.player.MPV_SUBTITLE_LANGUAGES
import dev.piko.shared.media.player.MediaTrack
import dev.piko.shared.media.player.MpvEffectsShader
import dev.piko.shared.media.player.MpvEffectsShaderSession
import dev.piko.shared.media.player.MpvVrShader
import dev.piko.shared.media.player.MpvVrShaderSession
import dev.piko.shared.media.player.PlaybackBackend
import dev.piko.shared.media.player.PlaybackBackendEvent
import dev.piko.shared.media.player.PlaybackBuffering
import dev.piko.shared.media.player.PlaybackTarget
import dev.piko.shared.media.player.PlayerAspectRatio
import dev.piko.shared.media.player.PlayerFrameSnapshot
import dev.piko.shared.media.player.VideoDecodeMode
import dev.piko.shared.media.player.VideoCropRegion
import dev.piko.shared.media.player.VideoEffects
import dev.piko.shared.media.player.VideoEffectsStatus
import dev.piko.shared.media.player.VrModeState
import dev.piko.shared.media.player.mpvSubtitleAddCommands
import dev.piko.shared.media.player.mpvSubtitleSelectCommand
import dev.piko.shared.media.player.readMpvTracks
import kotlin.math.ln
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.coroutines.resume

/**
 * libmpv 的播放后端。
 *
 * 一个实例对应一个 mpv 句柄，互相独立，段落预览可以同时开两个。属性变化从 mpv 的
 * 事件线程回调进来，直接写 Compose State：快照系统允许跨线程写入，读取方照常重组。
 *
 * 画面挂接由 [MpvVideoSurface] 驱动：Surface 在，vo 才开；App 进后台 Surface 被销毁时
 * 先把 vo 换成 null 再解绑，回来后重新挂上并恢复 vo，与 mpv-android 的做法一致。
 *
 * [preview] 为 true 时是段落预览与随机片段：不带字幕、缓存小。[keyframeStart] 见 VideoPreviewSupport。
 * [headless] 为 true 时 vo=null，不需要 Surface 就开播，只解码不出画面，供没有可靠 GPU 的环境（模拟器冒烟）使用。
 */
internal class MpvPlaybackBackend(
    private val context: Context,
    private val preview: Boolean = false,
    private val keyframeStart: Boolean = false,
    private val headless: Boolean = false,
    /** 设置里的「硬件解码」，见 PikoUserPreferences.hardwareDecodingFlow。 */
    private val hardwareDecoding: Boolean = true,
    /** 设置里的「兼容硬解」：直接用 mediacodec-copy，见 PikoUserPreferences.compatibleHardwareDecodingFlow。 */
    compatibleHardwareDecoding: Boolean = false,
    /** 多窗口同时播放：每路少囤一些，3 路加起来不把堆和显存顶满。 */
    private val reducedCache: Boolean = false,
) : PlaybackBackend, MPVLib.EventObserver, MPVLib.LogObserver {

    private val mpv: MPVLib = MPVLib.create(context) ?: error(tr("libmpv 初始化失败", "libmpv initialization failed", "libmpvの初期化に失敗しました", "libmpv 초기화 실패", "libmpv 初始化失敗"))

    override var positionMillis by mutableLongStateOf(0L)
        private set
    override var durationMillis by mutableLongStateOf(0L)
        private set
    override var bufferedPositionMillis by mutableLongStateOf(0L)
        private set
    override var isPlaying by mutableStateOf(false)
        private set
    override val isBuffering: Boolean get() = isLoadingFile || isSeeking || isPausedForCache
    // 不能写成 private set 的属性：生成的 setter 与接口的 setSpeed/setAspectRatio 签名相撞
    private var currentSpeed by mutableFloatStateOf(1f)
    override val speed: Float get() = currentSpeed
    override val supportsSpeed: Boolean = true
    private var currentAspectRatio by mutableStateOf(PlayerAspectRatio.Fit)
    override val aspectRatio: PlayerAspectRatio get() = currentAspectRatio
    private var currentCropRegion by mutableStateOf<VideoCropRegion?>(null)
    override val cropRegion: VideoCropRegion? get() = currentCropRegion
    override var videoAspect by mutableStateOf<Float?>(null)
        private set
    private var currentVolume by mutableFloatStateOf(1f)
    override val volume: Float get() = currentVolume

    // VR 着色器在 config-dir 下，init 里写好；写不进去就不给入口
    @Volatile private var vrShaderSession: MpvVrShaderSession? = null
    override val supportsVrMode: Boolean get() = !preview && !headless && vrShaderSession?.isAvailable == true
    private var currentVrMode by mutableStateOf(VrModeState())
    override val vrMode: VrModeState get() = currentVrMode
    private enum class VrTransport { Params, Texture }

    // 以下字段只在 mpv-calls 线程上读写
    private var vrShaderLoaded = false
    private var vrVoRequested = false
    private var vrPath: String? = null
    private var vrTransport: VrTransport? = null
    private var vrPassSize: Pair<Int, Int>? = null
    private var vrPassInitialized = false
    private var lastShaderOpts: String? = null
    private var vrLoggedOutput: String? = null
    @Volatile private var vrObservedVo: String? = null
    @Volatile private var vrSurfaceWidth = 0
    @Volatile private var vrSurfaceHeight = 0
    @Volatile private var vrUniformUnavailable = false
    private val vrApplyQueue = VrApplyQueue(
        execute = { task -> onMpv(task) },
        stopped = { released || destroyed },
        apply = ::applyVrRequest,
    )

    // 画面效果与 VR 一样放在 config-dir；写不进去时仍可用 mpv 的五个均衡器属性
    @Volatile private var effectShaderSession: MpvEffectsShaderSession? = null
    override val supportsVideoEffects: Boolean get() = !preview && !headless
    private var currentVideoEffects by mutableStateOf(VideoEffects())
    override val videoEffects: VideoEffects get() = currentVideoEffects
    private var effectsStatus by mutableStateOf(VideoEffectsStatus.Off)
    override val videoEffectsStatus: VideoEffectsStatus get() = effectsStatus
    private enum class FxTransport { Params, Texture }

    // 以下字段只在 mpv-calls 线程上读写
    private var fxShaderLoaded = false
    private var fxPath: String? = null
    private var fxTransport: FxTransport? = null
    private var fxBeautyLoaded = false
    private var fxQuality: BeautyQuality? = null
    private var fxPassSize: Pair<Int, Int>? = null
    private var fxPassInitialized = false
    private var fxSplit = VideoEffects.SPLIT_OFF
    @Volatile private var fxVoRequested = false
    @Volatile private var hdrVideo = false
    @Volatile private var fxUniformUnavailable = false
    @Volatile private var lastFrameFile: File? = null
    private val effectsApplyQueue = EffectsApplyQueue(
        execute = { task -> onMpv(task) },
        stopped = { released || destroyed },
        apply = ::applyEffectsRequest,
    )

    override var audioTracks by mutableStateOf<List<MediaTrack>>(emptyList())
        private set
    override var subtitleTracks by mutableStateOf<List<MediaTrack>>(emptyList())
        private set
    override var selectedAudioTrackId by mutableStateOf<String?>(null)
        private set
    override var selectedSubtitleTrackId by mutableStateOf<String?>(null)
        private set

    // 当前文件的外挂字幕，等 FILE_LOADED 再挂：loadfile 之前 sub-add 会挂到上一个文件上
    @Volatile private var pendingSubtitles: List<ExternalSubtitle> = emptyList()

    // 单个视频的解码方式：设置页给的是默认值，播放页可按文件改。按 per-file 选项传，不重开 mpv 句柄
    @Volatile private var currentDecodeMode: VideoDecodeMode = when {
        !hardwareDecoding -> VideoDecodeMode.Software
        compatibleHardwareDecoding -> VideoDecodeMode.Compatible
        else -> VideoDecodeMode.Auto
    }

    // 预览播放器按实测码率调整解复用缓存；整片播放器沿用 tuneBuffering 的固定预算。
    @Volatile private var mediaBytesPerSecond: Long? = null
    @Volatile private var bufferAheadSeconds: Int = if (preview) PREVIEW_CACHE_SECONDS else 0

    // 最近一次 loadfile 已到 FILE_LOADED。手动挂的字幕据此决定立即 sub-add 还是排进上面那一批
    @Volatile var fileLoaded = false
        private set

    private var isLoadingFile by mutableStateOf(false)
    private var isSeeking by mutableStateOf(false)
    private var isPausedForCache by mutableStateOf(false)

    // paused-for-cache 每次由假变真计一次。详情面板据此区分卡在取流还是排帧/解码
    @Volatile private var cacheStallCount = 0

    private val _events = MutableSharedFlow<PlaybackBackendEvent>(extraBufferCapacity = 16)
    override val events: Flow<PlaybackBackendEvent> = _events.asSharedFlow()

    // 以下字段只在主线程读写
    private var surfaceAttached = false
    private var attachedSurface: Surface? = null
    private var videoOutputDisabled = false
    private var pendingLoad: Array<String>? = null
    // 以下两个字段只在单线程 mpv-calls 上读写：记录切后台解绑前的视频轨并在新 Surface 尺寸就位后补绘暂停帧
    private var vidBeforeDetach: String = "auto"
    private var needsPausedRedrawOnResize = false
    @Volatile private var released = false
    private val destroyCompleted = CompletableDeferred<Unit>()
    private var observing = false

    private val redrawGate = SurfaceRedrawGate(dropCount = { voDropCount() }, arm = ::armRedrawGate)

    // mpv 每个 loadfile 恰好对应一个 END_FILE，且按提交顺序到达。换片或停止前记下
    // 已提交的数量，此前的 END_FILE 都是我们自己替换掉的；超出部分才是当前文件异常结束。
    // keep-open=yes 时自然放完不发 END_FILE，只把 eof-reached 置真，所以这里不会误判
    @Volatile private var issuedLoads = 0
    @Volatile private var supersededLoads = 0
    @Volatile private var receivedEnds = 0

    @Volatile private var lastErrorLog: String? = null
    @Volatile private var readySent = false

    @Volatile private var loggedAudioOutput = false
    @Volatile private var lastLoggedDecoderKey: String? = null
    @Volatile private var surfaceGeneration = 0
    @Volatile private var rotateDegrees = 0L
    @Volatile private var rawAspect: Double? = null

    init {
        val configDir = MpvConfig.prepare(context)
        vrShaderSession = if (preview || headless) null else MpvVrShaderSession(configDir)
        effectShaderSession = if (preview || headless) null else MpvEffectsShaderSession(configDir)
        // 读取 config-dir 下的 fonts.conf 需要 config=yes；目录里没有 mpv.conf，不会读到别的配置
        mpv.setOptionString("config", "yes")
        mpv.setOptionString("config-dir", configDir.absolutePath)
        mpv.setOptionString("vo", if (headless) "null" else VIDEO_OUTPUT)
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        mpv.setOptionString("gpu-dumb-mode", "no")
        // 零拷贝的 mediacodec 走 AImageReader 与 vo=gpu 互通；不支持的编码（wmv3、rv40 等）
        // 自动落回软解，这正是换 mpv 的目的
        mpv.setOptionString("hwdec", hwdecPropertyOf(currentDecodeMode))
        mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        mpv.setOptionString("ao", "audiotrack,opensles")
        mpv.setOptionString("idle", "yes")
        mpv.setOptionString("keep-open", "yes")
        mpv.setOptionString("force-window", "no")
        mpv.setOptionString("osc", "no")
        mpv.setOptionString("ytdl", "no")
        mpv.setOptionString("load-scripts", "no")
        mpv.setOptionString("input-default-bindings", "no")
        mpv.setOptionString("input-vo-keyboard", "no")
        mpv.setOptionString("save-position-on-quit", "no")
        mpv.setOptionString("sub-font-provider", "fontconfig")
        mpv.setOptionString("slang", MPV_SUBTITLE_LANGUAGES)
        // 纯文本字幕（SRT/VTT）默认 sub-scale-with-window=yes 会按整个 SurfaceView 窗口高度缩放：
        // 手机竖屏（如 1080x2400）播放 16:9 视频（1080x607）时字号会被窗口高度放大近 4 倍并掉进底部黑边；
        // 统一改为按实际视频画面尺寸缩放、贴合画面下沿，并将基准字号对齐现代 mpv 0.38+ 的 38（720p 基准）
        mpv.setOptionString("sub-scale-with-window", "no")
        mpv.setOptionString("sub-use-margins", "no")
        mpv.setOptionString("sub-font-size", "38")
        mpv.setOptionString("sub-border-size", "2")
        mpv.setOptionString("network-timeout", "30")
        // 仅向 JNI 与 logcat 输出警告及错误，阻断 C 层每秒上千条 verbose 字符串跨界回调拖慢主线程与 GC
        mpv.setOptionString("msg-level", "all=warn")
        // 代理背后的 SDK reader 已经预读 32 MiB，mpv 这层不必再囤太多
        mpv.setOptionString("cache", "yes")
        if (preview) {
            // 打开时少探测，尽量只读预取好的那几秒开头。FFmpeg 默认往后探到 5 MB，低码率的片段五秒不到两 MB，
            // 一探就读到冷的那截：冷门视频的 CDN 边缘没缓存，一段取好了开头，装进播放器却等了 10.9 秒（2026-09-28）
            mpv.setOptionString("demuxer-lavf-probesize", "$PREVIEW_PROBE_BYTES")
            mpv.setOptionString("demuxer-lavf-analyzeduration", "$PREVIEW_ANALYZE_SECONDS")
            mpv.setOptionString("sid", "no")
            if (keyframeStart) mpv.setOptionString("hr-seek", "no")
            // 字节上限对低码率的流不够：720P 转码约 120 KB/s，8 MiB 是一分多钟。预渲染的播放器暂停着
            // 也会读满它，把下一段的预取挤慢，所以再按时长卡一道
            mpv.setOptionString("cache-secs", "$PREVIEW_CACHE_SECONDS")
            mpv.setOptionString("demuxer-max-bytes", "${8 * MIB}")
            mpv.setOptionString("demuxer-max-back-bytes", "${4 * MIB}")
            // 码率高于缓存供给时，攒够两秒再恢复，避免 loading→播一秒→loading 的锯齿
            mpv.setOptionString("cache-pause-wait", "2")
        } else {
            mpv.setOptionString("demuxer-max-bytes", "${(if (reducedCache) 24 else 48) * MIB}")
            mpv.setOptionString("demuxer-max-back-bytes", "${(if (reducedCache) 8 else 16) * MIB}")
            // 卡顿后重新攒够 2 秒才继续，避免在供流边缘反复 loading→播一秒→loading
            mpv.setOptionString("cache-pause-wait", "2")
        }
        mpv.addObserver(this)
        mpv.addLogObserver(this)
        mpv.init()
    }

    /**
     * 属性订阅推迟到第一次 open，不放在构造函数里。
     *
     * 后端通常在 remember 里构造，此时处于组合的快照中，下面这些 Compose state 是在这个尚未提交的
     * 快照里创建的。订阅一注册，mpv 线程马上回报初始值（pause=false），写进的是全局快照；
     * 等组合快照提交，它那份新建时的初值更新，把 mpv 写的值盖掉。pause 的初始值只报这一次，
     * isPlaying 于是一直是 false，播放键点下去调的是 play()，看起来就是暂停不了。
     * open 在协程里调用，那时组合早已提交。
     */
    private fun observePropertiesOnce() {
        if (observing) return
        observing = true
        onMpv {
            mpv.observeProperty("time-pos", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("duration", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("demuxer-cache-time", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("pause", MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("paused-for-cache", MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("eof-reached", MpvFormat.MPV_FORMAT_FLAG)
            mpv.observeProperty("speed", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("volume", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("video-params/aspect", MpvFormat.MPV_FORMAT_DOUBLE)
            mpv.observeProperty("video-params/rotate", MpvFormat.MPV_FORMAT_INT64)
            // HDR 片源在 MAIN 阶段不是 gamma 空间，需要停美颜
            mpv.observeProperty("video-params/gamma", MpvFormat.MPV_FORMAT_STRING)
            // 轨道增减（含 sub-add）改 count，切换改 aid、sid；任何一个变了都整份重读
            mpv.observeProperty("track-list/count", MpvFormat.MPV_FORMAT_INT64)
            mpv.observeProperty("aid", MpvFormat.MPV_FORMAT_STRING)
            mpv.observeProperty("sid", MpvFormat.MPV_FORMAT_STRING)
            mpv.observeProperty("hwdec-current", MpvFormat.MPV_FORMAT_STRING)
            // VO 切换是异步的；VR 里靠这个回调从纹理回退路径切到 gpu-next 的参数路径
            mpv.observeProperty("current-vo", MpvFormat.MPV_FORMAT_STRING)
        }
    }

    override suspend fun open(
        target: PlaybackTarget,
        startMillis: Long,
        playWhenReady: Boolean,
        subtitles: List<ExternalSubtitle>,
    ) {
        if (released) return
        fileLoaded = false
        // 段落预览关着音轨与字幕，挂了也不显示
        pendingSubtitles = if (preview) emptyList() else subtitles
        val uri = when (target) {
            is PlaybackTarget.LocalFile -> localUri(target.path) ?: return
            is PlaybackTarget.Url -> target.url
        }
        observePropertiesOnce()
        val start = String.format(Locale.US, "%.3f", startMillis.coerceAtLeast(0L) / 1000.0)
        onMpv { mpv.setPropertyBoolean("pause", !playWhenReady) }
        positionMillis = startMillis.coerceAtLeast(0L)
        durationMillis = 0L
        bufferedPositionMillis = 0L
        // mpv 0.38 起 loadfile 的第三个参数是插入位置，逐文件选项放在第四个。
        // 解码方式只作用于这一个文件，不必重开 mpv 句柄
        val perFileOptions = "start=$start,hwdec=${hwdecOptionOf(currentDecodeMode)}"
        val command = arrayOf("loadfile", uri, "replace", "-1", perFileOptions)
        if (surfaceAttached || headless) {
            issueLoad(command)
        } else {
            // 没有 Surface 时 vo 初始化失败，mpv 会把视频轨整条关掉只放声音，得等画面挂上
            pendingLoad = command
            isLoadingFile = true
        }
    }

    /**
     * SAF 目录里的文件是 content: URI，mpv 读不了。按 mpv-android 的做法由 ContentResolver
     * 打开描述符交给 mpv，fdclose:// 表示描述符归 mpv，播完由它关闭。打不开时返回 null。
     */
    private fun localUri(path: String): String? {
        if (!path.startsWith("content:")) return path
        val descriptor = runCatching { context.contentResolver.openFileDescriptor(Uri.parse(path), "r") }.getOrNull()
            ?: return null
        return "fdclose://${descriptor.detachFd()}"
    }

    override fun stop() {
        if (released) return
        pendingLoad = null
        supersededLoads = issuedLoads
        onMpv { mpv.command(arrayOf("stop")) }
        isLoadingFile = false
    }

    override val requiresAsyncStopDrain: Boolean get() = true

    private suspend fun <T> callOnMpv(block: () -> T?): T? {
        if (released) return null
        val done = CompletableDeferred<T?>()
        calls.execute {
            val result = if (destroyed) null else runCatching(block).getOrNull()
            done.complete(result)
        }
        return done.await()
    }

    override suspend fun stopAndAwaitIdle() {
        if (released) {
            destroyCompleted.await()
            return
        }
        pendingLoad = null
        supersededLoads = issuedLoads
        isLoadingFile = false
        callOnMpv { mpv.command(arrayOf("stop")) }
        repeat(16) {
            if (released) {
                destroyCompleted.await()
                return
            }
            val idle = callOnMpv { mpv.getPropertyString("idle-active") }
            if (idle == null || idle == "yes") return
            delay(15L)
        }
    }

    override fun play() {
        onMpv { mpv.setPropertyBoolean("pause", false) }
    }

    override fun pause() {
        onMpv { mpv.setPropertyBoolean("pause", true) }
    }

    override fun seekTo(positionMillis: Long) {
        if (released) return
        val seconds = String.format(Locale.US, "%.3f", positionMillis.coerceAtLeast(0L) / 1000.0)
        this.positionMillis = positionMillis.coerceAtLeast(0L)
        onMpv { mpv.command(arrayOf("seek", seconds, "absolute")) }
    }

    override fun setSpeed(speed: Float) {
        onMpv { mpv.setPropertyDouble("speed", speed.toDouble()) }
    }

    override fun setAspectRatio(mode: PlayerAspectRatio) {
        if (released) return
        val region = currentCropRegion ?: VideoCropRegion().also { if (mode == PlayerAspectRatio.RegionCrop) currentCropRegion = it }
        onMpv {
            when (mode) {
                PlayerAspectRatio.Fit -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 0.0)
                    mpv.setPropertyDouble("video-zoom", 0.0)
                    mpv.setPropertyDouble("video-pan-x", 0.0)
                    mpv.setPropertyDouble("video-pan-y", 0.0)
                }

                PlayerAspectRatio.Crop -> {
                    mpv.setPropertyString("keepaspect", "yes")
                    mpv.setPropertyDouble("panscan", 1.0)
                    mpv.setPropertyDouble("video-zoom", 0.0)
                    mpv.setPropertyDouble("video-pan-x", 0.0)
                    mpv.setPropertyDouble("video-pan-y", 0.0)
                }

                PlayerAspectRatio.Stretch -> {
                    mpv.setPropertyString("keepaspect", "no")
                    mpv.setPropertyDouble("panscan", 0.0)
                    mpv.setPropertyDouble("video-zoom", 0.0)
                    mpv.setPropertyDouble("video-pan-x", 0.0)
                    mpv.setPropertyDouble("video-pan-y", 0.0)
                }

                PlayerAspectRatio.RegionCrop -> {
                    applyRegionCropOnMpv(region)
                }
            }
        }
        currentAspectRatio = mode
    }

    /** 框选填充的缩放与平移。只在 mpv-calls 线程上调用。 */
    private fun applyRegionCropOnMpv(region: VideoCropRegion) {
        val vAspect = videoAspect?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        val cAspect = region.safeContainerAspect.takeIf { it > 0f } ?: vAspect
        val fitW = if (cAspect > vAspect) vAspect / cAspect else 1f
        val fitH = if (cAspect > vAspect) 1f else cAspect / vAspect
        val scale = maxOf(1f / (fitW * region.width), 1f / (fitH * region.height))
        val zoom = ln(scale.toDouble()) / ln(2.0)
        val panX = (0.5f - region.centerX).toDouble()
        val panY = (0.5f - region.centerY).toDouble()
        mpv.setPropertyString("keepaspect", "yes")
        mpv.setPropertyDouble("panscan", 0.0)
        mpv.setPropertyDouble("video-zoom", zoom)
        mpv.setPropertyDouble("video-pan-x", panX)
        mpv.setPropertyDouble("video-pan-y", panY)
    }

    override fun setCropRegion(region: VideoCropRegion?) {
        if (released) return
        currentCropRegion = region
        if (region != null) {
            setAspectRatio(PlayerAspectRatio.RegionCrop)
        } else if (currentAspectRatio == PlayerAspectRatio.RegionCrop) {
            setAspectRatio(PlayerAspectRatio.Fit)
        }
    }

    override fun setVrMode(mode: VrModeState) {
        if (!supportsVrMode || released) return
        val next = mode.normalized()
        if (next == currentVrMode) return
        currentVrMode = next
        vrApplyQueue.submit(next)
    }

    override fun setVideoEffects(effects: VideoEffects) {
        if (!supportsVideoEffects || released) return
        val next = effects.normalized()
        if (next == currentVideoEffects) return
        currentVideoEffects = next
        effectsApplyQueue.submit(next)
    }

    override fun setEffectsSplit(position: Float?) {
        if (!supportsVideoEffects || released) return
        val next = position?.takeIf { it.isFinite() }?.coerceIn(MpvEffectsShader.SPLIT_MIN, MpvEffectsShader.SPLIT_MAX)
            ?: VideoEffects.SPLIT_OFF
        if (next == effectsApplyQueue.split) return
        effectsApplyQueue.submit(currentVideoEffects, split = next)
    }

    override suspend fun captureFrame(maxWidth: Int, includeEffects: Boolean): PlayerFrameSnapshot? {
        if (!supportsVideoEffects || released) return null
        val dir = File(context.cacheDir, "frame-previews").apply { mkdirs() }
        if (!dir.isDirectory) return null
        cleanupFrameFiles(dir)
        val file = File(dir, "piko_frame_${System.nanoTime()}.png")
        val captured = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { continuation ->
                onMpv {
                    val ok = runCatching {
                        val oldSw = runCatching { mpv.getPropertyString("screenshot-sw") }.getOrNull()
                        val oldFormat = runCatching { mpv.getPropertyString("screenshot-format") }.getOrNull()
                        // 原片走软件截图，不带用户着色器；效果预览走 GPU 截图，包含当前调色/美颜。
                        runCatching { mpv.setPropertyString("screenshot-sw", if (includeEffects) "no" else "yes") }
                        runCatching { mpv.setPropertyString("screenshot-format", "png") }
                        try {
                            // video 模式不带字幕与 OSD；screenshot-sw=yes 不带用户着色器，拿到的是原片。
                            mpv.command(arrayOf("no-osd", "screenshot-to-file", file.absolutePath, "video"))
                        } finally {
                            runCatching { mpv.setPropertyString("screenshot-sw", oldSw ?: "no") }
                            runCatching { mpv.setPropertyString("screenshot-format", oldFormat ?: "jpg") }
                        }
                        true
                    }.getOrDefault(false)
                    if (continuation.isActive) continuation.resume(ok)
                }
            }
        } ?: false
        if (!captured) {
            file.delete()
            return null
        }
        return withContext(Dispatchers.IO) {
            // 个别平台截图命令是异步的，文件晚几十毫秒才落盘。
            var waited = 0
            while (file.length() <= 0L && waited < 40) {
                delay(15)
                waited++
            }
            val snapshot = if (file.length() > 0L) frameSnapshotOf(file, maxWidth) else null
            if (snapshot != null) {
                val previous = lastFrameFile
                lastFrameFile = file
                if (previous != null && previous != file) previous.delete()
            } else {
                file.delete()
            }
            snapshot
        }
    }

    /** 只在 mpv-calls 线程上调用。 */
    private fun applyVrRequest(request: VrApplyRequest) {
        if (destroyed || released) return
        val session = vrShaderSession ?: return
        val mode = request.mode
        if (mode.enabled) {
            if (!vrVoRequested) {
                // VR 投影参数走 vo=gpu-next 的 //!PARAM：拖动时只更新 glsl-shader-opts，
                // 不重写文件、不重编译 GLSL。gpu 留在列表里作为兜底，真机不支持 libplacebo 时仍能出画面。
                mpv.setPropertyString("vo", if (vrUniformUnavailable) VIDEO_OUTPUT else VR_VIDEO_OUTPUT)
                setVrPath(null)
                vrVoRequested = true
                vrShaderLoaded = false
                vrTransport = null
                lastShaderOpts = null
            }
            // 已经建立 gpu-next 后，拖动只做一次属性写入；不读属性、不碰文件，也不重复绑定路径。
            if (!request.refreshOutput && vrShaderLoaded && vrTransport == VrTransport.Params) {
                updateShaderOpts()
                return
            }
            if (vrUniformUnavailable && request.refreshOutput && vrObservedVo != VIDEO_OUTPUT) {
                mpv.setPropertyString("vo", VIDEO_OUTPUT)
            }
            val observedVo = vrObservedVo ?: mpv.getPropertyString("current-vo").also { vrObservedVo = it }
            val transport = if (observedVo == "gpu-next" && !vrUniformUnavailable) {
                VrTransport.Params
            } else {
                VrTransport.Texture
            }
            val pass = if (request.refreshOutput || !vrPassInitialized) refreshVrPassSize() else vrPassSize
            val path = if (transport == VrTransport.Params) {
                session.writeParamShader(pass?.first, pass?.second)
            } else {
                session.writeNext(mode, pass?.first, pass?.second)
            } ?: return
            if (!vrShaderLoaded) {
                // 透视投影按窗口的实际宽高比算，画面要铺满窗口；框选填充留下的缩放会叠加在球面上，先清掉。
                // 只在进入 VR 时写一次：拖动视角时每个触摸点都写这五项，每次都触发一次 vo 重新配置
                mpv.setPropertyString("keepaspect", "no")
                mpv.setPropertyDouble("panscan", 0.0)
                mpv.setPropertyDouble("video-zoom", 0.0)
                mpv.setPropertyDouble("video-pan-x", 0.0)
                mpv.setPropertyDouble("video-pan-y", 0.0)
            }
            setVrPath(path)
            vrTransport = transport
            vrShaderLoaded = true
            if (transport == VrTransport.Params) {
                updateShaderOpts(force = true)
            } else {
                lastShaderOpts = null
            }
            logVrOutput(transport, pass)
        } else {
            if (vrShaderLoaded || vrVoRequested) {
                setVrPath(null)
            }
            if (vrVoRequested && !fxVoRequested) mpv.setPropertyString("vo", VIDEO_OUTPUT)
            vrShaderLoaded = false
            vrVoRequested = false
            vrTransport = null
            vrPassSize = null
            vrPassInitialized = false
            lastShaderOpts = null
            vrLoggedOutput = null
            session.clear()
            if (currentAspectRatio == PlayerAspectRatio.RegionCrop) {
                currentCropRegion?.let(::applyRegionCropOnMpv)
            } else {
                mpv.setPropertyString("keepaspect", if (currentAspectRatio == PlayerAspectRatio.Stretch) "no" else "yes")
                mpv.setPropertyDouble("panscan", if (currentAspectRatio == PlayerAspectRatio.Crop) 1.0 else 0.0)
            }
        }
    }

    /**
     * `glsl-shader-opts` 是一整条属性，VR 与效果必须合并后一次写入；两者参数名不重叠。
     * 纹理路径的参数写在着色器文件里，不参与这里。
     */
    private fun updateShaderOpts(force: Boolean = false) {
        val parts = buildList {
            if (vrShaderLoaded && vrTransport == VrTransport.Params) {
                add(
                    MpvVrShader.shaderOptsOf(
                        currentVrMode,
                        vrPath?.let { File(it).nameWithoutExtension },
                    ),
                )
            }
            if (fxShaderLoaded && fxTransport == FxTransport.Params) {
                add(
                    MpvEffectsShader.shaderOptsOf(
                        currentVideoEffects,
                        fxPath?.let { File(it).nameWithoutExtension },
                        fxSplit,
                    ),
                )
            }
        }
        val opts = parts.joinToString(",")
        if (force || opts != lastShaderOpts) {
            mpv.setPropertyString("glsl-shader-opts", opts)
            lastShaderOpts = opts
        }
    }

    /** 只在 mpv-calls 线程上调用。 */
    private fun applyEffectsRequest(request: EffectsApplyRequest) {
        if (destroyed || released) return
        val base = request.effects.effective()
        val split = request.split.coerceIn(0f, 1f)
        val splitActive = split < VideoEffects.SPLIT_OFF - 1e-4f
        fxSplit = split
        if (request.refreshOutput) {
            val gamma = runCatching { mpv.getPropertyString("video-params/gamma") }.getOrNull()
            hdrVideo = gamma == "pq" || gamma == "hlg"
        }
        // HDR 在 MAIN 阶段仍是 PQ/HLG 编码，美颜用肤色窗口 + 中间调兜底做近似处理，
        // 不再整体停用，否则 HDR 片源上用户会看到「美颜完全没反应」。
        val effects = base
        // 分屏时均衡器必须清零，否则左右两侧都会被它影响；基础调色改由着色器执行。
        applyEqualizer(effects, bypass = splitActive)
        applyDeband(effects)
        val session = effectShaderSession
        val wantShader = (effects.needsShader || splitActive) && session?.isAvailable == true
        if (!wantShader) {
            effectsStatus = VideoEffectsStatus.Off
            removeFxShader()
            if (fxVoRequested && !currentVrMode.enabled) {
                if (!vrUniformUnavailable) mpv.setPropertyString("vo", VIDEO_OUTPUT)
                fxVoRequested = false
            }
            if (currentVrMode.enabled) fxVoRequested = false
            return
        }
        // 优先 gpu-next：滑块只更新 uniform。VR 自己管 vo 时不要抢。
        val observedVo = vrObservedVo ?: runCatching { mpv.getPropertyString("current-vo") }.getOrNull()
        // VR 已经把 vo 切到 gpu-next 时，效果也依赖它；标记下来，退出 VR 时不要把 vo 收回 gpu。
        if (currentVrMode.enabled && vrVoRequested && observedVo == "gpu-next") {
            fxVoRequested = true
        }
        if (!vrUniformUnavailable && observedVo != "gpu-next" && !fxVoRequested && !currentVrMode.enabled) {
            mpv.setPropertyString("vo", VR_VIDEO_OUTPUT)
            fxVoRequested = true
            return
        }
        val transport = if (observedVo == "gpu-next" && !vrUniformUnavailable && !fxUniformUnavailable) {
            FxTransport.Params
        } else {
            FxTransport.Texture
        }
        val beauty = effects.beauty.active
        val quality = effects.beauty.quality
        val structureChanged = transport != fxTransport || beauty != fxBeautyLoaded ||
            quality != fxQuality || !fxPassInitialized || request.refreshOutput
        // 纹理路径把参数写在文件里，每次变化都必须重写；参数路径只在结构变化时重写。
        val needsRewrite = structureChanged || transport == FxTransport.Texture
        if (!needsRewrite && fxShaderLoaded) {
            if (transport == FxTransport.Params) updateShaderOpts()
            return
        }
        val pass = refreshFxPassSize(effects)
        val path = session.write(
            effects,
            pass?.first,
            pass?.second,
            transport == FxTransport.Params,
            split,
        ) ?: return
        fxTransport = transport
        fxBeautyLoaded = beauty
        fxQuality = quality
        fxPassInitialized = true
        fxShaderLoaded = true
        setFxPath(path)
        updateShaderOpts(force = true)
        effectsStatus = if (transport == FxTransport.Params) {
            VideoEffectsStatus.Active
        } else {
            VideoEffectsStatus.Fallback
        }
        PikoLog.d(
            "Player",
            "画面效果：${transport.name.lowercase(Locale.ROOT)}，pass=" +
                (pass?.let { "${it.first}x${it.second}" } ?: "source") + "，美颜=$beauty，分屏=$split",
        )
    }

    private fun applyEqualizer(effects: VideoEffects, bypass: Boolean) {
        val scale = if (bypass) 0f else 1f
        mpv.setPropertyDouble("brightness", effects.brightness * 100.0 * scale)
        mpv.setPropertyDouble("contrast", effects.contrast * 100.0 * scale)
        mpv.setPropertyDouble("saturation", effects.saturation * 100.0 * scale)
        mpv.setPropertyDouble("gamma", effects.gamma * 100.0 * scale)
        mpv.setPropertyDouble("hue", effects.hue * 100.0 * scale)
    }

    private fun applyDeband(effects: VideoEffects) {
        mpv.setPropertyString("deband", if (effects.deband) "yes" else "no")
    }

    private fun refreshFxPassSize(effects: VideoEffects): Pair<Int, Int>? {
        val outputWidth = vrSurfaceWidth.takeIf { it > 0 }
            ?: (runCatching { mpv.getPropertyInt("osd-width") }.getOrNull() ?: 0)
        val outputHeight = vrSurfaceHeight.takeIf { it > 0 }
            ?: (runCatching { mpv.getPropertyInt("osd-height") }.getOrNull() ?: 0)
        val sourceWidth = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
        val sourceHeight = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
        // 旋转 90/270 时源宽高轴与显示轴对调，按字面尺寸算 pass 会让宽高比错位；
        // 退回源分辨率跑，着色器里的采样偏移用 texOff 由 mpv 处理旋转。
        val rotate = runCatching { mpv.getPropertyInt("video-params/rotate") }.getOrNull() ?: 0
        if (rotate % 180 != 0) {
            fxPassSize = null
            return null
        }
        val scale = when {
            !effects.beauty.active -> 1.25f
            effects.beauty.quality == BeautyQuality.PowerSaver -> 0.75f
            effects.beauty.quality == BeautyQuality.High -> 1.25f
            effects.beauty.quality == BeautyQuality.Auto && sourceHeight > 1440 -> 0.75f
            else -> 1.0f
        }
        // VR 开着重投影时，效果的输入已经是 VR pass 的输出，不能再按源尺寸放大。
        val maxWidth = vrPassSize?.first?.takeIf { it > 0 } ?: sourceWidth
        val maxHeight = vrPassSize?.second?.takeIf { it > 0 } ?: sourceHeight
        fxPassSize = if (outputWidth <= 0 || outputHeight <= 0) {
            null
        } else {
            val width = ceil(outputWidth * scale).toInt().let { if (maxWidth > 0) minOf(it, maxWidth) else it }
            val height = ceil(outputHeight * scale).toInt().let { if (maxHeight > 0) minOf(it, maxHeight) else it }
            width to height
        }
        return fxPassSize
    }

    /** VR 永远在效果前面；效果路径变化时只动自己，避免反复重载 VR。 */
    private fun setVrPath(next: String?) {
        if (vrPath == next) return
        vrPath = next
        setShaderList(listOfNotNull(next, fxPath))
    }

    private fun setFxPath(next: String?) {
        if (fxPath == next) return
        fxPath = next
        setShaderList(listOfNotNull(vrPath, next))
    }

    /**
     * 一次性替换整个列表：路径不含逗号时用 `set`（原子，不会在 VR 拖动时闪一帧），
     * 含逗号才退回 `clr` + 逐个 `append`，避免 mpv 把路径里的逗号当列表分隔符。
     */
    private fun setShaderList(paths: List<String>) {
        if (paths.isEmpty()) {
            mpv.command(arrayOf("no-osd", "change-list", "glsl-shaders", "clr", ""))
            return
        }
        if (paths.any { ',' in it }) {
            mpv.command(arrayOf("no-osd", "change-list", "glsl-shaders", "clr", ""))
            paths.forEach { mpv.command(arrayOf("no-osd", "change-list", "glsl-shaders", "append", it)) }
        } else {
            mpv.command(arrayOf("no-osd", "change-list", "glsl-shaders", "set", paths.joinToString(",")))
        }
    }

    private fun removeFxShader() {
        if (!fxShaderLoaded && fxPath == null) return
        setFxPath(null)
        fxShaderLoaded = false
        fxTransport = null
        fxBeautyLoaded = false
        fxQuality = null
        fxPassInitialized = false
        lastShaderOpts = null
        updateShaderOpts(force = true)
    }

    private fun logVrOutput(transport: VrTransport, pass: Pair<Int, Int>?) {
        val size = pass?.let { "${it.first}x${it.second}" } ?: "source"
        val key = "$transport:$size"
        if (key == vrLoggedOutput) return
        vrLoggedOutput = key
        val description = if (transport == VrTransport.Params) "gpu-next 参数" else "gpu 纹理"
        PikoLog.d("Player", "VR 输出：$description，pass=$size")
    }

    /**
     * 刷新 VR 着色器 pass 的渲染尺寸：常速取屏幕的 1.25 倍，高倍速收到 1:1（见
     * [MpvVrShader.passScaleFor]），且不超过源分辨率。读不到尺寸时返回 null，退回按源分辨率渲染。
     *
     * `MAINPRESUB` 在放大之前执行，不限尺寸就是 8K 源逐像素跑；限定成可见视野大小后，
     * 8K 片源每帧的着色像素少一个数量级。
     */
    private fun refreshVrPassSize(): Pair<Int, Int>? {
        val outputWidth = vrSurfaceWidth.takeIf { it > 0 } ?: (runCatching { mpv.getPropertyInt("osd-width") }.getOrNull() ?: 0)
        val outputHeight = vrSurfaceHeight.takeIf { it > 0 } ?: (runCatching { mpv.getPropertyInt("osd-height") }.getOrNull() ?: 0)
        val sourceWidth = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
        val sourceHeight = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
        val scale = MpvVrShader.passScaleFor(currentSpeed)
        vrPassInitialized = true
        vrPassSize = if (outputWidth <= 0 || outputHeight <= 0) {
            null
        } else {
            val width = ceil(outputWidth * scale).toInt().let { if (sourceWidth > 0) minOf(it, sourceWidth) else it }
            val height = ceil(outputHeight * scale).toInt().let { if (sourceHeight > 0) minOf(it, sourceHeight) else it }
            width to height
        }
        return vrPassSize
    }

    override fun setVolume(volume: Float) {
        onMpv { mpv.setPropertyDouble("volume", volume.coerceIn(0f, 1f) * 100.0) }
    }

    /** 见 PreviewBackend.setBufferAhead。mpv 的缓存选项改了下一轮读即生效，不必重开文件。 */
    fun setBufferAhead(seconds: Int) {
        bufferAheadSeconds = seconds
        onMpv {
            mpv.setPropertyString("cache-secs", "$seconds")
            if (preview) applyPreviewBufferBudget()
        }
    }

    /**
     * 预览段按码率放宽解复用缓存。低码率仍停在 8 MiB；高码率原画按当前 cache-secs 折算，
     * 最多 48 MiB，避免 8 MiB 只够零点几秒导致持续卡顿。
     */
    private fun applyPreviewBufferBudget() {
        val bytes = PlaybackBuffering.previewForwardBytes(mediaBytesPerSecond, bufferAheadSeconds) ?: return
        mpv.setPropertyString("demuxer-max-bytes", "$bytes")
        mpv.setPropertyString("demuxer-max-back-bytes", "${PlaybackBuffering.previewBackBytes(bytes)}")
    }

    /**
     * 按这一档的平均字节速率给解复用缓存定预算：目标为 [BUFFER_SECONDS] 秒的量，
     * 低码率不低于 48 MiB，64 位设备最多 128 MiB，32 位设备封在 64 MiB。
     * 码率未知（本地文件、探测不到时长）时维持构造函数里的默认值。
     */
    override fun tuneBuffering(mediaBytesPerSecond: Long?) {
        val rate = mediaBytesPerSecond?.takeIf { it > 0L } ?: return
        this.mediaBytesPerSecond = rate
        if (preview) {
            onMpv { applyPreviewBufferBudget() }
            PikoLog.d(
                "Player",
                "预览缓冲预算 ${PlaybackBuffering.previewForwardBytes(rate, bufferAheadSeconds)?.div(MIB) ?: 0} MiB" +
                    "（估算码率 ${rate / 1024} KB/s，cache ${bufferAheadSeconds}s）",
            )
            return
        }
        val ceiling = if (android.os.Process.is64Bit()) MAX_BUFFER_BYTES_64 else MAX_BUFFER_BYTES_32
        val bytes = (rate * BUFFER_SECONDS).coerceIn(MIN_BUFFER_BYTES, ceiling)
        onMpv {
            mpv.setPropertyString("demuxer-max-bytes", "$bytes")
            mpv.setPropertyString("demuxer-max-back-bytes", "${(bytes / 4).coerceAtLeast(MIN_BACK_BUFFER_BYTES)}")
        }
        PikoLog.d("Player", "缓冲预算 ${bytes / MIB} MiB（估算码率 ${rate / 1024} KB/s）")
    }

    fun bufferReport(): String? =
        if (released) null else "cache-secs=${mpv.getPropertyString("cache-secs")}，缓存 ${mpv.getPropertyString("demuxer-cache-duration")} 秒"

    override fun preferCompatibleDecoding() {
        if (!hardwareDecoding || currentDecodeMode != VideoDecodeMode.Auto) return
        currentDecodeMode = VideoDecodeMode.Compatible
        PikoLog.i("Player", "改用兼容硬解 mediacodec-copy，重新打开当前文件后生效")
    }

    override val decodeMode: VideoDecodeMode get() = currentDecodeMode

    override val decodeModeOptions: List<VideoDecodeMode> =
        if (preview) emptyList() else VideoDecodeMode.entries

    override fun setDecodeMode(mode: VideoDecodeMode) {
        if (preview || currentDecodeMode == mode) return
        currentDecodeMode = mode
        PikoLog.i("Player", "解码方式改为 $mode，重新打开当前文件后生效")
    }

    private fun hwdecOptionOf(mode: VideoDecodeMode): String = when (mode) {
        // 逐文件选项按逗号分隔，值里不能再带逗号；Auto 只点零拷贝，解不了时 mpv 自己退软解
        VideoDecodeMode.Auto -> "mediacodec"
        VideoDecodeMode.Compatible -> "mediacodec-copy"
        VideoDecodeMode.Software -> "no"
    }

    private fun hwdecPropertyOf(mode: VideoDecodeMode): String =
        if (mode == VideoDecodeMode.Auto) "mediacodec,mediacodec-copy" else hwdecOptionOf(mode)

    override fun selectAudioTrack(id: String) {
        onMpv { mpv.setPropertyString("aid", id) }
    }

    override fun selectSubtitleTrack(id: String?) {
        onMpv { mpv.setPropertyString("sid", id ?: "no") }
    }

    override val canAddSubtitle: Boolean get() = !preview

    override fun addSubtitle(subtitle: ExternalSubtitle) {
        if (released || preview) return
        // 文件还没加载好时 sub-add 会挂到上一个文件上或直接失败，排进 FILE_LOADED 时的那一批
        if (!fileLoaded) {
            pendingSubtitles = pendingSubtitles + subtitle
            return
        }
        onMpv { mpv.command(mpvSubtitleSelectCommand(subtitle)) }
    }

    override val supportsRotation: Boolean = true

    // video-rotate 会加进 video-params/rotate，画面比例经那里的观察自动换过来，这里不必另算
    override fun setRotation(degrees: Int) {
        onMpv { mpv.setPropertyString("video-rotate", "$degrees") }
    }

    private fun refreshTracks() {
        if (released) return
        val snapshot = readMpvTracks { mpv.getPropertyString(it) }
        audioTracks = snapshot.audio
        subtitleTracks = snapshot.subtitles
        selectedAudioTrackId = snapshot.selectedAudioId
        selectedSubtitleTrackId = snapshot.selectedSubtitleId
    }

    private fun attachPendingSubtitles() {
        val subtitles = pendingSubtitles
        pendingSubtitles = emptyList()
        if (subtitles.isEmpty() || released) return
        val hasSelected = readMpvTracks { mpv.getPropertyString(it) }.selectedSubtitleId != null
        mpvSubtitleAddCommands(subtitles, hasSelected).forEach { mpv.command(it) }
    }

    fun attachSurface(surface: Surface, initialWidth: Int = 0, initialHeight: Int = 0) {
        if (released) return
        attachedSurface = surface
        vrSurfaceWidth = initialWidth
        vrSurfaceHeight = initialHeight
        val restoreVideoOutput = videoOutputDisabled
        surfaceAttached = true
        videoOutputDisabled = false
        surfaceGeneration += 1
        onMpv {
            mpv.attachSurface(surface)
            if (initialWidth > 0 && initialHeight > 0) {
                mpv.setPropertyString("android-surface-size", "${initialWidth}x$initialHeight")
            }
            mpv.setOptionString("force-window", "yes")
            if (restoreVideoOutput && !headless) {
                val targetVo = when {
                    fxVoRequested && !vrUniformUnavailable -> VR_VIDEO_OUTPUT
                    !currentVrMode.enabled || vrUniformUnavailable -> VIDEO_OUTPUT
                    else -> VR_VIDEO_OUTPUT
                }
                mpv.setPropertyString("vo", targetVo)
                mpv.setPropertyString("hwdec", hwdecPropertyOf(currentDecodeMode))
                val targetVid = vidBeforeDetach.ifBlank { "auto" }
                mpv.setPropertyString("vid", targetVid)
                needsPausedRedrawOnResize = true
            }
            if (currentVrMode.enabled) vrApplyQueue.submit(currentVrMode, refreshOutput = true)
            if (currentVideoEffects.effective().needsShader || effectsApplyQueue.split < VideoEffects.SPLIT_OFF - 1e-4f) {
                effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
            }
        }
        pendingLoad?.let {
            pendingLoad = null
            issueLoad(it)
        }
    }

    fun setSurfaceSize(width: Int, height: Int) {
        if (released || !surfaceAttached) return
        val sizeChanged = vrSurfaceWidth != width || vrSurfaceHeight != height
        vrSurfaceWidth = width
        vrSurfaceHeight = height
        onMpv {
            mpv.setPropertyString("android-surface-size", "${width}x$height")
            if (currentVrMode.enabled && sizeChanged) {
                vrApplyQueue.submit(currentVrMode, refreshOutput = true)
            }
            if (sizeChanged && (currentVideoEffects.effective().needsShader ||
                    effectsApplyQueue.split < VideoEffects.SPLIT_OFF - 1e-4f)) {
                effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
            }
            if (needsPausedRedrawOnResize) {
                needsPausedRedrawOnResize = false
                // 切后台时 ON_STOP 会把播放器暂停，新建的 Surface 尚未收到任何渲染帧；尺寸设好后主动原位重绘一帧，消除切回黑屏
                if (fileLoaded && mpv.getPropertyBoolean("pause") == true) {
                    mpv.command(arrayOf("seek", "0", "relative+exact"))
                }
            }
        }
    }

    /** 在 [setSurfaceSize] 之后调用：等 mpv 按新尺寸交出一帧，再在主线程调用 [onShown]。见 [SurfaceRedrawGate]。 */
    fun awaitFrameAtNewSize(onShown: () -> Unit) {
        if (released || !surfaceAttached || !fileLoaded) {
            onShown()
            return
        }
        redrawGate.await(onShown)
    }

    // 排在 setSurfaceSize 投递的设置之后：执行到这里时 vo 已经换成新尺寸，起点从这里取。
    // 重设时状态没变就不动，免得慢帧率的片子永远数不满，或暂停时 seek 未完又发一次
    private fun armRedrawGate(waiter: SurfaceRedrawGate.Waiter): Unit = onMpv {
        if (!fileLoaded) {
            redrawGate.releaseAll()
            return@onMpv
        }
        val paused = mpv.getPropertyBoolean("pause") == true
        if (paused && !waiter.awaitingRestart) {
            waiter.awaitRestart()
            mpv.command(arrayOf("script-message", REDRAW_MARKER))
            mpv.command(arrayOf("seek", "0", "relative+exact"))
        } else if (!paused && !waiter.awaitingFrames) {
            waiter.awaitFrames(mpv.getPropertyDouble("time-pos"), voDropCount())
        }
    }

    // 属性在没有视频输出时不可用，当作没有丢帧
    private fun voDropCount(): Long = runCatching { mpv.getPropertyInt("frame-drop-count") }.getOrNull()?.toLong() ?: 0L

    /**
     * 让 mpv 放开画面。[afterDetached] 为 null 时等它做完才返回：SurfaceView 的销毁回调一返回画面就没了，
     * vo 还握着它就会崩。给了 [afterDetached] 就在 mpv 线程上放手之后调它，这里立即返回：
     * TextureView 可以先不释放，由调用方在回调里释放。
     */
    fun detachSurface(surface: Surface, afterDetached: (() -> Unit)? = null) {
        // 转屏或预览复用时，新 Surface 可能先挂上，旧视图随后才销毁。旧回调不能解绑新画面。
        if (attachedSurface !== surface) {
            if (afterDetached != null) calls.execute { afterDetached() }
            return
        }
        attachedSurface = null
        redrawGate.releaseAll()
        if (!surfaceAttached) {
            afterDetached?.invoke()
            return
        }
        surfaceAttached = false
        videoOutputDisabled = true
        val detach = Runnable {
            if (!destroyed) {
                needsPausedRedrawOnResize = false
                val currentVid = mpv.getPropertyString("vid")?.takeIf { it.isNotBlank() && it != "no" }
                if (currentVid != null) {
                    vidBeforeDetach = currentVid
                }
                // 先关闭视频轨让 MediaCodec 在 Surface 释放前干净停机，避免 Both surface and native_window are NULL 导致解码器卡死黑屏
                mpv.setPropertyString("vid", "no")
                mpv.setPropertyString("vo", "null")
                mpv.setOptionString("force-window", "no")
                mpv.detachSurface()
            }
            afterDetached?.invoke()
        }
        if (afterDetached == null) calls.submit(detach).get() else calls.execute(detach)
    }

    /**
     * mpv 的写调用都在这条线程上按投递的先后执行，界面线程投递了就走。mpv 的属性读写要拿内核的锁，
     * 那个播放器正忙（开文件、拆建视频输出）时要等：手机上信息流快翻时，一次挂上或摘下画面在主线程上等
     * 80 到 300 毫秒，开文件、播放、改缓冲各几十毫秒，一翻页界面线程就被堵三四百毫秒（2026-09-28）。
     * 空闲一会儿线程自己退出，不必随播放器关掉。
     */
    private val calls = ThreadPoolExecutor(0, 1, CALL_THREAD_IDLE_SECONDS, TimeUnit.SECONDS, LinkedBlockingQueue()) { task ->
        Thread(task, "mpv-calls").apply { isDaemon = true }
    }

    // 只在 mpv 线程上读写：销毁之后排着的调用不再碰 mpv
    private var destroyed = false

    private fun onMpv(block: () -> Unit) {
        if (released) return
        calls.execute { if (!destroyed) block() }
    }

    /**
     * 销毁 mpv。mpv_terminate_destroy 会等播放线程退出，读网络时可能要一会儿，
     * 所以放到后台线程，不堵主线程。
     */
    fun release() {
        redrawGate.releaseAll()
        if (released) return
        released = true
        mpv.removeObserver(this)
        mpv.removeLogObserver(this)
        // 排在已投递的调用之后：它们还要用这个句柄
        calls.execute {
            try {
                destroyed = true
                mpv.destroy()
                vrShaderSession?.clear()
                effectShaderSession?.clear()
            } finally {
                destroyCompleted.complete(Unit)
            }
        }
    }

    /** 直接读 mpv 属性。播放冒烟用它确认解码出的画面尺寸、音轨与当前 vo。 */
    fun readStringProperty(name: String): String? = if (released) null else mpv.getPropertyString(name)

    fun readIntProperty(name: String): Int? = if (released) null else mpv.getPropertyInt(name)

    // 属性在当前文件上不存在时（例如没有音轨）当作读不到，不让面板因一项读失败整个出错
    override fun mpvProperty(name: String): String? = when (name) {
        CACHE_STALLS_PROPERTY -> cacheStallCount.toString()
        else -> runCatching { readStringProperty(name) }.getOrNull()
    }

    private fun issueLoad(command: Array<String>) {
        supersededLoads = issuedLoads
        issuedLoads += 1
        readySent = false
        lastErrorLog = null
        isLoadingFile = true
        val hasSurfaceNow = surfaceAttached || headless
        onMpv {
            vidBeforeDetach = "auto"
            needsPausedRedrawOnResize = false
            if (hasSurfaceNow && !videoOutputDisabled) {
                val curVid = mpv.getPropertyString("vid")
                if (curVid == "no") mpv.setPropertyString("vid", "auto")
            }
            mpv.command(command)
        }
    }

    override fun eventProperty(property: String) {
        // 属性暂不可用（空闲、换片途中）
        when (property) {
            "duration" -> durationMillis = 0L
            "demuxer-cache-time" -> bufferedPositionMillis = 0L
            "video-params/aspect" -> {
                rawAspect = null
                videoAspect = null
            }
        }
    }

    override fun eventProperty(property: String, value: Long) {
        when (property) {
            "video-params/rotate" -> {
                rotateDegrees = value
                updateVideoAspect()
            }
            "track-list/count" -> refreshTracks()
        }
    }

    override fun eventProperty(property: String, value: Double) {
        when (property) {
            "time-pos" -> {
                redrawGate.positionChanged(value)
                val millis = (value * 1000).toLong().coerceAtLeast(0L)
                // time-pos 每帧都报，控件只需要四分之一秒的精度，省掉多余的重组
                if (abs(millis - positionMillis) >= POSITION_GRANULARITY_MILLIS) positionMillis = millis
            }

            "duration" -> durationMillis = (value * 1000).toLong().coerceAtLeast(0L)
            "demuxer-cache-time" -> {
                val millis = (value * 1000).toLong().coerceAtLeast(0L)
                if (millis == 0L || abs(millis - bufferedPositionMillis) >= POSITION_GRANULARITY_MILLIS) {
                    bufferedPositionMillis = millis
                }
            }
            "speed" -> {
                val previousScale = MpvVrShader.passScaleFor(currentSpeed)
                currentSpeed = value.toFloat()
                // pass 尺寸写在着色器文件的 //!WIDTH/HEIGHT 里，跨过高倍速阈值必须重写一次；
                // 只在阈值两侧切换，1.25x → 1.5x 这类同侧的改动不会重编译着色器
                if (currentVrMode.enabled && MpvVrShader.passScaleFor(currentSpeed) != previousScale) {
                    vrApplyQueue.submit(currentVrMode, refreshOutput = true)
                    if (currentVideoEffects.effective().needsShader) {
                        effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
                    }
                }
            }
            "volume" -> currentVolume = (value / 100).toFloat().coerceIn(0f, 1f)
            "video-params/aspect" -> {
                rawAspect = value
                updateVideoAspect()
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        when (property) {
            "pause" -> isPlaying = !value
            "paused-for-cache" -> {
                if (value && !isPausedForCache) cacheStallCount += 1
                isPausedForCache = value
            }
            "eof-reached" -> if (value) _events.tryEmit(PlaybackBackendEvent.Ended)
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (property == "aid" || property == "sid") refreshTracks()
        else if (property == "hwdec-current" && fileLoaded) logDecoderState("hwdec-change")
        else if (property == "video-params/gamma") {
            val hdr = value == "pq" || value == "hlg"
            if (hdr != hdrVideo) {
                hdrVideo = hdr
                effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
            }
        }
        else if (property == "current-vo") {
            vrObservedVo = value
            if (currentVrMode.enabled && !released && !destroyed) {
                vrApplyQueue.submit(currentVrMode, refreshOutput = true)
            }
            if (currentVideoEffects.effective().needsShader && !released && !destroyed) {
                effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
            }
        }
    }

    private fun logDecoderState(trigger: String) {
        if (released || destroyed) return
        val hwdec = mpv.getPropertyString("hwdec-current").orEmpty().ifEmpty { "no" }
        val vo = mpv.getPropertyString("current-vo").orEmpty()
        val codec = mpv.getPropertyString("video-codec").orEmpty()
        val w = runCatching { mpv.getPropertyInt("video-params/w") }.getOrNull() ?: 0
        val h = runCatching { mpv.getPropertyInt("video-params/h") }.getOrNull() ?: 0
        val key = "$issuedLoads|$surfaceGeneration|$hwdec|$vo|$codec|${w}x$h"
        if (key == lastLoggedDecoderKey) return
        lastLoggedDecoderKey = key
        if (!loggedAudioOutput) {
            loggedAudioOutput = true
            PikoLog.d("Player", "mpv 音频输出：${mpv.getPropertyString("current-ao")}，硬解：$hwdec")
        }
        val summary = "mpv 解码状态（preview=$preview, load=#$issuedLoads, surface=#$surfaceGeneration, $trigger）：" +
            "codec=${codec.ifEmpty { "unknown" }}, ${w}x$h, vo=${vo.ifEmpty { "none" }}, 硬解：$hwdec"
        if (currentDecodeMode != VideoDecodeMode.Software && !headless && (hwdec == "no" || hwdec == "none") && codec.isNotEmpty()) {
            PikoLog.w("Player", summary)
        } else {
            PikoLog.d("Player", summary)
        }
    }

    override fun event(eventId: Int) {
        redrawGate.eventReceived(eventId)
        when (eventId) {
            MpvEvent.MPV_EVENT_START_FILE -> isLoadingFile = true
            MpvEvent.MPV_EVENT_FILE_LOADED -> {
                fileLoaded = true
                attachPendingSubtitles()
                if (currentVrMode.enabled) vrApplyQueue.submit(currentVrMode, refreshOutput = true)
                effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
            }
            MpvEvent.MPV_EVENT_SEEK -> isSeeking = true
            MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                isLoadingFile = false
                isSeeking = false
                if (!readySent) {
                    readySent = true
                    _events.tryEmit(PlaybackBackendEvent.Ready)
                }
                if (fileLoaded) logDecoderState("restart")
            }

            MpvEvent.MPV_EVENT_END_FILE -> {
                receivedEnds += 1
                if (receivedEnds > supersededLoads) {
                    isLoadingFile = false
                    isSeeking = false
                    _events.tryEmit(PlaybackBackendEvent.Error(lastErrorLog))
                }
            }
        }
    }

    override fun logMessage(prefix: String, level: Int, text: String) {
        // 回调里是 v 级别的全量日志，只留错误作为失败原因
        if (level <= MPV_LOG_LEVEL_ERROR) lastErrorLog = "$prefix: ${text.trim()}"
        if (level <= MPV_LOG_LEVEL_ERROR && !released && currentVrMode.enabled && !vrUniformUnavailable &&
            vrObservedVo == "gpu-next" && isVrShaderFailure(prefix, text)
        ) {
            // 每个播放器实例只回退一次，避免参数着色器持续失败时在两个 VO 之间来回切
            vrUniformUnavailable = true
            PikoLog.w("Player", "VR 参数着色器不可用，回退 gpu 纹理路径（$prefix）")
            vrApplyQueue.submit(currentVrMode, refreshOutput = true)
        }
        if (level <= MPV_LOG_LEVEL_ERROR && !released && fxShaderLoaded && !fxUniformUnavailable &&
            fxTransport == FxTransport.Params && isFxParamFailure(prefix, text)
        ) {
            fxUniformUnavailable = true
            PikoLog.w("Player", "画面效果参数着色器不可用，回退纹理路径（$prefix）")
            effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
        }
        if (level <= MPV_LOG_LEVEL_ERROR && !released && isFxShaderFailure(prefix, text)) {
            PikoLog.e("Player", "画面效果着色器失败，已移除（$prefix）：${text.trim()}")
            effectsStatus = VideoEffectsStatus.Failed
            onMpv { removeFxShader() }
        }
        // 警告以上进应用日志。坏流会逐包刷同几句，最近记过的不再记，免得挤掉日志里别的内容。
        // 只比上一句不够：从切片开头解到第一个关键帧前，HEVC 解码器每个包交替报「PPS id out of range」
        // 与「Skipping invalid undecodable NALU」，一段就是几百行
        if (level <= MPV_LOG_LEVEL_WARN) {
            val line = "$prefix: ${text.trim()}"
            if (recentMpvLines.add(line)) {
                if (recentMpvLines.size > RECENT_MPV_LINES) recentMpvLines.remove(recentMpvLines.first())
                PikoLog.log(if (level <= MPV_LOG_LEVEL_ERROR) LogLevel.ERROR else LogLevel.WARN, "mpv", line, null)
            }
        }
    }

    private fun isVrShaderFailure(prefix: String, text: String): Boolean {
        val source = prefix.lowercase(Locale.ROOT)
        val message = text.lowercase(Locale.ROOT)
        val failed = listOf("fail", "error", "invalid", "missing", "unrecognized").any(message::contains)
        if (!failed) return false
        val parameterFailure = "piko_" in message || "//!param" in message ||
            "variable type" in message || "variable data" in message || "initial parameter" in message
        if (parameterFailure) return true
        return ("shader" in message || "hook" in message) &&
            ("gpu-next" in source || "libplacebo" in source)
    }

    private fun isFxParamFailure(prefix: String, text: String): Boolean {
        val message = text.lowercase(Locale.ROOT)
        val failed = listOf("fail", "error", "invalid", "missing", "unrecognized").any(message::contains)
        if (!failed) return false
        return "piko_temperature" in message || "piko_beauty" in message || "//!param" in message
    }

    private fun isFxShaderFailure(prefix: String, text: String): Boolean {
        if (isFxParamFailure(prefix, text)) return false
        val source = prefix.lowercase(Locale.ROOT)
        val message = text.lowercase(Locale.ROOT)
        val failed = listOf("fail", "error", "invalid", "missing", "unrecognized").any(message::contains)
        if (!failed) return false
        return "piko_fx" in source || "piko_fx" in message ||
            "piko_skin_mask" in message || "piko_scale" in message
    }

    // 只在 mpv 的日志线程上读写。按加入先后排，满了挤掉最早的
    private val recentMpvLines = LinkedHashSet<String>()

    private fun updateVideoAspect() {
        val aspect = rawAspect?.takeIf { it > 0.0 } ?: return
        videoAspect = if (rotateDegrees % 180L == 0L) aspect.toFloat() else (1.0 / aspect).toFloat()
        if (currentAspectRatio == PlayerAspectRatio.RegionCrop) {
            setAspectRatio(PlayerAspectRatio.RegionCrop)
        }
    }

    private fun cleanupFrameFiles(dir: File) {
        runCatching {
            val cutoff = System.currentTimeMillis() - FRAME_FILE_MAX_AGE_MILLIS
            dir.listFiles { file ->
                file.isFile && file.name.startsWith(FRAME_FILE_PREFIX) && file.lastModified() < cutoff
            }?.forEach { it.delete() }
        }
    }

    /** 在 IO 线程上把截图解成小样本并计算亮度直方图；保留 PNG 文件供 Coil 直接加载。 */
    private fun frameSnapshotOf(file: File, maxWidth: Int): PlayerFrameSnapshot? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val targetWidth = maxWidth.coerceAtLeast(96)
        var sample = 1
        while (bounds.outWidth / sample > targetWidth * 2) sample *= 2
        val bitmap = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        return try {
            val stepX = maxOf(1, bitmap.width / FRAME_SAMPLE_SIDE)
            val stepY = maxOf(1, bitmap.height / FRAME_SAMPLE_SIDE)
            val values = ArrayList<Float>((bitmap.width / stepX + 1) * (bitmap.height / stepY + 1))
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    val pixel = bitmap.getPixel(x, y)
                    values.add(
                        0.2126f * (Color.red(pixel) / 255f) +
                            0.7152f * (Color.green(pixel) / 255f) +
                            0.0722f * (Color.blue(pixel) / 255f),
                    )
                    x += stepX
                }
                y += stepY
            }
            val stats = FrameLumaStats.fromLuma(values.toFloatArray()) ?: return null
            PlayerFrameSnapshot(imageUri = file.absolutePath, stats = stats)
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val VIDEO_OUTPUT = "gpu"
        /** 进入 VR 时优先 gpu-next；没有 libplacebo 的设备自动回落 gpu。 */
        const val VR_VIDEO_OUTPUT = "gpu-next,gpu"

        // SurfaceRedrawGate 的顺序标记。事件只带编号不带内容，没有加载脚本，收到的 client-message 只会是它
        const val REDRAW_MARKER = "piko-redraw"

        const val MIB = 1024 * 1024

        // 播放详情面板的自定义属性：缓冲停等次数，由 paused-for-cache 计数而来
        const val CACHE_STALLS_PROPERTY = "piko-cache-stalls"
        const val BUFFER_SECONDS = 25L
        const val MIN_BUFFER_BYTES = 48L * MIB
        const val MIN_BACK_BUFFER_BYTES = 16L * MIB
        const val MAX_BUFFER_BYTES_64 = 128L * MIB
        const val MAX_BUFFER_BYTES_32 = 64L * MIB
        const val PREVIEW_CACHE_SECONDS = 8
        const val CALL_THREAD_IDLE_SECONDS = 5L
        const val PREVIEW_PROBE_BYTES = 1024 * 1024
        const val PREVIEW_ANALYZE_SECONDS = 1
        const val POSITION_GRANULARITY_MILLIS = 250L
        // mpv_log_level 的 MPV_LOG_LEVEL_ERROR。1.0.0 的构件没带 MpvLogLevel 常量类
        const val MPV_LOG_LEVEL_ERROR = 20
        const val MPV_LOG_LEVEL_WARN = 30

        // 够盖住一组交替刷的句子，又不至于把隔了很久再出现的同一个问题也吞掉
        const val RECENT_MPV_LINES = 16
        const val FRAME_FILE_PREFIX = "piko_frame_"
        const val FRAME_FILE_MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L
        const val FRAME_SAMPLE_SIDE = 96
    }
}

/**
 * mpv 的配置目录。
 *
 * libass 用 fontconfig 找字体，而预编译包里 fontconfig 的默认配置路径指向构建机，
 * 在设备上不存在，结果是一个字体也找不到、字幕整片空白。mpv 会把 config-dir 下的
 * fonts.conf 交给 libass，这里写一份指向系统字体目录的配置，中文靠系统自带的
 * Noto Sans CJK 覆盖，不必在 APK 里再塞一套几十 MB 的字体。
 */
internal object MpvConfig {
    fun prepare(context: Context): File {
        val dir = File(context.filesDir, "mpv").apply { mkdirs() }
        val cacheDir = File(context.cacheDir, "fontconfig").apply { mkdirs() }
        val fontsConf = File(dir, "fonts.conf")
        val content = fontsConfig(cacheDir)
        if (!fontsConf.exists() || fontsConf.readText() != content) fontsConf.writeText(content)
        return dir
    }

    private fun fontsConfig(cacheDir: File) = """
        <?xml version="1.0"?>
        <!DOCTYPE fontconfig SYSTEM "fonts.dtd">
        <fontconfig>
          <dir>/system/fonts</dir>
          <dir>/product/fonts</dir>
          <cachedir>${cacheDir.absolutePath}</cachedir>
          <alias>
            <family>sans-serif</family>
            <prefer>
              <family>Roboto</family>
              <family>Noto Sans CJK SC</family>
              <family>Noto Sans SC</family>
              <family>Droid Sans Fallback</family>
            </prefer>
          </alias>
        </fontconfig>
    """.trimIndent()
}
