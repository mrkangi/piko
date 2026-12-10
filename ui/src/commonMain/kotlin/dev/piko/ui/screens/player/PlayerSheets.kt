package dev.piko.ui.screens.player

import dev.piko.shared.i18n.tr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.piko.shared.media.ORIGINAL_QUALITY
import dev.piko.shared.media.player.FrameLumaStats
import dev.piko.shared.media.player.MediaTrack
import dev.piko.shared.media.player.PlayerAspectRatio
import dev.piko.shared.media.player.BeautyPreset
import dev.piko.shared.media.player.BeautyQuality
import dev.piko.shared.media.player.BeautyState
import dev.piko.shared.media.player.GradePreset
import dev.piko.shared.media.player.VideoDecodeMode
import dev.piko.shared.media.player.VideoEffects
import dev.piko.shared.media.player.VideoEffectsStatus
import dev.piko.shared.media.player.PlaylistEntry
import dev.piko.shared.media.player.PlayerFramePair
import dev.piko.shared.media.player.PlayerFrameSnapshot
import dev.piko.shared.media.player.PresetAdvisor
import dev.piko.shared.media.player.VrEye
import dev.piko.shared.media.player.VrModeState
import dev.piko.shared.media.player.VrProjection
import dev.piko.shared.media.player.preferredVersion
import dev.piko.shared.media.player.trackDisplayName
import dev.piko.ui.components.ListSpoilerBlur
import dev.piko.ui.components.connectedToggleShapes
import dev.piko.ui.components.SpoilerThumbnail
import dev.piko.ui.components.verticalWheelScrollsRow
import dev.piko.ui.components.wheelStaysInSheet
import dev.piko.ui.platform.LocalPikoPlatform
import dev.piko.ui.platform.resolveCoilModel
import dev.piko.ui.screens.drive.withoutSavedState
import kotlin.math.abs
import dev.piko.data.auth.PlayerGestureDefaults
import dev.piko.ui.components.SheetAction
import dev.piko.ui.components.ActionIconRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import dev.piko.shared.media.player.PlaybackStatsSection
import androidx.compose.foundation.text.selection.SelectionContainer
import kotlin.math.roundToInt

internal enum class PlayerSheet { Episodes, Settings, Picture, Tracks, DriveSubtitles, Stats }

/**
 * 播放器的面板容器：横屏是贴右侧的浮动 side sheet，竖屏是 bottom sheet。
 *
 * 横屏用 bottom sheet 会盖住大半个画面，而规范在宽窗口下本就建议换成 side sheet；
 * 右侧浮动面板让左侧画面继续可见，选集时还能看着当前这集。Material 3 的 Compose 库
 * 没有 side sheet 组件，这里按规格自己拼：贴右缘、最宽 400dp、靠画面一侧圆角 16dp。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSheetHost(
    sheet: PlayerSheet?,
    isLandscape: Boolean,
    onDismiss: () -> Unit,
    floatingDock: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.(PlayerSheet) -> Unit,
) {
    // 退场动画期间 sheet 已是 null，内容仍要按上一个面板画完
    var lastSheet by remember { mutableStateOf(sheet) }
    if (sheet != null) lastSheet = sheet

    if (isLandscape) {
        PlayerSideSheet(
            visible = sheet != null,
            title = lastSheet?.title.orEmpty(),
            width = if (lastSheet == PlayerSheet.Picture) PICTURE_SIDE_SHEET_WIDTH else SIDE_SHEET_WIDTH,
            scrim = lastSheet != PlayerSheet.Picture,
            floatingDock = if (sheet == PlayerSheet.Picture) floatingDock else null,
            onDismiss = onDismiss,
        ) {
            lastSheet?.let { content(it) }
        }
    } else if (sheet == PlayerSheet.Picture) {
        BackHandler(onBack = onDismiss)
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = tr("关闭面板", "Close panel", "パネルを閉じる", "패널 닫기", "關閉面板"),
                        onClick = onDismiss,
                    ),
            )
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (floatingDock != null) {
                    floatingDock()
                    Spacer(Modifier.height(8.dp))
                }
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(PICTURE_PORTRAIT_SHEET_HEIGHT_FRACTION),
                ) {
                    Column(
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .wheelStaysInSheet(),
                    ) {
                        content(sheet)
                    }
                }
            }
        }
    } else if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = withoutSavedState { rememberModalBottomSheetState(skipPartiallyExpanded = true) },
        ) {
            // 选集与网盘字幕固定占七成高：按内容定高时几十项会顶满全屏，几项时又只露一条，
            // 字幕目录里进出一层面板还会跟着跳。其余面板内容少，按内容定高
            val fixedHeight = sheet == PlayerSheet.Episodes || sheet == PlayerSheet.DriveSubtitles
            val height = when {
                fixedHeight -> Modifier.fillMaxHeight(EPISODE_SHEET_HEIGHT_FRACTION)
                else -> Modifier
            }
            Column(height.wheelStaysInSheet()) {
                Text(
                    text = sheet.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
                )
                content(sheet)
            }
        }
    }
}

private val PlayerSheet.title: String
    get() = when (this) {
        PlayerSheet.Episodes -> tr("选集", "Playlist", "再生リスト", "재생 목록", "選集")
        PlayerSheet.Settings -> tr("播放设置", "Playback settings", "再生設定", "재생 설정", "播放設定")
        PlayerSheet.Picture -> tr("画面", "Picture", "画質", "화면", "畫面")
        PlayerSheet.Tracks -> tr("音轨与字幕", "Audio and subtitles", "音声と字幕", "오디오 및 자막", "音軌與字幕")
        PlayerSheet.DriveSubtitles -> tr("从网盘选择字幕", "Choose subtitles from drive", "ドライブから字幕を選択", "드라이브에서 자막 선택", "從雲端硬碟選擇字幕")
        PlayerSheet.Stats -> tr("详细信息", "Details", "詳細情報", "세부 정보", "詳細資訊")
    }

/**
 * 播放详细信息：来源、画质，以及 mpv 报的编码、分辨率、解码方式、码率、丢帧与缓冲。开着时每秒重读一次，
 * 码率与缓冲随播放在变。可以选中复制，反馈问题时贴出来。
 */
@Composable
internal fun PlaybackStatsPanel(read: () -> List<PlaybackStatsSection>, modifier: Modifier = Modifier) {
    val latestRead by rememberUpdatedState(read)
    var sections by remember { mutableStateOf(read()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(STATS_REFRESH_MILLIS)
            sections = latestRead()
        }
    }
    SelectionContainer {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            sections.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = section.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    section.rows.forEach { (label, value) ->
                        Row {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(STATS_LABEL_WIDTH),
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val STATS_REFRESH_MILLIS = 1_000L
private val STATS_LABEL_WIDTH = 80.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerSideSheet(
    visible: Boolean,
    title: String,
    width: androidx.compose.ui.unit.Dp = SIDE_SHEET_WIDTH,
    scrim: Boolean = true,
    floatingDock: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    BackHandler(enabled = visible, onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (scrim) Color.Black.copy(alpha = SIDE_SHEET_SCRIM_ALPHA) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = tr("关闭面板", "Close panel", "パネルを閉じる", "패널 닫기", "關閉面板"),
                        onClick = onDismiss,
                    ),
            )
        }
        if (visible && floatingDock != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(end = width, bottom = 76.dp, start = 12.dp),
            ) {
                floatingDock()
            }
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutHorizontally(motion.fastSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            // 贴着窗口右缘与上下缘，只圆靠画面的两个角：四周各留 16dp 浮着时，右边那道缝里透出的是画面，
            // 像面板没放到位；它本来就是从右边滑进来的，贴边更像从那里拉出来的一层
            Surface(
                shape = RoundedCornerShape(topStart = SIDE_SHEET_CORNER, bottomStart = SIDE_SHEET_CORNER),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.width(width).fillMaxHeight(),
            ) {
                // 刘海与系统栏的避让放进面板里面，底色照样铺到边上
                Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) {
                            Icon(Icons.Filled.Close, contentDescription = tr("关闭", "Close", "閉じる", "닫기", "關閉"))
                        }
                    }
                    content()
                }
            }
        }
    }
}

