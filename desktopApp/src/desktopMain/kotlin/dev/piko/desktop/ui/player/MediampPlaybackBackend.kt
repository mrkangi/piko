package dev.piko.desktop.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.piko.desktop.LinuxDesktop
import dev.piko.desktop.isLinux
import dev.piko.desktop.isMacOs
import dev.piko.shared.log.PikoLog
import dev.piko.shared.PikoHome
import dev.piko.shared.media.player.BeautyQuality
import dev.piko.shared.media.player.EffectsApplyQueue
import dev.piko.shared.media.player.EffectsApplyRequest
import dev.piko.shared.media.player.ExternalSubtitle
import dev.piko.shared.media.player.FrameLumaStats
import dev.piko.shared.media.player.MPV_SUBTITLE_LANGUAGES
import dev.piko.shared.media.player.MediaTrack
import dev.piko.shared.media.player.MpvEffectsShader
import dev.piko.shared.media.player.MpvEffectsShaderSession
import dev.piko.shared.media.player.MpvTrackSnapshot
import dev.piko.shared.media.player.MpvVrShaderSession
import dev.piko.shared.media.player.PlaybackBackend
import dev.piko.shared.media.player.PlaybackBackendEvent
import dev.piko.shared.media.player.PlaybackBuffering
import dev.piko.shared.media.player.PlaybackTarget
import dev.piko.shared.media.player.PlayerAspectRatio
import dev.piko.shared.media.player.PlayerFrameSnapshot
import dev.piko.shared.media.player.VideoCropRegion
import dev.piko.shared.media.player.VideoEffects
import dev.piko.shared.media.player.VideoEffectsStatus
import dev.piko.shared.media.player.VrModeState
import kotlin.math.ln
import dev.piko.shared.media.player.mpvSubtitleAddCommands
import dev.piko.shared.media.player.mpvSubtitleSelectCommand
import dev.piko.shared.media.player.readMpvTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.PlaybackEvent
import org.openani.mediamp.features.AspectRatioMode
import org.openani.mediamp.features.AudioLevelController
import org.openani.mediamp.features.Buffering
import org.openani.mediamp.features.MediaMetadata
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.VideoAspectRatio
import org.openani.mediamp.isLoadingOrBuffering
import org.openani.mediamp.isMediaLoaded
import org.openani.mediamp.metadata.AudioTrack
import org.openani.mediamp.metadata.SubtitleTrack
import org.openani.mediamp.mpv.JvmMpvMediampPlayer
import org.openani.mediamp.mpv.MPVHandle
import org.openani.mediamp.source.UriMediaData
import java.io.File
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import javax.imageio.ImageIO
import kotlin.coroutines.resume

/**
 * MediaMP（mpv 后端）到共用播放接口的转接。
 *
 * 能力按后端注册，取不到的特性在这里降级：倍速取不到就报 supportsSpeed = false，
 * 画面比例与音量取不到就报 null，控件据此隐藏入口。
 */
