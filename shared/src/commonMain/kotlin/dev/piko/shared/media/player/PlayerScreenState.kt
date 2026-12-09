package dev.piko.shared.media.player

import dev.piko.shared.i18n.tr

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.piko.shared.log.PikoLog
import dev.piko.shared.log.logFile
import dev.piko.shared.media.ORIGINAL_QUALITY
import dev.piko.shared.media.PikoMediaRepository
import dev.piko.shared.media.PlayableMediaInfo
import dev.piko.shared.media.PlayableMediaKind
import dev.piko.shared.media.PreparedPlayback
import dev.piko.shared.media.TRANSCODE_GONE_MESSAGE
import dev.piko.shared.media.bestTranscodeName
import dev.piko.shared.media.playbackQualityHeight
import dev.piko.shared.media.playbackQualityOptions
import dev.piko.shared.media.transcodeName
import dev.piko.shared.media.proxy.ProxyStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 播放器的取流策略与播放状态，两端共用。
 *
 * 取流顺序：本机完整副本 → 本机代理（SDK reader）→ 直链 → 转码流。前三步读的是同一份字节，
 * 只在「还没出第一帧就失败」时往下走一级；播到一半断掉则原路退避重连，从断点续上。
 * 续播位置每 5 秒写一次、离开时补一次，放到最后十秒记为 0。
 *
 * 控件与画面表面各端自己做，这里只暴露控件需要的纯数据与动作，让控件保持无状态。
 * 形状与 DriveScreenState 相同：Compose State、派生值走 derivedStateOf、一次性提示走 [messages]。
 */

/**
 * 预览播放器已经打开的会话。详情页接管时不再准备取流或调用 [PlaybackBackend.open]，
 * 直接沿用同一个后端、代理连接与画面进度。
 */
data class AdoptedPlayback(
    val prepared: PreparedPlayback?,
    val mediaInfo: PlayableMediaInfo?,
    val localPath: String?,
    val usingProxy: Boolean,
)