/**
 * 选集。标签都短（剥掉公共前后缀后只剩集数）时排成缩略图网格，一屏能看到大半季；
 * 有长标签时退回带缩略图的列表，否则网格格子里只能放下半截名字。
 *
 * 打开时直接定位到当前这集：几十集的目录很常见，从头翻是每次都要付的代价。
 * 缩略图跟随网盘的防窥开关：开着时一律模糊，这里没有逐项揭示的入口。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EpisodePanel(
    entries: List<PlaylistEntry>,
    currentFileId: String,
    hideThumbnails: Boolean,
    onSelect: (PlaylistEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 分区按播放列表里出现的先后排列：正片在前，其后是 SP、外传、剧场版、PV 等
    val sections = remember(entries) { entries.map { it.sectionKey to it.sectionLabel }.distinct() }
    val currentSection = entries.find { it.fileId == currentFileId }?.sectionKey ?: sections.firstOrNull()?.first
    var selected by remember(currentSection) { mutableStateOf(currentSection) }
    val shown = remember(entries, selected) { entries.filter { it.sectionKey == selected } }

    Column(modifier) {
        if (sections.size > 1) {
            val sectionScroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalWheelScrollsRow(sectionScroll)
                    .horizontalScroll(sectionScroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sections.forEach { (key, label) ->
                    FilterChip(
                        selected = key == selected,
                        onClick = { selected = key },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        }
        // 换分区时列表重建，才能按新分区里当前这集的位置重新定位
        key(selected) {
            EpisodeEntries(shown, currentFileId, hideThumbnails, onSelect, Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpisodeEntries(
    entries: List<PlaylistEntry>,
    currentFileId: String,
    hideThumbnails: Boolean,
    onSelect: (PlaylistEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = remember(entries) { entries.groupBy { it.groupKey }.values.toList() }
    // 版本得缩进在所属那集下面，网格排不出层级，有版本就用列表
    val hasVersions = groups.any { it.size > 1 }
    val currentIndex = entries.indexOfFirst { it.fileId == currentFileId }.coerceAtLeast(0)
    val useGrid = !hasVersions && entries.all { it.label.length <= GRID_LABEL_MAX_LENGTH }

    if (hasVersions) {
        EpisodeVersionList(groups, currentFileId, hideThumbnails, onSelect, modifier)
    } else if (useGrid) {
        val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = currentIndex)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = EPISODE_CARD_MIN_WIDTH),
            state = gridState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = modifier.fillMaxWidth(),
        ) {
            itemsIndexed(entries, key = { _, item -> item.fileId }) { _, entry ->
                EpisodeCard(
                    entry = entry,
                    isCurrent = entry.fileId == currentFileId,
                    hideThumbnail = hideThumbnails,
                    onClick = { onSelect(entry) },
                )
            }
        }
    } else {
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
            modifier = modifier.fillMaxWidth(),
        ) {
            itemsIndexed(entries, key = { _, item -> item.fileId }) { index, entry ->
                EpisodeRow(
                    entry = entry,
                    isCurrent = entry.fileId == currentFileId,
                    hideThumbnail = hideThumbnails,
                    index = index,
                    count = entries.size,
                    onClick = { onSelect(entry) },
                )
            }
        }
    }
}

/** 选集列表里的一行：一集，或缩进在它下面的一个版本。 */
private sealed interface EpisodeListRow {
    val key: String

    class Episode(val group: List<PlaylistEntry>, val index: Int, val count: Int) : EpisodeListRow {
        override val key: String get() = "g:" + group.first().groupKey
    }

    class Version(val entry: PlaylistEntry) : EpisodeListRow {
        override val key: String get() = "v:" + entry.fileId
    }
}

/**
 * 有版本的选集：每集一行，其下缩进列出各个版本（「SDR」「HDR10」「DoVi」）。点集那一行按版本偏好挑
 * （沿用正在放的版本，没有就放体积最大的），点版本行就放那个版本。整个分区只有一集时直接列版本，
 * 顶上那一行只是把同一个名字再写一遍。
 */
@Composable
private fun EpisodeVersionList(
    groups: List<List<PlaylistEntry>>,
    currentFileId: String,
    hideThumbnails: Boolean,
    onSelect: (PlaylistEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentVersion = groups.flatten().find { it.fileId == currentFileId }?.versionLabel
    val rows = remember(groups) {
        if (groups.size == 1) {
            groups.single().map { EpisodeListRow.Version(it) }
        } else {
            groups.flatMapIndexed { index, group ->
                listOf(EpisodeListRow.Episode(group, index, groups.size)) +
                    if (group.size > 1) group.map { EpisodeListRow.Version(it) } else emptyList()
            }
        }
    }
    val rowKeys = remember(rows) {
        val occurrences = mutableMapOf<String, Int>()
        rows.map { row ->
            val occurrence = occurrences[row.key] ?: 0
            occurrences[row.key] = occurrence + 1
            // 所有键都带次序，原始 ID 自带 # 后缀时也不会与生成键碰撞。
            "${row.key}#$occurrence"
        }
    }
    val currentRow = rows.indexOfFirst { row ->
        when (row) {
            is EpisodeListRow.Episode -> row.group.any { it.fileId == currentFileId }
            is EpisodeListRow.Version -> row.entry.fileId == currentFileId
        }
    }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentRow)
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(rows.size, key = { rowKeys[it] }) { index ->
            when (val row = rows[index]) {
                is EpisodeListRow.Episode -> {
                    val shown = preferredVersion(row.group, currentVersion)
                    EpisodeRow(
                        entry = shown,
                        isCurrent = row.group.any { it.fileId == currentFileId },
                        hideThumbnail = hideThumbnails,
                        index = row.index,
                        count = row.count,
                        onClick = { onSelect(shown) },
                    )
                }
                is EpisodeListRow.Version -> VersionRow(
                    entry = row.entry,
                    isCurrent = row.entry.fileId == currentFileId,
                    indented = groups.size > 1,
                    onClick = { onSelect(row.entry) },
                )
            }
        }
    }
}

/** 一集下面的一个版本：缩进、比集那一行矮，只写能区分它的那段标签。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VersionRow(entry: PlaylistEntry, isCurrent: Boolean, indented: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isCurrent) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (isCurrent) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (indented) VERSION_INDENT else 0.dp)
            .heightIn(min = 44.dp)
            .semantics {
                contentDescription = entry.name
                selected = isCurrent
            },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.versionLabel.ifEmpty { entry.label },
                style = if (isCurrent) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isCurrent) {
                Icon(Icons.Filled.GraphicEq, contentDescription = tr("正在播放", "Now playing", "再生中", "재생 중", "正在播放"), modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * 网格里的一集：16:9 缩略图，集数压在左下角。当前这集用 primary 描边并在右上角标出，
 * 缩略图本身不变色，免得看不清画面。
 */
