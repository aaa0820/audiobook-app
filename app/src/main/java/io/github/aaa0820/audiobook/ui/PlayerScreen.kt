package io.github.aaa0820.audiobook.ui
// 经典 / 简洁两套播放页

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.PlayerStyle
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.stripChapterBookPrefix
import io.github.aaa0820.audiobook.player.AudioFxPresets
import kotlinx.coroutines.delay

private enum class Panel { None, Chapters, Sleep, Speed, Skip, AudioFx, Quality, More }

/** 播放页前景色：纯白主题白底深字，其余主题封面取色深底白字（2026-12-28 用户「播放界面也白色」） */
private fun playerFg(alpha: Float = 1f): Color =
    (if (Palette.isPureWhite) Palette.Text else Color.White).copy(alpha = alpha)

/** 播放页强调色：纯白底用深灰保对比，深底用浅灰 */
private fun playerAccent(): Color =
    if (Palette.isPureWhite) Palette.AccentText else Palette.AccentLight

/**
 * 简洁页控键图标（2026-12-26 照原图放大图量：播放三角 26×26dp 圆角宽三角、
 * 上下集 19.2×19.2dp 圆角竖线+三角；Material 图标字形尖且留白多，故自绘满框字形）。
 * 底部图标同原图细线圆角风格（线宽约 1.8/24）。
 */
private fun simpleIcon(
    name: String,
    stroke: Boolean = false,
    block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    if (stroke) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    } else {
        path(fill = SolidColor(Color.Black), pathBuilder = block)
    }
}.build()

/** 圆角宽三角：宽高比约 1:1（原图 88×88px），三顶点圆角 */
private val SimplePlayIcon = simpleIcon("SimplePlay") {
    moveTo(5.2f, 3.4f)
    quadTo(3.2f, 2.2f, 3.2f, 4.6f)
    lineTo(3.2f, 19.4f)
    quadTo(3.2f, 21.8f, 5.2f, 20.6f)
    lineTo(19.6f, 13.9f)
    quadTo(21.6f, 12f, 19.6f, 10.1f)
    lineTo(5.2f, 3.4f)
    close()
}

/** 暂停：两根细圆角竖条（2026-12-26 真机粗黑块被指出，照原图风格收细） */
private val SimplePauseIcon = simpleIcon("SimplePause") {
    moveTo(6.4f, 4.4f); horizontalLineTo(7.6f)
    quadTo(8.8f, 4.4f, 8.8f, 5.6f); verticalLineTo(18.4f)
    quadTo(8.8f, 19.6f, 7.6f, 19.6f); horizontalLineTo(6.4f)
    quadTo(5.2f, 19.6f, 5.2f, 18.4f); verticalLineTo(5.6f)
    quadTo(5.2f, 4.4f, 6.4f, 4.4f); close()
    moveTo(16.4f, 4.4f); horizontalLineTo(17.6f)
    quadTo(18.8f, 4.4f, 18.8f, 5.6f); verticalLineTo(18.4f)
    quadTo(18.8f, 19.6f, 17.6f, 19.6f); horizontalLineTo(16.4f)
    quadTo(15.2f, 19.6f, 15.2f, 18.4f); verticalLineTo(5.6f)
    quadTo(15.2f, 4.4f, 16.4f, 4.4f); close()
}

/** 上一集：圆角竖线（宽约总宽 1/6）+ 左指圆角三角 */
private val SimpleSkipPrevIcon = simpleIcon("SimpleSkipPrev") {
    moveTo(2.2f, 3.2f)
    quadTo(2.2f, 1.8f, 3.6f, 1.8f)
    horizontalLineTo(4.4f)
    quadTo(5.8f, 1.8f, 5.8f, 3.2f)
    verticalLineTo(20.8f)
    quadTo(5.8f, 22.2f, 4.4f, 22.2f)
    horizontalLineTo(3.6f)
    quadTo(2.2f, 22.2f, 2.2f, 20.8f)
    close()
    moveTo(20.6f, 4.6f)
    quadTo(22f, 3.8f, 22f, 5.4f)
    verticalLineTo(18.6f)
    quadTo(22f, 20.2f, 20.6f, 19.4f)
    lineTo(9.8f, 13.6f)
    quadTo(8.4f, 12f, 9.8f, 10.4f)
    close()
}

/** 下一集：右指圆角三角 + 圆角竖线（上一集镜像） */
private val SimpleSkipNextIcon = simpleIcon("SimpleSkipNext") {
    moveTo(18.2f, 3.2f)
    quadTo(18.2f, 1.8f, 19.6f, 1.8f)
    horizontalLineTo(20.4f)
    quadTo(21.8f, 1.8f, 21.8f, 3.2f)
    verticalLineTo(20.8f)
    quadTo(21.8f, 22.2f, 20.4f, 22.2f)
    horizontalLineTo(19.6f)
    quadTo(18.2f, 22.2f, 18.2f, 20.8f)
    close()
    moveTo(3.4f, 4.6f)
    quadTo(2f, 3.8f, 2f, 5.4f)
    verticalLineTo(18.6f)
    quadTo(2f, 20.2f, 3.4f, 19.4f)
    lineTo(14.2f, 13.6f)
    quadTo(15.6f, 12f, 14.2f, 10.4f)
    close()
}

/** 定时：细线圆钟 + 指针（照原图秒表式） */
private val SimpleTimerIcon = simpleIcon("SimpleTimer", stroke = true) {
    moveTo(9.5f, 2.6f); horizontalLineTo(14.5f)
    moveTo(12f, 2.6f); verticalLineTo(5.2f)
    moveTo(19.8f, 13.4f)
    arcTo(7.8f, 7.8f, 0f, true, true, 4.2f, 13.4f)
    arcTo(7.8f, 7.8f, 0f, true, true, 19.8f, 13.4f)
    moveTo(12f, 9.6f); verticalLineTo(13.4f); lineTo(14.8f, 14.8f)
}

/** 倍速：细线波形竖条（照原图波形图标，圆头） */
private val SimpleSpeedIcon = simpleIcon("SimpleSpeed", stroke = true) {
    moveTo(3.5f, 10f); verticalLineTo(14f)
    moveTo(7.5f, 7f); verticalLineTo(17f)
    moveTo(11.5f, 4.5f); verticalLineTo(19.5f)
    moveTo(15.5f, 8f); verticalLineTo(16f)
    moveTo(19.5f, 10.5f); verticalLineTo(13.5f)
}

/** 目录：圆点 + 细线（照原图列表图标） */
private val SimpleListIcon = simpleIcon("SimpleList", stroke = true) {
    moveTo(3.8f, 6f); horizontalLineTo(4.2f)
    moveTo(9f, 6f); horizontalLineTo(20.5f)
    moveTo(3.8f, 12f); horizontalLineTo(4.2f)
    moveTo(9f, 12f); horizontalLineTo(20.5f)
    moveTo(3.8f, 18f); horizontalLineTo(4.2f)
    moveTo(9f, 18f); horizontalLineTo(20.5f)
}

/** 跳过头尾：细线双三角（同原图细线风格） */
private val SimpleSkipIntroIcon = simpleIcon("SimpleSkipIntro", stroke = true) {
    moveTo(3.5f, 5f); lineTo(11f, 12f); lineTo(3.5f, 19f); close()
    moveTo(12.5f, 5f); lineTo(20f, 12f); lineTo(12.5f, 19f); close()
}

/** 音效：细线均衡器竖条+圆点（同原图细线风格） */
private val SimpleFxIcon = simpleIcon("SimpleFx", stroke = true) {
    moveTo(5f, 4f); verticalLineTo(20f)
    moveTo(12f, 4f); verticalLineTo(20f)
    moveTo(19f, 4f); verticalLineTo(20f)
    moveTo(3.4f, 9f); horizontalLineTo(6.6f)
    moveTo(10.4f, 15f); horizontalLineTo(13.6f)
    moveTo(17.4f, 7f); horizontalLineTo(20.6f)
}

/** 更多：三圆点（照原图底部最右） */
private val SimpleMoreIcon = simpleIcon("SimpleMore", stroke = true) {
    moveTo(4.6f, 12f); horizontalLineTo(5f)
    moveTo(11.8f, 12f); horizontalLineTo(12.2f)
    moveTo(19f, 12f); horizontalLineTo(19.4f)
}

