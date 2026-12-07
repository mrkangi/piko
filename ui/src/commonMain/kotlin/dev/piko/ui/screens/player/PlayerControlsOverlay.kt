package dev.piko.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled._360
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import dev.piko.data.auth.PlayerGestureDefaults
import dev.piko.shared.i18n.tr
import dev.piko.shared.media.player.MediaTrack
import dev.piko.shared.media.player.PlaybackStatsSection
import dev.piko.shared.media.player.PlayerAspectRatio
import dev.piko.shared.media.player.PlayerFrameSnapshot
import dev.piko.shared.media.player.PlaylistEntry
import dev.piko.shared.media.player.VideoCropRegion
import dev.piko.shared.media.player.VideoDecodeMode
import dev.piko.shared.media.player.VideoEffects
import dev.piko.shared.media.player.VideoEffectsStatus
import dev.piko.shared.media.player.VrModeState
import dev.piko.ui.components.CompactMediaLoadingIndicator
import dev.piko.ui.components.LocalPointerSource
import dev.piko.ui.components.SheetAction
import io.github.nihildigit.pikpak.FileStat
import kotlin.math.abs

private val HUD_TOP_PADDING = 88.dp
private val COMPACT_WIDTH = 600.dp
private const val WHEEL_ZOOM_STEP = 1.06f
private const val SUBTITLE_LABEL_MAX_LENGTH = 16
private val PLAIN_EPISODE = Regex("""[0-9]+(\.[0-9]+)?""")

/**
 * 播放器的完整控件层，叠在视频画面之上（Android 与桌面共用）：
 * 业务状态单向来自 `PlayerScreenState`，控件显隐、手势进退与瞬态读数由纯 UI 元素状态持有者
 * [PlayerControlsUiState] 管理，各栏与侧面板由顶层无状态组件渲染。
 */
