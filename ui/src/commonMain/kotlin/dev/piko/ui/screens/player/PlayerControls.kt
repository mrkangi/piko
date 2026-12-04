package dev.piko.ui.screens.player

import dev.piko.ui.resources.*
import dev.piko.ui.i18n.stringResource

import dev.piko.shared.i18n.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.wrapContentWidth
import dev.piko.ui.components.MorphContainer
import dev.piko.ui.components.PikoDropdownMenu
import dev.piko.ui.components.menuItemShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.piko.ui.platform.LocalFramelessWindow
import dev.piko.ui.platform.windowDragArea
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import dev.piko.data.auth.PlayerGestureDefaults
import dev.piko.shared.media.player.VrModeState
import kotlin.math.roundToInt

/**
 * 播放器顶栏：返回、标题与副标题、播放设置；桌面的独立窗口另有置顶与关闭。
 * 音轨与字幕、分享、下载都在播放设置面板里：原先一字排在这里，竖屏时把标题挤没，收进菜单后又多点一层。
 *
 * 标题区单独包一层带 weight 的 Box：TooltipBox 不把 weight 的 parent data 交给 Row，
 * 直接给它 weight 时标题按内容宽度摆放，右侧按钮会紧跟在标题后面，而不是贴到右边。
 *
 * 标题单行、中间省略：视频文件名的区分信息（集数、分辨率）通常在末尾，
 * 末尾省略会把几十集截成同一个前缀。完整标题在长按提示里。
 * 按钮浮在视频上，规范要求带容器，否则对比度随画面变化没有保证。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerTopBar(
    title: String,
    episodeLabel: String?,
    isLocalPlayback: Boolean,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 内嵌在视频详情页时不重复画标题：详情正文会完整展示标题，顶栏只留返回与操作。 */
    showTitle: Boolean = true,
    /** 紧凑画面：缩小容器与内边距，给内嵌播放器让出更多画面。 */
    compact: Boolean = false,
    onTracksClick: (() -> Unit)? = null,
    onStatsClick: (() -> Unit)? = null,
    onSettingsClick: (() -> Unit)? = null,
) {
    // 桌面端独立的播放窗口没有标题栏：关窗按钮放在右上角，与其他按钮同款，左边的返回键与它重复，不再显示
    val framelessWindow = LocalFramelessWindow.current
    val buttonContainer = if (compact) CompactPlayerIconButtonSize else null
    val buttonIconSize = if (compact) 20.dp else 24.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(TopScrim))
            // 横屏隐藏了系统栏，顶部只剩挖孔一侧需要让位；竖屏让出状态栏。
            // 渐变在 padding 之前，仍然满幅。
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            )
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (framelessWindow == null) {
            PlayerIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                label = tr("返回", "Back", "戻る", "뒤로", "返回"),
                onClick = onBackClick,
                tooltipBelow = true,
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
        }
        // 标题这一块兼做拖动窗口的地方（仅限没有标题栏的桌面窗口）
        Box(Modifier.weight(1f).windowDragArea().padding(horizontal = if (compact) 6.dp else 12.dp)) {
            if (showTitle) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                    tooltip = { PlainTooltip { Text(title) } },
                    state = rememberTooltipState(),
                ) {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        if (episodeLabel != null || isLocalPlayback) {
                            Row(
                                modifier = Modifier.padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (episodeLabel != null) {
                                    Text(
                                        text = episodeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (isLocalPlayback) LocalPlaybackBadge()
                            }
                        }
                    }
                }
            }
        }
        if (onTracksClick != null) {
            PlayerIconButton(
                icon = Icons.Outlined.Subtitles,
                label = tr("音轨与字幕", "Audio and subtitles", "音声と字幕", "오디오 및 자막", "音軌與字幕"),
                onClick = onTracksClick,
                tooltipBelow = true,
                shortcut = "C",
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
        }
        if (onStatsClick != null) {
            PlayerIconButton(
                icon = Icons.Outlined.Info,
                label = tr("详细信息", "Details", "詳細情報", "세부 정보", "詳細資訊"),
                onClick = onStatsClick,
                tooltipBelow = true,
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
        }
        if (onSettingsClick != null) {
            PlayerIconButton(
                icon = Icons.Outlined.Tune,
                label = tr("播放设置", "Playback settings", "再生設定", "재생 설정", "播放設定"),
                onClick = onSettingsClick,
                tooltipBelow = true,
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
        }
        if (framelessWindow != null) {
            val onTop = framelessWindow.isAlwaysOnTop
            PlayerIconButton(
                icon = if (onTop) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                label = if (onTop) tr("取消置顶", "Unpin", "最前面表示を解除", "고정 해제", "取消置頂") else tr("置顶", "Pin on top", "最前面に表示", "항상 위에 표시", "置頂"),
                onClick = { framelessWindow.setAlwaysOnTop(!onTop) },
                tooltipBelow = true,
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
            PlayerIconButton(
                icon = Icons.Filled.Close,
                label = tr("关闭", "Close", "閉じる", "닫기", "關閉"),
                onClick = framelessWindow::close,
                tooltipBelow = true,
                containerSize = buttonContainer,
                iconSize = buttonIconSize,
            )
        }
    }
}

@Composable
private fun LocalPlaybackBadge() {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Text(
            text = stringResource(Res.string.text_local_file),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * 画面中央只有播放键。原先两侧还有快进快退与换集：进退触屏靠双击两侧、鼠标与键盘靠方向键和进度条，
 * 按钮与手势重复，又把画面中央占掉一大片；换集挪进了底栏。
 * 播放键一直在这里，控件收起时它若还在（加载中、有读数）就独自承载加载指示或读数。
 * 显隐由它自己编排（[visible]），不套 AnimatedVisibility，见 PlayPauseButton。
 */
@Composable
internal fun PlayerCenterControls(
    visible: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    indicator: CenterIndicator?,
    onPlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayPauseButton(
        visible = visible,
        isPlaying = isPlaying,
        isLoading = isLoading,
        indicator = indicator,
        size = PlayContainerSize,
        iconSize = IconButtonDefaults.mediumIconSize,
        squareCorner = 16.dp,
        pressedCorner = 12.dp,
        onClick = onPlayPause,
        modifier = modifier,
    )
}

/**
 * 播放键上临时显示的读数：倍速、旋转、音量、亮度、进退这类「正在改什么、刚改了什么」的反馈。
 * 播放键这时变形成横向的胶囊把它托住，过一会儿再变回去。[description] 给读屏用。
 * [progress] 不为 null 时胶囊里多一条进度，音量、亮度与拖动进度用它。
 * [textTemplate] 是这一种读数最宽时的样子（音量是「100」），胶囊按它定宽、数字在里面靠右，
 * 拖动时宽度不随位数伸缩。
 */
internal data class CenterIndicator(
    val icon: ImageVector,
    val text: String,
    val description: String,
    val progress: Float? = null,
    val textTemplate: String? = null,
)

/** 把数字都换成 0：等宽数字下，同样格式里位数最多的那一个就是最宽的。 */
internal fun widestDigits(text: String): String = text.map { if (it in '0'..'9') '0' else it }.joinToString("")

// 播放键里放的是哪一种内容
private sealed interface CenterFace {
    data object Icon : CenterFace
    data object Loading : CenterFace
    data class Readout(val indicator: CenterIndicator) : CenterFace
}

// 换内容才交叉淡入。读数只看图标与有没有进度条：拖音量时数值每帧都在变，按文字算的话一路都在淡入淡出，
// 数字糊成一片；同一种读数里数字就地换，胶囊的宽度随之伸缩
private val CenterFace.contentKey: Any
    get() = when (this) {
        is CenterFace.Readout -> indicator.icon to (indicator.progress != null)
        else -> this
    }

/**
 * 播放键，加载时自己变成加载指示的容器，有临时读数时变成托住读数的胶囊，而不是在上面或旁边另叠一层。
 *
 * 四种形态由同一个容器的形状、宽度、颜色连续过渡：暂停为正圆，播放为展宽的方角（与 toggle 按钮
 * 选中态的形变一致），加载时也是正圆、换成 primaryContainer，里面是 Expressive 的形变
 * LoadingIndicator；显示读数时拉成两头圆的胶囊、换成 tertiary。按下时圆角再收紧一级。
 * 形状与尺寸走 spatial 弹簧，颜色走 effects 弹簧，与规范对两类属性的分工一致。
 *
 * 读数优先于加载：长按倍速时恰好卡了一下，手指还按着，该看到的仍是倍速。
 *
 * 显隐、变形与换内容由这里一处编排，排成先后，不交给 AnimatedVisibility、AnimatedContent 与各自的尺寸动画分头做。
 * 分头做时三者互不知道对方走到哪一步：内容换好了容器还没张开、容器开始收了内容还没撤，都会露出读数被裁掉的中间一截，
 * 补了一处另一处又冒出来。现在的规则：
 * - 从无到有：没有可以变形的起点，直接摆成目标的形状与颜色，整体淡入。
 * - 显示中换一种内容：旧内容先淡出，空着的容器变形到新尺寸，接近到位才淡入新内容。
 * - 同一种读数换数值（拖动、调音量）：内容就地更新，宽度跟着走。
 * - 退场：整体淡出，期间不换内容、不变形，保持退场那一刻的样子。
 *
 * 不用 FilledIconToggleButton：它的形状只在 checked 与 pressed 间切换，接不进另外两种形态，
 * 容器宽度也不能动画。不用 androidx.graphics.shapes 的 Morph：几种形态都是圆角矩形，只差宽度与圆角，
 * RoundedCornerShape 的尺寸插值就够了，也不必为此加依赖。加载中仍可点击，缓冲时暂停是合理操作。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayPauseButton(
    visible: Boolean,
    isPlaying: Boolean,
    isLoading: Boolean,
    indicator: CenterIndicator?,
    size: DpSize,
    iconSize: Dp,
    squareCorner: Dp,
    pressedCorner: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val target = when {
        indicator != null -> CenterFace.Readout(indicator)
        isLoading -> CenterFace.Loading
        else -> CenterFace.Icon
    }
    // 读数形态的宽度照内容量出来，胶囊恰好托住它：固定宽度的话「90°」两边空一大截，「01:23:45」又放不下
    val readoutStyle = MaterialTheme.typography.titleMediumEmphasized.copy(fontFeatureSettings = "tnum")
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // 文字占的宽度：有模板时取模板与眼前文字中宽的一个
    fun slotWidth(text: String, template: String?, style: TextStyle): Dp = with(density) {
        val measured = textMeasurer.measure(text, style).size.width
        val reserved = template?.let { textMeasurer.measure(it, style).size.width } ?: 0
        maxOf(measured, reserved).toDp()
    }
    fun readoutWidth(shown: CenterIndicator): Dp {
        val bar = if (shown.progress != null) READOUT_BAR_WIDTH + READOUT_GAP else 0.dp
        return READOUT_PADDING * 2 + READOUT_ICON_SIZE + READOUT_GAP + bar + slotWidth(shown.text, shown.textTemplate, readoutStyle)
    }
    // 圆形态（暂停、加载）收成正圆，不是两头圆的胶囊；方角形态（播放中）才展开到 [size] 的宽度，
    // 读数形态再照内容伸长。按下只收紧圆角不动宽度，否则按一下左右抖
    fun widthOf(face: CenterFace): Dp = when (face) {
        is CenterFace.Readout -> maxOf(size.width, readoutWidth(face.indicator))
        CenterFace.Loading -> size.height
        CenterFace.Icon -> if (isPlaying) size.width else size.height
    }
    val roundCorner = size.height / 2
    fun cornerOf(face: CenterFace): Dp = when {
        face != CenterFace.Icon -> roundCorner
        pressed -> pressedCorner
        isPlaying -> squareCorner
        else -> roundCorner
    }
    fun containerColorOf(face: CenterFace): Color = when (face) {
        is CenterFace.Readout -> colors.tertiary
        // 暂停与加载时用半透明深色玻璃，画面从底下透出来，不再被一整块实色盖住
        CenterFace.Loading -> GLASS_SCRIM
        CenterFace.Icon -> GLASS_SCRIM
    }
    fun contentColorOf(face: CenterFace): Color = when (face) {
        is CenterFace.Readout -> colors.onTertiary
        else -> Color.White
    }
    // 按钮的标签只说点下去做什么：读数形态下点击照样是播放或暂停，标签换成读数的话，读屏念完读数却不知道这一下做了什么
    val actionLabel = when {
        isLoading -> tr("加载中", "Loading", "読み込み中", "불러오는 중", "載入中")
        isPlaying -> tr("暂停", "Pause", "一時停止", "일시 중지", "暫停")
        else -> tr("播放", "Play", "再生", "재생", "播放")
    }

    // 外框固定为静止尺寸，容器在里面伸缩，两侧按钮不会随之挪动；读数形态比外框宽，用 requiredSize 向两侧溢出
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // 读数另占一个节点，以礼貌的 live region 播报，不并进按钮。垫在按钮底下、不接指针，只供读屏；
        // 节点常驻、只换描述，播报跟着描述的变化走
        Box(
            Modifier
                .matchParentSize()
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    indicator?.let { contentDescription = it.description }
                },
        )
        MorphContainer(
            targetState = target,
            visible = visible,
            contentKey = { it.contentKey },
            width = ::widthOf,
            corner = ::cornerOf,
            containerColor = ::containerColorOf,
            contentColor = ::contentColorOf,
            anchorSize = size,
            onClick = onClick,
            interactionSource = interactionSource,
            containerBorder = { face -> if (face is CenterFace.Readout) null else GLASS_BORDER },
            containerModifier = Modifier
                .handCursor()
                .semantics { contentDescription = actionLabel },
        ) { shown ->
            when (shown) {
                CenterFace.Loading -> LoadingIndicator(
                    color = contentColorOf(shown),
                    modifier = Modifier.size(size.height * LOADING_INDICATOR_FRACTION),
                )
                CenterFace.Icon -> Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(iconSize),
                )
                is CenterFace.Readout -> {
                    val readout = shown.indicator
                    val contentColor = contentColorOf(shown)
                    // 读数按自己的宽度排，不受容器眼下的宽度约束：变形途中它是淡出的，不会露出被裁的一截
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(READOUT_GAP),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.wrapContentWidth(unbounded = true),
                    ) {
                        Icon(readout.icon, contentDescription = null, modifier = Modifier.size(READOUT_ICON_SIZE))
                        readout.progress?.let { progress ->
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                color = contentColor,
                                trackColor = contentColor.copy(alpha = 0.3f),
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                                modifier = Modifier.width(READOUT_BAR_WIDTH),
                            )
                        }
                        Text(
                            text = readout.text,
                            style = readoutStyle,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.width(slotWidth(readout.text, readout.textTemplate, readoutStyle)),
                        )
                    }
                }
            }
        }
    }
}

// 读数胶囊的内部排布：两端留白、图标、间隙、进度条
private val READOUT_PADDING = 20.dp
private val READOUT_ICON_SIZE = 20.dp
private val READOUT_GAP = 8.dp
private val READOUT_BAR_WIDTH = 120.dp

// Medium 的 56 高，宽度取标准 56 与宽版 72 之间：方形显得局促，宽版又抢过了两侧。方角与按压圆角取自
// icon button 规格的 16 与 12
private val PlayContainerSize = DpSize(64.dp, 56.dp)

/**
 * 播放器底栏：非内嵌时进度条在上，时间与选集、倍速、全屏在下。
 * 内嵌详情页只画紧凑的一行控件，贴底进度条由 [MobilePlayerControls] 单独常驻。
 *
 * 系统手势区的处理分两层：整栏让出 safeDrawing；进度条额外让出左右两侧的系统手势区，
 * 那里的横向拖动会被系统返回手势先拿走。按钮只响应点击，不受手势区影响，不必让。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerBottomBar(
    isLandscape: Boolean,
    isFullscreen: Boolean,
    thumbOnHoverOnly: Boolean,
    positionMillis: Long,
    /** 画面上拖动进度的目标处，不为 null 时进度条与时间停在这里，见 PlayerSeekBar 的 previewMillis。 */
    previewPositionMillis: Long?,
    /** 拖动时显示在进度条上方的当前帧；为 null 时仍只显示时间气泡。 */
    seekPreview: SeekPreviewFrame? = null,
    durationMillis: Long,
    bufferedPositionMillis: Long,
    playbackSpeed: Float?,
    /** 云视频可切换的清晰度；挂载与本地来源为空。 */
    qualityOptions: List<String> = emptyList(),
    currentQuality: String? = null,
    showEpisodes: Boolean,
    /** 上一集、下一集两个快捷键。窄窗口不给，换集走选集面板。 */
    showEpisodeSkip: Boolean,
    /** 窄窗口：选集只留图标，见下。 */
    compactWidth: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    isSpeedPopupOpen: Boolean,
    onSpeedPopupOpenChange: (Boolean) -> Unit,
    onSpeedChange: (Float) -> Unit,
    isQualityPopupOpen: Boolean = false,
    onQualityPopupOpenChange: (Boolean) -> Unit = {},
    onQualityChange: (String) -> Unit = {},
    onEpisodesClick: () -> Unit,
    /** 顺时针转 90 度；后端不能旋转时为 null，不给按钮。 */
    onRotate: (() -> Unit)?,
    /** VR 视角；后端不支持时为 null，整枚快捷按钮隐藏。 */
    vrMode: VrModeState? = null,
    /** 底栏一键开关 VR。 */
    onVrToggle: (() -> Unit)? = null,
    /** 打开「画面」面板；后端不支持时为 null。 */
    onPictureClick: (() -> Unit)? = null,
    /** 「画面」面板里是否有生效的效果，用于按钮高亮。 */
    videoEffectsEnabled: Boolean = false,
    /** 窄屏底栏的「更多」，见 [PlayerMoreMenu]。 */
    isMoreMenuOpen: Boolean = false,
    onMoreMenuOpenChange: (Boolean) -> Unit = {},
    onToggleFullscreen: () -> Unit,
    /** 独立窗口的面板尺寸由系统窗口管理器决定，不给全屏键。 */
    showFullscreenToggle: Boolean = true,
    /** 内嵌详情页把播放键放进紧凑底栏，避免和中央播放键重复占空间。 */
    isPlaying: Boolean = false,
    onPlayPause: () -> Unit = {},
    /** 内嵌详情页的顶栏只留返回与设置；音轨、统计放进「更多」。 */
    onTracksClick: (() -> Unit)? = null,
    onStatsClick: (() -> Unit)? = null,
    /** 内嵌在视频详情页时只让开左右系统手势区；底边不是屏幕底边，不能再垫导航栏高度。 */
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
    onScrubbingChange: (Boolean) -> Unit = {},
    /** 进度条本身的拖动目标，供外部生成帧预览；松手时为 null。 */
    onScrubPreview: (Long?) -> Unit = {},
    /** 当前音量，0 即静音；为 null 时不给音量键与滑块（移动端，或平台没有可调的音量）。 */
    volume: Float? = null,
    onVolumeChange: (Float) -> Unit = {},
    onToggleMute: () -> Unit = {},
    onVolumeDraggingChange: (Boolean) -> Unit = {},
) {
    var scrubPositionMillis by remember { mutableStateOf<Long?>(null) }
    val shownPosition = scrubPositionMillis ?: previewPositionMillis ?: positionMillis
    val compactRow = compactWidth || embedded
    val iconContainer = if (embedded) CompactPlayerIconButtonSize else null
    val iconSize = if (embedded) 20.dp else 24.dp
    val timeStyle = if (embedded) {
        MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    } else {
        TimeTextStyle()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(BottomScrim))
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    if (embedded) {
                        WindowInsetsSides.Horizontal
                    } else {
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                    },
                ),
            )
            .padding(
                start = if (embedded) 12.dp else 16.dp,
                end = if (embedded) 10.dp else 16.dp,
                top = if (embedded) 2.dp else 8.dp,
                bottom = if (embedded) EmbeddedSeekBarHeight else if (isLandscape) 8.dp else 12.dp,
            ),
    ) {
        if (!embedded) {
            PlayerSeekBar(
                positionMillis = positionMillis,
                previewMillis = previewPositionMillis,
                seekPreview = seekPreview,
                durationMillis = durationMillis,
                bufferedPositionMillis = bufferedPositionMillis,
                onSeek = onSeek,
                thumbOnHoverOnly = thumbOnHoverOnly,
                relativeTouchScrub = true,
                onScrub = { target ->
                    val wasScrubbing = scrubPositionMillis != null
                    scrubPositionMillis = target
                    onScrubPreview(target)
                    if (wasScrubbing != (target != null)) onScrubbingChange(target != null)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeGestures.only(WindowInsetsSides.Horizontal)),
            )
            Spacer(Modifier.height(4.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (embedded) {
                    PlayerIconButton(
                        icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        label = if (isPlaying) tr("暂停", "Pause", "一時停止", "일시 중지", "暫停") else tr("播放", "Play", "再生", "재생", "播放"),
                        onClick = onPlayPause,
                        containerSize = iconContainer,
                        iconSize = iconSize,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                // 换集在时间前面，照多数播放器底栏的排法。没有上一集或下一集时禁用而不是隐藏，时间不会左右跳
                if (showEpisodeSkip && !embedded) {
                    PlayerIconButton(icon = Icons.Filled.SkipPrevious, label = tr("上一集", "Previous episode", "前のエピソード", "이전 에피소드", "上一集"), onClick = onPrevious, enabled = hasPrevious)
                    PlayerIconButton(icon = Icons.Filled.SkipNext, label = tr("下一集", "Next episode", "次のエピソード", "다음 에피소드", "下一集"), onClick = onNext, enabled = hasNext)
                    Spacer(Modifier.width(8.dp))
                }
                // 照 YouTube 放在换集之后、时间之前，右边一组的位置不变。窄屏收进「更多」：
                // 静音键也要占一格，加了 VR 之后一行放不下
                if (volume != null && !compactRow) {
                    PlayerVolumeControl(
                        volume = volume,
                        onVolumeChange = onVolumeChange,
                        onToggleMute = onToggleMute,
                        onDraggingChange = onVolumeDraggingChange,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = formatTime(shownPosition),
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = " / ${formatTime(durationMillis)}",
                    style = timeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (compactRow) {
                // 窄屏只把最常用的两枚留在栏内，其余进「更多」：360dp 竖屏里时间、
                // 倍速、选集、VR、旋转、全屏同时排一行会把时间挤到换行
                // 画面效果是本次新增的主功能，常驻一格，不再只藏在「更多」里。
                if (onPictureClick != null) {
                    PlayerIconButton(
                        icon = Icons.Outlined.Palette,
                        label = tr("画面调整", "Picture effects", "画質調整", "화면 조정", "畫面調整"),
                        onClick = onPictureClick,
                        active = videoEffectsEnabled,
                        containerSize = iconContainer,
                        iconSize = iconSize,
                    )
                }
                if (qualityOptions.isNotEmpty() || playbackSpeed != null || showEpisodes ||
                    (vrMode != null && onVrToggle != null) || volume != null ||
                    onTracksClick != null || onStatsClick != null || onPictureClick != null
                ) {
                    Box {
                        PlayerIconButton(
                            icon = Icons.Filled.MoreVert,
                            label = tr("更多", "More", "その他", "더 보기", "更多"),
                            onClick = { onMoreMenuOpenChange(true) },
                            // VR 开着时入口藏进菜单，按开启态高亮，免得看不出正在生效
                            active = vrMode?.enabled == true,
                            containerSize = iconContainer,
                            iconSize = iconSize,
                        )
                        PlayerMoreMenu(
                            expanded = isMoreMenuOpen,
                            onDismiss = { onMoreMenuOpenChange(false) },
                            playbackSpeed = playbackSpeed,
                            onSpeedChange = onSpeedChange,
                            qualityOptions = qualityOptions,
                            currentQuality = currentQuality,
                            onQualityChange = onQualityChange,
                            showEpisodes = showEpisodes,
                            onEpisodesClick = onEpisodesClick,
                            vrMode = vrMode,
                            onVrToggle = onVrToggle,
                            onPictureClick = onPictureClick,
                            videoEffectsEnabled = videoEffectsEnabled,
                            volume = volume,
                            onToggleMute = onToggleMute,
                            onTracksClick = onTracksClick,
                            onStatsClick = onStatsClick,
                        )
                    }
                }
            } else {
                if (qualityOptions.isNotEmpty()) {
                    Box {
                        PlayerChipButton(
                            text = currentQuality.orEmpty().qualityLabel,
                            icon = Icons.Outlined.HighQuality,
                            onClick = { onQualityPopupOpenChange(!isQualityPopupOpen) },
                            modifier = Modifier.semantics {
                                contentDescription = tr("清晰度 ${currentQuality.orEmpty().qualityLabel}", "Quality ${currentQuality.orEmpty().qualityLabel}", "画質 ${currentQuality.orEmpty().qualityLabel}", "화질 ${currentQuality.orEmpty().qualityLabel}", "畫質 ${currentQuality.orEmpty().qualityLabel}")
                            },
                        )
                        if (isQualityPopupOpen) {
                            QualityPopup(
                                options = qualityOptions,
                                currentQuality = currentQuality,
                                onQualityChange = onQualityChange,
                                onDismiss = { onQualityPopupOpenChange(false) },
                            )
                        }
                    }
                }
                if (playbackSpeed != null) {
                    // 浮层锚在这个 Box 上，出现在按钮正上方
                    Box {
                        PlayerChipButton(
                            text = formatSpeed(playbackSpeed),
                            onClick = { onSpeedPopupOpenChange(!isSpeedPopupOpen) },
                            modifier = Modifier.semantics { contentDescription = tr("倍速 ${formatSpeed(playbackSpeed)}", "Speed ${formatSpeed(playbackSpeed)}", "再生速度 ${formatSpeed(playbackSpeed)}", "재생 속도 ${formatSpeed(playbackSpeed)}", "倍速 ${formatSpeed(playbackSpeed)}") },
                        )
                        if (isSpeedPopupOpen) {
                            SpeedPopup(
                                playbackSpeed = playbackSpeed,
                                onSpeedChange = onSpeedChange,
                                onDismiss = { onSpeedPopupOpenChange(false) },
                            )
                        }
                    }
                }
                if (showEpisodes) {
                    PlayerChipButton(text = tr("选集", "Playlist", "再生リスト", "재생 목록", "選集"), icon = Icons.Outlined.VideoLibrary, onClick = onEpisodesClick)
                }
                // VR 原先只藏在播放设置里；看 VR 片时这是最常用的开关，放到拇指够得到的底栏。
                // 开启后按钮高亮，再点一次退出，和底部「退出 VR」胶囊功能一致。
                if (vrMode != null && onVrToggle != null) {
                    PlayerIconButton(
                        icon = Icons.Filled.ViewInAr,
                        label = if (vrMode.enabled) tr("退出 VR", "Exit VR", "VR を終了", "VR 종료", "退出 VR") else tr("开启 VR 视角", "Turn on VR view", "VR ビューをオン", "VR 시점 켜기", "開啟 VR 視角"),
                        onClick = onVrToggle,
                        active = vrMode.enabled,
                    )
                }
                if (onPictureClick != null) {
                    PlayerIconButton(
                        icon = Icons.Outlined.Palette,
                        label = tr("画面调整", "Picture effects", "画質調整", "화면 조정", "畫面調整"),
                        onClick = onPictureClick,
                        active = videoEffectsEnabled,
                    )
                }
            }
            // 一次转 90 度，与 R 键相同。原先在播放设置里列四个角度，要转画面得先开面板，
            // 桌面上转了窗口还跟着对调，这一步该是顺手就点的
            if (onRotate != null && !embedded) {
                PlayerIconButton(icon = Icons.Filled.Rotate90DegreesCw, label = tr("顺时针旋转 90 度", "Rotate 90° clockwise", "右に90度回転", "시계 방향으로 90도 회전", "順時針旋轉 90 度"), onClick = onRotate)
            }
            if (showFullscreenToggle) {
                PlayerIconButton(
                    icon = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    label = if (isFullscreen) tr("退出全屏", "Exit fullscreen", "全画面を終了", "전체 화면 종료", "結束全螢幕") else tr("全屏", "Fullscreen", "全画面", "전체 화면", "全螢幕"),
                    onClick = onToggleFullscreen,
                    containerSize = iconContainer,
                    iconSize = iconSize,
                )
            }
        }
    }
}

/** 窄屏「更多」里的一项。 */
private class PlayerMoreAction(
    val icon: ImageVector,
    val label: String,
    val value: String? = null,
    val checked: Boolean = false,
    /** 倍速、清晰度要换到第二级，菜单保持打开。 */
    val keepMenuOpen: Boolean = false,
    val onClick: () -> Unit,
)

/** 菜单第二级里滑块那一行的宽度，够放下 0.5×–3.5× 又不超出菜单的最大宽度。 */
private val SpeedMenuWidth = 264.dp

/**
 * 窄屏底栏的「更多」：竖屏一行放不下的倍速、选集、VR 与静音都收在这里，栏内只留旋转与全屏。
 *
 * 倍速与清晰度有第二级：菜单里换成滑块或档位列表，不另叠一层 Popup——两层弹层同帧切换时
 * 焦点与外部点击的先后不好保证，还会闪一下。返回靠第一行的箭头，退出菜单靠点外面。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    playbackSpeed: Float?,
    onSpeedChange: (Float) -> Unit,
    qualityOptions: List<String>,
    currentQuality: String?,
    onQualityChange: (String) -> Unit,
    showEpisodes: Boolean,
    onEpisodesClick: () -> Unit,
    vrMode: VrModeState?,
    onVrToggle: (() -> Unit)?,
    onPictureClick: (() -> Unit)?,
    videoEffectsEnabled: Boolean,
    volume: Float?,
    onToggleMute: () -> Unit,
    onTracksClick: (() -> Unit)? = null,
    onStatsClick: (() -> Unit)? = null,
) {
    var showSpeed by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    // 收起时回到第一级：下次打开不该停在上次的滑块上
    LaunchedEffect(expanded) {
        if (!expanded) {
            showSpeed = false
            showQuality = false
        }
    }

    PikoDropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (showSpeed) {
            DropdownMenuItem(
                text = { Text(tr("倍速", "Speed", "再生速度", "재생 속도", "倍速")) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(20.dp)) },
                shape = menuItemShape(0, 1),
                onClick = { showSpeed = false },
            )
            Row(
                modifier = Modifier.width(SpeedMenuWidth).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatSpeed(playbackSpeed ?: 1f),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = tr("恢复 1x", "Reset to 1x", "1倍速に戻す", "1배속으로 복원", "還原為 1x")) { onSpeedChange(1f) }
                        .widthIn(min = 56.dp)
                        .padding(vertical = 12.dp),
                )
                Box(Modifier.weight(1f)) {
                    SpeedSlider(playbackSpeed ?: 1f, onSpeedChange)
                }
            }
        } else if (showQuality) {
            DropdownMenuItem(
                text = { Text(tr("清晰度", "Quality", "画質", "화질", "畫質")) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(20.dp)) },
                shape = menuItemShape(0, qualityOptions.size + 1),
                onClick = { showQuality = false },
            )
            qualityOptions.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option.qualityLabel) },
                    trailingIcon = if (option == currentQuality) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = tr("当前", "Current", "現在", "현재", "目前"),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        null
                    },
                    shape = menuItemShape(index + 1, qualityOptions.size + 1),
                    onClick = {
                        onQualityChange(option)
                        onDismiss()
                    },
                )
            }
        } else {
            val actions = buildList {
                if (qualityOptions.isNotEmpty()) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.HighQuality,
                            label = tr("清晰度", "Quality", "画質", "화질", "畫質"),
                            value = currentQuality.orEmpty().qualityLabel,
                            keepMenuOpen = true,
                            onClick = {
                                showSpeed = false
                                showQuality = true
                            },
                        ),
                    )
                }
                if (playbackSpeed != null) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.Speed,
                            label = tr("倍速", "Speed", "再生速度", "재생 속도", "倍速"),
                            value = formatSpeed(playbackSpeed),
                            keepMenuOpen = true,
                            onClick = {
                                showQuality = false
                                showSpeed = true
                            },
                        ),
                    )
                }
                if (showEpisodes) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.VideoLibrary,
                            label = tr("选集", "Playlist", "再生リスト", "재생 목록", "選集"),
                            onClick = onEpisodesClick,
                        ),
                    )
                }
                if (onTracksClick != null) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.Subtitles,
                            label = tr("音轨与字幕", "Audio and subtitles", "音声と字幕", "오디오 및 자막", "音軌與字幕"),
                            onClick = onTracksClick,
                        ),
                    )
                }
                if (onStatsClick != null) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.Info,
                            label = tr("详细信息", "Details", "詳細情報", "세부 정보", "詳細資訊"),
                            onClick = onStatsClick,
                        ),
                    )
                }
                if (vrMode != null && onVrToggle != null) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Filled.ViewInAr,
                            label = if (vrMode.enabled) {
                                tr("退出 VR", "Exit VR", "VR を終了", "VR 종료", "退出 VR")
                            } else {
                                tr("开启 VR 视角", "Turn on VR view", "VR ビューをオン", "VR 시점 켜기", "開啟 VR 視角")
                            },
                            checked = vrMode.enabled,
                            onClick = onVrToggle,
                        ),
                    )
                }
                if (onPictureClick != null) {
                    add(
                        PlayerMoreAction(
                            icon = Icons.Outlined.Palette,
                            label = tr("画面调整", "Picture effects", "画質調整", "화면 조정", "畫面調整"),
                            checked = videoEffectsEnabled,
                            onClick = onPictureClick,
                        ),
                    )
                }
                if (volume != null) {
                    val muted = volume <= 0f
                    add(
                        PlayerMoreAction(
                            icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            label = if (muted) tr("取消静音", "Unmute", "ミュートを解除", "음소거 해제", "取消靜音") else tr("静音", "Mute", "ミュート", "음소거", "靜音"),
                            onClick = onToggleMute,
                        ),
                    )
                }
            }
            actions.forEachIndexed { index, action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = { Icon(action.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = when {
                        action.value != null -> {
                            {
                                Text(
                                    text = action.value,
                                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        action.checked -> {
                            {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = tr("当前", "Current", "現在", "현재", "目前"),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        else -> null
                    },
                    shape = menuItemShape(index, actions.size),
                    onClick = {
                        if (!action.keepMenuOpen) onDismiss()
                        action.onClick()
                    },
                )
            }
        }
    }
}

/**
 * 桌面底栏的音量：静音键加一条常驻的横向滑块，键与滑块上的滚轮都调音量。
 *
 * 不学 YouTube 悬停才展开：桌面端也有触屏（Windows 的触摸与笔经 compose-windows-touch 接入），手指没有悬停，
 * 点键只会静音，滑块永远出不来；键盘 Tab 过去也要先展开。也不学 Windows 媒体播放器点键弹出浮层：
 * 那样点键就不能是静音。常驻滑块照 IINA、VLC，只占约 90dp，横屏底栏放得下。
 */
@Composable
private fun PlayerVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onDraggingChange: (Boolean) -> Unit,
) {
    val currentVolume by rememberUpdatedState(volume)
    val currentOnVolumeChange by rememberUpdatedState(onVolumeChange)
    val muted = volume <= 0f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // 底栏盖在手势层上面，画面上的滚轮调音量到不了这里，要自己接；消费掉，免得冒泡给别的滚动容器
        modifier = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val change = event.changes.firstOrNull() ?: continue
                    val dy = change.scrollDelta.y
                    if (dy == 0f) continue
                    val step = if (dy < 0f) VOLUME_KEY_STEP else -VOLUME_KEY_STEP
                    currentOnVolumeChange((currentVolume + step).coerceIn(0f, 1f))
                    change.consume()
                }
            }
        },
    ) {
        PlayerIconButton(
            icon = when {
                muted -> Icons.AutoMirrored.Filled.VolumeOff
                volume < VOLUME_LOW_THRESHOLD -> Icons.AutoMirrored.Filled.VolumeDown
                else -> Icons.AutoMirrored.Filled.VolumeUp
            },
            label = if (muted) tr("取消静音", "Unmute", "ミュートを解除", "음소거 해제", "取消靜音") else tr("静音", "Mute", "ミュート", "음소거", "靜音"),
            onClick = onToggleMute,
            shortcut = "M",
        )
        Spacer(Modifier.width(4.dp))
        PlayerVolumeSlider(volume = volume, onVolumeChange = onVolumeChange, onDraggingChange = onDraggingChange)
    }
}

/**
 * 音量滑块，外观同进度条（细轨道、靠近变粗），理由见 [PlayerSeekBar]。与进度条不同，拖动途中即时生效：
 * 改音量没有重开请求的代价，要边拖边听。悬停或拖动时在手柄上方显示百分比。
 *
 * 键盘：Tab 可停在这里；上下方向键由播放器根节点接住、调的就是这个音量，左右方向键照旧是进退，
 * 与进度条同样让上级的快捷键赢。
 */
@Composable
private fun PlayerVolumeSlider(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    val hoverInteraction = remember { MutableInteractionSource() }
    val hovered by hoverInteraction.collectIsHoveredAsState()
    val focusInteraction = remember { MutableInteractionSource() }
    val focused by focusInteraction.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    val inactive = scheme.onSurface.copy(alpha = INACTIVE_TRACK_ALPHA)
    val trackColors = SeekTrackColors(active = scheme.primary, inactive = inactive, buffered = inactive)
    val motion = MaterialTheme.motionScheme
    val engaged = dragging || hovered || focused
    val thickness by animateDpAsState(if (engaged) SeekTrackEngagedThickness else SeekTrackThickness, motion.fastSpatialSpec())
    val thumbRadius by animateDpAsState(if (dragging) SeekThumbDraggingRadius else SeekThumbRadius, motion.fastSpatialSpec())
    val focusRingColor = scheme.secondary
    val currentOnVolumeChange by rememberUpdatedState(onVolumeChange)
    val currentOnDraggingChange by rememberUpdatedState(onDraggingChange)
    val percent = (volume * 100).roundToInt()

    Box(
        Modifier
            .width(VolumeSliderWidth)
            .height(SeekTouchHeight)
            .handCursor()
            .hoverable(hoverInteraction)
            .pointerInput(Unit) {
                val inset = SeekThumbDraggingRadius.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    currentOnDraggingChange(true)
                    try {
                        currentOnVolumeChange(seekFractionAt(down.position.x, size.width.toFloat(), inset))
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            currentOnVolumeChange(seekFractionAt(change.position.x, size.width.toFloat(), inset))
                            change.consume()
                        }
                    } finally {
                        dragging = false
                        currentOnDraggingChange(false)
                    }
                }
            }
            .drawBehind {
                drawSeekTrack(
                    fraction = volume,
                    bufferedFraction = 0f,
                    colors = trackColors,
                    thickness = thickness.toPx(),
                    thumbRadius = thumbRadius.toPx(),
                    inset = SeekThumbDraggingRadius.toPx(),
                    focusRing = if (focused) focusRingColor else null,
                )
            }
            .focusable(interactionSource = focusInteraction)
            .semantics {
                contentDescription = tr("音量", "Volume", "音量", "볼륨", "音量")
                stateDescription = "$percent%"
                progressBarRangeInfo = ProgressBarRangeInfo(volume, 0f..1f)
                setProgress { target ->
                    currentOnVolumeChange(target.coerceIn(0f, 1f))
                    true
                }
            },
    ) {
        if (dragging || hovered) {
            val density = LocalDensity.current
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (dragging) scheme.primary else scheme.inverseSurface,
                contentColor = if (dragging) scheme.onPrimary else scheme.inverseOnSurface,
                // 零尺寸、贴在手柄正上方，可以宽出滑块：滑块只有九十来 dp，按它收边的话气泡对不上手柄
                modifier = Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(Constraints())
                    val inset = with(density) { SeekThumbDraggingRadius.toPx() }
                    val anchor = inset + volume * (constraints.maxWidth - 2 * inset)
                    val drop = with(density) { VolumeBubbleDrop.roundToPx() }
                    layout(0, 0) { placeable.place((anchor - placeable.width / 2f).roundToInt(), -placeable.height + drop) }
                },
            ) {
                Text(
                    // 悬停时顺带写出快捷键：音量能用方向键调，原先只有快捷键一览里写着
                    text = if (dragging) "$percent%" else tr("音量 $percent% (↑ / ↓)", "Volume $percent% (↑ / ↓)", "音量 $percent% (↑ / ↓)", "볼륨 $percent% (↑ / ↓)", "音量 $percent% (↑ / ↓)"),
                    style = TimeTextStyle(),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private val VolumeSliderWidth = 88.dp
// 气泡下沿压进滑块上沿的距离：滑块的布局高度是 48dp 的触控区、轨道在正中，贴着上沿放就离轨道太远，
// 往上又压住进度条。12dp 时气泡下沿离轨道 12dp，让得开拖动时放大的手柄
private val VolumeBubbleDrop = 12.dp
// 低于这个音量换成小喇叭图标
private const val VOLUME_LOW_THRESHOLD = 0.5f

/**
 * 清晰度浮层：贴在底栏的画质按钮上方，只列云视频服务端可见、已有直链的转码档。
 * 与官方一致，当前档带勾选；选中后立即换流并保留播放位置。
 */
@Composable
private fun QualityPopup(
    options: List<String>,
    currentQuality: String?,
    onQualityChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    PikoDropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        options.forEachIndexed { index, option ->
            DropdownMenuItem(
                text = { Text(option.qualityLabel) },
                trailingIcon = if (option == currentQuality) {
                    {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = tr("当前", "Current", "現在", "현재", "目前"),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    null
                },
                shape = menuItemShape(index, options.size),
                onClick = {
                    onQualityChange(option)
                    onDismiss()
                },
            )
        }
    }
}

/**
 * 倍速的浮动滑块：贴在「1x」按钮正上方，只有当前值与一条滑块，点数值回到 1x。
 * 不用面板：调倍速时要看着画面，横屏的侧边面板与竖屏的底部面板都会盖住一大块。常用预设在右上角的播放设置里。
 */
@Composable
private fun SpeedPopup(playbackSpeed: Float, onSpeedChange: (Float) -> Unit, onDismiss: () -> Unit) {
    val gap = with(LocalDensity.current) { SpeedPopupGap.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap) { AboveAnchorPositionProvider(gap) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.width(SpeedPopupWidth).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatSpeed(playbackSpeed),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = tr("恢复 1x", "Reset to 1x", "1倍速に戻す", "1배속으로 복원", "還原為 1x")) { onSpeedChange(1f) }
                        .widthIn(min = 56.dp)
                        .padding(vertical = 12.dp),
                )
                Box(Modifier.weight(1f)) {
                    SpeedSlider(playbackSpeed, onSpeedChange)
                }
            }
        }
    }
}