/**
 * 播放器页（用户 2026-12-24 两张喜马拉雅沉浸参考图量着做）：
 * 上半封面大图约屏高 45%（1080 大图），下沿渐变融入封面取色深底；
 * 下半依次书名大字、章节名、
 * 功能行五入口带小字、进度条整行、
 * 主控目录/上一集/大圆播放/下一集/定时。无弹幕/评论/在听/畅听条/商业卡。
 * 播完默认顺序连播，无连播模式入口。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, padding: PaddingValues) {
    val book = vm.currentBook
    if (book == null) {
        Box(
            Modifier.fillMaxSize().background(Palette.Bg).padding(padding),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("还没开始听", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "去首页挑一本开始听吧",
                    color = Palette.Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(16.dp))
                // 空状态明确返回按钮（旧版只有一行可点小字，看不出能点）
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Palette.Primary)
                        .clickable { vm.goBack() }
                        .padding(horizontal = 28.dp, vertical = 11.dp),
                ) {
                    Text(
                        "返回", color = Palette.OnPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        return
    }
    val chapter = vm.currentChapter
    // 下一集放行按已知总集数：旧目录/部分前缀末尾不灰死（2026-12-28 连播停集尾）
    val hasNextChapter = vm.hasNextChapter()
    // 封面增强（借封面/超分）：进播放页后台跑，先显原图，好了覆盖层换上
    LaunchedEffect(book.coverKey) { vm.ensureCoverEnhanced(book) }
    val enhancedCover = vm.enhancedCover?.takeIf { it.bookId == book.coverKey }
    var panel by remember { mutableStateOf(Panel.None) }
    // 选集区间（2026-12-28 与详情页同步）：目录弹层内切换区间网格，
    // 点段记 pending，列表滚到该段首集；关弹层重置回目录
    var showChapterRange by remember(book.id) { mutableStateOf(false) }
    var pendingChapterRange by remember(book.id) { mutableStateOf<EpisodeRange?>(null) }
    // 打开目录时章节还没回来（恢复断点/认领服务媒体）：用户主动打开，
    // 付费源也允许补拉一次，不再只剩标题一片空白
    LaunchedEffect(panel) {
        if (panel == Panel.Chapters) vm.ensurePlayerChapters(allowPaidFetch = true)
        if (panel == Panel.None) showChapterRange = false
    }
    val sheetState = rememberModalBottomSheetState()
    // 封面动态取色同源派生（用户 2026-12-24 定）：背景压深 0.55；
    // 全部弹层（章节/倍速/定时）底压深 0.38 与背景分层，
    // 开关/选中态/当前集高亮用主色压深 0.18 后提亮 0.28 的同色；
    // 都从已动画的主色算，换书平滑过渡，底色够深保白字对比，不用固定白底蓝开关。
    val coverColors = rememberCoverColors(book)
    val baseColor = coverColors.first()
    // 纯白主题：播放页白底、弹层白底，动态取色关闭，只留深灰强调（2026-12-28）
    val pureWhite = Palette.isPureWhite
    val bgColor = if (pureWhite) Color.White else darkenForContrast(baseColor, 0.55f)
    val sheetColor = if (pureWhite) Color.White else darkenForContrast(baseColor, 0.38f)
    val sheetAccent = if (pureWhite) playerAccent() else lighten(darkenForContrast(baseColor, 0.18f), 0.28f)
    // 简洁页目录跟随封面（2026-12-26 用户图深红底）：目录弹层专用压深低饱和取色，
    // 当前集卡片同色系略亮；只简洁页目录跟随，经典页目录与其余弹层原样不动
    val simpleStyle = vm.settings.playerStyle == PlayerStyle.Simple
    val directoryColor = if (pureWhite) Color.White else dynamicDirectoryColor(baseColor)
    val directoryCardColor = if (pureWhite) Palette.Surface2 else dynamicDirectoryCardColor(directoryColor)

    BoxWithConstraints(Modifier.fillMaxSize().background(bgColor)) {
        // 高度分档（横屏约 360dp/小屏）：经典页封面占比、字号、
        // 间距、控键按档缩小保持一屏，正常档与原参考图一致
        val heightTier = playerHeightTier(maxHeight.value)
        // 封面占比按「总高减下半预留」算：正常档 800dp 高时
        // 正好 0.50 与参考图一致，矮一点先收封面保控件一屏
        val classicCoverFraction = when (heightTier) {
            2 -> ((maxHeight.value - 260f) / maxHeight.value)
                .coerceIn(0.20f, 0.30f)
            1 -> ((maxHeight.value - 330f) / maxHeight.value)
                .coerceIn(0.30f, 0.44f)
            else -> minOf(
                0.50f,
                ((maxHeight.value - 385f) / maxHeight.value)
                    .coerceAtLeast(0.40f),
            )
        }
        val classicTitleSp = when (heightTier) { 2 -> 20; 1 -> 24; else -> 28 }
        val classicTitleLineSp = when (heightTier) { 2 -> 24; 1 -> 30; else -> 36 }
        val classicChapterSp = when (heightTier) { 2 -> 14; 1 -> 15; else -> 17 }
        val classicCoverTitleSp = when (heightTier) { 2 -> 22; 1 -> 28; else -> 36 }
        // 第二套「简洁」播放页（2026-12-26 参考图）：只换布局，状态/弹层/功能全共用；
        // 经典为默认，设置-外观-播放页样式切换
        if (simpleStyle) {
            SimplePlayerContent(
                vm = vm, book = book, chapter = chapter, hasNextChapter = hasNextChapter,
                baseColor = baseColor, coverColors = coverColors, onPanel = { panel = it },
            )
        } else Column(Modifier.fillMaxSize()) {
            // 上半：封面全宽贴边约屏高 50%（照参考图量），下沿渐变融入取色深底。
            // 不再有低清内缩卡分支（2026-12-24 真机 v1.0.51 仍内缩的根因）：
            // AsyncImage 默认按约束取图、且与列表小图同 URL 时命中小图缓存，
            // drawable.intrinsicWidth<360 误触发模糊底+圆角卡；源图再小也全宽 Crop，
            // 并显式 ImageRequest size(1080) 绕开小图缓存、强制大图解码。
            // 点封面回当前书详情（同点书名），播放不中断，返回回播放页
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(classicCoverFraction)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { vm.openPlayerBookDetail() },
            ) {
                // 封面首帧不闪字：底层用迷你/详情同款原图请求（已缓存，首帧即图），
                // 上层升大图好了再淡入盖上；书名占位只在无封面/两层都失败时出现。
                // 原先只有升大图一层+书名垫底，大图未缓存时先出字后出图。
                var coverFailed by remember(book.coverUrl) { mutableStateOf(book.coverUrl == null) }
                if (coverFailed) {
                    Box(
                        Modifier.fillMaxSize().padding(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            cleanBookTitle(book.title), color = playerFg(0.9f),
                            fontSize = classicCoverTitleSp.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = (classicCoverTitleSp + 10).sp,
                        )
                    }
                }
                if (book.coverUrl != null) {
                    val context = LocalContext.current
                    var baseFailed by remember(book.coverUrl) { mutableStateOf(false) }
                    var coverAttempt by remember(book.coverUrl) { mutableIntStateOf(0) }
                    // 底层原图：与 Cover() 同 URL 同请求头，命中迷你胶囊/详情的内存缓存
                    if (!baseFailed) {
                        AsyncImage(
                            model = remember(book.coverUrl) {
                                coverRequest(context, book, book.coverUrl, 0)
                            },
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            // 默认 Low 双线性拉小图发糊；Medium 采样更锐（零缓存影响）
                            filterQuality = FilterQuality.Medium,
                            modifier = Modifier.fillMaxSize(),
                            onError = { baseFailed = true },
                        )
                    }
                    // 上层大图：第 1 次升大图；失败回退原图绕缓存（升尺寸后部分图床 404）
                    val coverModel = remember(book.coverUrl, coverAttempt) {
                        if (coverAttempt == 0) {
                            coverRequest(context, book, upgradeCoverUrl(book.coverUrl), 0, sizePx = 1080, sharpen = true)
                                .newBuilder().crossfade(200).build()
                        } else {
                            // 回退原图多为小图，同样锐化（大图在 Transformation 内自动跳过）
                            coverRequest(context, book, book.coverUrl, coverAttempt, sharpen = true)
                        }
                    }
                    androidx.compose.runtime.key(coverAttempt) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Medium,
                            modifier = Modifier.fillMaxSize(),
                            onError = {
                                if (coverAttempt < 2) coverAttempt++
                                else if (baseFailed) coverFailed = true
                            },
                        )
                    }
                }
                // 增强封面覆盖层（借到的大图/超分图）：好了淡入盖上，失败不显
                if (enhancedCover != null) {
                    val context = LocalContext.current
                    AsyncImage(
                        model = remember(enhancedCover) {
                            enhancedCoverRequest(context, vm, book, enhancedCover)
                        },
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.Medium,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 顶部轻压保状态栏可读；下沿渐变融入深底（参考图封面与底色无硬边）
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.32f),
                            0.22f to Color.Transparent,
                            0.62f to Color.Transparent,
                            0.88f to bgColor.copy(alpha = 0.72f),
                            1f to bgColor,
                        ),
                    ),
                )
                // 顶部只留收起左（「更多」整个删掉，无在听人数、无分享假入口、不重复入口）
                Row(
                    Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.goBack() }) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "收起播放器",
                            tint = Color.White.copy(alpha = 0.95f),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
            // 下半：书名 / 章节名 / 功能行 / 进度 / 主控
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .padding(horizontal = 20.dp)
                    .padding(
                        top = when (heightTier) { 2 -> 6.dp; 1 -> 8.dp; else -> 12.dp },
                        bottom = when (heightTier) { 2 -> 8.dp; 1 -> 12.dp; else -> 18.dp },
                    ),
            ) {
                if (vm.playerError != null || vm.playerBuffering) {
                    Text(
                        vm.playerError ?: "缓冲中…",
                        color = playerFg(0.75f), fontSize = 12.sp, maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                // 换源候选行已删（2026-12-26 用户「这些不显示，后台直接换」）：
                // 播放失败后台自动换源，成功只有短暂轻提示，不占布局
                // 只保留书名和章节名（用户 2026-12-24）：第一行书名大字，
                // 第二行章节名，标签/作者/演播行全删；收藏标删（功能行已有加入书架）。
                // 两行居中（用户 2026-12-25「把字体放到中间」）；再往下移 14dp、
                // 字加大、书名强调灰色（同日「往下点，字大点，强调色」）。
                Spacer(
                    Modifier.height(
                        when (heightTier) { 2 -> 4.dp; 1 -> 8.dp; else -> 14.dp },
                    ),
                )
                Text(
                    cleanBookTitle(book.title),
                    color = playerAccent(), fontSize = classicTitleSp.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    lineHeight = classicTitleLineSp.sp,
                    modifier = Modifier.fillMaxWidth()
                        .clickable { vm.openPlayerBookDetail() },
                )
                Spacer(
                    Modifier.height(
                        when (heightTier) { 2 -> 3.dp; 1 -> 6.dp; else -> 10.dp },
                    ),
                )
                // 第二行章节名：剥掉与书名重复的前缀，只留集名
                Text(
                    stripChapterBookPrefix(
                        book.title,
                        chapter?.title ?: vm.playerChapterTitle
                            .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                    ),
                    color = playerAccent().copy(alpha = 0.85f),
                    fontSize = classicChapterSp.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.weight(1f))
                // 功能行七入口带小字：定时 / 跳过头尾 / 倍速 / 目录 / 加入书架 / 音效 / 音质
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.Rounded.Timer,
                        label = when {
                            vm.player.sleepEpisodes > 0 -> "剩${vm.player.sleepEpisodes}集"
                            vm.player.sleepMinutes > 0 -> fmtTime(vm.player.sleepRemainSec)
                            else -> "定时"
                        },
                        active = vm.player.sleepMinutes > 0 || vm.player.sleepEpisodes > 0,
                    ) { panel = Panel.Sleep }
                    val skipOn = vm.settings.autoSkipIntro || vm.settings.autoSkipOutro ||
                        vm.settings.skipIntroSec > 0 || vm.settings.skipOutroSec > 0
                    // 点按打开自定义弹层；长按快速开关（开=自动识别，关=自动+手动全关）
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.Rounded.FastForward,
                        label = "跳过头尾",
                        active = skipOn,
                        onLongClick = {
                            if (skipOn) {
                                vm.setAutoSkipIntro(false)
                                vm.setAutoSkipOutro(false)
                                vm.setManualSkipIntro(0)
                                vm.setManualSkipOutro(0)
                            } else {
                                vm.setAutoSkipIntro(true)
                                vm.setAutoSkipOutro(true)
                            }
                        },
                    ) {
                        vm.ensureSkipAnalysis()
                        panel = Panel.Skip
                    }
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.Rounded.Speed,
                        label = if (vm.player.speed != 1f) "倍速 ${speedBadgeText(vm.player.speed)}" else "倍速",
                        active = vm.player.speed != 1f,
                    ) { panel = Panel.Speed }
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        label = "目录",
                        active = false,
                    ) { panel = Panel.Chapters }
                    val inShelf = vm.isInShelf(book.id)
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = if (inShelf) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        label = if (inShelf) "已加书架" else "加入书架",
                        active = inShelf,
                    ) { vm.toggleShelf(book) }
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.Rounded.GraphicEq,
                        label = "音效",
                        active = vm.settings.audioFxPreset != "original",
                    ) { panel = Panel.AudioFx }
                    PlayerLabeledTool(
                        heightTier = heightTier,
                        icon = Icons.Rounded.HighQuality,
                        label = "音质",
                        active = vm.settings.audioQuality.name != "Standard",
                    ) { panel = Panel.Quality }
                }
                Spacer(
                    Modifier.height(
                        when (heightTier) { 2 -> 6.dp; 1 -> 10.dp; else -> 16.dp },
                    ),
                )
                // 进度条（照参考图整行，±15 移到底部主控两端）
                val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
                    ?: chapter?.durationSec ?: 0
                Column(Modifier.fillMaxWidth()) {
                    // 拖动预览秒数（松手才真 seek），左侧时间跟预览走
                    var scrubPreview by remember { mutableStateOf<Float?>(null) }
                    ProgressBar(
                        positionSec = vm.player.positionSec,
                        durationSec = durationSec,
                        onSeek = { vm.seek(it) },
                        onPreviewChange = { scrubPreview = it },
                        touchHeight = when (heightTier) {
                            2 -> 36.dp; 1 -> 42.dp; else -> 48.dp
                        },
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                        Text(
                            fmtTime(scrubPreview ?: vm.player.positionSec),
                            color = playerFg(0.82f), fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            fmtTime(durationSec),
                            color = playerFg(0.82f), fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                Spacer(
                    Modifier.height(
                        when (heightTier) { 2 -> 6.dp; 1 -> 10.dp; else -> 16.dp },
                    ),
                )
                // 主控（照参考图）：后退15 / 上一集 / 大圆播放 / 下一集 / 前进15
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Seek15Button(forward = false) {
                        vm.seek((vm.player.positionSec - 15f).coerceAtLeast(0f))
                    }
                    SkipButton(
                        icon = Icons.Rounded.SkipPrevious, contentDescription = "上一集",
                        enabled = vm.player.chapterIndex > 0,
                    ) { vm.jumpChapter(-1) }
                    PlayPauseButton(
                        playing = vm.player.playing,
                        buffering = vm.playerBuffering,
                        iconColor = playerFg(),
                        buttonSize = when (heightTier) {
                            2 -> 56.dp; 1 -> 72.dp; else -> 80.dp
                        },
                    ) {
                        vm.togglePlay()
                    }
                    SkipButton(
                        icon = Icons.Rounded.SkipNext, contentDescription = "下一集",
                        enabled = hasNextChapter,
                    ) { vm.jumpChapter(1) }
                    Seek15Button(forward = true) {
                        vm.seek(
                            (vm.player.positionSec + 15f)
                                .coerceAtMost(durationSec.coerceAtLeast(0).toFloat()),
                        )
                    }
                }
            }
        }
        // 跳过轻提示：可撤销，5 秒自动消失
        val notice = vm.skipNotice
        if (notice != null) {
            LaunchedEffect(notice) {
                delay(5000)
                vm.dismissSkipNotice()
            }
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 108.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (Palette.isPureWhite) Palette.Surface2
                        else Color.Black.copy(alpha = 0.55f),
                    )
                    .padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    notice,
                    color = if (Palette.isPureWhite) Palette.Text else Color.White,
                    fontSize = 12.sp,
                )
                if (vm.skipNoticeUndoable) {
                Spacer(Modifier.width(10.dp))
                Text(
                    "撤销",
                    color = if (Palette.isPureWhite) Palette.AccentText else Palette.AccentLight,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .clickable { vm.undoSkip() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                }
            }
        }
    }

    if (panel != Panel.None) {
        // 弹层是独立窗口，可能把系统栏带回来：打开时重申沉浸隐藏，关掉不恢复
        // （仍在播放页），弹层内容吃 navigationBarsPadding，系统栏显隐不跳动
        val sheetContext = LocalContext.current
        SideEffect {
            (sheetContext as? android.app.Activity)?.window?.let {
                setPlayerImmersive(it, hide = true)
            }
        }
        ModalBottomSheet(
            onDismissRequest = { panel = Panel.None },
            sheetState = sheetState,
            containerColor = if (panel == Panel.Chapters && simpleStyle) {
                directoryColor
            } else {
                sheetColor
            },
            shape = if (panel == Panel.Chapters && simpleStyle) {
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            } else {
                RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            },
            dragHandle = {
                Box(
                    Modifier.padding(top = 10.dp, bottom = 6.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(playerFg(0.35f)),
                )
            },
        ) {
            // 目录列表高按弹层可用高收：正常 380dp，横屏
            // min(380, maxHeight*0.85)，不顶出屏外（架构修复 D）
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val chapterSheetHeight =
                    chapterSheetHeightDp(maxHeight.value).dp
                Column(
                    Modifier.navigationBarsPadding().padding(
                        horizontal = if (panel == Panel.Chapters && simpleStyle) 20.dp else 22.dp,
                        vertical = 6.dp,
                    ),
                ) {
                    when (panel) {
                        Panel.Chapters -> {
                            val chapterTotal = vm.currentChapters.size.takeIf { it > 0 } ?: book.chapterCount
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SheetTitle("章节 · 共 $chapterTotal 集", Icons.AutoMirrored.Rounded.FormatListBulleted, iconTint = if (simpleStyle) playerFg(0.75f) else sheetAccent, textColor = playerFg())
                                }
                                // 选集区间胶囊（与详情页同一入口）：>100 集才出，
                                // 点开在弹层内切区间网格，再点/选段回目录
                                if (showEpisodeRangeEntry(chapterTotal)) {
                                    EpisodeRangeCapsule(
                                        bg = playerFg(0.12f),
                                        fg = if (showChapterRange) playerAccent() else playerFg(0.85f),
                                    ) { showChapterRange = !showChapterRange }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            vm.downloadMessage?.let { msg ->
                                Text(msg, color = playerAccent(), fontSize = 12.sp)
                                Spacer(Modifier.height(6.dp))
                            }
                            // 打开目录定位正在播放集（2026-12-25 真机：播第12集弹层却从第1集开始）：
                            // 按当前集在列表中的位置算初始滚动，首帧即居中，不先闪顶部再跳。
                            // key 带当前集+总集数：章节后加载到/切集后重开都重新定位。
                            if (vm.currentChapters.isEmpty()) {
                                Text(
                                    "目录加载中…",
                                    color = playerFg(0.65f),
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                            if (showChapterRange) {
                                // 区间网格占目录同高，点段回目录并滚动定位该段首集
                                EpisodeRangeGrid(
                                    total = chapterTotal,
                                    currentChapterIndex = vm.player.chapterIndex,
                                    chipBg = playerFg(0.12f),
                                    chipFg = playerFg(0.85f),
                                    activeBg = if (Palette.isPureWhite) Palette.Primary else sheetAccent,
                                    activeFg = if (Palette.isPureWhite) Palette.OnPrimary else Color.White,
                                    onPick = { range ->
                                        pendingChapterRange = range
                                        showChapterRange = false
                                    },
                                    modifier = Modifier.height(chapterSheetHeight),
                                )
                            }
                            val currentPos = vm.currentChapters.indexOfFirst {
                                it.index == vm.player.chapterIndex
                            }
                            androidx.compose.runtime.key(vm.player.chapterIndex, vm.currentChapters.size) {
                            val (initialIndex, initialOffsetDp) =
                                chapterSheetInitialPosition(currentPos)
                            val density = LocalDensity.current
                            val chapterListState = rememberLazyListState(
                                initialFirstVisibleItemIndex = initialIndex,
                                initialFirstVisibleItemScrollOffset =
                                    with(density) { initialOffsetDp.dp.roundToPx() },
                            )
                            // 选集区间定位：段首集已在目录里就滚到它（目录未补全到该段
                            // 时等 currentChapters 增长再滚，pending 不丢）
                            LaunchedEffect(pendingChapterRange, vm.currentChapters.size, showChapterRange) {
                                if (showChapterRange) return@LaunchedEffect
                                val range = pendingChapterRange ?: return@LaunchedEffect
                                val pos = vm.currentChapters.indexOfFirst {
                                    it.index >= range.startIndex
                                }
                                if (pos >= 0) {
                                    chapterListState.scrollToItem(pos)
                                    pendingChapterRange = null
                                }
                            }
                            if (!showChapterRange) LazyColumn(Modifier.height(chapterSheetHeight), state = chapterListState) {
                                // key 带位置：目录 index 重复时不因重复 key 崩
                                itemsIndexed(
                                    vm.currentChapters,
                                    key = { pos, ch -> "${ch.index}#$pos" },
                                    contentType = { _, _ -> "chapter" },
                                ) { _, ch ->
                                    val current = ch.index == vm.player.chapterIndex
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(if (simpleStyle) 14.dp else 12.dp))
                                            .background(
                                                when {
                                                    current && simpleStyle -> directoryCardColor
                                                    current -> sheetAccent.copy(alpha = 0.20f)
                                                    else -> Color.Transparent
                                                },
                                            )
                                            .clickable {
                                                vm.playBook(book, ch.index, 0, vm.currentChapters.toList())
                                                panel = Panel.None
                                            }
                                            .padding(vertical = 12.dp, horizontal = if (simpleStyle) 16.dp else 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (current) {
                                            Icon(
                                                Icons.Rounded.GraphicEq,
                                                contentDescription = "正在播放",
                                                tint = if (simpleStyle) playerFg(0.65f) else sheetAccent,
                                                modifier = Modifier.size(if (simpleStyle) 20.dp else 18.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(
                                            stripChapterBookPrefix(book.title, ch.title),
                                            fontSize = if (simpleStyle) 16.sp else 14.sp,
                                            fontWeight = if (current && !simpleStyle) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            },
                                            color = when {
                                                current && simpleStyle -> playerFg()
                                                current -> sheetAccent
                                                else -> playerFg(0.92f)
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            fmtTime(ch.durationSec),
                                            color = playerFg(if (simpleStyle) 0.65f else 0.55f),
                                            fontSize = if (simpleStyle) 13.sp else 12.sp,
                                        )
                                        // 下载本集（原「更多」里，按钮删后放目录行尾，不重复入口）
                                        val downloaded = vm.isDownloaded(book.id, ch.index)
                                        IconButton(
                                            onClick = { vm.toggleDownload(book, ch) },
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Icon(
                                                if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                                contentDescription = if (downloaded) "已下载，点击删除" else "下载本集",
                                                tint = when {
                                                    downloaded && simpleStyle -> playerFg()
                                                    downloaded -> sheetAccent
                                                    simpleStyle -> playerFg(0.85f)
                                                    else -> playerFg(0.7f)
                                                },
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = playerFg(0.12f))
                                }
                            }
                            }
                        }
                        Panel.Sleep -> {
                            SheetTitle("定时关闭", Icons.Rounded.Timer, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                SLEEP_OPTIONS.forEach { m ->
                                    Chip(
                                        if (m == 0) "关闭" else "$m 分钟",
                                        active = vm.player.sleepMinutes == m &&
                                            vm.player.sleepEpisodes == 0,
                                        activeColor = sheetAccent,
                                        inactiveColor = playerFg(0.12f),
                                        inactiveTextColor = playerFg(0.78f),
                                    ) { vm.setSleep(m) }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                "按集数停（睡前听几集）",
                                color = playerFg(0.68f), fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                listOf(1, 2, 3, 5).forEach { n ->
                                    Chip(
                                        if (n == 1) "播完本集" else "播 $n 集",
                                        active = vm.player.sleepEpisodes == n,
                                        activeColor = sheetAccent,
                                        inactiveColor = playerFg(0.12f),
                                        inactiveTextColor = playerFg(0.78f),
                                    ) { vm.setSleepEpisodes(n) }
                                }
                            }
                        }
                        Panel.Speed -> {
                            SheetTitle("播放倍速", Icons.Rounded.Speed, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                SPEEDS.forEach { sp ->
                                    Chip(
                                        "${trimSpeed(sp)}x",
                                        active = vm.player.speed == sp,
                                        activeColor = sheetAccent,
                                        inactiveColor = playerFg(0.12f),
                                        inactiveTextColor = playerFg(0.78f),
                                    ) { vm.setSpeed(sp) }
                                }
                            }
                        }
                        Panel.Skip -> {
                            SheetTitle("跳过头尾", Icons.Rounded.FastForward, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(8.dp))
                            // 识别状态（真数据）：识别中/已识别秒数/未识别回退手动
                            val detection = vm.skipDetection
                            Text(
                                when (vm.skipStatus) {
                                    AppViewModel.SkipStatus.Analyzing -> "正在识别片头片尾…"
                                    AppViewModel.SkipStatus.Ready -> "已锁定：片头 ${fmtTime(vm.effectiveIntroSec())} · 片尾 ${fmtTime(vm.effectiveOutroSec())}" +
                                        if (detection?.userIntroSec != null || detection?.userOutroSec != null) "（含微调）" else ""
                                    AppViewModel.SkipStatus.Failed -> "未识别到共同片头片尾，用手动秒数"
                                    AppViewModel.SkipStatus.Unknown -> "打开自动识别后开始分析相邻几集"
                                },
                                color = playerFg(0.68f), fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(16.dp))
                            SkipSettingRow(
                                title = "自动跳片头",
                                auto = vm.settings.autoSkipIntro,
                                manualSec = vm.settings.skipIntroSec,
                                detectedSec = detection?.introSec,
                                effectiveSec = vm.effectiveIntroSec(),
                                userAdjusted = detection?.userIntroSec != null,
                                accent = sheetAccent,
                                onAuto = { vm.setAutoSkipIntro(it) },
                                onManual = { vm.setManualSkipIntro(it) },
                                onAdjust = { vm.adjustSkipIntro(it) },
                            )
                            Spacer(Modifier.height(20.dp))
                            SkipSettingRow(
                                title = "自动跳片尾",
                                auto = vm.settings.autoSkipOutro,
                                manualSec = vm.settings.skipOutroSec,
                                detectedSec = detection?.outroSec,
                                effectiveSec = vm.effectiveOutroSec(),
                                userAdjusted = detection?.userOutroSec != null,
                                accent = sheetAccent,
                                onAuto = { vm.setAutoSkipOutro(it) },
                                onManual = { vm.setManualSkipOutro(it) },
                                onAdjust = { vm.adjustSkipOutro(it) },
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "−1/+1 微调当前生效秒数，长按连加；自动锁定时微调存本书，不被复验覆盖。" +
                                    "手动选秒数即切手动；长按功能行「跳过头尾」可快速开关。设置自动保存。",
                                color = playerFg(0.55f), fontSize = 12.sp,
                            )
                        }
                        Panel.AudioFx -> {
                            SheetTitle("音效", Icons.Rounded.GraphicEq, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "软件音效，蓝牙也生效；原声为直通。当前：${AudioFxPresets.byId(vm.settings.audioFxPreset).name}",
                                color = playerFg(0.68f), fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                AudioFxPresets.ALL.forEach { preset ->
                                    Chip(
                                        preset.name,
                                        active = vm.settings.audioFxPreset == preset.id,
                                        activeColor = sheetAccent,
                                        inactiveColor = playerFg(0.12f),
                                        inactiveTextColor = playerFg(0.78f),
                                    ) { vm.updateSettings { it.copy(audioFxPreset = preset.id) } }
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "强度", color = playerFg(), fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${vm.settings.audioFxStrength}%",
                                    color = sheetAccent, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                )
                            }
                            Slider(
                                value = vm.settings.audioFxStrength.toFloat(),
                                onValueChange = { v ->
                                    vm.updateSettings { it.copy(audioFxStrength = v.toInt().coerceIn(0, 100)) }
                                },
                                valueRange = 0f..100f,
                            )
                            Text(
                                AudioFxPresets.byId(vm.settings.audioFxPreset).desc +
                                    "；强度 0% 等于原声，默认 80%。",
                                color = playerFg(0.55f), fontSize = 12.sp,
                            )
                        }
                        Panel.Quality -> {
                            SheetTitle("音质", Icons.Rounded.HighQuality, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "源支持哪档用哪档，不支持自动回退；当前实际音质：${vm.currentActualQuality}",
                                color = playerFg(0.68f), fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                io.github.aaa0820.audiobook.data.AudioQuality.entries.forEach { q ->
                                    Chip(
                                        q.label,
                                        active = vm.settings.audioQuality == q,
                                        activeColor = sheetAccent,
                                        inactiveColor = playerFg(0.12f),
                                        inactiveTextColor = playerFg(0.78f),
                                    ) { vm.setAudioQuality(q) }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "切换后当前集按新档重新取址续播，进度不变；缓存按档分开。" +
                                    "高清/无损优先耗流量明显更多" +
                                    if (vm.settings.audioQuality !=
                                        io.github.aaa0820.audiobook.data.AudioQuality.Standard &&
                                        !vm.isOnWifi()
                                    ) "，当前不在 Wi-Fi，留意流量。" else "，移动网络慎用。",
                                color = playerFg(0.55f), fontSize = 12.sp,
                            )
                        }
                        Panel.More -> {
                            // 简洁页底部五图标定时/倍速/目录/跳过头尾/…（2026-12-26 用户把定时移出来）：
                            // 音效/音质/加入书架收进更多，点进各自原弹层，功能不丢
                            SheetTitle("更多", Icons.Rounded.MoreHoriz, iconTint = sheetAccent, textColor = playerFg())
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { panel = Panel.AudioFx }
                                    .padding(vertical = 14.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    SimpleFxIcon,
                                    contentDescription = null, tint = playerFg(),
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text("音效", color = playerFg(), fontSize = 15.sp, modifier = Modifier.weight(1f))
                                Text(
                                    AudioFxPresets.byId(vm.settings.audioFxPreset).name +
                                        if (vm.settings.audioFxPreset != "original") {
                                            " · ${vm.settings.audioFxStrength}%"
                                        } else "",
                                    color = playerFg(0.55f), fontSize = 13.sp,
                                )
                            }
                            HorizontalDivider(color = playerFg(0.12f))
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { panel = Panel.Quality }
                                    .padding(vertical = 14.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    SimpleSpeedIcon,
                                    contentDescription = null, tint = playerFg(),
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text("音质", color = playerFg(), fontSize = 15.sp, modifier = Modifier.weight(1f))
                                Text(
                                    "${vm.settings.audioQuality.label} · 实际 ${vm.currentActualQuality}",
                                    color = playerFg(0.55f), fontSize = 13.sp,
                                )
                            }
                            HorizontalDivider(color = playerFg(0.12f))
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .clickable { vm.toggleShelf(book) }
                                    .padding(vertical = 14.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (vm.isInShelf(book.id)) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = null, tint = playerFg(),
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    if (vm.isInShelf(book.id)) "已加入书架，点击移出" else "加入书架",
                                    color = playerFg(), fontSize = 15.sp,
                                )
                            }
                        }
                        Panel.None -> Unit
                    }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

/**
 * 简洁播放页（用户 2026-12-26 选定第三张参考图，921×2048≈360×800dp 量比例）：
 * 边距 28dp、封面 304dp 方形圆角 8dp（2026-12-26 照原图对齐：书名顶距约 59dp、
 * 封面顶距约 185dp、进度约 639dp、主控中心约 697dp，360×800dp 口径）；
 * 顶部左书名 21sp 常规粗细 + 章节 13sp 压灰，右上收起（参考图右上图标位，
 * 不做投屏假入口）；中间方形封面卡片（宽=屏宽-56dp、轻阴影）；
 * 粗进度轨 6dp 圆角 + 16dp 白色圆形拖动点（拖动放大到 20dp）+ 时间两端灰字；主控上一集/播放/下一集无圆底大图标；
 * 底部五纯图标无小字（定时/倍速/目录/跳过头尾/…，音效/音质/书架在更多弹层，
 * 无弹幕/评论/订阅）。固定深色基调+克制动态取色：背景深neutral低饱和晕染，强调色只用进度，控键图标白色（同一封面看几百章要耐看）。
 * 播放状态与弹层全复用经典页同一套，不复制状态。
 */