@Composable
private fun EpisodeCard(
    entry: PlaylistEntry,
    isCurrent: Boolean,
    hideThumbnail: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(EPISODE_CARD_CORNER),
        color = colors.surfaceContainerHighest,
        border = if (isCurrent) BorderStroke(3.dp, colors.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .semantics {
                contentDescription = entry.name
                selected = isCurrent
            },
    ) {
        Box {
            EpisodeThumbnail(entry, hideThumbnail, Modifier.fillMaxSize())
            Surface(
                shape = RoundedCornerShape(topEnd = 8.dp),
                color = if (isCurrent) colors.primary else colors.surfaceContainerHighest.copy(alpha = LABEL_CONTAINER_ALPHA),
                contentColor = if (isCurrent) colors.onPrimary else colors.onSurface,
                modifier = Modifier.align(Alignment.BottomStart),
            ) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            if (isCurrent) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = tr("正在播放", "Now playing", "再生中", "재생 중", "正在播放"),
                    tint = colors.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(colors.primary, CircleShape)
                        .padding(4.dp)
                        .size(16.dp),
                )
            }
        }
    }
}

/** 网盘没有生成缩略图时画占位，不留空白。 */
@Composable
private fun EpisodeThumbnail(entry: PlaylistEntry, hide: Boolean, modifier: Modifier) {
    if (entry.thumbnailUrl.isBlank()) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Movie,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    } else {
        SpoilerThumbnail(model = entry.thumbnailUrl, isBlurred = hide, blur = ListSpoilerBlur, modifier = modifier)
    }
}

/**
 * 分段列表的一行：相邻行之间 2dp 间隙，外侧圆角 16dp、内侧 4dp，选中行四角都是 16dp。
 * 主文字是短标签，全名作辅助行，二者相同时只显示一行。
 */
@Composable
private fun EpisodeRow(
    entry: PlaylistEntry,
    isCurrent: Boolean,
    hideThumbnail: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    val outer = SEGMENT_OUTER_CORNER
    val inner = SEGMENT_INNER_CORNER
    val shape = if (isCurrent) {
        RoundedCornerShape(outer)
    } else {
        RoundedCornerShape(
            topStart = if (index == 0) outer else inner,
            topEnd = if (index == 0) outer else inner,
            bottomStart = if (index == count - 1) outer else inner,
            bottomEnd = if (index == count - 1) outer else inner,
        )
    }
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { selected = isCurrent },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EpisodeThumbnail(
                entry = entry,
                hide = hideThumbnail,
                modifier = Modifier
                    .width(EPISODE_ROW_THUMB_WIDTH)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.label,
                    style = if (isCurrent) {
                        MaterialTheme.typography.titleMediumEmphasized
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                if (entry.label != entry.name.substringBeforeLast('.')) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                }
            }
            if (isCurrent) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = tr("正在播放", "Now playing", "再生中", "재생 중", "正在播放"),
                    modifier = Modifier.padding(start = 12.dp).size(20.dp),
                )
            }
        }
    }
}

/**
 * 滑块负责预设之外的值，步进 0.01，拖动时按它取整。不设 stops：0.5 到 3.5 按 0.01 分是 300 个
 * 停止点，规范明确不建议过密。底栏的倍速浮层与播放设置面板共用。
 */
@Composable
internal fun SpeedSlider(playbackSpeed: Float, onSpeedChange: (Float) -> Unit) {
    Slider(
        value = playbackSpeed,
        onValueChange = { raw -> onSpeedChange((raw / SPEED_SLIDER_STEP).roundToInt() * SPEED_SLIDER_STEP) },
        valueRange = MIN_SPEED..MAX_SPEED,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = tr("播放倍速", "Playback speed", "再生速度", "재생 속도", "播放倍速") },
    )
}