/** 浮层放在锚点正上方居中，靠窗口边时往里收，不超出窗口。 */
private class AboveAnchorPositionProvider(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxX)
        val y = (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

private val SpeedPopupWidth = 280.dp
private val SpeedPopupGap = 8.dp

/** 时间码用等宽数字：比例数字随秒数跳动，右侧按钮会跟着左右抖。 */
@Composable
private fun TimeTextStyle(): TextStyle =
    MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")

/**
 * 底栏的文字按钮。浮在视频上不能用无容器的 TextButton，改用 XS 高度的 tonal 按钮，
 * 与旁边的图标按钮同为半透明容器，按压时有形变。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerChipButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = playerContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = ButtonDefaults.ExtraSmallContentPadding,
        modifier = modifier.heightIn(min = ButtonDefaults.ExtraSmallContainerHeight).handCursor(),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.ExtraSmallIconSize))
            Spacer(Modifier.width(ButtonDefaults.ExtraSmallIconSpacing))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/**
 * 进度条：细轨道，靠近时变粗，未播放段与缓冲段用半透明的前景色，透出画面。
 *
 * 原先是 M3 的 XS 滑块（16dp 高的轨道、竖条手柄、不透明的 secondaryContainer 底色），
 * 压在画面上又粗又闷。细轨道不在 M3 滑块的规格里，是视频播放器的通行做法。已播放段不用波浪：
 * M3 的波浪是进度指示器表示「过程在进行」的外观，滑块没有这一项；克制版也试过，在画面上仍然显得多余。
 * [thumbOnHoverOnly] 时手柄平时隐藏、悬停才出现（鼠标）；触屏没有悬停，手柄一直显示，否则看不出能拖。
 * [edgeAligned] 让轨道贴住画面底边，[emphasized] 控制收起态的淡化与细线；圆点始终以轨道中心线为圆心。
 *
 * 不用 Material 的 Slider：换手柄与轨道的重载两端没有交集（Android 的 1.5.0-alpha28 与桌面的
 * 1.12.0-alpha03 各缺一半），手柄固定是 44dp 高的竖条，配不了细轨道。手势自己接：按下不立刻跳，
 * 拖动期间只预览目标，松手才 seek，网络流每次 seek 都要重开 range 请求，跟手 seek 会连续打断缓冲。
 * [relativeTouchScrub] 让触屏从按下处开始按位移进退，拖动距离与轨道上的进度移动一一对应；
 * 鼠标与轻点仍按绝对位置。
 * 读屏的进度与「设置进度」动作也自己补上。桌面上鼠标悬停在轨道上时，指针上方显示该处的时间。
 */
@Composable
internal fun PlayerSeekBar(
    positionMillis: Long,
    durationMillis: Long,
    bufferedPositionMillis: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    thumbOnHoverOnly: Boolean = false,
    onScrub: (Long?) -> Unit = {},
    // 在别处拖动进度（播放器画面上的横滑）时的目标处：手柄与时间气泡照拖动进度条本身的样子显示在这里
    previewMillis: Long? = null,
    /** 拖动或画面横滑时显示的当前帧；悬停仍只显示时间。 */
    seekPreview: SeekPreviewFrame? = null,
    /** 贴住画面底边画：轨道落在布局最下方，展开态的圆点允许向画面外轻微溢出。 */
    edgeAligned: Boolean = false,
    /** 控制层是否展开。收起时轨道更细、更淡，让进度让回画面。 */
    emphasized: Boolean = true,
    /**
     * 触屏按住轨道后横向拖动时，以按下时的进度为起点按位移进退，划过轨道的比例就是进度前进的比例。
     * 鼠标不受影响，照旧拖到哪跳到哪；轻点松手也仍跳到点下的位置。信息流的切片进度条保持绝对拖动。
     */
    relativeTouchScrub: Boolean = false,
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var hoverFraction by remember { mutableStateOf<Float?>(null) }
    // 松手到新位置回报之间有一段延迟，这段时间里滑块停在目标处，不回跳到旧位置
    var pendingSeekMillis by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(pendingSeekMillis, positionMillis) {
        val pending = pendingSeekMillis ?: return@LaunchedEffect
        if (abs(positionMillis - pending) < SEEK_SETTLE_TOLERANCE_MILLIS) {
            pendingSeekMillis = null
        } else {
            delay(SEEK_SETTLE_TIMEOUT_MILLIS)
            pendingSeekMillis = null
        }
    }

    val enabled = durationMillis > 0
    fun fractionOf(millis: Long): Float =
        if (enabled) (millis.toFloat() / durationMillis).coerceIn(0f, 1f) else 0f

    // 正在拖向的位置：拖进度条本身，或在画面上横滑
    val scrubFraction = dragFraction ?: previewMillis?.let(::fractionOf)
    val fraction = scrubFraction ?: fractionOf(pendingSeekMillis ?: positionMillis)
    val bufferedFraction = fractionOf(bufferedPositionMillis)
    val focusInteraction = remember { MutableInteractionSource() }
    val isFocused by focusInteraction.collectIsFocusedAsState()
    val isEngaged = scrubFraction != null || hoverFraction != null || isFocused
    val scheme = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val idle = edgeAligned && !emphasized && scrubFraction == null && hoverFraction == null && !isFocused
    val activeColor by animateColorAsState(
        if (emphasized) scheme.primary else scheme.onSurface.copy(alpha = IDLE_ACTIVE_TRACK_ALPHA),
        motion.fastEffectsSpec(),
        label = "seek-active-color",
    )
    val inactiveColor by animateColorAsState(
        scheme.onSurface.copy(alpha = if (emphasized) INACTIVE_TRACK_ALPHA else IDLE_INACTIVE_TRACK_ALPHA),
        motion.fastEffectsSpec(),
        label = "seek-inactive-color",
    )
    val bufferedColorValue by animateColorAsState(
        scheme.onSurface.copy(alpha = if (emphasized) BUFFERED_TRACK_ALPHA else IDLE_BUFFERED_TRACK_ALPHA),
        motion.fastEffectsSpec(),
        label = "seek-buffered-color",
    )
    val trackColors = SeekTrackColors(
        active = activeColor,
        inactive = inactiveColor,
        buffered = bufferedColorValue,
    )
    val restingThickness = if (idle) EdgeIdleTrackThickness else SeekTrackThickness
    val thickness by animateDpAsState(
        if (isEngaged) SeekTrackEngagedThickness else restingThickness,
        motion.fastSpatialSpec(),
    )
    val showThumb = !edgeAligned || emphasized || isEngaged
    val thumbRadius by animateDpAsState(
        when {
            !showThumb -> 0.dp
            scrubFraction != null -> SeekThumbDraggingRadius
            // 键盘停在进度条上时手柄要露出来，否则看不出焦点在这里、方向键会动它
            thumbOnHoverOnly && hoverFraction == null && !isFocused -> 0.dp
            else -> SeekThumbRadius
        },
        motion.fastSpatialSpec(),
    )
    val positionText = formatTime((fraction * durationMillis).toLong())
    val durationText = formatTime(durationMillis)
    val currentPositionMillis by rememberUpdatedState(positionMillis)
    val currentDurationMillis by rememberUpdatedState(durationMillis)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnScrub by rememberUpdatedState(onScrub)

    fun commitSeekMillis(millis: Long) {
        val clamped = millis.coerceIn(0L, currentDurationMillis.coerceAtLeast(0L))
        pendingSeekMillis = clamped
        currentOnSeek(clamped)
    }

    fun commitSeek(target: Float) = commitSeekMillis((target * currentDurationMillis).toLong())

    fun publishScrub(millis: Long) {
        val duration = currentDurationMillis.coerceAtLeast(0L)
        val clamped = millis.coerceIn(0L, duration)
        dragFraction = if (duration > 0L) clamped.toFloat() / duration else 0f
        currentOnScrub(clamped)
    }

    // 方向键一步 SEEK_STEP_MILLIS，与播放器其余地方的进退同一步长，每按一下即提交，相当于拖动后松手。
    // 连按时从上一步的目标接着算，位置回报还没跟上也不会原地打转
    fun stepBy(deltaMillis: Long): Boolean {
        if (!enabled) return false
        val base = pendingSeekMillis ?: currentPositionMillis
        commitSeek(fractionOf(base + deltaMillis))
        return true
    }

    val focusRingColor = scheme.secondary

    BoxWithConstraints(modifier = modifier.height(if (edgeAligned) EmbeddedSeekBarHeight else SeekBarHeight)) {
        Box(
            Modifier
                .fillMaxWidth()
                // 布局仍占 SeekBarHeight，接触摸的这一层撑到 48dp、上下各溢出一截，轨道画在正中不挪位置。
                // 不能指望 Compose 的最小触控区自动外扩：它只在别处都没接住时才生效，而进度条底下铺着整屏的手势层
                .requiredHeight(if (edgeAligned) EmbeddedSeekBarHeight else SeekTouchHeight)
                .handCursor(enabled)
                // 按下不立刻跳；拖动期间只预览目标，松手才真正 seek。触屏横滑按位移进退，见 relativeTouchScrub。
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    val inset = SeekThumbDraggingRadius.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val widthPx = size.width.toFloat()
                        val trackWidthPx = (widthPx - 2 * inset).coerceAtLeast(1f)
                        val relative = relativeTouchScrub && down.type != PointerType.Mouse
                        val baseMillis = (pendingSeekMillis ?: currentPositionMillis)
                            .coerceIn(0L, currentDurationMillis.coerceAtLeast(0L))
                        var moved = false
                        var lastTargetMillis = baseMillis
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val deltaX = change.position.x - down.position.x
                            if (!moved && abs(deltaX) > viewConfiguration.touchSlop) moved = true
                            if (moved) {
                                lastTargetMillis = if (relative) {
                                    relativeSeekTargetMillis(
                                        baseMillis = baseMillis,
                                        deltaX = deltaX,
                                        trackWidthPx = trackWidthPx,
                                        durationMillis = currentDurationMillis,
                                    )
                                } else {
                                    (seekFractionAt(change.position.x, widthPx, inset) * currentDurationMillis).toLong()
                                }
                                publishScrub(lastTargetMillis)
                            }
                            change.consume()
                        }
                        // 没越过触摸阈值的轻点仍跳到点下的位置；越过阈值后提交横滑得到的目标
                        if (moved) {
                            commitSeekMillis(lastTargetMillis)
                        } else {
                            commitSeekMillis((seekFractionAt(down.position.x, widthPx, inset) * currentDurationMillis).toLong())
                        }
                        dragFraction = null
                        currentOnScrub(null)
                    }
                }
                // 只有鼠标会悬停；触屏的移动都是拖动，交给上面处理
                .pointerInput(enabled) {
                    val inset = SeekThumbDraggingRadius.toPx()
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            hoverFraction = when {
                                !enabled || change.type != PointerType.Mouse || event.type == PointerEventType.Exit -> null
                                else -> seekFractionAt(change.position.x, size.width.toFloat(), inset)
                            }
                        }
                    }
                }
                .drawBehind {
                    drawSeekTrack(
                        fraction = fraction,
                        bufferedFraction = bufferedFraction,
                        colors = trackColors,
                        thickness = thickness.toPx(),
                        thumbRadius = thumbRadius.toPx(),
                        inset = SeekThumbDraggingRadius.toPx(),
                        focusRing = if (isFocused) focusRingColor else null,
                        bottomAligned = edgeAligned,
                    )
                }
                // M3 滑块的键盘约定：Tab 停到手柄上，方向键调值。在播放器与信息流里，上级根节点的
                // onPreviewKeyEvent 先接住左右方向键（同为 SEEK_STEP_MILLIS 一步，另有按住快进），这里收不到；
                // 让上级赢，是因为那边的进退有读数反馈与按住加速，焦点停在进度条上时行为也不变。
                // 这里的处理留给没有上级快捷键的场合
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionRight -> stepBy(SEEK_STEP_MILLIS)
                        Key.DirectionLeft -> stepBy(-SEEK_STEP_MILLIS)
                        else -> false
                    }
                }
                .focusable(enabled, focusInteraction)
                .semantics {
                    contentDescription = tr("播放进度", "Playback progress", "再生位置", "재생 위치", "播放進度")
                    stateDescription = "$positionText / $durationText"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    if (enabled) {
                        setProgress { target ->
                            commitSeek(target.coerceIn(0f, 1f))
                            true
                        }
                    }
                },
        )

        // 拖动或悬停时的时间气泡，贴在该处正上方；零尺寸布局，不挤占进度条的高度
        (scrubFraction ?: hoverFraction)?.let { shown ->
            val density = LocalDensity.current
            val inset = with(density) { SeekThumbDraggingRadius.toPx() }
            val trackWidthPx = constraints.maxWidth - 2 * inset
            val anchorPx = inset + shown * trackWidthPx
            val dragging = scrubFraction != null
            val timeText = formatTime((shown * durationMillis).toLong())
            val preview = seekPreview?.takeIf { dragging }
            if (preview != null) {
                SeekPreviewBubble(
                    frame = preview,
                    timeText = timeText,
                    anchorPx = anchorPx,
                    barWidthPx = constraints.maxWidth,
                    gapPx = with(density) { 6.dp.roundToPx() },
                    liftPx = with(density) { if (edgeAligned) 56.dp.roundToPx() else 0 },
                    compact = edgeAligned,
                )
            } else {
                val gapPx = with(density) { 2.dp.roundToPx() }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    // 拖动时是要跳过去的位置，用主题色强调；悬停只是看看，用中性的反色
                    color = if (dragging) scheme.primary else scheme.inverseSurface,
                    contentColor = if (dragging) scheme.onPrimary else scheme.inverseOnSurface,
                    modifier = Modifier.layout { measurable, constraints ->
                        // 进度条本身只有 14dp 高；气泡要按完整文字高度测量，否则文字会被压扁裁掉。
                        val placeable = measurable.measure(
                            constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity),
                        )
                        val maxX = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
                        val x = (anchorPx - placeable.width / 2f).roundToInt().coerceIn(0, maxX)
                        layout(0, 0) { placeable.place(x, -placeable.height - gapPx) }
                    },
                ) {
                    Text(
                        text = timeText,
                        style = TimeTextStyle(),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * 拖动时贴在进度条上方的预览卡。时间压在画面左下角，不再另起一枚气泡，
 * 既保留读数又少占一截高度。两边按进度条宽度钳制，拖到尽头也不会探出画面。
 */
@Composable
private fun SeekPreviewBubble(
    frame: SeekPreviewFrame,
    timeText: String,
    anchorPx: Float,
    barWidthPx: Int,
    gapPx: Int,
    liftPx: Int,
    compact: Boolean,
) {
    val aspect = frame.aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.45f, 2.6f) ?: (16f / 9f)
    val maxWidth = if (compact) 132f else 176f
    val maxHeight = if (compact) 74f else 112f
    val cardWidth = if (aspect >= maxWidth / maxHeight) maxWidth else maxHeight * aspect
    val cardHeight = cardWidth / aspect
    val shape = RoundedCornerShape(10.dp)
    Surface(
        shape = shape,
        color = Color.Black,
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
        shadowElevation = 8.dp,
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(
                constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity),
            )
            val maxX = (barWidthPx - placeable.width).coerceAtLeast(0)
            val x = (anchorPx - placeable.width / 2f).roundToInt().coerceIn(0, maxX)
            layout(0, 0) { placeable.place(x, -placeable.height - gapPx - liftPx) }
        },
    ) {
        Box(Modifier.width(cardWidth.dp).height(cardHeight.dp)) {
            Image(
                bitmap = frame.image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.94f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

/** 指针横坐标对应的进度。两端各让出手柄放大后的半径，拖到头时手柄不出界。 */
private fun seekFractionAt(x: Float, width: Float, inset: Float): Float =
    ((x - inset) / (width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)

/** 触屏在进度条上横滑的落点：从按下时的进度起算，手指划过轨道的比例就是进度前进的比例。 */
internal fun relativeSeekTargetMillis(
    baseMillis: Long,
    deltaX: Float,
    trackWidthPx: Float,
    durationMillis: Long,
): Long {
    val duration = durationMillis.coerceAtLeast(0L)
    val deltaMillis = (deltaX / trackWidthPx.coerceAtLeast(1f) * duration.toFloat()).toLong()
    return (baseMillis + deltaMillis).coerceIn(0L, duration)
}

private class SeekTrackColors(val active: Color, val inactive: Color, val buffered: Color)

/**
 * 轨道从左到右：已播放段、手柄、缓冲段、未播放段。[inset] 是两端给手柄留的边，
 * 与 [seekFractionAt] 的换算一致，手柄画在哪、点下去就是哪。
 */
private fun DrawScope.drawSeekTrack(
    fraction: Float,
    bufferedFraction: Float,
    colors: SeekTrackColors,
    thickness: Float,
    thumbRadius: Float,
    inset: Float,
    focusRing: Color?,
    bottomAligned: Boolean = false,
) {
    // 贴底时轨道下沿压住画面底边；手柄以轨道为圆心，下半圆允许溢出画面。
    val centerY = if (bottomAligned) size.height - thickness / 2 else size.height / 2
    val start = inset
    val end = size.width - inset
    val thumbX = start + (end - start) * fraction
    val bufferedX = start + (end - start) * bufferedFraction

    drawLine(colors.inactive, Offset(thumbX, centerY), Offset(end, centerY), thickness, StrokeCap.Round)
    if (bufferedX > thumbX) {
        drawLine(colors.buffered, Offset(thumbX, centerY), Offset(bufferedX, centerY), thickness, StrokeCap.Round)
    }

    if (thumbX > start) {
        drawLine(colors.active, Offset(start, centerY), Offset(thumbX, centerY), thickness, StrokeCap.Round)
    }
    if (thumbRadius > 0f) drawCircle(colors.active, thumbRadius, Offset(thumbX, centerY))
    // 键盘焦点照 M3 画在手柄外面一圈，隔开一道缝，不与手柄连成一块
    if (focusRing != null) {
        val ringWidth = SeekFocusRingWidth.toPx()
        val ringRadius = thumbRadius + SeekFocusRingGap.toPx() + ringWidth / 2
        drawCircle(focusRing, ringRadius, Offset(thumbX, centerY), style = Stroke(ringWidth))
    }
}

/** 浮在视频上的控件容器色。半透明：既保证图标对比度，又不整块挡住画面。 */
@Composable
internal fun playerContainerColor(): Color =
    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = CONTAINER_ALPHA)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun playerIconButtonColors(active: Boolean = false): IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(
    containerColor = if (active) MaterialTheme.colorScheme.primary else playerContainerColor(),
    contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    disabledContainerColor = playerContainerColor().copy(alpha = CONTAINER_ALPHA / 2),
    disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA),
)

/**
 * 带长按提示与半透明容器的图标按钮。
 *
 * 控件栏全是纯图标按钮，提示是这类按钮在触屏上唯一的文字说明；
 * 触控目标由 IconButton 自带的最小交互尺寸保证不低于 48dp。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 开关类按钮的开启态：换成填充色，屏幕上能一眼看出 VR 正在生效。 */
    active: Boolean = false,
    containerSize: DpSize? = null,
    iconSize: Dp = 24.dp,
    shapes: IconButtonShapes = IconButtonDefaults.shapes(),
    tooltipBelow: Boolean = false,
    // 只写进提示，不进 contentDescription，与 TooltipIconButton 相同
    shortcut: String? = null,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            if (tooltipBelow) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(if (shortcut != null) "$label ($shortcut)" else label) } },
        state = rememberTooltipState(),
        modifier = modifier,
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            shapes = shapes,
            colors = playerIconButtonColors(active),
            enabled = enabled,
            modifier = (if (containerSize != null) Modifier.size(containerSize) else Modifier).handCursor(enabled),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * 玻璃底图标按钮：与中央播放键同一套半透明深色底与细白边。
 *
 * 浮在 VR 画面上时只占一个小圆，尽量少挡画面；提示与读屏标签仍由按钮自己给出。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerGlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerSize: Dp = 48.dp,
    iconSize: Dp = 22.dp,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        modifier = modifier,
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = GLASS_SCRIM,
            contentColor = Color.White,
            border = GLASS_BORDER,
            modifier = Modifier
                .size(containerSize)
                .handCursor(),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
}