@Composable
private fun SimplePlayerContent(
    vm: AppViewModel,
    book: Book,
    chapter: Chapter?,
    hasNextChapter: Boolean,
    baseColor: Color,
    coverColors: List<Color>,
    onPanel: (Panel) -> Unit,
) {
    // 简洁页克制动态取色（2026-12-26 用户点醒：听音乐每首歌都变，听书几百章
    // 都不变，要耐看）：背景深 neutral 为主、封面色晕染（饱和度≤0.36、
    // 明度0.18–0.34，色相跟随不灰），强调色只用进度已播/倍速角标（饱和度≤0.38），
    // 播放键/图标保持白色；baseColor 已在取色层 450ms 动画，换书平滑过渡。
    val pureWhite = Palette.isPureWhite
    val animatedBg = if (pureWhite) Color.White else dynamicBackgroundColor(baseColor)
    val fg = playerFg()
    val muted = playerFg(0.55f)
    val accent = if (pureWhite) playerAccent() else dynamicAccentColor(baseColor, animatedBg)
    val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
        ?: chapter?.durationSec ?: 0
    val skipOn = vm.settings.autoSkipIntro || vm.settings.autoSkipOutro ||
        vm.settings.skipIntroSec > 0 || vm.settings.skipOutroSec > 0
    val inShelf = vm.isInShelf(book.id)

    Box(Modifier.fillMaxSize().background(animatedBg)) {
        // 背景：封面大模糊 + 多色低饱和渐变缓慢漂移（照录屏，见 SimpleGradientBackground）；
        // 纯白主题关掉动态背景，纯白底
        val bgContext = LocalContext.current
        if (!pureWhite) Crossfade(
            targetState = book.coverUrl,
            animationSpec = tween(durationMillis = 450),
            label = "simpleBgCover",
        ) { coverUrl ->
            if (coverUrl != null) {
                AsyncImage(
                    model = remember(coverUrl) {
                        coverRequest(bgContext, book, coverUrl, 0, sizePx = 256)
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(48.dp)
                        .graphicsLayer { alpha = 0.26f },
                )
            }
        }
        if (!pureWhite) SimpleGradientBackground(coverColors, playing = vm.player.playing)
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        // 高度分档（横屏约 360dp/小屏）：封面边长按可用高封顶
        // （预留标题/进度/主控/底栏），字号间距控键同步缩小
        // 保持一屏；正常档与原参考图一致（架构修复 D）
        val heightTier = playerHeightTier(maxHeight.value)
        val simpleCoverSize = (maxWidth - 56.dp).coerceAtMost(
            when (heightTier) {
                2 -> (maxHeight - 238.dp).coerceAtLeast(96.dp)
                1 -> (maxHeight - 300.dp).coerceAtLeast(96.dp)
                // 正常档竖屏仍由屏宽定边长；宽屏（平板横屏）
                // 按高封顶，方形封面不撑爆
                else -> (maxHeight - 365.dp).coerceAtLeast(96.dp)
            },
        )
        val simpleTitleSp = when (heightTier) { 2 -> 18; 1 -> 20; else -> 21 }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 28.dp)
                // 沉浸全屏：系统栏隐藏后 insets 为 0，底部留边避手势区不贴边
                .padding(
                    top = when (heightTier) { 2 -> 12.dp; 1 -> 20.dp; else -> 30.dp },
                    bottom = when (heightTier) { 2 -> 8.dp; 1 -> 12.dp; else -> 16.dp },
                ),
        ) {
            // 顶部：左书名纯书名+章节名，右上收起
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    // 书名/章节切换交叉淡化+轻微上移（照录屏约350ms）
                    SimpleAnimatedText(cleanBookTitle(book.title), label = "simpleBookTitle") { title ->
                        Text(
                            title,
                            color = fg, fontSize = simpleTitleSp.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            lineHeight = (simpleTitleSp + 6).sp,
                            modifier = Modifier.clickable { vm.openPlayerBookDetail() },
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    SimpleAnimatedText(
                        stripChapterBookPrefix(
                            book.title,
                            chapter?.title ?: vm.playerChapterTitle
                                .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                        ),
                        label = "simpleChapterTitle",
                    ) { chapterTitle ->
                        Text(
                            chapterTitle,
                            color = muted, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { vm.goBack() }) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "收起播放器",
                        tint = fg.copy(alpha = 0.9f),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            if (vm.playerError != null || vm.playerBuffering) {
                Spacer(Modifier.height(8.dp))
                Text(
                    vm.playerError ?: "缓冲中…",
                    color = muted, fontSize = 12.sp, maxLines = 1,
                )
            }
            // 换源候选行已删（同经典页）：后台直接换，封面锚点不被候选行顶下去
            // 封面顶距锚定原图比例（2026-12-26 真机封面顶约254dp、原图185dp≈屏高23.1%）：
            // 原弹性权重随屏高比例漂移把封面往下推；现按屏高23.1%锚定，
            // 减状态栏约24+顶距30+标题块约50，多余高度全放封面下方弹性间距吸收
            Spacer(
                Modifier.height(
                    when (heightTier) {
                        2 -> 4.dp
                        1 -> (screenHeight * 0.231f - 104.dp)
                            .coerceIn(8.dp, 24.dp)
                        else -> (screenHeight * 0.231f - 104.dp)
                            .coerceAtLeast(12.dp)
                    },
                ),
            )
            // 方形封面卡片：升大图同经典页，失败回退原图，再失败书名占位；
            // 换书封面交叉淡化约400ms照录屏（同书切集封面不变不重播动画）。
            // 横屏/小屏封面边长封顶后居中，不再按屏宽撑爆高度
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Crossfade(
                targetState = book,
                animationSpec = tween(durationMillis = 400),
                label = "simpleCover",
            ) { targetBook ->
                var coverFailed by remember(targetBook.coverUrl) { mutableStateOf(targetBook.coverUrl == null) }
                Box(
                    Modifier.size(simpleCoverSize).aspectRatio(1f)
                        // 点封面回当前书详情（同点书名），播放不中断
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { vm.openPlayerBookDetail() }
                        // 柔和阴影+极淡封面色边缘光，低饱和背景上托起封面质感
                        .shadow(
                            24.dp, RoundedCornerShape(8.dp),
                            ambientColor = Color.Black.copy(alpha = 0.45f),
                            spotColor = accent.copy(alpha = 0.18f),
                        )
                        .border(1.dp, playerFg(0.10f), RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (pureWhite) Palette.Surface2 else Palette.placeholderColor(targetBook.coverColor)),
                ) {
                    if (coverFailed) {
                        Text(
                            cleanBookTitle(targetBook.title),
                            color = playerFg(0.92f),
                            fontSize = when (heightTier) {
                                2 -> 20.sp; 1 -> 26.sp; else -> 30.sp
                            },
                            fontWeight = FontWeight.Bold,
                            lineHeight = when (heightTier) {
                                2 -> 28.sp; 1 -> 34.sp; else -> 40.sp
                            },
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                    if (targetBook.coverUrl != null && !coverFailed) {
                        val context = LocalContext.current
                        var coverAttempt by remember(targetBook.coverUrl) { mutableIntStateOf(0) }
                        val coverModel = remember(targetBook.coverUrl, coverAttempt) {
                            if (coverAttempt == 0) {
                                coverRequest(context, targetBook, upgradeCoverUrl(targetBook.coverUrl), 0, sizePx = 1080, sharpen = true)
                            } else {
                                coverRequest(context, targetBook, targetBook.coverUrl, coverAttempt, sharpen = true)
                            }
                        }
                        androidx.compose.runtime.key(coverAttempt) {
                            AsyncImage(
                                model = coverModel,
                                contentDescription = targetBook.title,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.Medium,
                                modifier = Modifier.fillMaxSize(),
                                onError = {
                                    if (coverAttempt < 1) coverAttempt++
                                    else coverFailed = true
                                },
                            )
                        }
                    }
                    // 增强封面覆盖层（借到的大图/超分图），同经典页
                    val enhanced = vm.enhancedCover?.takeIf { it.bookId == targetBook.coverKey }
                    if (enhanced != null) {
                        val context = LocalContext.current
                        AsyncImage(
                            model = remember(enhanced) {
                                enhancedCoverRequest(context, vm, targetBook, enhanced)
                            },
                            contentDescription = targetBook.title,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Medium,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(4.dp))
            // 进度条照 2026-12-26 参考图：6dp 粗圆角轨（已播强调色/未播深灰）
            // + 16dp 大白圆拖动点，拖动时放大到 20dp；触摸区 36dp，时间两端灰字
            var scrubPreview by remember { mutableStateOf<Float?>(null) }
            ProgressBar(
                positionSec = vm.player.positionSec,
                durationSec = durationSec,
                onSeek = { vm.seek(it) },
                onPreviewChange = { scrubPreview = it },
                trackHeight = 6.dp,
                activeColor = accent,
                trackColor = fg.copy(alpha = 0.22f),
                thumbColor = playerFg(),
                thumbBorderColor = Color.Transparent,
                thumbBaseSize = 16f,
                thumbDragGrow = 4f,
                showThumb = true,
                touchHeight = if (heightTier == 2) 30.dp else 36.dp,
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    fmtTime(scrubPreview ?: vm.player.positionSec),
                    color = muted, fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    fmtTime(durationSec),
                    color = muted, fontSize = 12.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Spacer(Modifier.height(4.dp))
            // 主控三键无圆底（原图实测字形：播放25×24.6dp、上下集18.8dp、中心距约72dp）：图标32/23dp使字形对齐，间距18dp，触控区保留好点
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkipButton(
                    icon = SimpleSkipPrevIcon, contentDescription = "上一集",
                    enabled = vm.player.chapterIndex > 0, tint = fg,
                    touchSize = when (heightTier) {
                        2 -> 40.dp; 1 -> 44.dp; else -> 48.dp
                    },
                    iconSize = when (heightTier) {
                        2 -> 20.dp; 1 -> 22.dp; else -> 23.dp
                    },
                ) { vm.jumpChapter(-1) }
                Spacer(Modifier.width(18.dp))
                Box(
                    Modifier.size(
                        when (heightTier) { 2 -> 48.dp; 1 -> 54.dp; else -> 60.dp },
                    ).clip(CircleShape)
                        // 按下圆形涟漪高亮照录屏（上下集 SkipButton 已有同款）
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = fg.copy(alpha = 0.16f)),
                        ) { vm.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (vm.playerBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(
                                when (heightTier) {
                                    2 -> 24.dp; 1 -> 27.dp; else -> 30.dp
                                },
                            ),
                            color = fg, strokeWidth = 3.dp,
                        )
                    } else Icon(
                        if (vm.player.playing) SimplePauseIcon else SimplePlayIcon,
                        contentDescription = if (vm.player.playing) "暂停" else "播放",
                        tint = fg,
                        modifier = Modifier.size(
                            when (heightTier) {
                                2 -> 26.dp; 1 -> 29.dp; else -> 32.dp
                            },
                        ).offset(x = if (vm.player.playing) 0.dp else 1.dp),
                    )
                }
                Spacer(Modifier.width(18.dp))
                SkipButton(
                    icon = SimpleSkipNextIcon, contentDescription = "下一集",
                    enabled = hasNextChapter, tint = fg,
                    touchSize = when (heightTier) {
                        2 -> 40.dp; 1 -> 44.dp; else -> 48.dp
                    },
                    iconSize = when (heightTier) {
                        2 -> 20.dp; 1 -> 22.dp; else -> 23.dp
                    },
                ) { vm.jumpChapter(1) }
            }
            Spacer(
                Modifier.height(
                    when (heightTier) { 2 -> 8.dp; 1 -> 10.dp; else -> 16.dp },
                ),
            )
            // 底部五纯图标无小字：定时/倍速/目录/跳过头尾/…（2026-12-26 用户把定时移出来，
            // 音效/音质/书架收进…）；
            // 中心48/114/180/246/312dp：照原图五图标66dp中心距（列宽40dp、页边距28dp，行内不再加边距）；
            // 定时/跳过头尾开启态只靠图标变白（2026-12-26 用户「把下面两个点去了」），跳过长按快速开关同经典页；…开启态含音效/音质/书架
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SimplePlayerTool(
                    heightTier = heightTier,
                    icon = SimpleTimerIcon, label = "定时",
                    active = vm.player.sleepMinutes > 0 || vm.player.sleepEpisodes > 0,
                    fg = fg,
                ) { onPanel(Panel.Sleep) }
                SimplePlayerTool(
                    heightTier = heightTier,
                    icon = SimpleSpeedIcon, label = "倍速",
                    active = vm.player.speed != 1f, fg = fg,
                    badge = if (vm.player.speed != 1f) "${speedBadgeText(vm.player.speed)}x" else null,
                ) { onPanel(Panel.Speed) }
                SimplePlayerTool(
                    heightTier = heightTier,
                    icon = SimpleListIcon, label = "目录",
                    active = false, fg = fg,
                ) { onPanel(Panel.Chapters) }
                SimplePlayerTool(
                    heightTier = heightTier,
                    icon = SimpleSkipIntroIcon, label = "跳过头尾",
                    active = skipOn, fg = fg,
                    onLongClick = {
                        if (skipOn) {
                            vm.setAutoSkipIntro(false)
                            vm.setAutoSkipOutro(false)
                            vm.setManualSkipIntro(0)
                            vm.setManualSkipOutro(0)
                        } else {
                            vm.setAutoSkipIntro(true)
                            vm.setAutoSkipOutro(true)
                        }
                    },
                ) {
                    vm.ensureSkipAnalysis()
                    onPanel(Panel.Skip)
                }
                SimplePlayerTool(
                    heightTier = heightTier,
                    icon = SimpleMoreIcon, label = "更多",
                    active = inShelf ||
                        vm.settings.audioQuality !=
                            io.github.aaa0820.audiobook.data.AudioQuality.Standard ||
                        vm.settings.audioFxPreset != "original",
                    fg = fg,
                ) { onPanel(Panel.More) }
            }
        }
        }
    }
}

/** 简洁页文字切换动画（2026-12-26 照录屏量约350ms）：新字淡入+轻微上移，旧字淡出上移 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun SimpleAnimatedText(
    text: String,
    label: String,
    content: @Composable (String) -> Unit,
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (fadeIn(tween(durationMillis = 350)) +
                slideInVertically(tween(durationMillis = 350)) { it / 3 }) togetherWith
                (fadeOut(tween(durationMillis = 250)) +
                    slideOutVertically(tween(durationMillis = 250)) { -it / 3 })
        },
        label = label,
    ) { target -> content(target) }
}

/** 简洁页底部纯图标（照原图无小字）：图标 24dp 触控 48dp，开启态只靠图标变白
 *  （不用金色/强调色/下方小点，2026-12-26 用户先后「下面的金色去掉」「把下面两个点去了」），未开启白 82%；
 *  倍速非 1 时小字标当前值，不挤其余图标 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimplePlayerTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    fg: Color,
    badge: String? = null,
    // 高度分档：横屏/小屏图标与占位缩小（见 playerHeightTier）
    heightTier: Int = 0,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) fg else fg.copy(alpha = 0.82f)
    Column(
        Modifier.width(40.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                // 按下圆形涟漪照录屏：不裁剪的圆波纹半径24dp
                indication = ripple(
                    bounded = false, radius = 24.dp, color = fg.copy(alpha = 0.16f),
                ),
                onClick = onClick, onLongClick = onLongClick,
            )
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = label, tint = tint,
            modifier = Modifier.size(
                when (heightTier) { 2 -> 20.dp; 1 -> 22.dp; else -> 24.dp },
            ),
        )
        Spacer(Modifier.height(if (heightTier == 2) 2.dp else 3.dp))
        Box(
            Modifier.height(
                when (heightTier) { 2 -> 8.dp; 1 -> 10.dp; else -> 12.dp },
            ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                badge != null -> Text(
                    badge, color = fg, fontSize = 10.sp, maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

/**
 * 播放页高度分档（2026-12-29 架构修复 D：横屏/小屏溢出）：
 * 0=正常（≥700dp，照参考图原尺寸），1=紧凑（480–699dp，
 * 小屏竖屏），2=横屏（<480dp，横屏约 360dp 高）。两样式都
 * 按档缩小封面/间距/字号/控键保持一屏，不整页滚动（与进度
 * 拖动、封面点按手势冲突）。纯函数供单测钉边界。
 */
internal fun playerHeightTier(maxHeightDp: Float): Int = when {
    maxHeightDp < 480f -> 2
    maxHeightDp < 700f -> 1
    else -> 0
}

/** 目录弹层列表高：正常 380dp，横屏按可用高 85% 收（不顶出屏） */
internal fun chapterSheetHeightDp(maxHeightDp: Float): Float =
    minOf(380f, maxHeightDp * 0.85f)

/**
 * 进度值钳制：时长未知/为 0 时上限按 1 秒（Slider valueRange 不能空），
 * 位置为负/NaN/超过时长（切集后旧位置>新时长）一律钳进 [0, 上限]，
 * 防 Slider value 越界抛错、拖到头 seek 过头。
 */
internal fun clampSeekSeconds(value: Float, durationSec: Int): Float {
    val max = durationSec.coerceAtLeast(1).toFloat()
    return if (value.isNaN()) 0f else value.coerceIn(0f, max)
}

/**
 * 进度条加粗好拖：8dp 粗轨（已播纯白 / 未播 28% 白，圆角端），
 * 拖动点 20dp 白圆、按住/拖动时放大到 26dp 并带轻阴影；
 * Slider 触摸区 48dp 高，手指不用精准压在细线上。
 * 拖动只做本地预览（滑块/已播段/左侧时间跟手），松手才真 seek 一次：
 * 旧版 onValueChange 直连 seek，拖动每 tick 都让播放器跳+缓冲，卡且费流量。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgressBar(
    positionSec: Float,
    durationSec: Int,
    onSeek: (Float) -> Unit,
    /** 拖动预览秒数回调（null=没在拖），调用方左侧时间跟预览显示 */
    onPreviewChange: (Float?) -> Unit = {},
    // 简洁样式细轨参数；默认即经典粗轨白字版，经典页不变
    trackHeight: androidx.compose.ui.unit.Dp = 8.dp,
    activeColor: Color = playerFg(),
    trackColor: Color = playerFg(0.28f),
    thumbColor: Color = playerFg(),
    thumbBorderColor: Color = playerAccent(),
    thumbBaseSize: Float = 20f,
    // 按住/拖动时拖动点放大量：经典页默认 +6dp，简洁页 +4dp（16→20dp）
    thumbDragGrow: Float = 6f,
    touchHeight: androidx.compose.ui.unit.Dp = 48.dp,
    showThumb: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateFloatAsState(
        targetValue = if (dragged || pressed) thumbBaseSize + thumbDragGrow else thumbBaseSize,
        animationSpec = tween(durationMillis = 120),
        label = "thumbSize",
    )
    // 本地预览值：拖动中以它为准，播放 tick 的 positionSec 不抢滑块
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val displaySec = clampSeekSeconds(dragValue ?: positionSec, durationSec)
    val fraction = if (durationSec > 0) {
        (displaySec / durationSec).coerceIn(0f, 1f)
    } else {
        0f
    }
    Slider(
        value = displaySec,
        onValueChange = { v ->
            val clamped = clampSeekSeconds(v, durationSec)
            dragValue = clamped
            onPreviewChange(clamped)
        },
        onValueChangeFinished = {
            // 松手才 seek 一次（钳制后），随后预览交还真实播放位置
            dragValue?.let { onSeek(clampSeekSeconds(it, durationSec)) }
            dragValue = null
            onPreviewChange(null)
        },
        valueRange = 0f..durationSec.coerceAtLeast(1).toFloat(),
        interactionSource = interaction,
        thumb = {
            if (showThumb) {
                Box(
                    Modifier.size(thumbSize.dp)
                        .shadow(4.dp, CircleShape)
                        .clip(CircleShape)
                        .background(thumbColor)
                        .border(3.dp, thumbBorderColor, CircleShape),
                )
            } else {
                Box(Modifier.size(0.dp))
            }
        },
        track = {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(trackHeight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(trackColor),
            ) {
                // 滑块行程两端各内缩半个拖动点，已播段终点对齐拖动点圆心
                val half = (thumbBaseSize / 2).dp
                val activeWidth = half + (maxWidth - thumbBaseSize.dp) * fraction
                Box(
                    Modifier.width(activeWidth).height(trackHeight)
                        .clip(RoundedCornerShape(999.dp))
                        .background(activeColor),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().height(touchHeight),
    )
}

/** 进度两端后退/前进 15 秒：数字 15 在图标里，下方无小字（照参考图） */
@Composable
private fun Seek15Button(forward: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Replay,
            contentDescription = if (forward) "前进15秒" else "后退15秒",
            tint = playerFg(0.9f),
            modifier = Modifier.size(36.dp)
                .graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            "15",
            color = playerFg(0.95f), fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.offset(y = 2.dp),
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/**
 * 中间播放键：72dp 白色实心大圆 + 深色图标（背景已是封面取色压深，
 * 白圆对比最干净，不再叠一层取色）；图标取当前背景色、播放三角光学居中右移 2dp；
 * 轻阴影托起，点按缩放 0.94 + 圆形波纹。
 */
@Composable
private fun PlayPauseButton(
    playing: Boolean,
    buffering: Boolean = false,
    iconColor: Color,
    // 高度分档缩小：正常 80dp，紧凑 72dp，横屏 56dp
    buttonSize: androidx.compose.ui.unit.Dp = 80.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "playScale",
    )
    Box(
        Modifier.size(buttonSize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Palette.AccentLight)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = iconColor.copy(alpha = 0.14f)),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(buttonSize / 2),
                color = iconColor, strokeWidth = 3.5.dp,
            )
        } else Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            tint = iconColor,
            modifier = Modifier.size((buttonSize.value * 0.55f).dp)
                .offset(x = if (playing) 0.dp else 2.dp),
        )
    }
}

/**
 * 上一集/下一集：56dp 触控区 + 34dp 白图标，与中间大圆同轴线、留白足；
 * 禁用压到 30% 白；点按缩放 0.9 + 圆形波纹。
 */
@Composable
private fun SkipButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: Color = playerFg(),
    // 简洁页照原图（48/20 满框字形）；默认即经典 56/34，经典页不变
    touchSize: androidx.compose.ui.unit.Dp = 56.dp,
    iconSize: androidx.compose.ui.unit.Dp = 34.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.9f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "skipScale",
    )
    Box(
        Modifier.size(touchSize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = if (enabled) {
                    ripple(color = tint.copy(alpha = 0.18f))
                } else {
                    null
                },
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint.copy(alpha = if (enabled) 0.94f else 0.3f),
            modifier = Modifier.size(iconSize),
        )
    }
}