/**
 * 完整的播放设置：倍速、清晰度、画面比例，以及手势的进退步长与长按倍速。旋转在底栏，一次转 90 度。
 * 都是单选，用连接式按钮组；倍速另有铺满的滑块，当前值写在小节标题的右端，不占滑块的宽度。
 * 步长与长按倍速放在这里而不是应用的设置页：要调它的时候人正在看片、刚觉得一步太大。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerSettingsPanel(
    playbackSpeed: Float?,
    onSpeedChange: (Float) -> Unit,
    qualityOptions: List<String>,
    currentQuality: String?,
    onQualityChange: (String) -> Unit,
    aspectRatio: PlayerAspectRatio?,
    onAspectRatioChange: (PlayerAspectRatio) -> Unit,
    /** VR 视角；后端不支持时为 null，整节隐藏。 */
    vrMode: VrModeState? = null,
    onVrModeChange: (VrModeState) -> Unit = {},
    /** 打开独立的「画面」面板；后端不支持时为 null。 */
    onPictureClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** 当前文件的解码方式；后端不支持在播放中切换时为 null，整节隐藏。 */
    decodeMode: VideoDecodeMode? = null,
    onDecodeModeChange: ((VideoDecodeMode) -> Unit)? = null,
    // 完整文件名。顶栏的标题单行、中间省略，长文件名在播放时只能到这里看全
    title: String? = null,
    /** 去处：音轨与字幕、详细信息。 */
    actions: List<SheetAction> = emptyList(),
    /** 对文件本身的操作：分享、下载。与文件名同为「文件」一组，与 [actions] 排在同一排，在前。 */
    fileActions: List<SheetAction> = emptyList(),
    seekStepSeconds: Int = PlayerGestureDefaults.SEEK_STEP_SECONDS,
    onSeekStepChange: ((Int) -> Unit)? = null,
    longPressSpeed: Float = PlayerGestureDefaults.BOOST_SPEED,
    onLongPressSpeedChange: ((Float) -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // 文件操作排成一排，带圆角底色块与清晰短标签
        val rowActions = fileActions + actions
        if (title != null || rowActions.isNotEmpty()) {
            SettingsSection(tr("文件", "Files", "ファイル", "파일", "檔案")) {
                if (title != null) {
                    // 可选中：文件名常要拿去搜字幕、查资料
                    SelectionContainer {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (rowActions.isNotEmpty()) {
                    if (title != null) Spacer(Modifier.height(10.dp))
                    ActionIconRow(
                        rowActions,
                        onAction = { it.onClick() },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
        }
        if (playbackSpeed != null) {
            SettingsSection(tr("倍速", "Speed", "再生速度", "재생 속도", "倍速"), trailing = formatSpeed(playbackSpeed)) {
                ConnectedChoiceRow(
                    options = PlayerSpeedPresets,
                    isSelected = { abs(playbackSpeed - it) < SPEED_MATCH_TOLERANCE },
                    optionLabel = ::formatSpeedPreset,
                    onSelect = onSpeedChange,
                )
            }
        }
        if (qualityOptions.isNotEmpty()) {
            SettingsSection(tr("清晰度", "Quality", "画質", "화질", "畫質")) {
                ChoiceGroup(
                    options = qualityOptions,
                    isSelected = { it == currentQuality },
                    optionLabel = { it.qualityLabel },
                    onSelect = onQualityChange,
                )
            }
        }
        // 后端不支持画面比例时整节隐藏，避免点了没反应
        if (aspectRatio != null) {
            SettingsSection(tr("画面比例", "Aspect ratio", "アスペクト比", "화면 비율", "畫面比例")) {
                ConnectedChoiceRow(
                    options = PlayerAspectRatio.entries,
                    isSelected = { it == aspectRatio },
                    optionLabel = { it.label },
                    onSelect = onAspectRatioChange,
                )
            }
        }
        if (onPictureClick != null) {
            SettingsSection(tr("画面", "Picture", "画質", "화면", "畫面")) {
                FilledTonalButton(onClick = onPictureClick) {
                    Text(tr("调色、滤镜与美颜", "Color, filters and beauty", "色調整・フィルター・美顔", "색 보정·필터·뷰티", "調色、濾鏡與美顏"))
                }
            }
        }
        if (vrMode != null) {
            SettingsSection(
                tr("VR 视角", "VR view", "VR ビュー", "VR 시점", "VR 視角"),
                trailing = if (vrMode.enabled) vrMode.projection.label else null,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToggleButton(
                        checked = vrMode.enabled,
                        onCheckedChange = { enabled ->
                            if (enabled != vrMode.enabled) {
                                onVrModeChange(vrMode.toggled(title.orEmpty()))
                            }
                        },
                    ) {
                        Text(if (vrMode.enabled) tr("关闭", "Off", "オフ", "끔", "關閉") else tr("开启", "On", "オン", "켬", "開啟"))
                    }
                    if (vrMode.enabled) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = tr("拖动画面转视角", "Drag the picture to look around", "画面をドラッグして視点を移動", "화면을 드래그해 시점 이동", "拖曳畫面轉視角"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (vrMode.enabled) {
                    Spacer(Modifier.height(12.dp))
                    ChoiceGroup(
                        options = VrProjection.entries,
                        isSelected = { it == vrMode.projection },
                        optionLabel = { it.label },
                        onSelect = { onVrModeChange(vrMode.copy(projection = it).resetView()) },
                    )
                    if (vrMode.projection.isStereo) {
                        Spacer(Modifier.height(8.dp))
                        ChoiceGroup(
                            options = VrEye.entries,
                            isSelected = { it == vrMode.eye },
                            optionLabel = { it.label },
                            onSelect = { onVrModeChange(vrMode.copy(eye = it)) },
                        )
                    }
                    if (vrMode.projection == VrProjection.DualFisheye180) {
                        Spacer(Modifier.height(8.dp))
                        ChoiceGroup(
                            options = listOf(180f, 190f, 200f),
                            isSelected = { abs(it - vrMode.fisheyeFovDegrees) < 0.5f },
                            optionLabel = { "${it.toInt()}°" },
                            onSelect = { onVrModeChange(vrMode.copy(fisheyeFovDegrees = it)) },
                        )
                    }
                }
            }
        }
        // 只改这一个文件，不动设置页的默认值；切档会重开当前文件，黑一瞬
        if (decodeMode != null && onDecodeModeChange != null) {
            SettingsSection(tr("解码方式", "Decoding", "デコード方式", "디코딩 방식", "解碼方式")) {
                ConnectedChoiceRow(
                    options = VideoDecodeMode.entries,
                    isSelected = { it == decodeMode },
                    optionLabel = { it.label },
                    onSelect = onDecodeModeChange,
                )
            }
        }
        if (onSeekStepChange != null) {
            SettingsSection(tr("进退步长", "Seek step", "シーク間隔", "탐색 간격", "快轉與倒轉間隔"), trailing = tr("$seekStepSeconds 秒", "$seekStepSeconds sec", "$seekStepSeconds 秒", "${seekStepSeconds}초", "$seekStepSeconds 秒")) {
                ConnectedChoiceRow(
                    options = PlayerGestureDefaults.SeekStepChoices,
                    isSelected = { it == seekStepSeconds },
                    optionLabel = Int::toString,
                    onSelect = onSeekStepChange,
                )
            }
        }
        // 后端不能变速时长按本来就不加速，这一项也不给
        if (playbackSpeed != null && onLongPressSpeedChange != null) {
            SettingsSection(tr("长按倍速", "Hold speed", "長押し時の再生速度", "길게 누르기 재생 속도", "長按倍速"), trailing = formatSpeed(longPressSpeed)) {
                ConnectedChoiceRow(
                    options = PlayerGestureDefaults.BoostSpeedChoices,
                    isSelected = { abs(longPressSpeed - it) < SPEED_MATCH_TOLERANCE },
                    optionLabel = ::formatSpeedPreset,
                    onSelect = onLongPressSpeedChange,
                )
            }
        }
    }
}

/**
 * 音轨与字幕。轨道名常带语言、字幕组与「外挂」，长短不一，按钮组放不下，所以一行一条、单选。
 * 音轨只有一条时整节不出现；字幕第一项是关闭，末尾是从本机或网盘另挑一个字幕文件的入口，
 * 平台或后端做不到时为 null，不显示。
 */
@Composable
internal fun TracksPanel(
    audioTracks: List<MediaTrack>,
    selectedAudioTrackId: String?,
    onSelectAudio: (MediaTrack) -> Unit,
    subtitleTracks: List<MediaTrack>,
    selectedSubtitleTrackId: String?,
    onSelectSubtitle: (MediaTrack?) -> Unit,
    onPickLocalSubtitle: (() -> Unit)?,
    onPickDriveSubtitle: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (audioTracks.size > 1) {
            TrackSection(tr("音轨", "Audio track", "音声トラック", "오디오 트랙", "音軌")) {
                audioTracks.forEachIndexed { index, track ->
                    TrackRow(
                        label = trackDisplayName(track, index),
                        selected = track.id == selectedAudioTrackId,
                        onClick = { onSelectAudio(track) },
                    )
                }
            }
        }
        TrackSection(tr("字幕", "Subtitles", "字幕", "자막", "字幕")) {
            TrackRow(label = tr("关闭", "Close", "閉じる", "닫기", "關閉"), selected = selectedSubtitleTrackId == null, onClick = { onSelectSubtitle(null) })
            subtitleTracks.forEachIndexed { index, track ->
                TrackRow(
                    label = trackDisplayName(track, index),
                    selected = track.id == selectedSubtitleTrackId,
                    onClick = { onSelectSubtitle(track) },
                )
            }
            if (onPickLocalSubtitle != null) {
                PickerRow(icon = Icons.Outlined.FileOpen, label = tr("从本机选择字幕…", "Choose subtitles from device…", "この端末から字幕を選択…", "기기에서 자막 선택…", "從本機選擇字幕…"), onClick = onPickLocalSubtitle)
            }
            if (onPickDriveSubtitle != null) {
                PickerRow(icon = Icons.Outlined.Cloud, label = tr("从网盘选择字幕…", "Choose subtitles from drive…", "ドライブから字幕を選択…", "드라이브에서 자막 선택…", "從雲端硬碟選擇字幕…"), onClick = onPickDriveSubtitle)
            }
        }
    }
}

/** 字幕列表末尾的入口行：与轨道行同高，前面带图标，看得出它不是一条轨道。 */
@Composable
internal fun PickerRow(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TrackSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
        )
        content()
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(start = 12.dp).size(20.dp),
            )
        }
    }
}

// 原画的选项值是共用层的常量 ORIGINAL_QUALITY（英文），只在显示时换成中文
internal val String.qualityLabel: String
    get() = if (this == ORIGINAL_QUALITY) tr("原画", "Original", "オリジナル", "원본", "原畫") else this

