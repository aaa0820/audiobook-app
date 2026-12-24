package io.github.aaa0820.audiobook.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Menu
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
 * 播放器页（用户 2026-12-24 拍板沉浸全屏封面，照喜马拉雅沉浸页）：
 * 封面铺满全屏裁切 + 底部渐变压暗；顶部只留收起/来源/更多；
 * 底部章节名大字、书名+已收藏标、字幕当前句（有字幕才显示）；
 * 点按封面显隐控制层（功能行定时/跳过头尾/倍速/目录/加入书架、
 * 进度、±15/上下集/大播放键，全部真功能）。无弹幕/在听人数。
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

    var controlsVisible by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(bgColor)) {
        if (book.coverUrl != null) {
            // 沉浸全屏封面：裁切填满，不模糊
            AsyncImage(
                model = book.coverUrl,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.fillMaxSize().padding(28.dp)) {
                Spacer(Modifier.weight(1f))
                Text(
                    book.title, color = Color.White.copy(alpha = 0.9f),
                    fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 52.sp,
                )
                Spacer(Modifier.weight(1.4f))
            }
        }
        // 底部渐变压暗保底部白字，顶部轻压保状态栏/顶栏可读
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.25f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.82f),
                ),
            ),
        )
        // 点按封面显隐控制层
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { controlsVisible = !controlsVisible },
        )

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(padding)
                .padding(horizontal = 24.dp)
                .padding(top = 14.dp, bottom = 20.dp),
        ) {
            // 顶部只留：收起左 / 来源胶囊 / 更多右（无弹幕、无在听人数）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.goBack() }, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "收起播放器",
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(30.dp),
                    )
                }
                if (book.sourceName.isNotEmpty()) {
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("来源：", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                        Text(book.sourceName, color = PlayerOrange, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { panel = Panel.More }, modifier = Modifier.offset(x = 12.dp)) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多",
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
            if (vm.playerError != null || vm.playerLoading) {
                Spacer(Modifier.height(4.dp))
                Text(
                    vm.playerError ?: "正在加载…",
                    color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                )
            }
            Spacer(Modifier.weight(1f))
            // 底部信息（控制层隐藏时仍显示，照沉浸页）：章节大字、书名+已收藏、字幕句
            Text(
                chapter?.title ?: vm.playerChapterTitle
                    .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 36.sp,
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { vm.openDetail(book) }
                    .padding(vertical = 2.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    book.title,
                    color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (vm.isInShelf(book.id)) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text("已收藏", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
                    }
                }
            }
            val byline = listOf(book.author, book.narrator)
                .filter { it.isNotEmpty() }.joinToString(" · ")
            if (byline.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    byline, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            vm.currentSubtitle?.let { subtitle ->
                Spacer(Modifier.height(16.dp))
                Text(
                    subtitle,
                    color = Color.White.copy(alpha = 0.92f), fontSize = 17.sp,
                    lineHeight = 25.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            // 控制层：点按封面显隐
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column {
            Spacer(Modifier.height(20.dp))
            // 功能行五入口：定时/跳过头尾（开启橙）/倍速/目录/加入书架
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                BottomTool(
                    icon = Icons.Rounded.Timer,
                    label = if (vm.player.sleepMinutes > 0) {
                        fmtTime(vm.player.sleepRemainSec)
                    } else {
                        "定时"
                    },
                    active = vm.player.sleepMinutes > 0,
                    modifier = Modifier.weight(1f),
                ) { panel = Panel.Sleep }
                val skipOn = vm.settings.autoSkipIntro || vm.settings.autoSkipOutro
                BottomTool(
                    icon = Icons.Rounded.FastForward,
                    label = "跳过头尾",
                    active = skipOn,
                    activeColor = PlayerOrange,
                    modifier = Modifier.weight(1f),
                ) {
                    vm.setAutoSkipIntro(!skipOn)
                    vm.setAutoSkipOutro(!skipOn)
                }
                BottomTool(
                    icon = Icons.Rounded.Speed,
                    label = if (vm.player.speed != 1f) "${trimSpeed(vm.player.speed)}x" else "倍速",
                    active = vm.player.speed != 1f,
                    modifier = Modifier.weight(1f),
                ) { panel = Panel.Speed }
                BottomTool(
                    icon = Icons.Rounded.Menu,
                    label = "目录",
                    active = false,
                    modifier = Modifier.weight(1f),
                ) { panel = Panel.Chapters }
                val inShelf = vm.isInShelf(book.id)
                BottomTool(
                    icon = if (inShelf) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    label = if (inShelf) "已加书架" else "加入书架",
                    active = inShelf,
                    activeColor = PlayerOrange,
                    modifier = Modifier.weight(1f),
                ) { vm.toggleShelf(book) }
            }
            Spacer(Modifier.height(14.dp))
            // 进度条大圆点、两端当前/总时长
            val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
                ?: chapter?.durationSec ?: 0
            ProgressBar(
                positionSec = vm.player.positionSec,
                durationSec = durationSec,
                onSeek = { vm.seek(it) },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    fmtTime(vm.player.positionSec),
                    color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    fmtTime(durationSec),
                    color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Spacer(Modifier.height(16.dp))
            // 控制行：-15 / 上一集 / 大橙圆播放 / 下一集 / +15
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
                PlayPauseButton(playing = vm.player.playing, iconColor = Color.White) {
                    vm.togglePlay()
                }
                SkipButton(
                    icon = Icons.Rounded.SkipNext, contentDescription = "下一集",
                    enabled = nextChapter != null,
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
        targetValue = if (dragged || pressed) 24f else 20f,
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
                    .background(PlayerOrange)
                    .padding(3.dp)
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
        Modifier.size(76.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(PlayerOrange)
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
            modifier = Modifier.size(40.dp)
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

/**
 * 底部四入口：等宽均分、图标 24dp + 小字 11sp；
 * 开启态 = 图标小字全白 + 标签下 4dp 小圆点（五格都预留圆点位，不跳动），
 * 未开启整体压到 55% 白；点按缩放 0.92 + 圆角波纹。
 */
@Composable
private fun BottomTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = Color.White,
    badge: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "bottomToolScale",
    )
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = Color.White.copy(alpha = 0.18f)),
                onClick = onClick,
            )
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) activeColor else Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(25.dp),
            )
            if (badge) {
                // 定时开启标识：图标右上角小圆点（描一圈背景色，与图标分开）
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-3).dp)
                        .size(8.dp).clip(CircleShape)
                        .background(Color(0xFF2A3442))
                        .padding(1.5.dp).clip(CircleShape)
                        .background(Color(0xFFFFC24B)),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            color = if (active) activeColor else Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.size(4.dp).clip(CircleShape)
                .background(
                    if (active) activeColor else Color.Transparent,
                ),
        )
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