/** 功能行/主控纯图标（照参考图无小字）：48dp 触控、图标 28dp；开启态不套圆底（真机反馈跳过图标套圆圈怪），只提亮 + 图标下小圆点。 */

/** 功能行带小字入口（照参考图）：图标 28dp + 小字 13sp；
 *  选中态不用金色/小点（2026-12-26 用户「下面的金色去掉」「把下面两个点去了」）：纯白+加粗，
 *  未选中白 65%，倍速数值/已加书架/跳过头尾/音效状态文字同样不金。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerLabeledTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    // 高度分档：横屏/小屏图标字号间距缩小（见 playerHeightTier）
    heightTier: Int = 0,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) playerFg() else playerFg(0.65f)
    Column(
        // 经典功能行 7 入口：44dp×7=308dp 塞进 320dp 内容宽
        Modifier.width(44.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(
                vertical = when (heightTier) { 2 -> 2.dp; 1 -> 3.dp; else -> 4.dp },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = label, tint = tint,
            modifier = Modifier.size(
                when (heightTier) { 2 -> 22.dp; 1 -> 26.dp; else -> 28.dp },
            ),
        )
        Spacer(
            Modifier.height(
                when (heightTier) { 2 -> 3.dp; 1 -> 4.dp; else -> 5.dp },
            ),
        )
        Text(
            label, color = tint,
            fontSize = when (heightTier) { 2 -> 11.sp; 1 -> 12.sp; else -> 13.sp },
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.height(3.dp))
        // 占位高度保留，选中态不再画下方小点，图标位置不跳
        Box(Modifier.height(4.dp))
    }
}

/** 跳过头尾自定义行：自动识别开关 + −1/+1 微调当前生效秒数 + 手动秒数 chips（真生效落盘） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkipSettingRow(
    title: String,
    auto: Boolean,
    manualSec: Int,
    detectedSec: Int?,
    effectiveSec: Int,
    userAdjusted: Boolean,
    accent: Color,
    onAuto: (Boolean) -> Unit,
    onManual: (Int) -> Unit,
    onAdjust: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = playerFg(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    auto && detectedSec != null && userAdjusted ->
                        "识别 ${fmtTime(detectedSec)}，已微调为 $effectiveSec 秒，按你的值跳"
                    auto && detectedSec != null -> "已识别 ${fmtTime(detectedSec)}，自动跳过"
                    auto -> "识别中或未识别到，暂用手动 ${manualSec} 秒"
                    manualSec > 0 -> "手动跳过 ${manualSec} 秒"
                    else -> "已关闭"
                },
                color = playerFg(0.62f), fontSize = 12.sp,
            )
        }
        Switch(
            checked = auto,
            onCheckedChange = onAuto,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (Palette.isPureWhite) Palette.OnPrimary else Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = playerFg(0.85f),
                uncheckedTrackColor = playerFg(0.22f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
    Spacer(Modifier.height(10.dp))
    // −1/+1 微调当前生效秒数（长按连加）：自动锁定时存本书微调值，
    // 未锁定时调手动秒数；即时生效持久化（见 AppViewModel.adjustSkipIntro）
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "当前生效", color = playerFg(0.78f), fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        SkipSecondStepper(
            sec = effectiveSec,
            textColor = playerFg(),
            buttonBg = playerFg(0.12f),
            buttonTextColor = playerFg(0.9f),
            onAdjust = onAdjust,
        )
    }
    Spacer(Modifier.height(10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        listOf(0, 15, 30, 60, 90).forEach { sec ->
            Chip(
                if (sec == 0) "关闭" else "$sec 秒",
                active = !auto && manualSec == sec,
                activeColor = accent,
                inactiveColor = playerFg(0.12f),
                inactiveTextColor = playerFg(0.78f),
            ) { onManual(sec) }
        }
    }
}

@Composable
private fun SheetTitle(
    text: String,
    icon: ImageVector? = null,
    iconTint: Color = Palette.PrimaryText,
    textColor: Color = Palette.Text,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = textColor, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

@Composable
private fun Chip(
    text: String,
    active: Boolean,
    activeColor: Color = if (Palette.isPureWhite) Palette.Primary else Palette.Text,
    inactiveColor: Color = Palette.Surface2,
    inactiveTextColor: Color = Palette.Text2,
    onClick: () -> Unit,
) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(
                if (active) {
                    // 纯白选中芯片砖红底白字（强调色）
                    if (Palette.isPureWhite) Palette.Primary else activeColor
                } else inactiveColor,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(
            text,
            color = if (active) {
                if (Palette.isPureWhite) Palette.OnPrimary else Color.White
            } else inactiveTextColor,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/**
 * 目录弹层初始滚动位置：让正在播放集居中。
 * 弹层列表高 380dp、每行 65dp（上下 padding 12 + 内容 40 + 分隔线 1），
 * 居中需当前行上方露出 (380-65)/2≈157dp，即前 2 行整行 + 再前一行露 27dp
 * （首个可见行是当前集往前第 3 行、已滚过 65-27=38dp）。
 * 当前集在前 3 集/未找到时从顶部开始，不留空白。
 * 返回 (首个可见行下标, 该行滚动偏移 dp)。
 */