internal class MediampPlaybackBackend(
    val player: MediampPlayer,
    private val scope: CoroutineScope,
    private val preview: Boolean = false,
    // 见 VideoPreviewSupport.rememberPreviewBackend
    private val keyframeStart: Boolean = false,
    /** 设置里的「硬件解码」，见 PikoUserPreferences.hardwareDecodingFlow。 */
    hardwareDecoding: Boolean = true,
    /** 设置里的「兼容硬解」：帧拷回内存，见 PikoUserPreferences.compatibleHardwareDecodingFlow。 */
    compatibleHardwareDecoding: Boolean = false,
) : PlaybackBackend {
    private val bufferingFeature = player.features[Buffering.Key]
    private val speedFeature = player.features[PlaybackSpeed.Key]
    private val aspectRatioFeature = player.features[VideoAspectRatio.Key]
    private val audioFeature = player.features[AudioLevelController.Key]
    private val metadataFeature = player.features[MediaMetadata.Key]
    private val mpv: MPVHandle? = mpvHandleOf(player)

    // 着色器放在缓存目录，与日志、图片缓存同一层。写不进去就不给 VR 入口
    private val vrShaderSession: MpvVrShaderSession? =
        if (preview) null else MpvVrShaderSession(PikoHome.root.resolve("cache/mpv").toFile())
    override val supportsVrMode: Boolean get() = mpv != null && vrShaderSession?.isAvailable == true
    private var currentVrMode by mutableStateOf(VrModeState())
    override val vrMode: VrModeState get() = currentVrMode
    private var vrShaderLoaded = false
    private var vrPath: String? = null

    private val effectShaderSession: MpvEffectsShaderSession? =
        if (preview || mpv == null) null else MpvEffectsShaderSession(PikoHome.root.resolve("cache/mpv").toFile())
    override val supportsVideoEffects: Boolean get() = !preview && mpv != null
    private var currentVideoEffects by mutableStateOf(VideoEffects())
    override val videoEffects: VideoEffects get() = currentVideoEffects
    private var effectsStatus by mutableStateOf(VideoEffectsStatus.Off)
    override val videoEffectsStatus: VideoEffectsStatus get() = effectsStatus

    // 效果的 mpv 命令与文件写入放在单线程上，避免拖滑块时堵住 Compose 主线程。
    private val effectCalls = ThreadPoolExecutor(
        0,
        1,
        EFFECT_CALL_IDLE_SECONDS,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(),
    ) { task -> Thread(task, "mpv-effects").apply { isDaemon = true } }
    private val effectsApplyQueue = EffectsApplyQueue(
        execute = { task -> effectCalls.execute(task) },
        stopped = { closing },
        apply = ::applyEffectsRequest,
    )
    private var fxShaderLoaded = false
    private var fxPath: String? = null
    private var fxPassInitialized = false
    private var fxBeautyLoaded = false
    private var fxQuality: BeautyQuality? = null
    private var fxPassSize: Pair<Int, Int>? = null
    @Volatile private var hdrVideo = false
    private val shaderChainLock = Any()

    // 预览播放器按实测码率调整解复用缓存，见 PlaybackBuffering
    @Volatile private var mediaBytesPerSecond: Long? = null
    @Volatile private var bufferAheadSeconds: Int = if (preview) PREVIEW_CACHE_SECONDS else 0

    override var positionMillis by mutableLongStateOf(0L)
        private set
    override var durationMillis by mutableLongStateOf(0L)
        private set
    override var bufferedPositionMillis by mutableLongStateOf(0L)
        private set
    override var isPlaying by mutableStateOf(false)
        private set
    private var playerBuffering by mutableStateOf(false)
    private var manualSeeking by mutableStateOf(false)
    private var manualSeekGen = 0
    override val isBuffering: Boolean get() = playerBuffering || manualSeeking

    // 不能写成 private set 的属性：生成的 setter 与接口的 setSpeed/setAspectRatio 签名相撞
    private var currentSpeed by mutableFloatStateOf(speedFeature?.value ?: 1f)
    override val speed: Float get() = currentSpeed
    override val supportsSpeed: Boolean = speedFeature != null
    private var currentAspectRatio by mutableStateOf(
        aspectRatioFeature?.mode?.value?.toShared(),
    )
    override val aspectRatio: PlayerAspectRatio? get() = currentAspectRatio
    private var currentCropRegion by mutableStateOf<VideoCropRegion?>(null)
    override val cropRegion: VideoCropRegion? get() = currentCropRegion
    override var videoAspect by mutableStateOf<Float?>(null)
        private set

    // MediaMP 的音量以 1 为 mpv 的 100，上限是 2；共用接口不放大，只用到 1
    private var currentVolume by mutableStateOf(audioFeature?.volume?.value?.coerceIn(0f, 1f))
    override val volume: Float? get() = currentVolume

    override var audioTracks by mutableStateOf<List<MediaTrack>>(emptyList())
        private set
    override var subtitleTracks by mutableStateOf<List<MediaTrack>>(emptyList())
        private set
    override var selectedAudioTrackId by mutableStateOf<String?>(null)
        private set
    override var selectedSubtitleTrackId by mutableStateOf<String?>(null)
        private set

    // 当前文件的外挂字幕，Ready 之后再挂：MediaMP 打开文件时不看 MediaExtraFiles
    private var pendingSubtitles: List<ExternalSubtitle> = emptyList()

    // MediaMP 读到的轨道，只在取不到 mpv 句柄时用来兜底
    private var audioCandidates: List<AudioTrack> = emptyList()
    private var subtitleCandidates: List<SubtitleTrack> = emptyList()

    private val _events = MutableSharedFlow<PlaybackBackendEvent>(extraBufferCapacity = 16)
    override val events: Flow<PlaybackBackendEvent> = _events.asSharedFlow()

    @Volatile
    private var closing = false

    fun markClosing() {
        closing = true
        awaitingReady = false
        manualSeeking = false
        vrShaderSession?.clear()
        effectShaderSession?.clear()
        effectCalls.shutdown()
    }

    // 正常播放时在 scope 的调度器（Compose 主线程）上读写，关闭时由后台清理回调复位。
    private var awaitingReady = false

    init {
        mpv?.setPropertyString("slang", MPV_SUBTITLE_LANGUAGES)
        // libass 缺字时经 DirectWrite 找回退字体，传的语言是空串，非中文系统上给汉字挑的多是日文字体：
        // 繁体字在里面有，「这」「们」这类简体字没有，回退失败后落到 sub-font。默认的 sans-serif 也不含中文，
        // 简体字幕就缺字。换成雅黑，简繁都全，Windows 各语言版都自带
        mpv?.setPropertyString("sub-font", SUBTITLE_FALLBACK_FONT)
        // 纯文本字幕（SRT/VTT）按实际视频画面高度缩放而非整个窗口高度，避免竖窄窗口下字幕暴涨并落入上下大黑边
        mpv?.setPropertyString("sub-scale-with-window", "no")
        mpv?.setPropertyString("sub-use-margins", "no")
        mpv?.setPropertyString("sub-font-size", "38")
        mpv?.setPropertyString("sub-border-size", "2")
        if (preview) {
            // MediaMP 让 mpv 往后囤 64 MiB，暂停时也照读不误。随机片段同时开着三个预览播放器，
            // 各自以前台身份往后读几百 MB，把账号的连接占满，其余请求首字节要等十几秒
            mpv?.setPropertyString("demuxer-max-bytes", "${8 * MIB}")
            mpv?.setPropertyString("demuxer-max-back-bytes", "${4 * MIB}")
            // 码率高于缓存供给时，攒够两秒再恢复，避免 loading→播一秒→loading 的锯齿
            mpv?.setPropertyString("cache-pause-wait", "2")
            // 字节上限对低码率的流不够：720P 转码约 120 KB/s，8 MiB 是一分多钟，比随机片段的一整段还长。
            // 预渲染的两个播放器暂停着也会读满它，把下一段的预取挤慢，所以再按时长卡一道
            mpv?.setPropertyString("cache-secs", "$PREVIEW_CACHE_SECONDS")
            // 打开时少探测，尽量只读预取好的那几秒开头，理由见 Android 的 MpvPlaybackBackend
            mpv?.setPropertyString("demuxer-lavf-probesize", "$PREVIEW_PROBE_BYTES")
            mpv?.setPropertyString("demuxer-lavf-analyzeduration", "$PREVIEW_ANALYZE_SECONDS")
        }
        if (keyframeStart) mpv?.setPropertyString("hr-seek", "no")
        // MediaMP 写死 hwdec=auto。这里在打开文件之前改属性就够了，不必经它的 configureOptions：mpv 的 hwdec 运行时可改，
        // 下一次建解码器时生效。只关解码，画面照旧经 D3D11 交给 Skia
        if (!hardwareDecoding) mpv?.setPropertyString("hwdec", "no")
        else if (compatibleHardwareDecoding) mpv?.setPropertyString("hwdec", "auto-copy")
        scope.launch {
            player.currentPositionMillis.collect { pos ->
                if (manualSeeking && pos != positionMillis) {
                    manualSeeking = false
                }
                positionMillis = pos
            }
        }
        metadataFeature?.let { feature ->
            // MediaMP 自己读的轨道丢了音轨语言与外挂标志，只拿它的变化当通知，列表从 mpv 重读
            feature.audioTracks?.let { group ->
                scope.launch { group.candidates.collect { audioCandidates = it; refreshTracks(feature) } }
                scope.launch { group.selected.collect { refreshTracks(feature) } }
            }
            feature.subtitleTracks?.let { group ->
                scope.launch { group.candidates.collect { subtitleCandidates = it; refreshTracks(feature) } }
                scope.launch { group.selected.collect { refreshTracks(feature) } }
            }
        }
        scope.launch {
            player.mediaProperties.collect { properties ->
                durationMillis = properties?.durationMillis ?: 0L
                val width = properties?.videoWidth ?: 0
                val height = properties?.videoHeight ?: 0
                videoAspect = if (width > 0 && height > 0) width.toFloat() / height else null
                if (currentAspectRatio == PlayerAspectRatio.RegionCrop) {
                    currentCropRegion?.let(::applyMpvCropRegion)
                }
                if (!preview) {
                    val gamma = runCatching { mpv?.getPropertyString("video-params/gamma") }.getOrNull()
                    val hdr = gamma == "pq" || gamma == "hlg"
                    if (hdr != hdrVideo) {
                        hdrVideo = hdr
                        effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
                    }
                }
            }
        }
        scope.launch {
            player.state.collect { state ->
                if (closing) return@collect
                isPlaying = state.playWhenReady
                playerBuffering = state.isLoadingOrBuffering
                if (awaitingReady && state.isMediaLoaded && !state.isLoadingOrBuffering) {
                    awaitingReady = false
                    attachPendingSubtitles()
                    effectsApplyQueue.submit(currentVideoEffects, refreshOutput = true)
                    // 显卡出事的反馈要靠它判断当时是不是硬解。预览每翻一段开一次，不记
                    if (!preview) mpv?.let { PikoLog.i("Player", "解码：${it.getPropertyString("hwdec-current").orEmpty().ifEmpty { "no" }}") }
                    _events.emit(PlaybackBackendEvent.Ready)
                }
            }
        }
        bufferingFeature?.let { feature ->
            scope.launch {
                combine(feature.bufferedPercentage, player.mediaProperties) { percent, properties ->
                    (properties?.durationMillis ?: 0L) * percent / 100
                }.collect { bufferedPositionMillis = it }
            }
        }
        speedFeature?.let { feature -> scope.launch { feature.valueFlow.collect { currentSpeed = it } } }
        aspectRatioFeature?.let { feature ->
            scope.launch {
                feature.mode.collect {
                    if (currentAspectRatio != PlayerAspectRatio.RegionCrop) {
                        currentAspectRatio = it.toShared()
                    }
                }
            }
        }
        audioFeature?.let { feature -> scope.launch { feature.volume.collect { currentVolume = it.coerceIn(0f, 1f) } } }
        scope.launch {
            player.events.collect { event ->
                when (event) {
                    is PlaybackEvent.ErrorOccurred -> _events.emit(PlaybackBackendEvent.Error(event.error.message))
                    is PlaybackEvent.MediaEnded -> _events.emit(PlaybackBackendEvent.Ended)
                    else -> Unit
                }
            }
        }
    }

    override suspend fun open(
        target: PlaybackTarget,
        startMillis: Long,
        playWhenReady: Boolean,
        subtitles: List<ExternalSubtitle>,
    ) {
        if (closing) return
        val uri = when (target) {
            // 经 Path 取 URI：File.toURI 给的是 file:/home/…，mpv 只认带 // 的 file://，否则当成文件名，打开即失败
            is PlaybackTarget.LocalFile -> File(target.path).toPath().toUri().toString()
            is PlaybackTarget.Url -> target.url
        }
        awaitingReady = true
        manualSeeking = false
        manualSeekGen++
        pendingSubtitles = subtitles
        try {
            player.setMediaData(UriMediaData(uri), playWhenReady = playWhenReady, startPositionMillis = startMillis)
        } catch (e: Exception) {
            // 打开途中被取消时，MediaMP 让 mpv 卸载半开的文件，mpv 以加载失败收场，MediaMP 再把它当
            // PlaybackException 抛出来，而不是取消。取消中的协程以非取消异常结束会报给 UI 线程的异常处理，
            // 整个应用就崩了；随机片段换装播放器时常有这种取消
            currentCoroutineContext().ensureActive()
            throw e
        }
    }

    override fun selectAudioTrack(id: String) {
        if (closing) return
        val handle = mpv
        if (handle != null) {
            handle.setPropertyString("aid", id)
        } else {
            val track = audioCandidates.firstOrNull { it.internalId == id } ?: return
            metadataFeature?.audioTracks?.select(track)
        }
    }

    override fun selectSubtitleTrack(id: String?) {
        if (closing) return
        val handle = mpv
        if (handle != null) {
            handle.setPropertyString("sid", id ?: "no")
        } else {
            val group = metadataFeature?.subtitleTracks ?: return
            val track = id?.let { wanted -> subtitleCandidates.firstOrNull { it.internalId == wanted } ?: return }
            // 关字幕是 select(null)：MediaMP 的实现按 null 写 sid=no，只是接口的类型参数不可空
            @Suppress("UNCHECKED_CAST")
            (group as org.openani.mediamp.metadata.TrackGroup<SubtitleTrack?>).select(track)
        }
    }

    // 挂字幕、旋转都要直接对 mpv 下命令，MediaMP 0.5.0 的特性里没有这两样；句柄取不到就不给入口
    override val canAddSubtitle: Boolean get() = mpv != null

    /**
     * 开播之后照样能挂：自动的那几条本来就是在 Ready 之后 sub-add 的，不必为一条新字幕重开文件。
     * 还在打开时排进 Ready 那一批。
     */
    override fun addSubtitle(subtitle: ExternalSubtitle) {
        if (closing) return
        val handle = mpv ?: return
        if (awaitingReady) {
            pendingSubtitles = pendingSubtitles + subtitle
            return
        }
        handle.command(*mpvSubtitleSelectCommand(subtitle))
    }

    override val supportsRotation: Boolean get() = mpv != null

    /**
     * MediaMP 按 video-params 的变化重读 dwidth、dheight 作为 mediaProperties 的画面尺寸，mpv 给出的这两个值
     * 已按叠加后的旋转交换过宽高，[videoAspect] 于是跟着变，不必自己换算。
     */
    override fun setRotation(degrees: Int) {
        if (closing) return
        mpv?.setPropertyString("video-rotate", "$degrees")
    }

    private fun refreshTracks(feature: MediaMetadata) {
        if (closing) return
        val snapshot = mpv?.let { handle -> readMpvTracks { handle.getPropertyString(it) } }
            ?: snapshotOf(feature, audioCandidates, subtitleCandidates)
        audioTracks = snapshot.audio
        subtitleTracks = snapshot.subtitles
        selectedAudioTrackId = snapshot.selectedAudioId
        selectedSubtitleTrackId = snapshot.selectedSubtitleId
    }

    private fun attachPendingSubtitles() {
        if (closing) return
        val subtitles = pendingSubtitles
        pendingSubtitles = emptyList()
        val handle = mpv ?: return
        if (subtitles.isEmpty()) return
        val hasSelected = readMpvTracks { handle.getPropertyString(it) }.selectedSubtitleId != null
        mpvSubtitleAddCommands(subtitles, hasSelected).forEach { handle.command(*it) }
    }

    override fun stop() {
        if (closing) return
        awaitingReady = false
        manualSeeking = false
        manualSeekGen++
        player.stopPlayback()
    }

    override val requiresAsyncStopDrain: Boolean get() = true

    override suspend fun stopAndAwaitIdle() = withContext(scope.coroutineContext.minusKey(Job)) {
        if (closing) return@withContext
        stop()
        val handle = mpv
        repeat(16) {
            if (closing) return@withContext
            val state = player.state.value
            val mpvIdle = handle == null || runCatching { handle.getPropertyString("idle-active") }.getOrNull() == "yes"
            if (!state.isMediaLoaded && !state.isLoadingOrBuffering && mpvIdle) return@withContext
            if (mpvIdle && it >= 1) return@withContext
            delay(15L)
        }
    }

    override fun play() {
        if (closing) return
        player.resume()
    }

    override fun pause() {
        if (closing) return
        player.pause()
    }

    override fun seekTo(positionMillis: Long) {
        if (closing) return
        val target = positionMillis.coerceAtLeast(0L)
        // 1. 信息流预览（keyframeStart = true）启用了 hr-seek=no 与 8 MiB 小队列，
        //    而 MediaMP 的 player.seekTo 硬编码下发 "absolute+exact" 会强行覆盖 hr-seek=no，
        //    追帧对齐音视频时极易撑爆 8 MiB 队列导致 seek 卡死；
        // 2. 流总长未知（durationMillis <= 0）时 MediaMP 还会把目标 clamp 到 0。
        // 这两类情形直接经底层 mpv 句柄下发定位命令。
        if (mpv != null && (keyframeStart || durationMillis <= 0L)) {
            val mode = if (keyframeStart) "absolute+keyframes" else "absolute"
            val gen = ++manualSeekGen
            manualSeeking = true
            mpv.command("seek", "${target / 1000.0}", mode)
            scope.launch {
                delay(5_000L)
                if (manualSeekGen == gen) manualSeeking = false
            }
            return
        }
        player.seekTo(target)
    }

    override fun setSpeed(speed: Float) {
        if (closing) return
        speedFeature?.set(speed)
    }

    override fun setVolume(volume: Float) {
        if (closing) return
        val feature = audioFeature ?: return
        val clamped = volume.coerceIn(0f, 1f)
        feature.setVolume(clamped)
        // 读数经协程回报会慢一拍，连按方向键时下一次要在这次的值上累加，先行写入
        currentVolume = clamped
        // 静音时调音量，意图是要听见
        if (volume > 0f && feature.isMute.value) feature.setMute(false)
    }

    /** 见 PreviewBackend.setBufferAhead。mpv 的缓存选项改了下一轮读即生效，不必重开文件。 */
    fun setBufferAhead(seconds: Int) {
        if (closing) return
        bufferAheadSeconds = seconds
        mpv?.setPropertyString("cache-secs", "$seconds")
        if (preview) applyPreviewBufferBudget()
    }

    override fun tuneBuffering(mediaBytesPerSecond: Long?) {
        val rate = mediaBytesPerSecond?.takeIf { it > 0L } ?: return
        this.mediaBytesPerSecond = rate
        if (preview) applyPreviewBufferBudget()
    }

    private fun applyPreviewBufferBudget() {
        if (closing) return
        val handle = mpv ?: return
        val bytes = PlaybackBuffering.previewForwardBytes(mediaBytesPerSecond, bufferAheadSeconds) ?: return
        handle.setPropertyString("demuxer-max-bytes", "$bytes")
        handle.setPropertyString("demuxer-max-back-bytes", "${PlaybackBuffering.previewBackBytes(bytes)}")
    }

    // 读不到时 MPVHandle 可能抛错而不是返回 null（属性在当前文件上不存在），统一当作读不到
    override fun mpvProperty(name: String): String? {
        if (closing) return null
        return mpv?.let { handle -> runCatching { handle.getPropertyString(name) }.getOrNull() }
    }

    fun bufferReport(): String? {
        if (closing) return null
        return mpv?.let { handle ->
            "cache-secs=${handle.getPropertyString("cache-secs")}，缓存 ${handle.getPropertyString("demuxer-cache-duration")} 秒"
        }
    }

    override fun setAspectRatio(mode: PlayerAspectRatio) {
        if (closing) return
        currentAspectRatio = mode
        when (mode) {
            PlayerAspectRatio.Fit -> {
                resetMpvCropZoom()
                aspectRatioFeature?.setMode(AspectRatioMode.FIT)
            }
            PlayerAspectRatio.Crop -> {
                resetMpvCropZoom()
                aspectRatioFeature?.setMode(AspectRatioMode.CROP)
            }
            PlayerAspectRatio.Stretch -> {
                resetMpvCropZoom()
                aspectRatioFeature?.setMode(AspectRatioMode.STRETCH)
            }
            PlayerAspectRatio.RegionCrop -> {
                applyMpvCropRegion(currentCropRegion ?: VideoCropRegion().also { currentCropRegion = it })
            }
        }
    }

    override fun setCropRegion(region: VideoCropRegion?) {
        if (closing) return
        currentCropRegion = region
        if (region != null) {
            currentAspectRatio = PlayerAspectRatio.RegionCrop
            applyMpvCropRegion(region)
        } else if (currentAspectRatio == PlayerAspectRatio.RegionCrop) {
            setAspectRatio(PlayerAspectRatio.Fit)
        } else {
            resetMpvCropZoom()
        }
    }

    override fun setVrMode(mode: VrModeState) {
        if (closing || !supportsVrMode) return
        val next = mode.normalized()
        if (next == currentVrMode) return
        currentVrMode = next
        val handle = mpv ?: return
        val session = vrShaderSession ?: return
        if (next.enabled) {
            val pass = vrPassSize(handle)
            val path = session.writeNext(next, pass?.first, pass?.second) ?: return
            if (!vrShaderLoaded) {
                // 透视投影按窗口实际宽高比算，画面铺满窗口；框选填充留下的缩放会叠加在球面上，先清掉。
                // 只在进入 VR 时写一次，拖动视角不再重复配置 vo
                handle.setPropertyString("keepaspect", "no")
                handle.setPropertyString("panscan", "0.0")
                resetMpvCropZoom()
            }
            setVrPath(handle, path)
            vrShaderLoaded = true
        } else {
            if (vrShaderLoaded) {
                setVrPath(handle, null)
                vrShaderLoaded = false
            }
            session.clear()
            // 让 MediaMP 按当前所选重新下发 keepaspect、panscan 与框选缩放
            setAspectRatio(currentAspectRatio ?: PlayerAspectRatio.Fit)
        }
    }

    override fun setVideoEffects(effects: VideoEffects) {
        if (closing || !supportsVideoEffects) return
        val next = effects.normalized()
        if (next == currentVideoEffects) return
        currentVideoEffects = next
        effectsApplyQueue.submit(next)
    }

    override fun setEffectsSplit(position: Float?) {
        if (closing || !supportsVideoEffects) return
        val next = position?.takeIf { it.isFinite() }
            ?.coerceIn(MpvEffectsShader.SPLIT_MIN, MpvEffectsShader.SPLIT_MAX)
            ?: VideoEffects.SPLIT_OFF
        if (next == effectsApplyQueue.split) return
        effectsApplyQueue.submit(currentVideoEffects, split = next)
    }

    override suspend fun captureFrame(maxWidth: Int, includeEffects: Boolean): PlayerFrameSnapshot? {
        if (closing || !supportsVideoEffects) return null
        val handle = mpv ?: return null
        val dir = PikoHome.root.resolve("cache/frame-previews").toFile().apply { mkdirs() }
        if (!dir.isDirectory) return null
        cleanupFrameFiles(dir)
        val file = File(dir, "piko_frame_${System.nanoTime()}.png")
        val captured = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { continuation ->
                runCatching {
                    effectCalls.execute {
                        val ok = runCatching {
                            val oldSw = runCatching { handle.getPropertyString("screenshot-sw") }.getOrNull()
                            val oldFormat = runCatching { handle.getPropertyString("screenshot-format") }.getOrNull()
                            // 原片走软件截图，不带用户着色器；效果预览走 GPU 截图，包含当前调色/美颜。
                            runCatching { handle.setPropertyString("screenshot-sw", if (includeEffects) "no" else "yes") }
                            runCatching { handle.setPropertyString("screenshot-format", "png") }
                            try {
                                // video 模式不带字幕与 OSD；screenshot-sw=yes 不带用户着色器，拿到的是原片。
                                runCatching {
                                    handle.command("no-osd", "screenshot-to-file", file.absolutePath, "video")
                                }
                                if (!file.exists() || file.length() <= 0L) {
                                    // vo=libmpv 渲染 API 下 screenshot-sw=no 可能不支持，回退软件截图保底。
                                    runCatching { handle.setPropertyString("screenshot-sw", "yes") }
                                    handle.command("no-osd", "screenshot-to-file", file.absolutePath, "video")
                                }
                            } finally {
                                runCatching { handle.setPropertyString("screenshot-sw", oldSw ?: "no") }
                                runCatching { handle.setPropertyString("screenshot-format", oldFormat ?: "jpg") }
                            }
                            true
                        }.getOrDefault(false)
                        if (continuation.isActive) continuation.resume(ok)
                    }
                }.onFailure {
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        } ?: false
        if (!captured) {
            file.delete()
            return null
        }
        return withContext(Dispatchers.IO) {
            var waited = 0
            while (file.length() <= 0L && waited < 40) {
                delay(15)
                waited++
            }
            val snapshot = if (file.length() > 0L) frameSnapshotOf(file, maxWidth) else null
            if (snapshot == null) file.delete()
            snapshot
        }
    }

    /** 只在 effectCalls 线程上调用。 */
    private fun applyEffectsRequest(request: EffectsApplyRequest) {
        if (closing) return
        val handle = mpv ?: return
        val base = request.effects.effective()
        val split = request.split.coerceIn(0f, 1f)
        val splitActive = split < VideoEffects.SPLIT_OFF - 1e-4f
        if (request.refreshOutput) {
            val gamma = runCatching { handle.getPropertyString("video-params/gamma") }.getOrNull()
            hdrVideo = gamma == "pq" || gamma == "hlg"
        }
        // HDR 也走近似美颜，见 Android 端说明。
        val effects = base
        // 分屏时均衡器清零，基础调色改由着色器执行，否则左侧原片也会被均衡器影响。
        applyEqualizer(handle, effects, bypass = splitActive)
        handle.setPropertyString("deband", if (effects.deband) "yes" else "no")
        val session = effectShaderSession
        if ((!effects.needsShader && !splitActive) || session?.isAvailable != true) {
            effectsStatus = VideoEffectsStatus.Off
            removeFxShader(handle)
            return
        }
        val pass = refreshFxPassSize(handle, effects)
        val path = session.write(
            effects,
            pass?.first,
            pass?.second,
            uniformParams = false,
            split = split,
        ) ?: return
        fxShaderLoaded = true
        fxBeautyLoaded = effects.beauty.active
        fxQuality = effects.beauty.quality
        fxPassInitialized = true
        setFxPath(handle, path)
        effectsStatus = VideoEffectsStatus.Fallback
        PikoLog.d(
            "Player",
            "画面效果：纹理，pass=" + (pass?.let { "${it.first}x${it.second}" } ?: "source") +
                "，美颜=${effects.beauty.active}，分屏=$split",
        )
    }

    private fun applyEqualizer(handle: MPVHandle, effects: VideoEffects, bypass: Boolean) {
        val scale = if (bypass) 0.0 else 1.0
        handle.setPropertyString("brightness", (effects.brightness * 100.0 * scale).toString())
        handle.setPropertyString("contrast", (effects.contrast * 100.0 * scale).toString())
        handle.setPropertyString("saturation", (effects.saturation * 100.0 * scale).toString())
        handle.setPropertyString("gamma", (effects.gamma * 100.0 * scale).toString())
        handle.setPropertyString("hue", (effects.hue * 100.0 * scale).toString())
    }

    private fun refreshFxPassSize(handle: MPVHandle, effects: VideoEffects): Pair<Int, Int>? {
        val osdWidth = handle.getPropertyString("osd-width")?.toIntOrNull() ?: 0
        val osdHeight = handle.getPropertyString("osd-height")?.toIntOrNull() ?: 0
        if (osdWidth <= 0 || osdHeight <= 0) {
            fxPassSize = null
            return null
        }
        val sourceWidth = handle.getPropertyString("video-params/w")?.toIntOrNull() ?: 0
        val sourceHeight = handle.getPropertyString("video-params/h")?.toIntOrNull() ?: 0
        val rotate = handle.getPropertyString("video-params/rotate")?.toIntOrNull() ?: 0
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
        val vr = if (currentVrMode.enabled) vrPassSize(handle) else null
        val maxWidth = vr?.first?.takeIf { it > 0 } ?: sourceWidth
        val maxHeight = vr?.second?.takeIf { it > 0 } ?: sourceHeight
        val width = ceil(osdWidth * scale).toInt().let { if (maxWidth > 0) minOf(it, maxWidth) else it }
        val height = ceil(osdHeight * scale).toInt().let { if (maxHeight > 0) minOf(it, maxHeight) else it }
        fxPassSize = width to height
        return fxPassSize
    }

    private fun setVrPath(handle: MPVHandle, next: String?) {
        synchronized(shaderChainLock) {
            if (vrPath == next) return
            vrPath = next
            setShaderList(handle, listOfNotNull(next, fxPath))
        }
    }

    private fun setFxPath(handle: MPVHandle, next: String?) {
        synchronized(shaderChainLock) {
            if (fxPath == next) return
            fxPath = next
            setShaderList(handle, listOfNotNull(vrPath, next))
        }
    }

    /**
     * 路径不含逗号时用 `set` 原子替换，避免 VR 拖动时闪一帧；含逗号才退回 `clr` + `append`。
     */
    private fun setShaderList(handle: MPVHandle, paths: List<String>) {
        if (paths.isEmpty()) {
            handle.command("no-osd", "change-list", "glsl-shaders", "clr", "")
            return
        }
        if (paths.any { ',' in it }) {
            handle.command("no-osd", "change-list", "glsl-shaders", "clr", "")
            paths.forEach { handle.command("no-osd", "change-list", "glsl-shaders", "append", it) }
        } else {
            handle.command("no-osd", "change-list", "glsl-shaders", "set", paths.joinToString(","))
        }
    }

    private fun removeFxShader(handle: MPVHandle) {
        if (!fxShaderLoaded && fxPath == null) return
        setFxPath(handle, null)
        fxShaderLoaded = false
        fxBeautyLoaded = false
        fxQuality = null
        fxPassInitialized = false
    }

    /**
     * VR 着色器 pass 的渲染尺寸：屏幕的 1.25 倍，且不超过源分辨率。读不到就退回源尺寸。
     * `MAINPRESUB` 在放大之前执行，不限定会按 8K 源逐像素跑。
     */
    private fun vrPassSize(handle: MPVHandle): Pair<Int, Int>? {
        val osdWidth = handle.getPropertyString("osd-width")?.toIntOrNull() ?: 0
        val osdHeight = handle.getPropertyString("osd-height")?.toIntOrNull() ?: 0
        if (osdWidth <= 0 || osdHeight <= 0) return null
        val sourceWidth = handle.getPropertyString("video-params/w")?.toIntOrNull() ?: 0
        val sourceHeight = handle.getPropertyString("video-params/h")?.toIntOrNull() ?: 0
        val width = ceil(osdWidth * VR_PASS_SCALE).toInt().let { if (sourceWidth > 0) minOf(it, sourceWidth) else it }
        val height = ceil(osdHeight * VR_PASS_SCALE).toInt().let { if (sourceHeight > 0) minOf(it, sourceHeight) else it }
        return width to height
    }

    private fun applyMpvCropRegion(region: VideoCropRegion) {
        if (closing) return
        aspectRatioFeature?.setMode(AspectRatioMode.FIT)
        val handle = mpv ?: return
        val vAspect = videoAspect?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
        val cAspect = region.safeContainerAspect.takeIf { it > 0f } ?: vAspect
        val fitW = if (cAspect > vAspect) vAspect / cAspect else 1f
        val fitH = if (cAspect > vAspect) 1f else cAspect / vAspect
        val scale = maxOf(1f / (fitW * region.width), 1f / (fitH * region.height))
        val zoom = ln(scale.toDouble()) / ln(2.0)
        val panX = (0.5f - region.centerX).toDouble()
        val panY = (0.5f - region.centerY).toDouble()
        handle.setPropertyString("keepaspect", "yes")
        handle.setPropertyString("panscan", "0.0")
        handle.setPropertyString("video-zoom", zoom.toString())
        handle.setPropertyString("video-pan-x", panX.toString())
        handle.setPropertyString("video-pan-y", panY.toString())
    }

    private fun resetMpvCropZoom() {
        if (closing) return
        val handle = mpv ?: return
        handle.setPropertyString("video-zoom", "0.0")
        handle.setPropertyString("video-pan-x", "0.0")
        handle.setPropertyString("video-pan-y", "0.0")
    }

    private fun cleanupFrameFiles(dir: File) {
        runCatching {
            val cutoff = System.currentTimeMillis() - FRAME_FILE_MAX_AGE_MILLIS
            val files = dir.listFiles { file ->
                file.isFile && file.name.startsWith(FRAME_FILE_PREFIX)
            }?.sortedByDescending { it.lastModified() }.orEmpty()
            files.forEachIndexed { index, file ->
                if (index >= 8 || file.lastModified() < cutoff) file.delete()
            }
        }
    }

    /** 在 IO 线程上把截图解成小样本并计算亮度直方图；保留 PNG 文件供 Coil 直接加载。 */
    private fun frameSnapshotOf(file: File, maxWidth: Int): PlayerFrameSnapshot? {
        val image = readSampledImage(file, maxWidth) ?: return null
        val stepX = maxOf(1, image.width / FRAME_SAMPLE_SIDE)
        val stepY = maxOf(1, image.height / FRAME_SAMPLE_SIDE)
        val values = ArrayList<Float>((image.width / stepX + 1) * (image.height / stepY + 1))
        var y = 0
        while (y < image.height) {
            var x = 0
            while (x < image.width) {
                val pixel = image.getRGB(x, y)
                values.add(
                    0.2126f * ((pixel shr 16 and 0xFF) / 255f) +
                        0.7152f * ((pixel shr 8 and 0xFF) / 255f) +
                        0.0722f * ((pixel and 0xFF) / 255f),
                )
                x += stepX
            }
            y += stepY
        }
        val stats = FrameLumaStats.fromLuma(values.toFloatArray()) ?: return null
        return PlayerFrameSnapshot(imageUri = file.absolutePath, stats = stats)
    }

    private fun readSampledImage(file: File, maxWidth: Int) = runCatching {
        ImageIO.createImageInputStream(file)?.use { input ->
            val readers = ImageIO.getImageReaders(input)
            if (!readers.hasNext()) return@use null
            val reader = readers.next()
            try {
                reader.input = input
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                val target = maxWidth.coerceAtLeast(96)
                val sample = maxOf(1, maxOf(width, height) / (target * 2))
                val param = reader.defaultReadParam
                param.setSourceSubsampling(sample, sample, 0, 0)
                reader.read(0, param)
            } finally {
                reader.dispose()
            }
        }
    }.getOrNull()
}

private fun AspectRatioMode.toShared(): PlayerAspectRatio = when (this) {
    AspectRatioMode.FIT -> PlayerAspectRatio.Fit
    AspectRatioMode.CROP -> PlayerAspectRatio.Crop
    AspectRatioMode.STRETCH -> PlayerAspectRatio.Stretch
}

/**
 * MediaMP 的 mpv 句柄。它把句柄的 getter 标成了 internal，而 0.5.0 打开文件时不理会 MediaExtraFiles，
 * 外挂字幕只能自己 sub-add，所以经反射取。版本锁在 0.5.0（原因见 CLAUDE.md），升级时这里要重新核对。
 * 取不到时为 null：内嵌轨道照常经 MediaMetadata 可用，只是没有外挂字幕。
 */
private fun mpvHandleOf(player: MediampPlayer): MPVHandle? = runCatching {
    JvmMpvMediampPlayer::class.java.getMethod("getHandle" + "$" + "mediamp_mpv").invoke(player) as? MPVHandle
}.getOrNull()

// macOS 的 libass 经 CoreText 找字体，苹方简繁都全，系统自带。Linux 的 libass 经 fontconfig 找，
// 取界面用的那个中文字体，都没装时交给 fontconfig 按 sans-serif 挑
private val SUBTITLE_FALLBACK_FONT: String
    get() {
        val preferTraditional = dev.piko.shared.i18n.PikoLocale.effectiveLanguage == dev.piko.data.auth.AppLanguage.ZH_HANT ||
            (dev.piko.shared.i18n.PikoLocale.effectiveLanguage == dev.piko.data.auth.AppLanguage.EN &&
                dev.piko.shared.i18n.PikoLocale.systemLanguage == dev.piko.data.auth.AppLanguage.ZH_HANT)
        return when {
            isMacOs -> if (preferTraditional) "PingFang TC" else "PingFang SC"
            isLinux -> LinuxDesktop.cjkFontFamily ?: "sans-serif"
            else -> if (preferTraditional) "Microsoft JhengHei" else "Microsoft YaHei"
        }
    }

private const val MIB = 1024 * 1024

/** 预览往后缓冲的秒数，见 init。 */
private const val PREVIEW_CACHE_SECONDS = 8
private const val PREVIEW_PROBE_BYTES = 1024 * 1024
private const val PREVIEW_ANALYZE_SECONDS = 1
private const val EFFECT_CALL_IDLE_SECONDS = 5L
private const val FRAME_FILE_PREFIX = "piko_frame_"
private const val FRAME_FILE_MAX_AGE_MILLIS = 24L * 60L * 60L * 1000L
private const val FRAME_SAMPLE_SIDE = 96

/** VR 着色器按屏幕的 1.25 倍渲染再缩回：略有超采样，像素量仍远小于 8K 源。 */
private const val VR_PASS_SCALE = 1.25f

/** 句柄取不到时退回 MediaMP 读的轨道：音轨没有语言，也分不出外挂。 */
private fun snapshotOf(feature: MediaMetadata, audio: List<AudioTrack>, subtitles: List<SubtitleTrack>) = MpvTrackSnapshot(
    audio = audio.map { MediaTrack(it.internalId, it.name, null) },
    subtitles = subtitles.map { MediaTrack(it.internalId, it.labels.firstOrNull()?.value, it.language) },
    selectedAudioId = feature.audioTracks?.selected?.value?.internalId,
    selectedSubtitleId = feature.subtitleTracks?.selected?.value?.internalId,
)