/**
 * 「画面」面板：总开关、滤镜预设、基础/风格滑块与美颜。
 *
 * 所有改动即时下发到 mpv；预设只是把一组参数一次性展开，拖动任一滑块后切到「自定义」。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PicturePanel(
    effects: VideoEffects,
    status: VideoEffectsStatus = VideoEffectsStatus.Off,
    frameSnapshot: PlayerFrameSnapshot? = null,
    abVisible: Boolean = false,
    onAbVisibleChange: (Boolean) -> Unit = {},
    onComparisonVisible: (Boolean) -> Unit = {},
    onChange: (VideoEffects) -> Unit,
    showCloseButton: Boolean = false,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableStateOf(PictureTab.Looks) }
    var colorGroup by remember { mutableStateOf(ColorGroup.Basic) }
    var savedForCompare by remember { mutableStateOf<VideoEffects?>(null) }
    val latestEffects by rememberUpdatedState(effects)
    val recommendedIntensity = frameSnapshot?.let {
        PresetAdvisor.recommendedIntensity(it.stats, effects.preset)
    }
    LaunchedEffect(abVisible) {
        onComparisonVisible(abVisible)
    }
    // 按住对比时临时关掉效果；面板被划走也要恢复，不能让用户留在原片状态。
    DisposableEffect(Unit) {
        onDispose {
            onComparisonVisible(false)
            savedForCompare?.let(onChange)
            savedForCompare = null
        }
    }
    Column(
        modifier = modifier.fillMaxWidth().fillMaxHeight(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactChip(
                text = if (effects.enabled) tr("开启", "On", "オン", "켬", "開啟") else tr("关闭", "Off", "オフ", "끔", "關閉"),
                selected = effects.enabled,
                onClick = { onChange(effects.copy(enabled = !effects.enabled)) },
            )
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (savedForCompare != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (savedForCompare != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .height(28.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            val saved = latestEffects
                            savedForCompare = saved
                            onChange(saved.copy(enabled = false))
                            waitForUpOrCancellation()
                            if (savedForCompare != null) {
                                onChange(saved)
                                savedForCompare = null
                            }
                        }
                    },
            ) {
                Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text(tr("对比原片", "Compare", "比較", "비교", "對比原片"), style = MaterialTheme.typography.labelSmall)
                }
            }
            CompactChip(
                text = "A/B",
                selected = abVisible,
                onClick = { onAbVisibleChange(!abVisible) },
            )
            CompactChip(
                text = tr("重置", "Reset", "リセット", "초기화", "重設"),
                selected = false,
                onClick = { onChange(VideoEffects()) },
            )
            if (showCloseButton) {
                IconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Filled.Close, contentDescription = tr("关闭", "Close", "閉じる", "닫기", "關閉"))
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CompactChip(
                    text = tr("风格", "Looks", "スタイル", "스타일", "風格"),
                    selected = tab == PictureTab.Looks,
                    onClick = { tab = PictureTab.Looks },
                    modifier = Modifier.weight(1f),
                    unselectedContainer = Color.Transparent,
                )
                CompactChip(
                    text = tr("调色", "Color", "色調整", "색 보정", "調色"),
                    selected = tab == PictureTab.Color,
                    onClick = { tab = PictureTab.Color },
                    modifier = Modifier.weight(1f),
                    unselectedContainer = Color.Transparent,
                )
                CompactChip(
                    text = tr("美颜", "Beauty", "美顔", "뷰티", "美顏"),
                    selected = tab == PictureTab.Beauty,
                    onClick = { tab = PictureTab.Beauty },
                    modifier = Modifier.weight(1f),
                    unselectedContainer = Color.Transparent,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        if (tab == PictureTab.Looks) {
            PresetGallery(
                selected = effects.preset,
                frameSnapshot = frameSnapshot,
                onSelect = { onChange(effects.withPreset(it)) },
            )

            if (effects.preset != GradePreset.Custom && effects.preset != GradePreset.Original) {
                PictureSlider(
                    label = tr("风格强度", "Look strength", "スタイル強度", "스타일 강도", "風格強度"),
                    value = effects.presetIntensity,
                    range = 0f..1f,
                    valueText = percent(effects.presetIntensity),
                ) { onChange(effects.withPresetIntensity(it)) }
                if (recommendedIntensity != null && frameSnapshot != null) {
                    LumaHistogram(frameSnapshot.stats)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr(
                                "亮度推荐 ${percent(recommendedIntensity)}",
                                "Suggested ${percent(recommendedIntensity)}",
                                "推奨 ${percent(recommendedIntensity)}",
                                "추천 ${percent(recommendedIntensity)}",
                                "亮度推薦 ${percent(recommendedIntensity)}",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        CompactChip(
                            text = tr("采用", "Apply", "適用", "적용", "採用"),
                            selected = true,
                            onClick = { onChange(effects.withPresetIntensity(recommendedIntensity)) },
                        )
                    }
                }
            }
        }

        if (tab == PictureTab.Color) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ColorGroup.entries.forEach { group ->
                    CompactChip(
                        text = group.label,
                        selected = group == colorGroup,
                        onClick = { colorGroup = group },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            when (colorGroup) {
                ColorGroup.Basic -> {
                    PictureSlider(
                        label = tr("亮度", "Brightness", "明るさ", "밝기", "亮度"),
                        value = effects.brightness,
                        range = -1f..1f,
                        valueText = signedPercent(effects.brightness),
                    ) { onChange(effects.custom().copy(brightness = it)) }
                    PictureSlider(
                        label = tr("对比度", "Contrast", "コントラスト", "대비", "對比度"),
                        value = effects.contrast,
                        range = -1f..1f,
                        valueText = signedPercent(effects.contrast),
                    ) { onChange(effects.custom().copy(contrast = it)) }
                    PictureSlider(
                        label = tr("饱和度", "Saturation", "彩度", "채도", "飽和度"),
                        value = effects.saturation,
                        range = -1f..1f,
                        valueText = signedPercent(effects.saturation),
                    ) { onChange(effects.custom().copy(saturation = it)) }
                    PictureSlider(
                        label = tr("伽马", "Gamma", "ガンマ", "감마", "伽馬"),
                        value = effects.gamma,
                        range = -1f..1f,
                        valueText = signedPercent(effects.gamma),
                    ) { onChange(effects.custom().copy(gamma = it)) }
                }
                ColorGroup.Tone -> {
                    PictureSlider(
                        label = tr("色温", "Temperature", "色温度", "색온도", "色溫"),
                        value = effects.temperature,
                        range = -1f..1f,
                        valueText = signedPercent(effects.temperature),
                    ) { onChange(effects.custom().copy(temperature = it)) }
                    PictureSlider(
                        label = tr("色调", "Tint", "色合い", "색조", "色調"),
                        value = effects.tint,
                        range = -1f..1f,
                        valueText = signedPercent(effects.tint),
                    ) { onChange(effects.custom().copy(tint = it)) }
                    PictureSlider(
                        label = tr("自然饱和度", "Vibrance", "自然な彩度", "자연 채도", "自然飽和度"),
                        value = effects.vibrance,
                        range = -1f..1f,
                        valueText = signedPercent(effects.vibrance),
                    ) { onChange(effects.custom().copy(vibrance = it)) }
                    PictureSlider(
                        label = tr("色相", "Hue", "色相", "색조", "色相"),
                        value = effects.hue,
                        range = -1f..1f,
                        valueText = signedPercent(effects.hue),
                    ) { onChange(effects.custom().copy(hue = it)) }
                }
                ColorGroup.Light -> {
                    PictureSlider(
                        label = tr("阴影提亮", "Lift", "シャドウリフト", "섀도 리프트", "陰影提亮"),
                        value = effects.lift,
                        range = -1f..1f,
                        valueText = signedPercent(effects.lift),
                    ) { onChange(effects.custom().copy(lift = it)) }
                    PictureSlider(
                        label = tr("高光增益", "Gain", "ハイライトゲイン", "하이라이트 게인", "高光增益"),
                        value = effects.gain,
                        range = -1f..1f,
                        valueText = signedPercent(effects.gain),
                    ) { onChange(effects.custom().copy(gain = it)) }
                }
                ColorGroup.Texture -> {
                    PictureSlider(
                        label = tr("锐化", "Sharpen", "シャープ", "선명도", "銳化"),
                        value = effects.sharpen,
                        range = 0f..1f,
                        valueText = percent(effects.sharpen),
                    ) { onChange(effects.custom().copy(sharpen = it)) }
                    PictureSlider(
                        label = tr("暗角", "Vignette", "周辺減光", "비네트", "暗角"),
                        value = effects.vignette,
                        range = 0f..1f,
                        valueText = percent(effects.vignette),
                    ) { onChange(effects.custom().copy(vignette = it)) }
                    PictureSlider(
                        label = tr("颗粒", "Grain", "粒子", "그레인", "顆粒"),
                        value = effects.grain,
                        range = 0f..1f,
                        valueText = percent(effects.grain),
                    ) { onChange(effects.custom().copy(grain = it)) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToggleButton(
                            checked = effects.deband,
                            onCheckedChange = { onChange(effects.copy(enabled = true, deband = it)) },
                        ) {
                            Text(tr("去色带", "Deband", "バンディング除去", "밴딩 제거", "去色帶"))
                        }
                        Text(
                            text = tr("减少渐变色带", "Reduce banding", "縞を軽減", "띠 줄이기", "減少漸層色帶"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (tab == PictureTab.Beauty) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactChip(
                    text = if (effects.beauty.enabled) tr("美颜: 开", "Beauty: On", "美顔: オン", "뷰티: 켬", "美顏: 開")
                    else tr("美颜: 关", "Beauty: Off", "美顔: オフ", "뷰티: 끔", "美顏: 關"),
                    selected = effects.beauty.enabled,
                    onClick = { onChange(effects.withBeauty(effects.beauty.copy(enabled = !effects.beauty.enabled))) },
                )
                if (effects.beauty.enabled) {
                    BeautyPreset.entries.forEach { preset ->
                        val selected = abs(effects.beauty.smooth - preset.smooth) < 0.02f &&
                            abs(effects.beauty.whiten - preset.whiten) < 0.02f &&
                            abs(effects.beauty.rosy - preset.rosy) < 0.02f
                        CompactChip(
                            text = preset.label,
                            selected = selected,
                            onClick = {
                                onChange(
                                    effects.withBeauty(
                                        effects.beauty.copy(
                                            enabled = true,
                                            smooth = preset.smooth,
                                            whiten = preset.whiten,
                                            rosy = preset.rosy,
                                        ),
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (effects.beauty.enabled) {
                PictureSlider(
                    label = tr("磨皮", "Smooth skin", "肌補正", "피부 보정", "磨皮"),
                    value = effects.beauty.smooth,
                    range = 0f..1f,
                    valueText = percent(effects.beauty.smooth),
                ) { onChange(effects.withBeauty(effects.beauty.copy(smooth = it))) }
                PictureSlider(
                    label = tr("美白", "Whiten", "美白", "미백", "美白"),
                    value = effects.beauty.whiten,
                    range = 0f..1f,
                    valueText = percent(effects.beauty.whiten),
                ) { onChange(effects.withBeauty(effects.beauty.copy(whiten = it))) }
                PictureSlider(
                    label = tr("红润", "Rosy", "血色", "홍조", "紅潤"),
                    value = effects.beauty.rosy,
                    range = 0f..1f,
                    valueText = percent(effects.beauty.rosy),
                ) { onChange(effects.withBeauty(effects.beauty.copy(rosy = it))) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BeautyQuality.entries.forEach { quality ->
                        CompactChip(
                            text = quality.label,
                            selected = quality == effects.beauty.quality,
                            onClick = { onChange(effects.withBeauty(effects.beauty.copy(quality = quality))) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = tr(
                        "HDR 片源使用近似美颜；4K 建议用省电档",
                        "HDR uses approximate beauty; use Power saver for 4K",
                        "HDR は近似美顔です。4K は省電力推奨",
                        "HDR은 근사 뷰티입니다. 4K는 절전 권장",
                        "HDR 片源使用近似美顏；4K 建議用省電檔",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Text(
            text = when (status) {
                VideoEffectsStatus.Off ->
                    tr("效果未开启，或只使用基础调色", "Off or basic grading only", "オフ、または基本調整のみ", "꺼짐 또는 기본 보정만", "未開啟，或僅使用基礎調色")
                VideoEffectsStatus.Active ->
                    tr("滤镜着色器已生效（仅本机）", "Filter shader active (local only)", "フィルターシェーダー有効", "필터 셰이더 활성", "濾鏡著色器已生效")
                VideoEffectsStatus.Fallback ->
                    tr("兼容模式已生效（仅本机）", "Compatibility mode active (local only)", "互換モードで有効", "호환 모드로 활성", "相容模式已生效")
                VideoEffectsStatus.Failed ->
                    tr("着色器加载失败，已回退基础调色", "Shader failed; basic grading only", "シェーダー失敗、基本調整のみ", "셰이더 실패, 기본 보정만", "著色器載入失敗，已回退基礎調色")
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (status == VideoEffectsStatus.Failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        }
    }
}

@Composable
internal fun ComparisonDock(
    frames: PlayerFramePair?,
    loading: Boolean,
    failed: Boolean,
    isLandscape: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = LocalPikoPlatform.current
    val originalModel = remember(frames?.original?.imageUri, platform) {
        frames?.original?.imageUri?.let(platform::resolveCoilModel)
    }
    val processedModel = remember(frames?.processed?.imageUri, platform) {
        frames?.processed?.imageUri?.let(platform::resolveCoilModel)
    }
    val thumbHeight = if (isLandscape) 82.dp else 68.dp
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.84f),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComparisonWindow(
                model = originalModel,
                label = tr("原片", "Original", "原画", "원본", "原片"),
                loading = false,
                failed = failed,
                modifier = Modifier.height(thumbHeight),
            )
            ComparisonWindow(
                model = processedModel,
                label = tr("效果", "Effect", "効果", "효과", "效果"),
                loading = loading,
                failed = failed,
                modifier = Modifier.height(thumbHeight),
            )
            FilledTonalButton(
                onClick = onRefresh,
                enabled = !loading,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    if (loading) tr("更新中", "Updating", "更新中", "업데이트 중", "更新中")
                    else tr("刷新", "Refresh", "更新", "새로고침", "重新整理"),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun ComparisonWindow(
    model: Any?,
    label: String,
    loading: Boolean,
    failed: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .clip(MaterialTheme.shapes.medium)
            .background(Color.Black)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = if (failed) {
                    tr("预览不可用", "Preview unavailable", "プレビュー不可", "미리보기 불가", "預覽不可用")
                } else {
                    tr("准备中…", "Preparing…", "準備中…", "준비 중…", "準備中…")
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.72f),
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            contentColor = Color.White,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (loading) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                contentColor = Color.White,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
            ) {
                Text(
                    text = tr("更新中", "Updating", "更新中", "업데이트 중", "更新中"),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

/**
 * 风格画廊：用渐变卡把「看起来是什么感觉」先讲清楚，用户不需要理解每个参数。
 * 真正的画面预览仍由播放器实时给出，卡片只做风格示意。
 */