@Composable
fun MobilePlayerControls(
    title: String,
    isLocalPlayback: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    positionMillis: Long,
    durationMillis: Long,
    bufferedPositionMillis: Long,
    /** 拖动进度时显示在进度条上方的当前帧；null 时只显示时间气泡。 */
    seekPreview: SeekPreviewFrame? = null,
    /** 实际取帧与缓存；为 null 时只显示 [seekPreview]（截图与桌面预览用）。 */
    seekPreviewController: SeekPreviewController? = null,
    playbackSpeed: Float?,
    aspectRatio: PlayerAspectRatio?,
    vrMode: VrModeState? = null,
    onVrModeChange: (VrModeState) -> Unit = {},
    videoEffects: VideoEffects? = null,
    videoEffectsStatus: VideoEffectsStatus = VideoEffectsStatus.Off,
    frameSnapshot: PlayerFrameSnapshot? = null,
    effectsSplit: Float? = null,
    onVideoEffectsChange: (VideoEffects) -> Unit = {},
    onRequestFrame: () -> Unit = {},
    onEffectsSplitChange: (Float?) -> Unit = {},
    /** 拖动画面转视角的增量；由状态持有者同步累加，见 PlayerScreenState.panVr。 */
    onVrPan: (deltaYawRadians: Float, deltaPitchRadians: Float) -> Unit = { _, _ -> },
    /** 视野缩放倍数，大于 1 是拉近。 */
    onVrZoom: (scale: Float) -> Unit = {},
    decodeMode: VideoDecodeMode? = null,
    onDecodeModeChange: ((VideoDecodeMode) -> Unit)? = null,
    cropRegion: VideoCropRegion? = null,
    videoAspect: Float? = null,
    qualityOptions: List<String>,
    currentQuality: String?,
    /** 正在切换到的清晰度；只在云视频切档时非 null。 */
    qualitySwitchTarget: String? = null,
    errorMessage: String?,
    resumedFromMillis: Long?,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onAspectRatioChange: (PlayerAspectRatio) -> Unit,
    onCropRegionChange: (VideoCropRegion?) -> Unit = {},
    onQualityChange: (String) -> Unit,
    onRetry: () -> Unit,
    onRestartFromBeginning: () -> Unit,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    /** 独立窗口里窗口尺寸归系统管，不给全屏键。 */
    showFullscreenToggle: Boolean = true,
    /** 内嵌在视频详情页的画面区里：顶栏不重复标题，底栏不占屏幕导航栏高度。 */
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean = false,
    playlist: List<PlaylistEntry> = emptyList(),
    currentFileId: String = "",
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
    onSelectEntry: (PlaylistEntry) -> Unit = {},
    hideEpisodeThumbnails: Boolean = true,
    audioTracks: List<MediaTrack> = emptyList(),
    selectedAudioTrackId: String? = null,
    onSelectAudioTrack: (MediaTrack) -> Unit = {},
    subtitleTracks: List<MediaTrack> = emptyList(),
    selectedSubtitleTrackId: String? = null,
    onSelectSubtitleTrack: (MediaTrack?) -> Unit = {},
    brightness: PlayerLevelControl? = null,
    volume: PlayerLevelControl? = null,
    seekThumbOnHoverOnly: Boolean = false,
    idleCursor: PointerIcon? = null,
    snackbarHost: @Composable () -> Unit = {},
    fileActions: List<SheetAction> = emptyList(),
    rotationDegrees: Int? = null,
    onRotationChange: (Int) -> Unit = {},
    onPickLocalSubtitle: (() -> Unit)? = null,
    onPickDriveSubtitle: ((FileStat) -> Unit)? = null,
    seekStepSeconds: Int = PlayerGestureDefaults.SEEK_STEP_SECONDS,
    onSeekStepChange: ((Int) -> Unit)? = null,
    longPressSpeed: Float = PlayerGestureDefaults.BOOST_SPEED,
    onLongPressSpeedChange: ((Float) -> Unit)? = null,
    playbackStats: (() -> List<PlaybackStatsSection>)? = null,
) {
    val windowSize = LocalWindowInfo.current.containerSize
    val compactWidth = with(LocalDensity.current) { windowSize.width.toDp() } < COMPACT_WIDTH
    val isLandscape = windowSize.width > windowSize.height
    val focusRequester = remember { FocusRequester() }
    val pointerSource = LocalPointerSource.current

    val controlsHover = remember { MutableInteractionSource() }
    val isHoveringControls by controlsHover.collectIsHoveredAsState()

    val ui = rememberPlayerControlsUiState(
        currentFileId = currentFileId,
        isPlaying = isPlaying,
        isHoveringControls = isHoveringControls,
        resumedFromMillis = resumedFromMillis,
        playbackSpeed = playbackSpeed,
        rotationDegrees = rotationDegrees,
        longPressSpeed = longPressSpeed,
        errorMessage = errorMessage,
        onSpeedChange = onSpeedChange,
    )
    // 底栏在宽窄之间来回时锚在栏上的浮层会失去锚点：宽屏的倍速浮窗在窄屏收进了「更多」，
    // 窄屏的「更多」在宽屏不再存在。状态留着会让控件一直不自动收起
    LaunchedEffect(compactWidth) {
        if (compactWidth) {
            ui.isQualityPopupOpen = false
            ui.isSpeedPopupOpen = false
        } else {
            ui.isMoreMenuOpen = false
        }
    }
    SideEffect {
        ui.currentPositionMillis = positionMillis
        ui.currentDurationMillis = durationMillis
        ui.currentPlaybackSpeed = playbackSpeed
        ui.currentRotationDegrees = rotationDegrees
        ui.currentIsPlaying = isPlaying
        ui.currentSeekStepMillis = seekStepSeconds * 1000L
        ui.currentLongPressSpeed = longPressSpeed
        ui.currentVolumeControl = volume
        ui.currentSubtitleTracks = subtitleTracks
        ui.currentSelectedSubtitleId = selectedSubtitleTrackId
        ui.currentHasPrevious = hasPrevious
        ui.currentHasNext = hasNext
    }

    val holdControls = ui.shouldHoldControls(isPlaying, errorMessage, isHoveringControls)
    val currentHoldControls by rememberUpdatedState(holdControls)

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(viewportSize, aspectRatio, cropRegion) {
        if (aspectRatio == PlayerAspectRatio.RegionCrop && cropRegion != null && viewportSize.width > 0 && viewportSize.height > 0) {
            val currentAspect = viewportSize.width.toFloat() / viewportSize.height.toFloat()
            if (abs(cropRegion.containerAspect - currentAspect) > 0.001f) {
                onCropRegionChange(cropRegion.copy(containerAspect = currentAspect))
            }
        }
    }

    val hudIndicator = ui.computeHudIndicator(durationMillis)
    val centerIndicator = ui.flashIndicator
    val seekPreviewMillis = (ui.activeGesture as? PlayerGesture.Seek)?.targetMillis(durationMillis) ?: ui.settledSeekMillis
    val vr = vrMode
    val vrEnabled = vr?.enabled == true
    // 滚轮处理挂在不会随视角变化重建的 pointerInput 里，读最新的值要靠 rememberUpdatedState
    val currentVrMode by rememberUpdatedState(vrMode)
    val currentOnVrZoom by rememberUpdatedState(onVrZoom)

    val chromeVisible = ui.controlsVisible && !ui.isLocked && !ui.isEditingCropRegion
    val bottomBarVisible = (chromeVisible || seekPreviewMillis != null) && !ui.isEditingCropRegion
    // 内嵌详情页的贴底进度条独立于底栏：拖动它只临时点亮并露出圆点，不强行展开整套控件。
    var embeddedScrubPositionMillis by remember { mutableStateOf<Long?>(null) }
    var barScrubPositionMillis by remember { mutableStateOf<Long?>(null) }
    val seekPreviewTarget = barScrubPositionMillis ?: embeddedScrubPositionMillis ?: seekPreviewMillis
    LaunchedEffect(seekPreviewTarget, seekPreviewController) {
        seekPreviewController?.request(seekPreviewTarget)
    }
    val shownSeekPreview = seekPreviewController?.frame ?: seekPreview
    val isSeeking = ui.isScrubbing || seekPreviewMillis != null || embeddedScrubPositionMillis != null
    // 收起控件后加载只留角落的小指示，不再用画面中央的大按钮托着转圈遮住内容
    val compactLoadingVisible = isLoading && !chromeVisible && !isSeeking && errorMessage == null && !ui.isEditingCropRegion
    val centerVisible = ((chromeVisible && !ui.isBoosting) || centerIndicator != null) &&
        (!embedded || !isPlaying || centerIndicator != null) &&
        errorMessage == null && !ui.isEditingCropRegion && !isSeeking

    BackHandler(enabled = isFullscreen && !ui.isEditingCropRegion, onBack = onToggleFullscreen)
    BackHandler(enabled = ui.isEditingCropRegion) { ui.cancelCropEdit(onAspectRatioChange) }

    LaunchedEffect(chromeVisible, ui.openSheet, ui.isEditingCropRegion, pointerSource.isTouchLike) {
        if (!pointerSource.isTouchLike) runCatching { focusRequester.requestFocus() }
    }

    val hasPlaylist = playlist.size > 1
    val hasTracksEntry = subtitleTracks.isNotEmpty() || audioTracks.size > 1 ||
        onPickLocalSubtitle != null || onPickDriveSubtitle != null
    val episodeLabel = playlist.find { it.fileId == currentFileId }
        ?.takeIf { hasPlaylist && it.label.length <= SUBTITLE_LABEL_MAX_LENGTH }
        ?.label
        ?.let { if (it.matches(PLAIN_EPISODE)) tr("第 $it 集", "Episode $it", "第 $it 話", "에피소드 $it", "第 $it 集") else it }

    val volumeLevel = volume?.current()
    val hideCursor = idleCursor != null && ui.isMouseIdle && !ui.controlsVisible && isPlaying

    PlayerTheme {
        val motion = MaterialTheme.motionScheme
        Box(
            modifier = modifier
                .fillMaxSize()
                // 内嵌详情页的进度圆点允许轻微越出画面底边，后面的正文不能把它裁掉。
                .then(if (embedded) Modifier.graphicsLayer { clip = false } else Modifier)
                .onSizeChanged { viewportSize = it }
                .onPreviewKeyEvent { event ->
                    // VR 模式下 R 是「回正视角」，不再是画面旋转
                    if (vrEnabled && !ui.isEditingCropRegion && event.type == KeyEventType.KeyDown && event.key == Key.R) {
                        vrMode?.let { onVrModeChange(it.resetView()) }
                        ui.interacted()
                        true
                    } else {
                        ui.handleKey(
                            event = event,
                            onPlayPause = onPlayPause,
                            onSeek = onSeek,
                            onSpeedChange = onSpeedChange,
                            onAspectRatioChange = onAspectRatioChange,
                            onToggleFullscreen = onToggleFullscreen,
                            onRotationChange = onRotationChange,
                            onSelectSubtitleTrack = onSelectSubtitleTrack,
                            onPrevious = onPrevious,
                            onNext = onNext,
                        )
                    }
                }
                .focusRequester(focusRequester)
                .then(if (!pointerSource.isTouchLike) Modifier.focusTarget() else Modifier)
                .pointerInput(Unit) {
                    var lastMousePosition: Offset? = null
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse }
                            val hovering = event.type == PointerEventType.Move && mouse != null && !mouse.pressed &&
                                lastMousePosition.let { it != null && it != mouse.position }
                            if (mouse != null) lastMousePosition = if (event.type == PointerEventType.Exit) null else mouse.position
                            if (hovering) {
                                ui.controlsVisible = true
                                ui.interacted()
                                ui.mouseMoveCount += 1
                            }
                            val left = event.type == PointerEventType.Exit && mouse != null &&
                                !Rect(Offset.Zero, size.toSize()).contains(mouse.position)
                            if (left && !currentHoldControls) ui.controlsVisible = false
                        }
                    }
                }
                .then(if (hideCursor) Modifier.pointerHoverIcon(idleCursor) else Modifier),
        ) {
            PlayerGestureLayer(
                isLocked = ui.isLocked || ui.isEditingCropRegion,
                durationMillis = durationMillis,
                positionProvider = { ui.currentPositionMillis },
                brightness = brightness,
                volume = volume,
                onGestureChange = { ui.activeGesture = it },
                onToggleControls = {
                    if (pointerSource.isTouchLike) {
                        ui.controlsVisible = !ui.controlsVisible
                    } else {
                        ui.interacted()
                        onPlayPause()
                    }
                },
                onSeekTo = { target ->
                    ui.recordSettledSeek(target)
                    onSeek(target)
                },
                onDoubleTap = { zone ->
                    when {
                        !pointerSource.isTouchLike -> onToggleFullscreen()
                        zone == DoubleTapZone.PlayPause -> {
                            ui.flash(
                                CenterIndicator(
                                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    if (isPlaying) tr("暂停", "Pause", "一時停止", "일시 중지", "暫停") else tr("播放", "Play", "再生", "재생", "播放"),
                                    if (isPlaying) tr("已暂停", "Paused", "一時停止中", "일시 중지됨", "已暫停") else tr("继续播放", "Continue playback", "再生を続ける", "계속 재생", "繼續播放"),
                                ),
                            )
                            onPlayPause()
                            ui.interacted()
                        }
                        else -> ui.stepSeek(forward = zone == DoubleTapZone.Forward, onSeek = onSeek, byTap = true)
                    }
                },
                seekTapActive = { ui.doubleTapVisible && ui.tapSeekRound && pointerSource.isTouchLike },
                onSpeedBoost = { active -> if (active) ui.startBoost(onSpeedChange) else ui.endBoost(onSpeedChange) },
                vrModeEnabled = vrEnabled,
                vrFovDegrees = { vr?.fovDegrees ?: VrModeState.DEFAULT_FOV_DEGREES },
                onVrPan = onVrPan,
                onVrZoom = onVrZoom,
                modifier = Modifier.pointerInput(ui.isLocked, ui.isEditingCropRegion) {
                    if (ui.isLocked || ui.isEditingCropRegion) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type != PointerEventType.Scroll) continue
                            val change = event.changes.firstOrNull() ?: continue
                            val dy = change.scrollDelta.y
                            if (dy == 0f) continue
                            val current = currentVrMode
                            if (current?.enabled == true) {
                                // 滚轮一格约 6% 的视野，向上滚是拉近
                                currentOnVrZoom(if (dy < 0f) WHEEL_ZOOM_STEP else 1f / WHEEL_ZOOM_STEP)
                            } else {
                                ui.stepVolume(if (dy < 0f) VOLUME_KEY_STEP else -VOLUME_KEY_STEP)
                            }
                            change.consume()
                        }
                    }
                },
            )

            if (effectsSplit != null && !vrEnabled && !ui.isLocked && errorMessage == null) {
                SplitCompareOverlay(
                    position = effectsSplit,
                    onChange = onEffectsSplitChange,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            PlayerBottomStack(controlsVisible = bottomBarVisible, isLandscape = isLandscape) {
                snackbarHost()
                QualitySwitchNotice(qualitySwitchTarget)
                if (resumedFromMillis != null) {
                    ResumeTipCapsule(
                        visible = ui.showResumeTip && !ui.isLocked && !isSeeking,
                        resumedPositionMillis = resumedFromMillis,
                        onRestart = {
                            onRestartFromBeginning()
                            ui.showResumeTip = false
                        },
                        onDismiss = { ui.showResumeTip = false },
                    )
                }
                RestoreCropPromptButton(
                    visible = chromeVisible && !isSeeking && aspectRatio == PlayerAspectRatio.RegionCrop &&
                        errorMessage == null && !vrEnabled,
                    onClick = {
                        ui.interacted()
                        onCropRegionChange(null)
                    },
                )
            }

            // VR 的操作放在左侧竖栏：底部居中的一排会压在画面下沿的正中
            VrSideControls(
                visible = chromeVisible && !isSeeking && vrEnabled && errorMessage == null,
                canReset = vrMode?.isDefaultView == false,
                projectionLabel = vrMode?.projection?.label.orEmpty(),
                onCycleProjection = {
                    ui.interacted()
                    vrMode?.let { mode ->
                        val next = mode.nextProjection()
                        onVrModeChange(next)
                        // 按钮只剩图标，换到哪种格式由中央读数报一下，用户不用记住轮换顺序
                        ui.flash(
                            CenterIndicator(
                                Icons.AutoMirrored.Filled._360,
                                next.projection.label,
                                tr(
                                    "投影格式 ${next.projection.label}",
                                    "Projection ${next.projection.label}",
                                    "投影形式 ${next.projection.label}",
                                    "투영 형식 ${next.projection.label}",
                                    "投影格式 ${next.projection.label}",
                                ),
                            ),
                        )
                    }
                },
                onReset = {
                    ui.interacted()
                    vrMode?.let { onVrModeChange(it.resetView()) }
                },
                onExit = {
                    ui.interacted()
                    vrMode?.let { onVrModeChange(it.copy(enabled = false)) }
                },
                modifier = Modifier.align(Alignment.CenterStart),
            )

            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(motion.defaultEffectsSpec()),
                exit = fadeOut(motion.fastEffectsSpec()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    PlayerTopBar(
                        title = title,
                        episodeLabel = episodeLabel,
                        isLocalPlayback = isLocalPlayback,
                        onBackClick = onBack,
                        showTitle = !embedded,
                        compact = embedded,
                        onTracksClick = {
                            ui.interacted()
                            ui.openSheet = PlayerSheet.Tracks
                        }.takeIf { hasTracksEntry && !embedded },
                        onStatsClick = {
                            ui.interacted()
                            ui.openSheet = PlayerSheet.Stats
                        }.takeIf { playbackStats != null && !embedded },
                        onSettingsClick = {
                            ui.interacted()
                            ui.openSheet = PlayerSheet.Settings
                        }.takeIf {
                            hasTracksEntry || fileActions.isNotEmpty() || playbackSpeed != null ||
                                qualityOptions.isNotEmpty() || aspectRatio != null || onSeekStepChange != null ||
                                vrMode != null || videoEffects != null
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .hoverable(controlsHover)
                            .animateEnterExit(
                                enter = slideInVertically(motion.defaultSpatialSpec()) { -it / 2 },
                                exit = slideOutVertically(motion.fastSpatialSpec()) { -it / 2 },
                            ),
                    )
                }
            }

            AnimatedVisibility(
                visible = bottomBarVisible,
                enter = fadeIn(motion.defaultEffectsSpec()),
                exit = fadeOut(motion.fastEffectsSpec()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    PlayerBottomBar(
                        isLandscape = isLandscape,
                        isFullscreen = isFullscreen,
                        thumbOnHoverOnly = seekThumbOnHoverOnly,
                        positionMillis = positionMillis,
                        previewPositionMillis = embeddedScrubPositionMillis ?: seekPreviewMillis,
                        seekPreview = shownSeekPreview,
                        durationMillis = durationMillis,
                        bufferedPositionMillis = bufferedPositionMillis,
                        playbackSpeed = playbackSpeed,
                        showEpisodes = hasPlaylist,
                        showEpisodeSkip = hasPlaylist && !compactWidth,
                        compactWidth = compactWidth,
                        hasPrevious = hasPrevious,
                        hasNext = hasNext,
                        onPrevious = {
                            ui.interacted()
                            onPrevious()
                        },
                        onNext = {
                            ui.interacted()
                            onNext()
                        },
                        onSeek = {
                            ui.interacted()
                            onSeek(it)
                        },
                        isSpeedPopupOpen = ui.isSpeedPopupOpen,
                        onSpeedPopupOpenChange = {
                            ui.interacted()
                            ui.isSpeedPopupOpen = it
                        },
                        qualityOptions = qualityOptions,
                        currentQuality = currentQuality,
                        isQualityPopupOpen = ui.isQualityPopupOpen,
                        onQualityPopupOpenChange = {
                            ui.interacted()
                            ui.isQualityPopupOpen = it
                        },
                        onQualityChange = {
                            ui.interacted()
                            onQualityChange(it)
                        },
                        isMoreMenuOpen = ui.isMoreMenuOpen,
                        onMoreMenuOpenChange = {
                            ui.interacted()
                            ui.isMoreMenuOpen = it
                        },
                        onSpeedChange = {
                            ui.interacted()
                            onSpeedChange(it)
                        },
                        onEpisodesClick = { ui.openSheet = PlayerSheet.Episodes },
                        vrMode = vr,
                        videoEffectsEnabled = videoEffects?.enabled == true,
                        onPictureClick = videoEffects?.let {
                            {
                                ui.interacted()
                                ui.openSheet = PlayerSheet.Picture
                            }
                        },
                        onVrToggle = vr?.let { current ->
                            {
                                ui.interacted()
                                onVrModeChange(current.toggled(title))
                            }
                        },
                        onRotate = rotationDegrees?.takeIf { !embedded }?.let { degrees ->
                            {
                                ui.interacted()
                                onRotationChange((degrees + 90) % 360)
                            }
                        },
                        showFullscreenToggle = showFullscreenToggle,
                        isPlaying = isPlaying,
                        onPlayPause = {
                            ui.interacted()
                            onPlayPause()
                        },
                        onTracksClick = {
                            ui.interacted()
                            ui.openSheet = PlayerSheet.Tracks
                        }.takeIf { hasTracksEntry && embedded },
                        onStatsClick = {
                            ui.interacted()
                            ui.openSheet = PlayerSheet.Stats
                        }.takeIf { playbackStats != null && embedded },
                        embedded = embedded,
                        onToggleFullscreen = {
                            ui.interacted()
                            onToggleFullscreen()
                        },
                        onScrubbingChange = { ui.isScrubbing = it },
                        onScrubPreview = { barScrubPositionMillis = it },
                        volume = volumeLevel,
                        onVolumeChange = {
                            ui.interacted()
                            ui.setVolume(it)
                        },
                        onToggleMute = {
                            ui.interacted()
                            ui.toggleMute(showHud = false)
                        },
                        onVolumeDraggingChange = { ui.isDraggingVolume = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .hoverable(controlsHover)
                            .animateEnterExit(
                                enter = slideInVertically(motion.defaultSpatialSpec()) { it / 2 },
                                exit = slideOutVertically(motion.fastSpatialSpec()) { it / 2 },
                            ),
                    )
                }
            }

            if (embedded && errorMessage == null && !ui.isEditingCropRegion && !ui.isLocked) {
                val barEmphasized = chromeVisible || embeddedScrubPositionMillis != null || seekPreviewMillis != null
                PlayerSeekBar(
                    positionMillis = positionMillis,
                    previewMillis = seekPreviewMillis,
                    seekPreview = shownSeekPreview,
                    durationMillis = durationMillis,
                    bufferedPositionMillis = bufferedPositionMillis,
                    onSeek = {
                        ui.interacted()
                        onSeek(it)
                    },
                    thumbOnHoverOnly = false,
                    relativeTouchScrub = true,
                    onScrub = { target ->
                        embeddedScrubPositionMillis = target
                        if (target != null) ui.interacted()
                    },
                    edgeAligned = true,
                    emphasized = barEmphasized,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                )
            }

            PlayerHud(
                indicator = if (ui.isEditingCropRegion) null else hudIndicator,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = HUD_TOP_PADDING),
            )

            if (compactLoadingVisible) {
                CompactMediaLoadingIndicator(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))
                        .padding(12.dp),
                )
            }

            PlayerCenterControls(
                visible = centerVisible,
                isPlaying = isPlaying,
                isLoading = isLoading,
                indicator = centerIndicator,
                modifier = Modifier.align(Alignment.Center),
                onPlayPause = {
                    if (chromeVisible) {
                        ui.interacted()
                        onPlayPause()
                    } else {
                        ui.controlsVisible = true
                    }
                },
            )

            AnimatedVisibility(
                visible = ui.controlsVisible && !embedded && errorMessage == null && !ui.isEditingCropRegion,
                enter = fadeIn(motion.defaultEffectsSpec()),
                exit = fadeOut(motion.fastEffectsSpec()),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End))
                    .padding(end = 16.dp),
            ) {
                LockToggle(
                    isLocked = ui.isLocked,
                    onToggle = {
                        ui.isLocked = !ui.isLocked
                        ui.interacted()
                    },
                )
            }

            if (ui.isEditingCropRegion) {
                CropRegionEditorOverlay(
                    initialRegion = cropRegion ?: VideoCropRegion(),
                    videoAspect = videoAspect,
                    onCancel = { ui.cancelCropEdit(onAspectRatioChange) },
                    onReset = {
                        ui.isEditingCropRegion = false
                        onCropRegionChange(null)
                    },
                    onConfirm = { region ->
                        ui.isEditingCropRegion = false
                        onCropRegionChange(region)
                    },
                )
            }

            errorMessage?.let { message ->
                PlaybackErrorCard(
                    message = message,
                    onRetry = onRetry,
                    onBack = onBack,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            PlayerSheetsOverlay(
                openSheet = ui.openSheet,
                isLandscape = isLandscape,
                title = title,
                playlist = playlist,
                currentFileId = currentFileId,
                hideEpisodeThumbnails = hideEpisodeThumbnails,
                fileActions = fileActions,
                playbackSpeed = playbackSpeed,
                qualityOptions = qualityOptions,
                currentQuality = currentQuality,
                // VR 的透视投影按窗口铺满，画面比例与框选填充此时都没有意义，整节先藏起来
                aspectRatio = if (vrEnabled) null else aspectRatio,
                vrMode = vrMode,
                videoEffects = videoEffects,
                videoEffectsStatus = videoEffectsStatus,
                frameSnapshot = frameSnapshot,
                effectsSplit = effectsSplit,
                decodeMode = decodeMode,
                onDecodeModeChange = onDecodeModeChange,
                seekStepSeconds = seekStepSeconds,
                longPressSpeed = longPressSpeed,
                audioTracks = audioTracks,
                selectedAudioTrackId = selectedAudioTrackId,
                subtitleTracks = subtitleTracks,
                selectedSubtitleTrackId = selectedSubtitleTrackId,
                onDismiss = { ui.openSheet = null },
                onOpenSheet = { ui.openSheet = it },
                onSelectEntry = onSelectEntry,
                onSpeedChange = onSpeedChange,
                onQualityChange = onQualityChange,
                onAspectRatioChange = onAspectRatioChange,
                onVrModeChange = onVrModeChange,
                onVideoEffectsChange = onVideoEffectsChange,
                onRequestFrame = onRequestFrame,
                onEffectsSplitChange = onEffectsSplitChange,
                onBeginCropEdit = { ui.beginCropEdit(aspectRatio, onAspectRatioChange) },
                onSeekStepChange = onSeekStepChange,
                onLongPressSpeedChange = onLongPressSpeedChange,
                onSelectAudioTrack = onSelectAudioTrack,
                onSelectSubtitleTrack = onSelectSubtitleTrack,
                onPickLocalSubtitle = onPickLocalSubtitle,
                onPickDriveSubtitle = onPickDriveSubtitle,
                playbackStats = playbackStats,
            )
        }
    }
}