internal fun chapterSheetInitialPosition(currentPos: Int): Pair<Int, Int> {
    if (currentPos < 3) return 0 to 0
    return (currentPos - 3) to 38
}

private fun trimSpeed(s: Float): String =
    if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()

/**
 * 增强封面请求：借来的图请求头 Referer 跟随借出源（传候选书页），
 * 超分图吃本地 WebP 文件。淡入 300ms 盖住原图，不闪。
 */
private fun enhancedCoverRequest(
    context: android.content.Context,
    vm: AppViewModel,
    book: Book,
    entry: io.github.aaa0820.audiobook.data.CoverEnhanceEntry,
): ImageRequest = when (entry.kind) {
    io.github.aaa0820.audiobook.data.CoverEnhanceKind.Borrowed ->
        coverRequest(
            context,
            book.copy(coverUrl = entry.url, bookUrl = entry.refererBookUrl),
            entry.url, 0, sizePx = 1080,
        ).newBuilder().crossfade(300).build()
    else -> ImageRequest.Builder(context)
        .data(vm.enhancedCoverFile(entry))
        .size(1080, 1080)
        .crossfade(300)
        .build()
}

/** 倍速徽标文案：一位小数（1.0/1.2 照参考图），1.25 这类保留原值不四舍五入 */
private fun speedBadgeText(s: Float): String =
    if (kotlin.math.abs(s * 10 - kotlin.math.round(s * 10)) < 0.001f) {
        String.format(java.util.Locale.US, "%.1f", s)
    } else {
        trimSpeed(s)
    }