@Composable
private fun PresetGallery(
    selected: GradePreset,
    frameSnapshot: PlayerFrameSnapshot?,
    onSelect: (GradePreset) -> Unit,
) {
    val platform = LocalPikoPlatform.current
    val frameModel = remember(frameSnapshot?.imageUri, platform) {
        frameSnapshot?.imageUri?.let(platform::resolveCoilModel)
    }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GradePreset.entries.forEach { preset ->
            val isSelected = preset == selected
            val thumbnailFilter = remember(preset) { preset.thumbnailFilter() }
            Column(
                modifier = Modifier
                    .width(76.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSelect(preset) }
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = MaterialTheme.shapes.medium,
                    )
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(preset.previewBrush()),
                ) {
                    if (frameModel != null) {
                        AsyncImage(
                            model = frameModel,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = thumbnailFilter,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = preset.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 用当前帧做底，叠加一层近似该风格的色彩矩阵；原片与自定义不加滤镜。 */
private fun GradePreset.thumbnailFilter(): ColorFilter? {
    val grade = when (this) {
        GradePreset.Original, GradePreset.Custom -> return null
        GradePreset.Natural -> ThumbnailGrade(saturation = 1.06f)
        GradePreset.Vivid -> ThumbnailGrade(saturation = 1.32f)
        GradePreset.Cinematic -> ThumbnailGrade(
            saturation = 0.86f,
            red = 0.98f,
            blue = 1.08f,
        )
        GradePreset.Warm -> ThumbnailGrade(
            saturation = 1.08f,
            red = 1.10f,
            green = 1.02f,
            blue = 0.88f,
        )
        GradePreset.Cool -> ThumbnailGrade(
            saturation = 1.02f,
            red = 0.92f,
            blue = 1.14f,
        )
        GradePreset.Vintage -> ThumbnailGrade(
            saturation = 0.70f,
            red = 1.10f,
            green = 1.0f,
            blue = 0.82f,
        )
        GradePreset.Mono -> ThumbnailGrade(saturation = 0f)
    }
    val matrix = grade.toColorMatrixArray().blendIdentity(VideoEffects.DEFAULT_PRESET_INTENSITY)
    return ColorFilter.colorMatrix(ColorMatrix(matrix))
}

private data class ThumbnailGrade(
    val saturation: Float = 1f,
    val red: Float = 1f,
    val green: Float = 1f,
    val blue: Float = 1f,
)

private fun ThumbnailGrade.toColorMatrixArray(): FloatArray {
    val lr = 0.2126f
    val lg = 0.7152f
    val lb = 0.0722f
    val s = saturation
    val sat = arrayOf(
        floatArrayOf(lr * (1f - s) + s, lg * (1f - s), lb * (1f - s)),
        floatArrayOf(lr * (1f - s), lg * (1f - s) + s, lb * (1f - s)),
        floatArrayOf(lr * (1f - s), lg * (1f - s), lb * (1f - s) + s),
    )
    val scale = arrayOf(
        floatArrayOf(red, 0f, 0f),
        floatArrayOf(0f, green, 0f),
        floatArrayOf(0f, 0f, blue),
    )
    val m = Array(3) { row ->
        FloatArray(3) { column ->
            scale[row][0] * sat[0][column] +
                scale[row][1] * sat[1][column] +
                scale[row][2] * sat[2][column]
        }
    }
    return floatArrayOf(
        m[0][0], m[0][1], m[0][2], 0f, 0f,
        m[1][0], m[1][1], m[1][2], 0f, 0f,
        m[2][0], m[2][1], m[2][2], 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
}

private fun FloatArray.blendIdentity(amount: Float): FloatArray {
    val identity = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
    return FloatArray(size) { index ->
        identity[index] + (this[index] - identity[index]) * amount
    }
}

/** 面板里的小直方图：16 个亮度桶，让「推荐强度」不是黑盒数字。 */
@Composable
private fun LumaHistogram(stats: FrameLumaStats) {
    val barColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = Modifier.fillMaxWidth().height(38.dp)) {
        drawRoundRect(
            color = trackColor.copy(alpha = 0.35f),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
        val bins = stats.histogram
        if (bins.isEmpty()) return@Canvas
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (bins.size - 1)) / bins.size).coerceAtLeast(1f)
        val innerHeight = (size.height - 4.dp.toPx()).coerceAtLeast(1f)
        bins.forEachIndexed { index, value ->
            val height = innerHeight * value.coerceIn(0f, 1f)
            if (height <= 0f) return@forEachIndexed
            drawRoundRect(
                color = barColor.copy(alpha = 0.80f),
                topLeft = Offset(index * (barWidth + gap), size.height - height - 2.dp.toPx()),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
    }
}

private fun GradePreset.previewBrush(): Brush = when (this) {
    GradePreset.Original -> Brush.linearGradient(listOf(Color(0xFF5A5A5A), Color(0xFFB8B8B8)))
    GradePreset.Natural -> Brush.linearGradient(listOf(Color(0xFFD8C6A8), Color(0xFF8FA9A0)))
    GradePreset.Vivid -> Brush.linearGradient(
        listOf(Color(0xFFFF6B57), Color(0xFF7B61FF), Color(0xFF3DDC97)),
    )
    GradePreset.Cinematic -> Brush.linearGradient(listOf(Color(0xFF0B3C4D), Color(0xFFE08A4B)))
    GradePreset.Warm -> Brush.linearGradient(listOf(Color(0xFFFFC371), Color(0xFFD96B2B)))
    GradePreset.Cool -> Brush.linearGradient(listOf(Color(0xFF3A6EA5), Color(0xFF8FD3E8)))
    GradePreset.Vintage -> Brush.linearGradient(listOf(Color(0xFF8B6B4A), Color(0xFFD6C3A1)))
    GradePreset.Mono -> Brush.linearGradient(listOf(Color(0xFF101010), Color(0xFFF0F0F0)))
    GradePreset.Custom -> Brush.linearGradient(
        listOf(Color(0xFF4F4F4F), Color(0xFF2E7D6E), Color(0xFFB26A3C)),
    )
}

@Composable
private fun PictureSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        CompactSlider(
            value = value,
            range = range,
            onValueChange = onValueChange,
        )
    }
}

@Composable
private fun CompactChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unselectedContainer: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else unselectedContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.height(28.dp),
    ) {
        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(text = text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun CompactSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val activeColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val latestOnChange by rememberUpdatedState(onValueChange)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(range) {
                detectTapGestures { offset ->
                    val next = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    latestOnChange(range.start + next * span)
                }
            }
            .pointerInput(range) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val next = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    latestOnChange(range.start + next * span)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidth = maxWidth
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(trackColor),
        )
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(CircleShape)
                .background(activeColor),
        )
        val thumbSize = 14.dp
        val thumbOffset = (trackWidth - thumbSize) * fraction
        Box(
            Modifier
                .padding(start = thumbOffset)
                .size(thumbSize)
                .clip(CircleShape)
                .background(activeColor),
        )
    }
}