/**
 * 鼠标悬停在可点的控件上时换成手型。Compose 的按钮默认不换，浮在画面上的半透明按钮
 * 与画面本身难以分辨，指针变化是鼠标用户判断「这里能点」的依据。触屏上没有影响。
 */
internal fun Modifier.handCursor(enabled: Boolean = true): Modifier =
    if (enabled) pointerHoverIcon(PointerIcon.Hand) else this

private val TopScrim = listOf(
    Color.Black.copy(alpha = 0.7f),
    Color.Black.copy(alpha = 0.3f),
    Color.Transparent,
)
private val BottomScrim = listOf(
    Color.Transparent,
    Color.Black.copy(alpha = 0.45f),
    Color.Black.copy(alpha = 0.8f),
)

/** 拖动进度时显示在进度条上方的帧预览。画面比例取实际视频，加载中先留空由调用方沿用上一帧。 */
@Immutable
data class SeekPreviewFrame(
    val image: ImageBitmap,
    val aspectRatio: Float = 16f / 9f,
)

// 进度条的布局高度与轨道几何。布局高度决定它在底栏里占多少地方，ClipChrome 按它把细线挪到底边，
// 不随触控区改；触控区另取 48dp 的最小触控尺寸，细轨道要能点中
private val SeekBarHeight = 32.dp
private val SeekTouchHeight = 48.dp
internal val EmbeddedSeekBarHeight = 14.dp
private val CompactPlayerIconButtonSize = DpSize(32.dp, 32.dp)
private val SeekFocusRingWidth = 3.dp
private val SeekFocusRingGap = 2.dp
private val SeekTrackThickness = 4.dp
private val SeekTrackEngagedThickness = 8.dp
private val EdgeIdleTrackThickness = 2.dp
private val SeekThumbRadius = 6.dp
private val SeekThumbDraggingRadius = 9.dp
private const val INACTIVE_TRACK_ALPHA = 0.28f
private const val BUFFERED_TRACK_ALPHA = 0.55f
private const val IDLE_ACTIVE_TRACK_ALPHA = 0.42f
private const val IDLE_INACTIVE_TRACK_ALPHA = 0.14f
private const val IDLE_BUFFERED_TRACK_ALPHA = 0.24f