/**
 * 封面升大图（2026-12-26 实测各源图床后补全规则）：
 * 播放页封面宽 ~912px、详情 104×148dp 需 ~444px，290px 小图拉满发糊。
 * 升大图失败时调用方已有回退原图机制（播放页 coverAttempt、Cover attempt），
 * 故这里可激进改 URL。无尺寸 token 的普通 URL 原样返回（听友/275/听书网
 * 400px/有听网 ~300px 无大图可拿，原图即上限，靠播放页小图锐化补）。
 */
internal fun upgradeCoverUrl(url: String): String {
    val host = coverUrlHost(url)

    // 喜马 xmcdn：! 后缀整体换 1080 JPEG（实测 290→1080×1080、124KB；
    // magick=png 版 1.21MB 故固定 jpg）。覆盖 columns=290、详情 coverLarge
    // 的 !name=large 形态（旧规则不认、详情覆盖列表封面降级 290 小图）；
    // 无后缀（发现页 1779 原图）追加同后缀，1080 足够且省流量。
    if (host == "xmcdn.com" || host.endsWith(".xmcdn.com")) {
        val base = url.substringBefore('!').substringBefore('?')
        return "$base!op_type=3&columns=1080&rows=1080&magick=jpg"
    }

    var result = url
    var sizeHit = false

    // 书音FM 酷我：img2.kuwo.cn/star/albumcover/240/ → /700/ 实测 700×700；
    // 已是 ≥700 的档位不降级
    if (host == "kuwo.cn" || host.endsWith(".kuwo.cn")) {
        result = result.replace(Regex("(albumcover/)\\d+(/)")) { m ->
            val tier = m.value.removePrefix("albumcover/").removeSuffix("/").toIntOrNull() ?: 0
            if (tier in 1 until 700) {
                sizeHit = true
                "${m.groupValues[1]}700${m.groupValues[2]}"
            } else {
                m.value
            }
        }
    }

    // 哔哩 hdslb：剥 @320w_200h_1c 类后缀回原图（实测原图可达 1920 宽）
    if (host == "hdslb.com" || host.endsWith(".hdslb.com")) {
        val stripped = result.replace(Regex("@\\d+w(?:_\\d+h)?[^?#]*"), "")
        if (stripped != result) sizeHit = true
        result = stripped
    }

    // 腾讯云 COS / 七牛 imageView2：/w/290/h/290 → /w/1080/h/1080，
    // 顺带 /q/75 → /q/90（只升不降）
    if (result.contains("imageView2")) {
        val upgraded = result
            .replace(Regex("(/w/)\\d+"), "$1" + "1080")
            .replace(Regex("(/h/)\\d+"), "$1" + "1080")
        if (upgraded != result) sizeHit = true
        result = upgraded
        if (sizeHit) {
            result = result.replace(Regex("(/q/)\\d+")) { m ->
                val q = m.value.removePrefix("/q/").toIntOrNull() ?: 90
                if (q < 90) "${m.groupValues[1]}90" else m.value
            }
        }
    }

    // 通用尺寸 token（不限图床）：columns/rows、_290x290、?w=&h= 一律升 1080。
    // 原先只认 xmcdn.com，封面来自其他源/无尺寸参数时原样返回、与列表同 URL
    // 命中小图缓存，是真机内缩卡的诱因之一。
    val generic = result
        .replace(Regex("columns=\\d+"), "columns=1080")
        .replace(Regex("rows=\\d+"), "rows=1080")
        .replace(Regex("([_/!\\-])\\d+x\\d+(?=[./?&#]|$)"), "$1" + "1080x1080")
        .replace(Regex("([?&](?:w|width)=)\\d+"), "$1" + "1080")
        .replace(Regex("([?&](?:h|height)=)\\d+"), "$1" + "1080")
    if (generic != result) sizeHit = true
    result = generic

    // 命中尺寸时顺带把压缩质量升到 90（?q=75 / &quality=80，只升不降）；
    // 未命中尺寸的普通 URL 不动，避免无谓改 URL 破坏签名/缓存
    if (sizeHit) {
        result = result.replace(Regex("([?&](?:q|quality)=)(\\d+)")) { m ->
            val q = m.groupValues[2].toIntOrNull() ?: 90
            if (q < 90) "${m.groupValues[1]}90" else m.value
        }
    }
    return result
}