private fun VideoEffects.withBeauty(beauty: BeautyState): VideoEffects =
    copy(
        enabled = beauty.enabled || preset != GradePreset.Original,
        preset = if (preset == GradePreset.Original && beauty.enabled) GradePreset.Custom else preset,
        beauty = beauty,
    )

private fun signedPercent(value: Float): String {
    val rounded = (value * 100f).roundToInt()
    return when {
        rounded > 0 -> "+$rounded"
        else -> "$rounded"
    }
}

private fun percent(value: Float): String = "${(value * 100f).roundToInt()}%"

internal val GradePreset.label: String
    get() = when (this) {
        GradePreset.Original -> tr("原片", "Original", "オリジナル", "원본", "原片")
        GradePreset.Natural -> tr("自然", "Natural", "ナチュラル", "자연", "自然")
        GradePreset.Vivid -> tr("鲜活", "Vivid", "鮮やか", "선명", "鮮豔")
        GradePreset.Cinematic -> tr("电影", "Cinematic", "シネマ", "시네마", "電影")
        GradePreset.Warm -> tr("暖阳", "Warm", "暖色", "따뜻함", "暖陽")
        GradePreset.Cool -> tr("冷调", "Cool", "寒色", "차가움", "冷調")
        GradePreset.Vintage -> tr("复古", "Vintage", "ヴィンテージ", "빈티지", "復古")
        GradePreset.Mono -> tr("黑白", "Mono", "モノクロ", "흑백", "黑白")
        GradePreset.Custom -> tr("自定义", "Custom", "カスタム", "사용자 지정", "自訂")
    }

