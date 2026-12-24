package io.github.aaa0820.audiobook.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.MoreHoriz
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.fmtTime
import kotlinx.coroutines.delay

private enum class Panel { None, Chapters, More, Sleep, Speed }

/** 参考图橙色（来源名/跳过头尾开启/播放键/进度点） */
private val PlayerOrange = Color(0xFFF59A5C)

private val SKIP_OPTIONS = listOf(0, 15, 30, 60)

/**
 * 播放器页（用户 2026-12-24 两张喜马拉雅沉浸参考图量着做）：
 * 上半封面大图约屏高 45%（1080 大图），下沿渐变融入封面取色深底；
 * 下半依次章节标题大字单行原样、书名|标签副行+收藏标、字幕行（有才显示）、
 * 功能行纯图标五等距（下载/倍速徽标带框/跳过头尾/加入书架/更多）、进度条两侧 ±15、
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
                    modifier = Modifier.clickable { vm.goBack() },
                )
            }
        }
        return
    }
    val chapter = vm.currentChapter
    val nextChapter = vm.currentChapters.getOrNull(vm.player.chapterIndex + 1)
    var panel by remember { mutableStateOf(Panel.None) }
    val sheetState = rememberModalBottomSheetState()
    // 封面动态取色同源派生（用户 2026-12-24 定）：背景压深 0.55；
    // 全部弹层（章节/倍速/定时/更多）底压深 0.38 与背景分层，
    // 开关/选中态/当前集高亮用主色压深 0.18 后提亮 0.28 的同色；
    // 都从已动画的主色算，换书平滑过渡，底色够深保白字对比，不用固定白底蓝开关。
    val baseColor = rememberCoverBaseColor(book)
    val bgColor = darkenForContrast(baseColor, 0.55f)
    val sheetColor = darkenForContrast(baseColor, 0.38f)
    val sheetAccent = lighten(darkenForContrast(baseColor, 0.18f), 0.28f)

    Box(Modifier.fillMaxSize().background(bgColor)) {
        Column(Modifier.fillMaxSize()) {
            // 上半：封面大图约屏高 45%（照参考图量），下沿渐变融入取色深底
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.45f)) {
                if (book.coverUrl != null) {
                    val coverModel = remember(book.coverUrl) { upgradeCoverUrl(book.coverUrl) }
                    var lowRes by remember(book.coverUrl) { mutableStateOf(false) }
                    AsyncImage(
                        model = coverModel,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                            .then(if (lowRes) Modifier.blur(40.dp) else Modifier),
                        onSuccess = { state ->
                            val d = state.result.drawable
                            // 低清判定放宽（2026-12-24 真机大奉封面误触发内缩卡）：
                            // 540/640 的源图全宽铺满只是略软，远好过内缩圆角卡；
                            // 只有 <360 的真小图才走模糊底+清晰卡。
                            if (d.intrinsicWidth in 1 until 360) lowRes = true
                        },
                    )
                    if (lowRes) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.align(Alignment.Center)
                                .fillMaxHeight(0.82f)
                                .aspectRatio(1f)
                                .shadow(24.dp, RoundedCornerShape(16.dp))
                                .clip(RoundedCornerShape(16.dp)),
                        )
                    }
                } else {
                    Box(
                        Modifier.fillMaxSize().padding(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            book.title, color = Color.White.copy(alpha = 0.9f),
                            fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp,
                        )
                    }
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
                // 顶部只留收起左（更多移进功能行末位，无在听人数、无分享假入口、不重复入口）
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding()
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
                    Spacer(Modifier.weight(1f))
                }
            }
            // 下半：章节标题 / 书名|标签+收藏 / 字幕 / 功能行 / 进度 / 主控
            Column(
                Modifier.fillMaxWidth().weight(1f).navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 10.dp, bottom = 40.dp),
            ) {
                if (vm.playerError != null || vm.playerLoading) {
                    Text(
                        vm.playerError ?: "正在加载…",
                        color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                // 自动换源候选：可手动选其他源同名书
                if (vm.switchCandidates.isNotEmpty() && !vm.switchingSource) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "换源", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                        )
                        vm.switchCandidates.take(4).forEach { candidate ->
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { vm.manualSwitchSource(candidate) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    candidate.sourceName,
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 12.sp, maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                // 章节标题大字单行，原样显示不清洗（用户：书名就那样）
                Text(
                    chapter?.title ?: vm.playerChapterTitle
                        .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                    color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 32.sp,
                    modifier = Modifier.fillMaxWidth()
                        .clickable { vm.openDetail(book) },
                )
                Spacer(Modifier.height(10.dp))
                val subtitleLine = (listOf(book.title) + book.tags.ifEmpty {
                    listOf(book.narrator).filter { it.isNotEmpty() }
                }).joinToString("|")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        subtitleLine,
                        color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    val inShelf = vm.isInShelf(book.id)
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable { vm.toggleShelf(book) }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            if (inShelf) "已收藏" else "收藏",
                            color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp,
                        )
                    }
                }
                // 作者/演播行（照参考图第二行，真实数据；副行已含的演播不重复）
                val creditLine = listOfNotNull(
                    book.author.takeIf { it.isNotBlank() }?.let { "$it 著" },
                    book.narrator.takeIf { it.isNotBlank() && !subtitleLine.contains(it) }
                        ?.let { "$it 演播" },
                ).joinToString(" · ")
                if (creditLine.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        creditLine,
                        color = Color.White.copy(alpha = 0.72f), fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                vm.currentSubtitle?.let { subtitle ->
                    Spacer(Modifier.height(18.dp))
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp,
                        lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                // 功能行纯图标五等距（照参考图无小字）：下载 / 倍速 / 跳过头尾 / 加入书架 / 更多
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val downloaded = chapter != null && vm.isDownloaded(book.id, chapter.index)
                    PlayerIconTool(
                        icon = if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                        desc = if (downloaded) "已下载本集" else "下载本集",
                        active = downloaded,
                    ) { chapter?.let { vm.toggleDownload(book, it) } }
                    // 倍速图标带当前值（参考图 1.2 样式），点开倍速弹层
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                            .clickable { panel = Panel.Speed },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(width = 38.dp, height = 32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (vm.player.speed != 1f) {
                                        Color.White.copy(alpha = 0.16f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                // 倍速徽标永远带框（照参考图 1.2 样式），1.0 也不只剩数字
                                .border(
                                    1.5.dp,
                                    Color.White.copy(alpha = 0.85f),
                                    RoundedCornerShape(9.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                speedBadgeText(vm.player.speed),
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                    val skipOn = vm.settings.autoSkipIntro || vm.settings.autoSkipOutro
                    PlayerIconTool(
                        icon = Icons.Rounded.FastForward,
                        desc = "跳过头尾",
                        active = skipOn,
                    ) {
                        vm.setAutoSkipIntro(!skipOn)
                        vm.setAutoSkipOutro(!skipOn)
                    }
                    val inShelf = vm.isInShelf(book.id)
                    PlayerIconTool(
                        icon = if (inShelf) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        desc = if (inShelf) "已加书架" else "加入书架",
                        active = inShelf,
                    ) { vm.toggleShelf(book) }
                    PlayerIconTool(
                        icon = Icons.Rounded.MoreHoriz,
                        desc = "更多",
                        active = false,
                    ) { panel = Panel.More }
                }
                Spacer(Modifier.height(42.dp))
                // 进度条两侧 ±15，时间在条下两端（照参考图）
                val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
                    ?: chapter?.durationSec ?: 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Seek15Button(forward = false) {
                        vm.seek((vm.player.positionSec - 15f).coerceAtLeast(0f))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        ProgressBar(
                            positionSec = vm.player.positionSec,
                            durationSec = durationSec,
                            onSeek = { vm.seek(it) },
                        )
                        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                            Text(
                                fmtTime(vm.player.positionSec),
                                color = Color.White.copy(alpha = 0.72f), fontSize = 12.5.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                fmtTime(durationSec),
                                color = Color.White.copy(alpha = 0.72f), fontSize = 12.5.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                    Seek15Button(forward = true) {
                        vm.seek(
                            (vm.player.positionSec + 15f)
                                .coerceAtMost(durationSec.coerceAtLeast(0).toFloat()),
                        )
                    }
                }
                Spacer(Modifier.height(44.dp))
                // 主控：目录 / 上一集 / 大圆播放 / 下一集 / 定时
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerIconTool(
                        icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        desc = "目录",
                        active = false,
                        size = 30.dp,
                    ) { panel = Panel.Chapters }
                    SkipButton(
                        icon = Icons.Rounded.SkipPrevious, contentDescription = "上一集",
                        enabled = vm.player.chapterIndex > 0,
                    ) { vm.jumpChapter(-1) }
                    PlayPauseButton(playing = vm.player.playing, iconColor = Color.White) {
                        vm.togglePlay()
                    }
                    SkipButton(
                        icon = Icons.Rounded.SkipNext, contentDescription = "下一集",
                        enabled = nextChapter != null,
                    ) { vm.jumpChapter(1) }
                    PlayerIconTool(
                        icon = Icons.Rounded.Timer,
                        desc = if (vm.player.sleepMinutes > 0) {
                            "定时 ${fmtTime(vm.player.sleepRemainSec)}"
                        } else {
                            "定时"
                        },
                        active = vm.player.sleepMinutes > 0,
                        size = 30.dp,
                    ) { panel = Panel.Sleep }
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
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(notice, color = Color.White, fontSize = 12.5.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "撤销",
                    color = Color(0xFFFFC24B),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .clickable { vm.undoSkip() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }

    if (panel != Panel.None) {
        ModalBottomSheet(
            onDismissRequest = { panel = Panel.None },
            sheetState = sheetState,
            containerColor = sheetColor,
            dragHandle = {
                Box(
                    Modifier.padding(top = 10.dp, bottom = 6.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.35f)),
                )
            },
        ) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 6.dp)) {
                when (panel) {
                    Panel.Chapters -> {
                        SheetTitle("章节 · 共 ${vm.currentChapters.size.takeIf { it > 0 } ?: book.chapterCount} 集", Icons.AutoMirrored.Rounded.FormatListBulleted, iconTint = sheetAccent, textColor = Color.White)
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(Modifier.height(380.dp)) {
                            items(vm.currentChapters, key = { it.index }, contentType = { "chapter" }) { ch ->
                                val current = ch.index == vm.player.chapterIndex
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            vm.playBook(book, ch.index, 0, vm.currentChapters.toList())
                                            panel = Panel.None
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (current) {
                                        Icon(
                                            Icons.Rounded.GraphicEq,
                                            contentDescription = "正在播放",
                                            tint = sheetAccent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        ch.title,
                                        fontSize = 14.5.sp,
                                        fontWeight = if (current) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Normal
                                        },
                                        color = if (current) sheetAccent else Color.White.copy(alpha = 0.9f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        fmtTime(ch.durationSec),
                                        color = Color.White.copy(alpha = 0.55f),
                                        fontSize = 12.sp,
                                    )
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            }
                        }
                    }
                    Panel.Sleep -> {
                        SheetTitle("定时关闭", Icons.Rounded.Timer, iconTint = sheetAccent, textColor = Color.White)
                        Spacer(Modifier.height(14.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            SLEEP_OPTIONS.forEach { m ->
                                Chip(
                                    if (m == 0) "关闭" else "$m 分钟",
                                    active = vm.player.sleepMinutes == m,
                                    activeColor = sheetAccent,
                                    inactiveColor = Color.White.copy(alpha = 0.12f),
                                    inactiveTextColor = Color.White.copy(alpha = 0.78f),
                                ) { vm.setSleep(m) }
                            }
                        }
                    }
                    Panel.Speed -> {
                        SheetTitle("播放倍速", Icons.Rounded.Speed, iconTint = sheetAccent, textColor = Color.White)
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
                                    inactiveColor = Color.White.copy(alpha = 0.12f),
                                    inactiveTextColor = Color.White.copy(alpha = 0.78f),
                                ) { vm.setSpeed(sp) }
                            }
                        }
                    }
                    Panel.More -> {
                        SheetTitle("更多", Icons.Rounded.MoreHoriz, iconTint = sheetAccent, textColor = Color.White)
                        if (book.sourceName.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row {
                                Text("来源：", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                                Text(book.sourceName, color = PlayerOrange, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        // 定时/倍速已移回功能行，更多保留跳头尾细调/下载/书架
                        val detection = vm.skipDetection
                        Text(
                            when {
                                detection?.usable == true ->
                                    "片头 ${fmtTime(detection.introSec ?: 0)} · " +
                                        "片尾 ${fmtTime(detection.outroSec ?: 0)}（自动识别）"
                                vm.skipStatus == AppViewModel.SkipStatus.Analyzing ->
                                    "正在后台识别片头片尾…"
                                vm.skipStatus == AppViewModel.SkipStatus.Failed ->
                                    "未识别到共同片头片尾，用手动秒数"
                                else -> "播放后后台自动识别片头片尾"
                            },
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.5.sp,
                        )
                        Spacer(Modifier.height(14.dp))
                        SkipSettingRow(
                            title = "自动跳片头",
                            autoOn = vm.settings.autoSkipIntro,
                            detectedSec = detection?.introSec,
                            manualSec = vm.settings.skipIntroSec,
                            accentColor = sheetAccent,
                            onAutoChange = { vm.setAutoSkipIntro(it) },
                            onManual = { vm.setManualSkipIntro(it) },
                        )
                        Spacer(Modifier.height(18.dp))
                        SkipSettingRow(
                            title = "自动跳片尾",
                            autoOn = vm.settings.autoSkipOutro,
                            detectedSec = detection?.outroSec,
                            manualSec = vm.settings.skipOutroSec,
                            accentColor = sheetAccent,
                            onAutoChange = { vm.setAutoSkipOutro(it) },
                            onManual = { vm.setManualSkipOutro(it) },
                        )
                        Spacer(Modifier.height(14.dp))
                        val downloaded = chapter != null && vm.isDownloaded(book.id, chapter.index)
                        OptionRow(
                            title = if (downloaded) "已下载本集" else "下载本集",
                            subtitle = vm.downloadMessage
                                ?: if (downloaded) "点击删除下载" else "离线收听",
                            selected = downloaded,
                            icon = if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                            accentColor = sheetAccent,
                            titleColor = Color.White,
                            subtitleColor = Color.White.copy(alpha = 0.62f),
                            dividerColor = Color.White.copy(alpha = 0.14f),
                        ) { chapter?.let { vm.toggleDownload(book, it) } }
                        val inShelf = vm.isInShelf(book.id)
                        OptionRow(
                            title = if (inShelf) "已加入书架" else "加入书架",
                            subtitle = if (inShelf) "点击移出书架" else "方便下次继续听",
                            selected = inShelf,
                            icon = if (inShelf) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
                            accentColor = sheetAccent,
                            titleColor = Color.White,
                            subtitleColor = Color.White.copy(alpha = 0.62f),
                            dividerColor = Color.White.copy(alpha = 0.14f),
                        ) { vm.toggleShelf(book) }
                    }
                    Panel.None -> Unit
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/** 跳片头/片尾设置行：自动识别开关 + 识别结果 + 手动秒数（选手动即关自动） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkipSettingRow(
    title: String,
    autoOn: Boolean,
    detectedSec: Int?,
    manualSec: Int,
    accentColor: Color,
    onAutoChange: (Boolean) -> Unit,
    onManual: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.5.sp)
            Text(
                when {
                    autoOn && detectedSec != null -> "已识别 ${fmtTime(detectedSec)}，自动跳过"
                    autoOn -> "识别中或未识别到，暂用手动 ${manualSec} 秒"
                    else -> "手动 ${manualSec} 秒"
                },
                color = Color.White.copy(alpha = 0.62f),
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = autoOn,
            onCheckedChange = onAutoChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accentColor,
                checkedThumbColor = Color.White,
                checkedBorderColor = Color.Transparent,
                uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
                uncheckedThumbColor = Color.White.copy(alpha = 0.78f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
    Spacer(Modifier.height(9.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        SKIP_OPTIONS.forEach { sec ->
            Chip(
                if (sec == 0) "关闭" else "$sec 秒",
                active = !autoOn && manualSec == sec,
                activeColor = accentColor,
                inactiveColor = Color.White.copy(alpha = 0.12f),
                inactiveTextColor = Color.White.copy(alpha = 0.78f),
            ) { onManual(sec) }
        }
    }
}

/**
 * 进度条：3dp 细轨（已播纯白 / 未播 28% 白，圆角端），
 * 拖动点 12dp 白圆小点、拖动时放大到 16dp 并带轻阴影；无默认 Material 粗轨大滑块。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgressBar(positionSec: Float, durationSec: Int, onSeek: (Float) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateFloatAsState(
        targetValue = if (dragged || pressed) 16f else 12f,
        animationSpec = tween(durationMillis = 120),
        label = "thumbSize",
    )
    val fraction = if (durationSec > 0) {
        (positionSec / durationSec).coerceIn(0f, 1f)
    } else {
        0f
    }
    Slider(
        value = positionSec,
        onValueChange = onSeek,
        valueRange = 0f..durationSec.coerceAtLeast(1).toFloat(),
        interactionSource = interaction,
        thumb = {
            Box(
                Modifier.size(thumbSize.dp)
                    .shadow(3.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(0.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        },
        track = {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.28f)),
            ) {
                // 滑块行程两端各内缩半个拖动点，已播段终点对齐拖动点圆心
                val activeWidth = 10.dp + (maxWidth - 20.dp) * fraction
                Box(
                    Modifier.width(activeWidth).height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().height(28.dp),
    )
}

/** 进度两端后退/前进 15 秒：数字 15 在图标里，下方无小字（照参考图） */
@Composable
private fun Seek15Button(forward: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Replay,
            contentDescription = if (forward) "前进15秒" else "后退15秒",
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(30.dp)
                .graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            "15",
            color = Color.White.copy(alpha = 0.9f), fontSize = 9.sp,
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
private fun PlayPauseButton(playing: Boolean, iconColor: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "playScale",
    )
    Box(
        Modifier.size(84.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = iconColor.copy(alpha = 0.14f)),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (playing) "暂停" else "播放",
            tint = iconColor,
            modifier = Modifier.size(44.dp)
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
        Modifier.size(56.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = if (enabled) {
                    ripple(color = Color.White.copy(alpha = 0.18f))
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
            tint = Color.White.copy(alpha = if (enabled) 0.94f else 0.3f),
            modifier = Modifier.size(34.dp),
        )
    }
}


/** 功能行/主控纯图标（照参考图无小字）：48dp 触控、图标 28dp；开启态不套圆底（真机反馈跳过图标套圆圈怪），只提亮 + 图标下小圆点。 */
@Composable
private fun PlayerIconTool(
    icon: ImageVector,
    desc: String,
    active: Boolean,
    size: androidx.compose.ui.unit.Dp = 28.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = desc,
            tint = Color.White.copy(alpha = if (active) 1f else 0.88f),
            modifier = Modifier.size(size).offset(y = if (active) (-3).dp else 0.dp),
        )
        if (active) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                    .size(4.dp).clip(CircleShape).background(Color.White),
            )
        }
    }
}