/** 取 URL host（小写、去端口/userinfo），无 scheme 时返回空串 */
private fun coverUrlHost(url: String): String {
    val afterScheme = url.substringAfter("://", "")
    if (afterScheme.isEmpty()) return ""
    return afterScheme
        .substringBefore('/').substringBefore('?').substringBefore('#')
        .substringAfterLast('@')
        .substringBefore(':')
        .lowercase()
}

/**
 * 简洁页渐变背景（2026-12-26 用户录屏「稍微有点渐变」）：
 * 封面 3 色低饱和多段斜向渐变（色标 0/0.34/0.66/1），播放中缓慢漂移——
 * 14 秒一个来回（ping-pong），色标位置 ±0.06、渐变方向横移 ±10% 屏宽，
 * 幅度小不抢眼；暂停停漂省电（phase 冻结，续播从原位继续）。
 * 独立组件：逐帧只重组背景层，不拖整页。白字对比靠色标亮度封顶兜底。
 */
@Composable
private fun SimpleGradientBackground(coverColors: List<Color>, playing: Boolean) {
    var phase by remember { mutableStateOf(0f) }
    var direction by remember { mutableStateOf(1f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = (now - last).coerceIn(0L, 100L)
            last = now
            var next = phase + direction * dt / 14000f
            if (next >= 1f) { next = 1f; direction = -1f }
            if (next <= 0f) { next = 0f; direction = 1f }
            phase = next
        }
    }
    val stops = remember(coverColors) { dynamicGradientColors(coverColors) }
    Box(
        Modifier.fillMaxSize().drawBehind {
            // phase 只在绘制阶段读：逐帧只重绘背景，不重组
            val shift = (phase - 0.5f) * 0.12f
            drawRect(
                Brush.linearGradient(
                    0f to stops[0].copy(alpha = 0.88f),
                    (0.34f + shift) to stops[1].copy(alpha = 0.86f),
                    (0.66f - shift) to stops[2].copy(alpha = 0.88f),
                    1f to stops[0].copy(alpha = 0.92f),
                    start = Offset(size.width * (-0.10f + 0.20f * phase), 0f),
                    end = Offset(size.width * (1.10f - 0.20f * phase), size.height),
                ),
            )
        },
    )
}