internal val BeautyPreset.label: String
    get() = when (this) {
        BeautyPreset.Natural -> tr("自然", "Natural", "ナチュラル", "자연", "自然")
        BeautyPreset.Standard -> tr("标准", "Standard", "標準", "표준", "標準")
        BeautyPreset.Strong -> tr("强", "Strong", "強", "강하게", "強")
    }

internal val BeautyQuality.label: String
    get() = when (this) {
        BeautyQuality.Auto -> tr("自动", "Auto", "自動", "자동", "自動")
        BeautyQuality.PowerSaver -> tr("省电", "Power saver", "省電力", "절전", "省電")
        BeautyQuality.Standard -> tr("标准", "Standard", "標準", "표준", "標準")
        BeautyQuality.High -> tr("高清", "High", "高画質", "고화질", "高清")
    }

@Composable
private fun SettingsSection(
    title: String,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        content()
    }
}

/** 选项少时排成一行连接式按钮组；多到一行放不下时换成可折行的独立按钮，规范不允许连接组折行。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ChoiceGroup(
    options: List<T>,
    isSelected: (T) -> Boolean,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    if (options.size <= CONNECTED_MAX_OPTIONS) {
        ConnectedChoiceRow(options, isSelected, optionLabel, onSelect)
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            ToggleButton(
                checked = isSelected(option),
                onCheckedChange = { onSelect(option) },
            ) {
                Text(optionLabel(option), maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ConnectedChoiceRow(
    options: List<T>,
    isSelected: (T) -> Boolean,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = isSelected(option),
                onCheckedChange = { onSelect(option) },
                shapes = connectedToggleShapes(index, options.size),
                // 六个倍速预设要在 360dp 宽的竖屏里排成一行，默认的 24dp 水平内边距放不下
                contentPadding = PaddingValues(horizontal = 0.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(optionLabel(option), maxLines = 1, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

internal val PlayerAspectRatio.label: String
    get() = when (this) {
        PlayerAspectRatio.Fit -> tr("适应屏幕", "Fit screen", "画面に合わせる", "화면에 맞춤", "符合螢幕")
        PlayerAspectRatio.Crop -> tr("裁剪填充", "Crop to fill", "切り抜いて拡大", "잘라서 채우기", "裁切填滿")
        PlayerAspectRatio.Stretch -> tr("拉伸全屏", "Stretch to fill", "引き伸ばして表示", "늘려서 채우기", "拉伸至全螢幕")
        PlayerAspectRatio.RegionCrop -> tr("框选填充", "Fill selected area", "選択範囲を拡大", "선택 영역 채우기", "框選填滿")
    }

internal val VideoDecodeMode.label: String
    get() = when (this) {
        VideoDecodeMode.Auto -> tr("自动", "Auto", "自動", "자동", "自動")
        VideoDecodeMode.Compatible -> tr("兼容", "Compatible", "互換", "호환", "相容")
        VideoDecodeMode.Software -> tr("软件", "Software", "ソフトウェア", "소프트웨어", "軟體")
    }

internal val VrProjection.label: String
    get() = when (this) {
        VrProjection.Equirectangular360 ->
            tr("360° 全景", "360° panorama", "360° パノラマ", "360° 파노라마", "360° 全景")
        VrProjection.DualFisheye180 ->
            tr("180° 鱼眼", "180° fisheye", "180° 魚眼", "180° 어안", "180° 魚眼")
        VrProjection.DualHalfEquirectangular180 ->
            tr("180° 左右", "180° side-by-side", "180° 左右", "180° 좌우", "180° 左右")
        VrProjection.HalfEquirectangular180 ->
            tr("180° 单目", "180° mono", "180° 単眼", "180° 단안", "180° 單眼")
        VrProjection.DualVertEquirectangular360 ->
            tr("360° 上下", "360° top-bottom", "360° 上下", "360° 상하", "360° 上下")
    }

internal val VrEye.label: String
    get() = when (this) {
        VrEye.Left -> tr("左眼", "Left eye", "左目", "왼쪽 눈", "左眼")
        VrEye.Right -> tr("右眼", "Right eye", "右目", "오른쪽 눈", "右眼")
        VrEye.Both -> tr("双眼", "Both eyes", "両目", "양쪽 눈", "雙眼")
    }

// 设置面板的倍速选项，[ ] 键也按这几档换
internal val PlayerSpeedPresets = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
private const val SPEED_SLIDER_STEP = 0.01f
private const val SPEED_MATCH_TOLERANCE = 0.005f
private const val CONNECTED_MAX_OPTIONS = 4

private val SIDE_SHEET_WIDTH = 400.dp
private val PICTURE_SIDE_SHEET_WIDTH = 320.dp
private val SIDE_SHEET_CORNER = 16.dp
private const val SIDE_SHEET_SCRIM_ALPHA = 0.32f

private const val GRID_LABEL_MAX_LENGTH = 6
private val EPISODE_CARD_MIN_WIDTH = 140.dp
private val EPISODE_CARD_CORNER = 12.dp
private val EPISODE_ROW_THUMB_WIDTH = 96.dp
private const val LABEL_CONTAINER_ALPHA = 0.85f
private const val EPISODE_SHEET_HEIGHT_FRACTION = 0.7f
private const val PICTURE_PORTRAIT_SHEET_HEIGHT_FRACTION = 0.42f
private enum class PictureTab { Looks, Color, Beauty }
private enum class ColorGroup {
    Basic,
    Tone,
    Light,
    Texture,
    ;

    val label: String
        get() = when (this) {
            Basic -> tr("基础", "Basic", "基本", "기본", "基礎")
            Tone -> tr("色彩", "Color", "色彩", "색상", "色彩")
            Light -> tr("光影", "Light", "光影", "빛", "光影")
            Texture -> tr("质感", "Texture", "質感", "질감", "質感")
        }
}

private val SEGMENT_GAP = 2.dp

// 版本行缩进，看得出它们属于上面那一集
private val VERSION_INDENT = 24.dp
private val SEGMENT_OUTER_CORNER = 16.dp
private val SEGMENT_INNER_CORNER = 4.dp