class PlayerScreenState(
    private val repository: PikoMediaRepository,
    private val backend: PlaybackBackend,
    private val scope: CoroutineScope,
    initialFileId: String,
    initialFileName: String,
    initialLocalPath: String? = null,
    /** 从这里开播，不查续播记录。随机片段里「看完整」从正在看的那一处接着放。 */
    initialStartMillis: Long? = null,
    /** 预览播放器交出的现成会话；非 null 时跳过首次准备与 open。 */
    initialAdopted: AdoptedPlayback? = null,
    /** 本机记住的画面效果。默认关闭，不改变升级前的观感。 */
    initialVideoEffects: VideoEffects = VideoEffects(),
    /**
     * 这个文件在本机的完整副本，没有返回 null。[hint] 是调用方已知的路径，可能已被删除。
     * 分段下载的片段不算完整副本，由平台自己排除。
     */
    private val resolveLocalPath: suspend (fileId: String, hint: String?) -> String? = { _, hint -> hint },
    /**
     * 设置里的播放画质上限（画面高度），0 是原画。每次准备时读，播放器开着时改了设置，下一集起生效。
     * 挂起取值而不是收集成 State：头一集准备时收集多半还没拿到第一个值，会按原画开。
     */
    private val defaultMaxHeight: suspend () -> Int = { 0 },
) {
    var fileId by mutableStateOf(initialFileId)
        private set
    var title by mutableStateOf(initialFileName)
        private set
    private var localPathHint: String? = initialLocalPath

    var isLocalPlayback by mutableStateOf(false)
        private set
    /** 当前实际打开的本地副本路径；云端播放或本地副本已失效时为 null。 */
    var localPlaybackPath by mutableStateOf<String?>(null)
        private set
    var mediaInfo by mutableStateOf<PlayableMediaInfo?>(null)
        private set
    var isPreparing by mutableStateOf(true)
        private set

    /** 当前文件的解码方式。设置页给的是默认值，这里可以按这个文件单独改，改完重开当前文件。 */
    var decodeMode by mutableStateOf(backend.decodeMode)
        private set

    /** 可切换的解码方式；空表示这个后端不支持在播放中改，播放页不显示入口。 */
    val decodeModeOptions: List<VideoDecodeMode> get() = backend.decodeModeOptions

    /** VR 视角。后端不支持时恒为关闭，播放页不显示入口。 */
    var vrMode by mutableStateOf(VrModeState())
        private set

    val supportsVrMode: Boolean get() = backend.supportsVrMode

    /** 调色、滤镜与美颜。后端不支持时恒为默认值，播放页不显示入口。 */
    var videoEffects by mutableStateOf(initialVideoEffects.normalized())
        private set

    val supportsVideoEffects: Boolean get() = backend.supportsVideoEffects

    /** 画面效果着色器状态；读的是后端 Compose State，状态变化会触发重组。 */
    val videoEffectsStatus: VideoEffectsStatus get() = backend.videoEffectsStatus

    /** 画面面板打开时截取的原片帧，用于预设缩略图与直方图推荐；截帧失败时为 null。 */
    var frameSnapshot by mutableStateOf<PlayerFrameSnapshot?>(null)
        private set

    /** 画面面板里的左右对照：原片与当前效果各截一帧。 */
    var comparisonFrames by mutableStateOf<PlayerFramePair?>(null)
        private set
    var comparisonLoading by mutableStateOf(false)
        private set
    var comparisonFailed by mutableStateOf(false)
        private set
    private var comparisonPanelOpen = false
    private var comparisonJob: Job? = null

    /** 退避重连或换源途中。期间不报错，否则每次重连都会闪一次失败卡片。 */
    var isRecovering by mutableStateOf(false)
        private set
    private var failure by mutableStateOf<String?>(null)

    /** 实际在放的变体，null 为原画。与用户所选不同之处在于它包含自动换上的转码流。 */
    private var activeQuality by mutableStateOf<String?>(null)

    /**
     * 正在切换到的清晰度，null 表示不在切换。播放器据此显示「正在切换到…」，
     * 首帧出来后清空；切档失败也会清空，失败原因照常走 [errorMessage]。
     */
    var switchingQuality by mutableStateOf<String?>(null)
        private set

    /** 本次从续播位置开始时非 null，5 秒后清掉；控件据此显示「从头播放」提示。 */
    var resumedFromMillis by mutableStateOf<Long?>(null)
        private set

    val isImage by derivedStateOf { mediaInfo?.kind == PlayableMediaKind.Image }

    val isPlaying: Boolean get() = backend.isPlaying
    val positionMillis: Long get() = backend.positionMillis
    val bufferedPositionMillis: Long get() = backend.bufferedPositionMillis
    val aspectRatio: PlayerAspectRatio? get() = backend.aspectRatio
    val cropRegion: VideoCropRegion? get() = backend.cropRegion
    val videoAspect: Float? by derivedStateOf {
        backend.videoAspect ?: mediaInfo?.let { info ->
            if (info.width > 0 && info.height > 0) {
                if (rotationDegrees % 180 == 0) info.width.toFloat() / info.height
                else info.height.toFloat() / info.width
            } else null
        }
    }

    val isLoading by derivedStateOf { isPreparing || isRecovering || (!isImage && backend.isBuffering) }

    val durationMillis by derivedStateOf {
        backend.durationMillis.takeIf { it > 0L } ?: ((mediaInfo?.durationSeconds ?: 0L) * 1000L)
    }

    /** 后端不能调速时为 null，控件据此隐藏倍速入口。 */
    val playbackSpeed by derivedStateOf { if (backend.supportsSpeed) backend.speed else null }

    val qualityOptions by derivedStateOf {
        val info = mediaInfo
        if (isLocalPlayback || info == null || info.kind != PlayableMediaKind.Video) {
            emptyList()
        } else {
            info.playbackQualityOptions()
        }
    }

    val currentQuality by derivedStateOf {
        if (qualityOptions.isEmpty()) null else activeQuality ?: ORIGINAL_QUALITY
    }

    val errorMessage by derivedStateOf { if (isRecovering) null else failure }

    /** 横向画面。优先信后端解出的画面参数（已计入旋转），其次信服务端元数据。 */
    val isLandscapeVideo by derivedStateOf {
        backend.videoAspect?.let { it > 1f } ?: mediaInfo?.isLandscapeVideo
    }

    /**
     * 同目录的视频，按自然顺序，由调用方取来填入。只有一项或为空时控件不给选集入口。
     * 取不到时也要填一次空列表：打开第一个文件前会等它，好带上外挂字幕。
     */
    var playlist: List<PlaylistEntry>
        get() = playlistState
        set(value) {
            playlistState = value
            isPlaylistLoaded = true
        }
    private var playlistState by mutableStateOf<List<PlaylistEntry>>(emptyList())
    private var isPlaylistLoaded by mutableStateOf(false)

    // 只在第一次打开时等播放列表；等过一次仍没有，之后的换集、重试都不再等
    private var waitedForPlaylist = false

    val audioTracks: List<MediaTrack> get() = backend.audioTracks
    val subtitleTracks: List<MediaTrack> get() = backend.subtitleTracks
    val selectedAudioTrackId: String? get() = backend.selectedAudioTrackId
    val selectedSubtitleTrackId: String? get() = backend.selectedSubtitleTrackId

    // 用户选过的轨道，跨集沿用。编号在文件之间不稳定，存的是整条轨道，换集后按标题与语言找对应的
    private var preferredAudio: MediaTrack? = null
    private var preferredSubtitle: MediaTrack? = null
    private var prefersSubtitlesOff = false

    // 这个文件里用户是否亲手换过轨道。换过就不再按上一集的偏好改回去
    private var tracksChosenThisFile = false

    private var subtitleStreams: List<AutoCloseable> = emptyList()

    // 用户手动挂上的字幕，只属于当前文件。换清晰度、重连、换到本地副本都要重开文件，每次 open 时一并带上
    private var manualSubtitles: List<ManualSubtitle> = emptyList()

    // 刚手动挂上、还没出现在轨道列表里的那条，出现后按用户亲手选择记下，见 init
    private var pendingManualTitle: String? = null

    /** 能手动挂外挂字幕。 */
    val canAddSubtitle: Boolean get() = backend.canAddSubtitle

    /**
     * 用户叠加的画面旋转，顺时针度数。整个播放器会话沿用，换集不归零：要转的多是手机竖拍或录屏的片子，
     * 同一目录里的几段通常出自同一台设备，一集一集重新转反而麻烦。mpv 的 video-rotate 本就跨 loadfile 保留，
     * 这里只是记住给控件显示。
     */
    var rotationDegrees by mutableIntStateOf(0)
        private set
    val supportsRotation: Boolean get() = backend.supportsRotation

    val currentEntry by derivedStateOf { playlist.find { it.fileId == fileId } }

    // 上一集、下一集与自动连播都只在当前分区里走：正片放完不该跳进 PV 或菜单。
    // 同一内容的几个版本算一集，按组走
    private val sectionGroups by derivedStateOf {
        val key = currentEntry?.sectionKey ?: return@derivedStateOf emptyList()
        playlist.filter { it.sectionKey == key }.groupBy { it.groupKey }.values.toList()
    }
    private val groupIndex by derivedStateOf { sectionGroups.indexOfFirst { group -> group.any { it.fileId == fileId } } }
    val previousEntry by derivedStateOf { sectionGroups.getOrNull(groupIndex - 1)?.takeIf { groupIndex > 0 }?.let(::preferredIn) }
    val nextEntry by derivedStateOf { sectionGroups.getOrNull(groupIndex + 1)?.takeIf { groupIndex >= 0 }?.let(::preferredIn) }

    private fun preferredIn(group: List<PlaylistEntry>): PlaylistEntry = preferredVersion(group, currentEntry?.versionLabel)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var prepared: PreparedPlayback? = null

    // 拖动之后、画面重新走起来之前，至多 SEEK_WATCH_MS，见 watchSeek。init 里就要读，声明在它前面
    private var seeking by mutableStateOf(false)
    private var prepareJob: Job? = null
    private var recoveryJob: Job? = null
    private var resumeTipJob: Job? = null

    private var requestedQuality: String? = null

    // 这次打开播放器期间在播放器里选过的清晰度（画面高度，0 是原画）与倍速，连播换集时带着走，关掉播放器即忘。
    // 倍速不交给后端自己保留：桌面经 MediaMP 换片时会不会复位没有保证，每次打开后照这里设回去
    private var sessionMaxHeight: Int? = null
    private var sessionSpeed: Float? = null
    private var pendingStartMillis: Long? = initialStartMillis

    /** 本轮 open 用的起点，还没出第一帧就换源时从这里重来。 */
    private var attemptStartMillis = 0L
    private var usingProxy = false
    private var preferDirectLink = false
    private var directLinkTried = false
    private var stableJob: Job? = null
    private var startedThisAttempt = false
    private var retryAttempt = 0

    // 零拷贝硬解的出帧节奏观察，见 startDecodePacingWatch。切换过一次后不再重复触发
    private var decodeWatchJob: Job? = null
    private var decodeCompatTried = false

    // 出错瞬间后端的位置可能已经归零，重连与持久化都用这个
    private var lastKnownPositionMillis = 0L
    private var released = false

    /** 续播记录的键。从下载页进来的本地文件可能没有 fileId，只能退回路径。 */
    private val positionKey: String get() = fileId.ifBlank { localPathHint.orEmpty() }

    init {
        if (initialVideoEffects != VideoEffects()) {
            backend.setVideoEffects(initialVideoEffects.normalized())
        }
        scope.launch { backend.events.collect(::onBackendEvent) }
        scope.launch {
            snapshotFlow { backend.positionMillis }.collect { position ->
                // 新文件出第一帧前，后端报的可能还是上一个文件的位置
                if (startedThisAttempt && position > 0L) lastKnownPositionMillis = position
            }
        }
        scope.launch { persistLoop() }
        scope.launch {
            // 有人在等时读得最急，见 PikPakStreamReader.urgent：开播前、拖动后、卡顿时。平时播放器往后缓冲的读
            // 排在它们之后，拖动那一下不必与自己的缓冲读排队。拖动单独记：桌面端后端拖动时不报缓冲，
            // 只看缓冲的话开关从没打开过，那几次拖动都在与缓冲读排队（2026-09-28，一次等了 6.7 秒）
            snapshotFlow { isPreparing || backend.isBuffering || seeking }.collect { waiting -> prepared?.urgent = waiting }
        }
        scope.launch {
            // 把播放器的实时缓冲余量与当前变体估算字节速率同步给 SDK，供播放头停滞时按期限发起救援。
            // 只读纯内存 Compose State，不在 UI 线程同步跨界读取 mpv JNI 属性
            snapshotFlow {
                Triple(
                    prepared,
                    backend.positionMillis to backend.bufferedPositionMillis,
                    startedThisAttempt,
                )
            }.collect { (active, posAndBuf, started) ->
                if (active == null || isLocalPlayback || !usingProxy || isImage || !started) return@collect
                val (posMs, bufPosMs) = posAndBuf
                val bufferedMs = (bufPosMs - posMs).coerceAtLeast(0L)
                active.reportPlaybackBuffer(bufferedMs.milliseconds, active.estimatedBytesPerSecond)
            }
        }
        scope.launch {
            // 外挂字幕在文件加载之后才挂上，列表会分几次变长，每次都重新套用
            snapshotFlow { backend.audioTracks to backend.subtitleTracks }.collect {
                selectPendingManualSubtitle()
                applyTrackPreferences()
            }
        }
        if (initialAdopted != null) adopt(initialAdopted) else reload()
    }

    private fun adopt(adopted: AdoptedPlayback) {
        prepared = adopted.prepared
        mediaInfo = adopted.mediaInfo
        localPathHint = adopted.localPath ?: localPathHint
        isLocalPlayback = adopted.localPath != null
        localPlaybackPath = adopted.localPath
        usingProxy = adopted.usingProxy
        activeQuality = adopted.mediaInfo?.transcodeName
        isPreparing = false
        isRecovering = false
        startedThisAttempt = true
        lastKnownPositionMillis = backend.positionMillis.coerceAtLeast(0L)
    }

    fun selectAudioTrack(track: MediaTrack) {
        preferredAudio = track
        tracksChosenThisFile = true
        backend.selectAudioTrack(track.id)
    }

    /** [track] 为 null 时关闭字幕。 */
    fun selectSubtitleTrack(track: MediaTrack?) {
        preferredSubtitle = track
        prefersSubtitlesOff = track == null
        tracksChosenThisFile = true
        backend.selectSubtitleTrack(track?.id)
    }

    /**
     * 本机的字幕文件。[path] 要是后端能直接读的路径，Android 的 content: URI 由平台先复制出来。
     * [forFileId] 是弹出选择框时正在放的视频：选文件与复制期间可能已自动连播到下一集，
     * 字幕只属于选它时的那一集，换过就不挂。
     */
    fun addLocalSubtitle(forFileId: String, path: String, name: String) {
        if (fileId != forFileId || released) {
            _messages.tryEmit(tr("视频已切换，未加载字幕", "Video changed; subtitle not loaded", "動画が切り替わったため、字幕を読み込めませんでした", "동영상이 전환되어 자막을 불러오지 않았습니다", "影片已切換，未載入字幕"))
            return
        }
        val subtitle = ManualSubtitle(title = name, localPath = path, fileId = null)
        manualSubtitles = manualSubtitles + subtitle
        attachManualSubtitle(ExternalSubtitle(url = path, title = name, language = null))
    }

    /** 网盘上的字幕文件，与自动挂的外挂字幕一样经本机代理读。 */
    fun addDriveSubtitle(subtitleFileId: String, name: String) {
        val videoFileId = fileId
        scope.launch {
            val localSubtitle = try {
                repository.localPath(subtitleFileId, subtitle = true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _messages.tryEmit(tr("无法打开字幕文件", "Unable to open subtitle file", "字幕ファイルを開けません", "자막 파일을 열 수 없습니다", "無法開啟字幕檔案"))
                return@launch
            }
            localSubtitle?.let { path ->
                addLocalSubtitle(videoFileId, path, name)
                return@launch
            }
            val stream = repository.prepareSubtitle(subtitleFileId)
            if (stream == null) {
                _messages.tryEmit(tr("无法打开字幕文件", "Unable to open subtitle file", "字幕ファイルを開けません", "자막 파일을 열 수 없습니다", "無法開啟字幕檔案"))
                return@launch
            }
            // 取流期间换了集，这条字幕不属于新文件
            if (fileId != videoFileId || released) {
                stream.close()
                return@launch
            }
            subtitleStreams = subtitleStreams + stream
            manualSubtitles = manualSubtitles + ManualSubtitle(title = name, localPath = null, fileId = subtitleFileId)
            attachManualSubtitle(ExternalSubtitle(url = stream.url, title = name, language = null))
        }
    }

    private fun attachManualSubtitle(subtitle: ExternalSubtitle) {
        // 日志只留扩展名，文件名不进导出的日志
        PikoLog.i(TAG, "手动挂字幕，格式 ${subtitle.title.substringAfterLast('.', "未知")}，${logFile(fileId, title)}")
        pendingManualTitle = subtitle.title
        backend.addSubtitle(subtitle)
    }

    /**
     * 后端挂上时已经选中，这里只把它记成用户的选择：之后重开文件（换清晰度、重连）时按标题找回它，
     * 而不是被上一集的偏好或自动选择换掉。
     */
    private fun selectPendingManualSubtitle() {
        val title = pendingManualTitle ?: return
        val track = backend.subtitleTracks.lastOrNull { it.isExternal && it.title == title } ?: return
        pendingManualTitle = null
        selectSubtitleTrack(track)
    }

    fun setRotation(degrees: Int) {
        val normalized = degrees.mod(360) / 90 * 90
        if (normalized != rotationDegrees && cropRegion != null) setCropRegion(null)
        rotationDegrees = normalized
        backend.setRotation(normalized)
    }

    private fun applyTrackPreferences() {
        if (tracksChosenThisFile) return
        preferredAudio?.let { preferred ->
            matchTrack(backend.audioTracks, preferred)?.takeIf { it.id != backend.selectedAudioTrackId }
                ?.let { backend.selectAudioTrack(it.id) }
        }
        when {
            prefersSubtitlesOff -> if (backend.selectedSubtitleTrackId != null && backend.subtitleTracks.isNotEmpty()) {
                backend.selectSubtitleTrack(null)
            }
            else -> preferredSubtitle?.let { preferred ->
                matchTrack(backend.subtitleTracks, preferred)?.takeIf { it.id != backend.selectedSubtitleTrackId }
                    ?.let { backend.selectSubtitleTrack(it.id) }
            }
        }
    }

    fun togglePlayPause() {
        if (backend.isPlaying) backend.pause() else backend.play()
    }

    fun play() = backend.play()

    fun pause() = backend.pause()

    fun seekTo(positionMillis: Long) {
        val upper = durationMillis.takeIf { it > 0L } ?: Long.MAX_VALUE
        backend.seekTo(positionMillis.coerceIn(0L, upper))
        watchSeek()
    }

    private var seekWatch: Job? = null

    /**
     * 记下拖动后多久画面重新走起来，与信息流的「定位后画面走起来」对照。连着拖（按住方向键）只记最后一次；
     * 暂停着拖的等不到走起来，不记。
     */
    private fun watchSeek() {
        seekWatch?.cancel()
        val sought = TimeSource.Monotonic.markNow()
        seeking = true
        seekWatch = scope.launch {
            // 等的期间后端报没报缓冲：报了是在等网络，没报是慢在解码（精确定位要从前一个关键帧解到目标）
            var sawBuffering = backend.isBuffering
            val bufferingWatch = launch { snapshotFlow { backend.isBuffering }.first { it }; sawBuffering = true }
            // 刚定位时报的位置可能还是定位前的
            delay(SEEK_SETTLE_MS)
            val from = backend.positionMillis
            val resumed = withTimeoutOrNull(SEEK_WATCH_MS) {
                snapshotFlow { backend.isPlaying && backend.positionMillis >= from + SEEK_EVIDENCE_MS }.first { it }
            } != null
            bufferingWatch.cancel()
            seeking = false
            if (resumed) {
                PikoLog.d(
                    TAG,
                    "拖动后画面走起来 ${sought.elapsedNow().inWholeMilliseconds - SEEK_EVIDENCE_MS} ms，${if (sawBuffering) "等过缓冲" else "没报缓冲"}",
                )
            }
        }
    }

    fun seekBy(deltaMillis: Long) = seekTo(backend.positionMillis + deltaMillis)

    fun setSpeed(speed: Float) {
        sessionSpeed = speed
        backend.setSpeed(speed)
    }

    fun setAspectRatio(mode: PlayerAspectRatio) = backend.setAspectRatio(mode)

    fun setCropRegion(region: VideoCropRegion?) = backend.setCropRegion(region)

    /** 应用 VR 视角。第一次开启时先退出框选填充，免得 mpv 的缩放叠在球面投影上。 */
    fun updateVrMode(mode: VrModeState) {
        if (!supportsVrMode) return
        val next = mode.normalized()
        if (next == vrMode) return
        if (next.enabled && !vrMode.enabled) {
            if (cropRegion != null) backend.setCropRegion(null)
            if (aspectRatio == PlayerAspectRatio.RegionCrop) backend.setAspectRatio(PlayerAspectRatio.Fit)
        }
        vrMode = next
        backend.setVrMode(next)
    }

    /**
     * 拖动画面转视角。指针事件一帧可能来好几次，增量在状态持有者里同步累加，
     * 不等重组，免得同一帧里的几次位移都以旧朝向为起点、只留下最后一次。
     */
    fun panVr(deltaYawRadians: Float, deltaPitchRadians: Float) =
        updateVrMode(vrMode.panned(deltaYawRadians, deltaPitchRadians))

    fun zoomVr(scale: Float) = updateVrMode(vrMode.zoomed(scale))

    /** 应用画面效果。参数在状态持有者里统一限幅，UI 只负责把新值交过来。 */
    fun updateVideoEffects(effects: VideoEffects) {
        if (!supportsVideoEffects) return
        val next = effects.normalized()
        if (next == videoEffects) return
        videoEffects = next
        backend.setVideoEffects(next)
        if (comparisonPanelOpen) refreshComparisonFrames()
    }

    fun resetVideoEffects() = updateVideoEffects(VideoEffects())

    /** 画面面板打开/关闭时调用；打开后自动截取一轮原片与效果帧。 */
    fun setComparisonVisible(visible: Boolean) {
        comparisonPanelOpen = visible
        if (visible) {
            refreshComparisonFrames()
        } else {
            comparisonJob?.cancel()
            comparisonJob = null
            comparisonLoading = false
        }
    }

    /**
     * 重新截取原片与效果帧。滑块拖动期间会不断取消上一轮，等手停下来约 450ms 才真正截，
     * 避免每移动一点就暂停/读两张大图。
     */
    fun refreshComparisonFrames() {
        if (!supportsVideoEffects || released) return
        comparisonJob?.cancel()
        comparisonJob = scope.launch {
            delay(COMPARISON_DEBOUNCE_MILLIS)
            comparisonLoading = true
            comparisonFailed = false
            val original = runCatching { backend.captureFrame(includeEffects = false) }.getOrNull()
            val processed = runCatching { backend.captureFrame(includeEffects = true) }.getOrNull()
            if (!released) {
                if (original != null) frameSnapshot = original
                val left = original ?: comparisonFrames?.original ?: processed
                val right = processed ?: comparisonFrames?.processed ?: original
                if (left != null && right != null) {
                    comparisonFrames = PlayerFramePair(left, right)
                } else {
                    comparisonFailed = true
                }
                comparisonLoading = false
            }
        }
    }

    /** 只对当前文件生效，不动设置页的默认值。切档要重新打开文件，必有一瞬黑帧。 */
    fun selectDecodeMode(mode: VideoDecodeMode) {
        if (mode == decodeMode) return
        decodeMode = mode
        pendingStartMillis = currentPosition()
        resetRecovery()
        backend.setDecodeMode(mode)
        reload()
    }

    /** 播放详细信息面板的内容：从哪里读、哪一档，再加 mpv 读得到的编码与缓冲。面板开着时每秒取一次。 */
    fun stats(): List<PlaybackStatsSection> {
        // 走不走本机代理是实现细节，看的人只关心是不是在用流量
        val source = if (isLocalPlayback) tr("本机", "This device", "この端末", "이 기기", "本機") else tr("网盘", "Drive", "ドライブ", "드라이브", "雲端硬碟")
        val quality = if (isLocalPlayback) null else activeQuality ?: tr("原画", "Original", "オリジナル", "원본", "原畫")
        val playback = PlaybackStatsSection(tr("播放", "Play", "再生", "재생", "播放"), listOfNotNull(tr("来源", "Source", "ソース", "출처", "來源") to source, quality?.let { tr("画质", "Quality", "画質", "화질", "畫質") to it }))
        return listOf(playback) + readPlaybackStats(backend::mpvProperty)
    }

    fun selectQuality(quality: String) {
        if (isLocalPlayback || quality !in qualityOptions || quality == currentQuality) return
        pendingStartMillis = currentPosition()
        requestedQuality = quality
        switchingQuality = quality
        // 之后几集按这一档的画面高度挑，不照名字找：别的集未必有同名的一档，照名字找不到会退回原画
        sessionMaxHeight = if (quality == ORIGINAL_QUALITY) {
            0
        } else {
            mediaInfo?.playbackQualityHeight(quality)
        }
        // 切清晰度是用户动作，不是故障：退避次数与换源进度都给新流重新算
        resetRecovery()
        reload()
    }

    fun retry() {
        pendingStartMillis = currentPosition()
        resetRecovery()
        reload()
    }

    fun restartFromBeginning() {
        backend.seekTo(0L)
        resumedFromMillis = null
    }

    fun dismissResumeTip() {
        resumedFromMillis = null
    }

    /** 同目录换片。清晰度、续播与重试状态都跟着新文件重来。 */
    fun switchTo(fileId: String, fileName: String, localPath: String? = null) {
        if (fileId == this.fileId && localPath == localPathHint) return
        val previousKey = positionKey
        val previousPosition = lastKnownPositionMillis
        val previousDuration = durationMillis
        scope.launch { persist(previousKey, previousPosition, previousDuration) }
        // 上一集最后不足一个上报间隔的进度，换片后就报不出去了，这里补一次
        if (startedThisAttempt && !isImage) {
            val previousFileId = this.fileId
            scope.launch { runCatchingNonCancel { repository.reportPlay(previousFileId, previousPosition, previousDuration, stopped = true) } }
        }

        this.fileId = fileId
        title = fileName
        localPathHint = localPath
        frameSnapshot = null
        comparisonFrames = null
        comparisonFailed = false
        comparisonJob?.cancel()
        comparisonJob = null
        comparisonLoading = false
        localPlaybackPath = null
        mediaInfo = null
        activeQuality = null
        requestedQuality = null
        switchingQuality = null
        pendingStartMillis = null
        lastKnownPositionMillis = 0L
        manualSubtitles = emptyList()
        pendingManualTitle = null
        // 换片后视角回到正前方：上一集停在什么角度，对下一集多半没有意义
        if (vrMode.enabled) {
            val reset = vrMode.resetView()
            vrMode = reset
            backend.setVrMode(reset)
        }
        resetRecovery()
        reload()
    }

    /** 点到正在放的那集只收起面板：它若是本地副本，按 fileId 重开会丢掉本地路径的提示并从头取流。 */
    fun playEntry(entry: PlaylistEntry) {
        if (entry.fileId != fileId) switchTo(entry.fileId, entry.name)
    }

    fun playPrevious() {
        previousEntry?.let(::playEntry)
    }

    fun playNext() {
        nextEntry?.let(::playEntry)
    }

    /** 播放途中才发现本机有完整副本（如下载刚完成），从当前位置换到本地文件。 */
    fun useLocalCopy(path: String) {
        if (isLocalPlayback) return
        localPathHint = path
        switchingQuality = null
        pendingStartMillis = currentPosition()
        resetRecovery()
        reload()
    }

    /**
     * 释放代理会话。后端由创建它的一方释放，续播位置由作用域取消时补写。
     * [afterClosed] 在全部代理流关闭后由 IO 作用域调用，包括没有代理流的本地播放。
     */
    fun release(afterClosed: (() -> Unit)? = null) {
        if (released) return
        released = true
        prepareJob?.cancel()
        recoveryJob?.cancel()
        comparisonJob?.cancel()
        backend.stop()
        val oldStreams = detachPrepared()
        if (!backend.requiresAsyncStopDrain && afterClosed == null) {
            oldStreams.forEach { runCatching { it.close() } }
        } else {
            retireScope.launch {
                try {
                    if (oldStreams.isNotEmpty() && backend.requiresAsyncStopDrain) {
                        withTimeoutOrNull(STOP_DRAIN_TIMEOUT_MILLIS) { backend.stopAndAwaitIdle() }
                    }
                } catch (_: Throwable) {
                } finally {
                    // 先断开回环连接，唤醒输入线程，再销毁后端的原生句柄。
                    oldStreams.forEach { runCatching { it.close() } }
                    afterClosed?.invoke()
                }
            }
        }
    }

    private fun currentPosition(): Long =
        backend.positionMillis.takeIf { it > 0L && startedThisAttempt } ?: lastKnownPositionMillis

    private fun resetRecovery() {
        recoveryJob?.cancel()
        stableJob?.cancel()
        retryAttempt = 0
        preferDirectLink = false
        directLinkTried = false
        isRecovering = false
    }

    private fun reload() {
        prepareJob?.cancel()
        prepareJob = scope.launch { prepare() }
    }

    private suspend fun prepare() {
        isPreparing = true
        failure = null
        startedThisAttempt = false
        resumeTipJob?.cancel()
        decodeWatchJob?.cancel()
        resumedFromMillis = null
        val oldStreams = detachPrepared()
        if (oldStreams.isNotEmpty()) {
            try {
                withTimeoutOrNull(STOP_DRAIN_TIMEOUT_MILLIS) { backend.stopAndAwaitIdle() }
            } finally {
                withContext(NonCancellable) {
                    oldStreams.forEach { runCatching { it.close() } }
                }
            }
        } else {
            backend.stop()
        }
        try {
            val pending = pendingStartMillis
            pendingStartMillis = null
            // 同步开着时优先用 PikPak 播放历史里的位置：它含其他客户端看到的进度。查它要一次请求，
            // 与取流并行，到开播前才取结果，等不到就退回本机记录
            val cloudPosition = if (pending == null) scope.async { repository.cloudPlaybackPosition(fileId) } else null
            var saved: Long? = null
            suspend fun startPosition(): Long {
                if (pending != null) return pending.also { attemptStartMillis = it }
                val cloud = withTimeoutOrNull(CLOUD_RESUME_WAIT_MILLIS) { cloudPosition?.await() }
                saved = (cloud ?: repository.getPlaybackPosition(positionKey)).takeIf { it > RESUME_THRESHOLD_MILLIS }
                saved?.let { PikoLog.d(TAG, "续播自 $it ms，取自${if (cloud != null) "云端播放历史" else "本机记录"}") }
                return (saved ?: 0L).also { attemptStartMillis = it }
            }

            tracksChosenThisFile = false
            val localPath = resolveLocalPath(fileId, repository.localPath(fileId) ?: localPathHint)
            if (localPath != null) {
                isLocalPlayback = true
                localPlaybackPath = localPath
                usingProxy = false
                activeQuality = null
                PikoLog.i(TAG, "打开本地副本：${logFile(fileId, title)}")
                backend.open(PlaybackTarget.LocalFile(localPath), startPosition(), subtitles = openSubtitles())
                sessionSpeed?.let(backend::setSpeed)
            } else {
                isLocalPlayback = false
                localPlaybackPath = null
                val prepareStarted = TimeSource.Monotonic.markNow()
                val playback = repository.preparePlayback(fileId, requestedQuality, sessionMaxHeight ?: defaultMaxHeight()).getOrThrow()
                val prepareMillis = prepareStarted.elapsedNow().inWholeMilliseconds
                // 出第一帧前就有人在等；之后由 init 里按缓冲状态接管
                playback.urgent = true
                prepared = playback
                mediaInfo = playback.info
                // 高码率按实测平均字节速率加深缓冲；后端不支持时忽略
                backend.tuneBuffering(playback.estimatedBytesPerSecond)
                // 按实际打开的那一档标：没点选过时由设置的上限挑，点选的档位没有时 SDK 退回原画
                activeQuality = playback.info.transcodeName
                when (playback.info.kind) {
                    PlayableMediaKind.Image -> Unit
                    PlayableMediaKind.UnsupportedImage -> failure = tr("GIF 暂不支持预览", "GIF preview is not supported yet", "GIFのプレビューにはまだ対応していません", "GIF 미리 보기는 아직 지원하지 않습니다", "GIF 暫不支援預覽")
                    PlayableMediaKind.Video -> {
                        val proxyUrl = playback.proxyUrl.takeUnless { preferDirectLink }
                        usingProxy = proxyUrl != null
                        val info = playback.info
                        PikoLog.i(
                            TAG,
                            "打开：${logFile(fileId, title)}，${if (usingProxy) "经代理" else "直链"}，${if (info.isOrigin) "原画" else info.currentResolution + "p 转码"}，" +
                                "${info.width}x${info.height}，${info.sizeBytes} B，取流 $prepareMillis ms" +
                                (requestedQuality?.let { "，指定档位 $it" } ?: "") + (if (retryAttempt > 0) "，第 $retryAttempt 次重连" else ""),
                        )
                        backend.open(PlaybackTarget.Url(proxyUrl ?: playback.info.currentUrl), startPosition(), subtitles = openSubtitles())
                        sessionSpeed?.let(backend::setSpeed)
                    }
                }
            }
            cloudPosition?.cancel()
            saved?.let { if (!isImage) showResumeTip(it) }
            isPreparing = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PikoLog.w(TAG, "取流失败：${logFile(fileId, title)}", e)
            switchingQuality = null
            failure = dev.piko.shared.notice.PikoErrorMapper.failure(tr("播放", "Playback", "再生", "재생", "播放"), e)
            isPreparing = false
            // 这一轮连流都没拿到，退避到此为止，否则失败卡片会被加载态一直挡着
            isRecovering = false
        }
    }

    private fun onBackendEvent(event: PlaybackBackendEvent) {
        if (released) return
        when (event) {
            PlaybackBackendEvent.Ready -> {
                if (!startedThisAttempt) PikoLog.d(TAG, "首帧就绪")
                startedThisAttempt = true
                isRecovering = false
                switchingQuality?.let { target ->
                    switchingQuality = null
                    val switched = if (target == ORIGINAL_QUALITY) activeQuality == null else activeQuality == target
                    _messages.tryEmit(
                        if (switched) {
                            tr("清晰度切换成功", "Quality switched", "画質を切り替えました", "화질 전환이 완료되었습니다", "畫質切換成功")
                        } else {
                            TRANSCODE_GONE_MESSAGE
                        },
                    )
                }
                startDecodePacingWatch()
                // 出第一帧不代表故障过去了：流每次放几秒就断，立刻清零会无限重连。
                // 稳定播放一段时间才把退避次数还原
                stableJob?.cancel()
                stableJob = scope.launch {
                    delay(STABLE_PLAYBACK_MILLIS)
                    retryAttempt = 0
                }
            }

            PlaybackBackendEvent.Ended -> {
                val key = positionKey
                scope.launch { runCatchingNonCancel { repository.savePlaybackPosition(key, 0L) } }
                // 放完接着放下一集。switchTo 会按片尾位置再存一次，而片尾位置存的也是 0
                nextEntry?.let(::playEntry)
            }

            is PlaybackBackendEvent.Error -> onPlaybackError(event.detail)
        }
    }

    /**
     * 盯零拷贝硬解的出帧节奏。
     *
     * Android 的 `mediacodec` 把画面直接交给 Surface，帧何时上屏由解码器的输出队列决定；
     * 部分机型或码流（B 帧多、VFR、23.976 一类非整数帧率）出帧不匀，表现就是一卡一卡，
     * 但解码并不慢——统计里解码丢帧不涨，涨的是错时渲染/渲染延迟。
     *
     * 开播后观察一段时间，错时渲染占已解码帧的比例偏高就改用兼容硬解（`mediacodec-copy`：
     * 仍是 SoC 硬解，帧拷回内存由播放器排帧）并从当前位置续播，只对本文件试一次。
     */
    private fun startDecodePacingWatch() {
        if (decodeCompatTried || isLocalPlayback || isImage) return
        decodeWatchJob?.cancel()
        decodeWatchJob = scope.launch {
            var baseErrors: Long? = null
            var baseFrames: Long? = null
            repeat(DECODE_WATCH_SAMPLES) {
                delay(DECODE_WATCH_INTERVAL_MILLIS)
                if (decodeCompatTried || isLocalPlayback || !startedThisAttempt) return@launch
                // 只有零拷贝 mediacodec 需要盯；copy 与软解都由播放器自己排帧
                if (backend.mpvProperty("hwdec-current")?.trim() != ZERO_COPY_HWDEC) return@launch
                val mistimed = backend.mpvProperty("mistimed-frame-count")?.toLongOrNull()
                val delayed = backend.mpvProperty("vo-delayed-frame-count")?.toLongOrNull()
                if (mistimed == null && delayed == null) return@launch
                val frames = backend.mpvProperty("estimated-frame-number")?.toLongOrNull() ?: return@launch
                val errors = (mistimed ?: 0L) + (delayed ?: 0L)
                val prevErrors = baseErrors
                val prevFrames = baseFrames
                if (prevErrors == null || prevFrames == null) {
                    baseErrors = errors
                    baseFrames = frames
                    return@repeat
                }
                val deltaFrames = frames - prevFrames
                // 样本太短，或刚 seek/重开过：把基准往前推，避免拿抖动期的计数下结论
                if (deltaFrames < DECODE_WATCH_MIN_FRAMES) {
                    baseErrors = errors
                    baseFrames = frames
                    return@repeat
                }
                val deltaErrors = (errors - prevErrors).coerceAtLeast(0L)
                // 比例判据之外再留一个绝对量：帧数报不出来或帧率很低时，几十次错时也已经是肉眼可见的卡
                if (deltaErrors * 100L / deltaFrames >= DECODE_WATCH_ERROR_PERCENT || deltaErrors >= DECODE_WATCH_MIN_ERRORS) {
                    PikoLog.i(TAG, "零拷贝硬解出帧节奏不稳（错时/延迟 $deltaErrors/$deltaFrames 帧），改用兼容硬解续播")
                    decodeCompatTried = true
                    decodeMode = VideoDecodeMode.Compatible
                    pendingStartMillis = currentPosition()
                    resetRecovery()
                    backend.preferCompatibleDecoding()
                    reload()
                }
                return@launch
            }
        }
    }

    private fun onPlaybackError(detail: String?) {
        stableJob?.cancel()
        if (!startedThisAttempt) switchingQuality = null
        val safeDetail = detail?.takeUnless { dev.piko.shared.data.LocalLocation.isLocal(fileId) }
        val message = safeDetail?.takeIf { it.isNotBlank() }?.let { tr("播放失败：$it", "Playback failed: $it", "再生に失敗しました：$it", "재생 실패: $it", "播放失敗：$it") } ?: tr("播放中断", "Playback interrupted", "再生が中断されました", "재생이 중단되었습니다", "播放中斷")
        PikoLog.w(
            TAG,
            "$message（${if (isLocalPlayback) "本地" else if (usingProxy) "代理" else "直链"}，" +
                "${if (startedThisAttempt) "播放中，第 ${retryAttempt + 1} 次重连" else "首帧前"}，位置 ${currentPosition()} ms）",
        )
        // 本地文件重来一遍还是同一个错误，直接交给用户
        if (isLocalPlayback) {
            failure = message
            return
        }

        if (!startedThisAttempt) {
            // 还没出第一帧：同一条路原样重试没有意义，换一条
            pendingStartMillis = attemptStartMillis
            if (usingProxy && !directLinkTried) {
                // 代理与直链读的是同一份字节，先排除代理本身的问题。只试一次：
                // 直链也失败就说明坏的不是代理，换到转码流后不必再绕一遍直链
                PikoLog.i(TAG, "首帧前失败，换直链重试一次")
                directLinkTried = true
                preferDirectLink = true
                isRecovering = true
                reload()
                return
            }
            val transcode = mediaInfo?.bestTranscodeName()
            if (activeQuality == null && transcode != null) {
                PikoLog.i(TAG, "原画首帧前失败，换 $transcode 转码")
                preferDirectLink = false
                requestedQuality = transcode
                isRecovering = true
                _messages.tryEmit(tr("无法播放原画，已切换至转码画质", "Unable to play original; switched to transcoded stream", "オリジナルを再生できないため、変換ストリームに切り替えました", "원본을 재생할 수 없어 변환 화질로 전환했습니다", "無法播放原畫，已切換至轉碼畫質"))
                reload()
                return
            }
            PikoLog.w(TAG, "首帧前失败，来源已试尽（直链${if (directLinkTried) "已试" else "未试"}，档位 ${activeQuality ?: "原画"}），放弃")
            pendingStartMillis = null
            isRecovering = false
            // 转码流一帧都没放出来，多半是服务端那一档坏了（有的档回 206 却没有正文，见 PikoMediaRepository.probeTranscode），
            // 播放器给的原因只是读不到数据，照抄会让人以为是网络或 Piko 的问题
            failure = activeQuality?.let { tr("$it 转码流暂不可用，请切换其他画质", "$it transcoded stream is unavailable. Choose another quality", "$it の変換ストリームを利用できません。別の画質を選択してください", "$it 변환 스트림을 사용할 수 없습니다. 다른 화질을 선택해 주세요", "$it 轉碼串流暫時無法使用，請切換其他畫質") } ?: message
            return
        }

        if (retryAttempt >= RECOVERY_DELAYS_MILLIS.size) {
            PikoLog.w(TAG, "播放中断，${RECOVERY_DELAYS_MILLIS.size} 次重连都未恢复，放弃")
            isRecovering = false
            failure = message
            return
        }
        val resumeFrom = currentPosition()
        isRecovering = true
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            delay(RECOVERY_DELAYS_MILLIS[retryAttempt])
            retryAttempt += 1
            pendingStartMillis = resumeFrom
            reload()
        }
    }

    private fun showResumeTip(fromMillis: Long) {
        resumedFromMillis = fromMillis
        resumeTipJob?.cancel()
        resumeTipJob = scope.launch {
            delay(RESUME_TIP_MILLIS)
            resumedFromMillis = null
        }
    }

    private suspend fun persistLoop() {
        try {
            while (true) {
                delay(PERSIST_INTERVAL_MILLIS)
                persist(positionKey, lastKnownPositionMillis, durationMillis)
                reportPlay(force = false)
            }
        } finally {
            // 离开播放器时补一次，否则最后不足 5 秒的进度会丢
            withContext(NonCancellable) {
                persist(positionKey, lastKnownPositionMillis, durationMillis)
                reportPlay(force = true, stopped = true)
            }
        }
    }

    // 上一次上报的文件与时刻。服务端丢掉同一文件间隔太短的上报且不报错，所以自己节流
    private var lastReportedFileId = ""
    private var lastReportedAt = TimeSource.Monotonic.markNow()

    /**
     * 把进度报给 PikPak 的播放历史。要在出了第一帧之后、位置确实在走的时候才报：
     * 换片途中报出去的是上一个文件的位置。[force] 用于离开播放器，这时不看间隔。
     */
    private suspend fun reportPlay(force: Boolean, stopped: Boolean = false) {
        val id = fileId
        if (!startedThisAttempt || isImage || id.isBlank()) return
        val sameFile = id == lastReportedFileId
        if (!force && sameFile && lastReportedAt.elapsedNow() < PLAY_REPORT_INTERVAL) return
        lastReportedFileId = id
        lastReportedAt = TimeSource.Monotonic.markNow()
        runCatchingNonCancel { repository.reportPlay(id, lastKnownPositionMillis, durationMillis, stopped) }
    }

    private suspend fun persist(key: String, positionMillis: Long, durationMillis: Long) {
        if (key.isBlank() || isImage) return
        runCatchingNonCancel {
            // 放完最后十秒记 0，下次从头播，而不是停在片尾
            if (durationMillis > 0L && positionMillis >= durationMillis - NEAR_END_MILLIS) {
                repository.savePlaybackPosition(key, 0L)
            } else if (positionMillis > MIN_PERSIST_MILLIS) {
                repository.savePlaybackPosition(key, positionMillis)
            }
        }
    }

    private fun detachPrepared(): List<AutoCloseable> {
        val active = prepared
        prepared = null
        val subs = subtitleStreams
        subtitleStreams = emptyList()
        return buildList {
            if (active != null) add(active)
            addAll(subs)
        }
    }

    /**
     * 当前视频挂着的外挂字幕，各开一个代理会话，用户手动挂过的排在后面。播放列表还没取到时最多等一会儿：
     * 开播后虽然也能再挂（见 [PlaybackBackend.addSubtitle]），但「文件里没有选中的字幕就选第一条外挂」
     * 只在打开时判断一次，晚到的字幕不会被自动选中。开不起来的那条跳过。
     */
    private suspend fun openSubtitles(): List<ExternalSubtitle> {
        if (!isPlaylistLoaded && !waitedForPlaylist) {
            waitedForPlaylist = true
            withTimeoutOrNull(PLAYLIST_WAIT_MILLIS) { snapshotFlow { isPlaylistLoaded }.first { it } }
        }
        val refs = currentEntry?.subtitles.orEmpty()
        // 每开一条就登记，由 closePrepared 统一关。攒齐了再交出去的话，换集取消准备时已开的几条无人关闭；
        // 整体赋值还会盖掉这期间 addDriveSubtitle 登记的那条
        fun register(stream: ProxyStream): String {
            subtitleStreams = subtitleStreams + stream
            return stream.url
        }
        val subtitles = refs.mapNotNull { ref ->
            repository.localPath(ref.fileId, subtitle = true)?.let { path ->
                return@mapNotNull ExternalSubtitle(path, ref.language ?: "外挂字幕", ref.language?.let(::subtitleLanguageCode))
            }
            val stream = repository.prepareSubtitle(ref.fileId) ?: return@mapNotNull null
            ExternalSubtitle(url = register(stream), title = ref.language ?: tr("外挂字幕", "External subtitles", "外部字幕", "외부 자막", "外掛字幕"), language = ref.language?.let(::subtitleLanguageCode))
        }
        val manual = manualSubtitles.mapNotNull { subtitle ->
            val url = subtitle.localPath
                ?: subtitle.fileId?.let { id -> repository.prepareSubtitle(id)?.let(::register) }
                ?: return@mapNotNull null
            ExternalSubtitle(url = url, title = subtitle.title, language = null)
        }
        return subtitles + manual
    }

    private suspend fun runCatchingNonCancel(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 持久化失败不能掐掉播放
            PikoLog.w(TAG, "保存或上报播放进度失败", e)
        }
    }

    private companion object {
        const val TAG = "Player"

        /** 拖动后位置走过这么多才算画面走起来，计时里扣掉它；等这么久还不走就不记。 */
        const val SEEK_EVIDENCE_MS = 300L
        const val SEEK_SETTLE_MS = 200L
        const val SEEK_WATCH_MS = 15_000L
        const val RESUME_THRESHOLD_MILLIS = 3_000L

        // 打开第一个文件前等播放列表的上限，超过就不带外挂字幕先放
        const val PLAYLIST_WAIT_MILLIS = 3_000L

        // 开播前等云端续播位置的上限。它与取流并行，通常早已回来；网络差时不为它拖住开播
        const val CLOUD_RESUME_WAIT_MILLIS = 1_500L

        // 实测服务端丢掉间隔约 1.5 秒的上报、收下 6 秒的，留足余量
        val PLAY_REPORT_INTERVAL = 10.seconds
        const val NEAR_END_MILLIS = 10_000L
        const val MIN_PERSIST_MILLIS = 1_500L
        const val PERSIST_INTERVAL_MILLIS = 5_000L
        const val RESUME_TIP_MILLIS = 5_000L
        const val STABLE_PLAYBACK_MILLIS = 15_000L
        const val STOP_DRAIN_TIMEOUT_MILLIS = 350L
        const val COMPARISON_DEBOUNCE_MILLIS = 450L

        // 零拷贝硬解出帧节奏的观察窗口：连续 6 次、每次 2.5 秒，约 15 秒出结论
        const val DECODE_WATCH_SAMPLES = 6
        const val DECODE_WATCH_INTERVAL_MILLIS = 2_500L
        const val DECODE_WATCH_MIN_FRAMES = 120L
        const val DECODE_WATCH_ERROR_PERCENT = 5L
        const val DECODE_WATCH_MIN_ERRORS = 40L
        const val ZERO_COPY_HWDEC = "mediacodec"

        val RECOVERY_DELAYS_MILLIS = longArrayOf(500L, 1_500L, 4_000L)
        val retireScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** 手动挂上的一条字幕：本机的记路径，网盘的记 ID，每次打开文件时重新开代理会话。 */
private class ManualSubtitle(val title: String, val localPath: String?, val fileId: String?)

/** 解析器给的字幕语言（「简」「繁日」）换成 mpv 按 slang 匹配用的代码。 */
private fun subtitleLanguageCode(label: String): String? = when {
    label.startsWith("简") -> "chs"
    label.startsWith("繁") -> "cht"
    label.startsWith("英") -> "eng"
    label.startsWith("日") -> "jpn"
    else -> null
}