@Composable
private fun SheetTitle(
    text: String,
    icon: ImageVector? = null,
    iconTint: Color = Palette.Primary,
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
private fun OptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    icon: ImageVector? = null,
    accentColor: Color = Palette.Primary,
    titleColor: Color = Palette.Text,
    subtitleColor: Color = Palette.Muted,
    dividerColor: Color = Palette.Outline,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) accentColor else titleColor,
            )
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = subtitleColor, fontSize = 12.sp)
        }
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = "已选",
                tint = accentColor,
                modifier = Modifier.size(21.dp),
            )
        }
    }
    HorizontalDivider(color = dividerColor)
}

@Composable
private fun Chip(
    text: String,
    active: Boolean,
    activeColor: Color = Palette.Text,
    inactiveColor: Color = Palette.Surface2,
    inactiveTextColor: Color = Palette.Text2,
    onClick: () -> Unit,
) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (active) activeColor else inactiveColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 9.dp),
    ) {
        Text(
            text,
            color = if (active) Color.White else inactiveTextColor,
            fontSize = 13.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

private fun trimSpeed(s: Float): String =
    if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()

/** 倍速徽标文案：一位小数（1.0/1.2 照参考图），1.25 这类保留原值不四舍五入 */
private fun speedBadgeText(s: Float): String =
    if (kotlin.math.abs(s * 10 - kotlin.math.round(s * 10)) < 0.001f) {
        String.format(java.util.Locale.US, "%.1f", s)
    } else {
        trimSpeed(s)
    }

/**
 * 封面升大图：喜马拉雅 xmcdn 图床带尺寸参数（columns/rows 或 _290x290），
 * 统一升到 1080，避免 290px 小图铺满全屏发糊；其他图床原样。
 */
internal fun upgradeCoverUrl(url: String): String {
    if (!url.contains("xmcdn.com")) return url
    var out = url
        .replace(Regex("columns=\\d+"), "columns=1080")
        .replace(Regex("rows=\\d+"), "rows=1080")
        .replace(Regex("([_/!\\-])(\\d+)x(\\d+)(?=[./])"), "$1" + "1080x1080")
        .replace(Regex("([?&](?:w|width)=)\\d+"), "$1" + "1080")
        .replace(Regex("([?&](?:h|height)=)\\d+"), "$1" + "1080")
    return out
}