private const val CONTAINER_ALPHA = 0.72f
private const val LOADING_INDICATOR_FRACTION = 0.58f

// 中央按钮的玻璃底：深色半透明，加一道很淡的白边把边界勾出来，亮画面上也看得清
private val GLASS_SCRIM = Color.Black.copy(alpha = 0.34f)
private val GLASS_BORDER = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
private const val DISABLED_CONTENT_ALPHA = 0.38f
private const val SEEK_SETTLE_TOLERANCE_MILLIS = 1_500L
private const val SEEK_SETTLE_TIMEOUT_MILLIS = 1_500L

// 公开给 app 模块里的控件测试用。播放器里的实际值来自设置，这是信息流与测试用的默认值
const val SEEK_STEP_MILLIS = PlayerGestureDefaults.SEEK_STEP_SECONDS * 1000L
internal const val MIN_SPEED = 0.5f
internal const val MAX_SPEED = 3.5f
const val LONG_PRESS_BOOST_SPEED = PlayerGestureDefaults.BOOST_SPEED

internal fun formatSpeed(speed: Float): String = formatSpeedPreset(speed) + "x"

// 播放键上的读数用乘号：字号大，字母 x 与数字挤在一起像是一个词
internal fun formatSpeedMultiplier(speed: Float): String = formatSpeedPreset(speed) + "×"

// 按两位小数取整后去掉末尾的 0：1.00 显示为 1，1.50 显示为 1.5
internal fun formatSpeedPreset(speed: Float): String =
    BigDecimal(speed.toDouble()).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

internal fun formatTime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