/**
 * A/B 分屏的分界线与拖动热区。
 *
 * 画面本身由 mpv 着色器按 `piko_split` 混合；这里只画竖线、标签和中间的圆点。
 * 只有按在竖线附近才会接管手势，其余区域的播放手势照常。
 */
@Composable
private fun SplitCompareOverlay(
    position: Float,
    onChange: (Float?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentPosition by rememberUpdatedState(position)
    val currentOnChange by rememberUpdatedState(onChange)
    BoxWithConstraints(modifier) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val slopPx = with(LocalDensity.current) { SPLIT_TOUCH_SLOP.toPx() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(widthPx, slopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val splitX = size.width * currentPosition
                        if (abs(down.position.x - splitX) > slopPx) return@awaitEachGesture
                        down.consume()
                        var next = currentPosition
                        var lastX = down.position.x
                        var lastEmit = TimeSource.Monotonic.markNow()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                currentOnChange(next)
                                change.consume()
                                break
                            }
                            val dx = change.position.x - lastX
                            lastX = change.position.x
                            next = (next + dx / widthPx).coerceIn(0.05f, 0.95f)
                            if (lastEmit.elapsedNow() >= 33.milliseconds) {
                                currentOnChange(next)
                                lastEmit = TimeSource.Monotonic.markNow()
                            }
                            change.consume()
                        }
                    }
                },
        )
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width * position
            drawLine(
                color = Color.White.copy(alpha = 0.92f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 2.dp.toPx(),
            )
            val center = Offset(x, size.height / 2f)
            drawCircle(color = Color.White.copy(alpha = 0.94f), radius = 17.dp.toPx(), center = center)
            drawCircle(
                color = Color.Black.copy(alpha = 0.20f),
                radius = 17.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawLine(
                color = Color.Black.copy(alpha = 0.55f),
                start = Offset(x - 5.dp.toPx(), center.y),
                end = Offset(x - 1.dp.toPx(), center.y),
                strokeWidth = 2.dp.toPx(),
            )
            drawLine(
                color = Color.Black.copy(alpha = 0.55f),
                start = Offset(x + 1.dp.toPx(), center.y),
                end = Offset(x + 5.dp.toPx(), center.y),
                strokeWidth = 2.dp.toPx(),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp),
        ) {
            Text(
                text = tr("原片", "Original", "原画", "원본", "原片"),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 12.dp),
        ) {
            Text(
                text = tr("效果", "Effect", "効果", "효과", "效果"),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.62f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp)
                .clickable { currentOnChange(null) },
        ) {
            Text(
                text = tr("退出 A/B", "Exit A/B", "A/B を終了", "A/B 종료", "退出 A/B"),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

private val SPLIT_TOUCH_SLOP = 40.dp
