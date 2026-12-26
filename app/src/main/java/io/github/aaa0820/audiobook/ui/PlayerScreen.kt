package io.github.aaa0820.audiobook.ui

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

private enum class Panel { None, Chapters, Sleep, Speed, Skip, AudioFx }

/**
 * 简洁页控键图标（2026-12-26 照原图放大图量：播放三角 26×26dp 圆角宽三角、
 * 上下集 19.2×19.2dp 圆角竖线+三角；Material 图标字形尖且留白多，故自绘满框字形）。
 * 底部五图标同原图细线圆角风格（线宽约 1.8/24），小字保留认功能。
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
    quadraticBezierTo(3.2f, 2.2f, 3.2f, 4.6f)
    lineTo(3.2f, 19.4f)
    quadraticBezierTo(3.2f, 21.8f, 5.2f, 20.6f)
    lineTo(19.6f, 13.9f)
    quadraticBezierTo(21.6f, 12f, 19.6f, 10.1f)
    lineTo(5.2f, 3.4f)
    close()
}

/** 暂停：两根圆角竖条，与播放同视觉重量 */
private val SimplePauseIcon = simpleIcon("SimplePause") {
    moveTo(6.2f, 3.6f); horizontalLineTo(8.2f)
    quadraticBezierTo(9.6f, 3.6f, 9.6f, 5f); verticalLineTo(19f)
    quadraticBezierTo(9.6f, 20.4f, 8.2f, 20.4f); horizontalLineTo(6.2f)
    quadraticBezierTo(4.8f, 20.4f, 4.8f, 19f); verticalLineTo(5f)
    quadraticBezierTo(4.8f, 3.6f, 6.2f, 3.6f); close()
    moveTo(15.8f, 3.6f); horizontalLineTo(17.8f)
    quadraticBezierTo(19.2f, 3.6f, 19.2f, 5f); verticalLineTo(19f)
    quadraticBezierTo(19.2f, 20.4f, 17.8f, 20.4f); horizontalLineTo(15.8f)
    quadraticBezierTo(14.4f, 20.4f, 14.4f, 19f); verticalLineTo(5f)
    quadraticBezierTo(14.4f, 3.6f, 15.8f, 3.6f); close()
}

/** 上一集：圆角竖线（宽约总宽 1/6）+ 左指圆角三角 */
private val SimpleSkipPrevIcon = simpleIcon("SimpleSkipPrev") {
    moveTo(2.2f, 3.2f)
    quadraticBezierTo(2.2f, 1.8f, 3.6f, 1.8f)
    horizontalLineTo(4.4f)
    quadraticBezierTo(5.8f, 1.8f, 5.8f, 3.2f)
    verticalLineTo(20.8f)
    quadraticBezierTo(5.8f, 22.2f, 4.4f, 22.2f)
    horizontalLineTo(3.6f)
    quadraticBezierTo(2.2f, 22.2f, 2.2f, 20.8f)
    close()
    moveTo(20.6f, 4.6f)
    quadraticBezierTo(22f, 3.8f, 22f, 5.4f)
    verticalLineTo(18.6f)
    quadraticBezierTo(22f, 20.2f, 20.6f, 19.4f)
    lineTo(9.8f, 13.6f)
    quadraticBezierTo(8.4f, 12f, 9.8f, 10.4f)
    close()
}

/** 下一集：右指圆角三角 + 圆角竖线（上一集镜像） */
private val SimpleSkipNextIcon = simpleIcon("SimpleSkipNext") {
    moveTo(18.2f, 3.2f)
    quadraticBezierTo(18.2f, 1.8f, 19.6f, 1.8f)
    horizontalLineTo(20.4f)
    quadraticBezierTo(21.8f, 1.8f, 21.8f, 3.2f)
    verticalLineTo(20.8f)
    quadraticBezierTo(21.8f, 22.2f, 20.4f, 22.2f)
    horizontalLineTo(19.6f)
    quadraticBezierTo(18.2f, 22.2f, 18.2f, 20.8f)
    close()
    moveTo(3.4f, 4.6f)
    quadraticBezierTo(2f, 3.8f, 2f, 5.4f)
    verticalLineTo(18.6f)
    quadraticBezierTo(2f, 20.2f, 3.4f, 19.4f)
    lineTo(14.2f, 13.6f)
    quadraticBezierTo(15.6f, 12f, 14.2f, 10.4f)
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

/** 书架：细线圆角书签（同原图细线风格；已加书架仍用描边+强调色区分） */
private val SimpleBookmarkIcon = simpleIcon("SimpleBookmark", stroke = true) {
    moveTo(6.5f, 3.5f)
    horizontalLineTo(17.5f)
    verticalLineTo(20.5f)
    lineTo(12f, 16.2f)
    lineTo(6.5f, 20.5f)
    close()
}

/** 跳过头尾：细线双右三角（快进式，圆角描边） */
private val SimpleSkipIntroIcon = simpleIcon("SimpleSkipIntro", stroke = true) {
    moveTo(4f, 5.5f); lineTo(11f, 12f); lineTo(4f, 18.5f); close()
    moveTo(12.5f, 5.5f); lineTo(19.5f, 12f); lineTo(12.5f, 18.5f); close()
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

/** 参考图橙色（来源名/跳过头尾开启/播放键/进度点） */


/**
 * 播放器页（用户 2026-12-24 两张喜马拉雅沉浸参考图量着做）：
 * 上半封面大图约屏高 45%（1080 大图），下沿渐变融入封面取色深底；
 * 下半依次书名大字、章节名、字幕行（有才显示）、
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
    // 全部弹层（章节/倍速/定时）底压深 0.38 与背景分层，
    // 开关/选中态/当前集高亮用主色压深 0.18 后提亮 0.28 的同色；
    // 都从已动画的主色算，换书平滑过渡，底色够深保白字对比，不用固定白底蓝开关。
    val baseColor = rememberCoverBaseColor(book)
    val bgColor = darkenForContrast(baseColor, 0.55f)
    val sheetColor = darkenForContrast(baseColor, 0.38f)
    val sheetAccent = lighten(darkenForContrast(baseColor, 0.18f), 0.28f)

    Box(Modifier.fillMaxSize().background(bgColor)) {
        // 第二套「简洁」播放页（2026-12-26 参考图）：只换布局，状态/弹层/功能全共用；
        // 经典为默认，设置-外观-播放页样式切换
        if (vm.settings.playerStyle == PlayerStyle.Simple) {
            SimplePlayerContent(
                vm = vm, book = book, chapter = chapter, nextChapter = nextChapter,
                baseColor = baseColor, onPanel = { panel = it },
            )
        } else Column(Modifier.fillMaxSize()) {
            // 上半：封面全宽贴边约屏高 50%（照参考图量），下沿渐变融入取色深底。
            // 不再有低清内缩卡分支（2026-12-24 真机 v1.0.51 仍内缩的根因）：
            // AsyncImage 默认按约束取图、且与列表小图同 URL 时命中小图缓存，
            // drawable.intrinsicWidth<360 误触发模糊底+圆角卡；源图再小也全宽 Crop，
            // 并显式 ImageRequest size(1080) 绕开小图缓存、强制大图解码。
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.50f)) {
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
                            cleanBookTitle(book.title), color = Color.White.copy(alpha = 0.9f),
                            fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp,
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
                            modifier = Modifier.fillMaxSize(),
                            onError = { baseFailed = true },
                        )
                    }
                    // 上层大图：第 1 次升大图；失败回退原图绕缓存（升尺寸后部分图床 404）
                    val coverModel = remember(book.coverUrl, coverAttempt) {
                        if (coverAttempt == 0) {
                            coverRequest(context, book, upgradeCoverUrl(book.coverUrl), 0, sizePx = 1080)
                                .newBuilder().crossfade(200).build()
                        } else {
                            coverRequest(context, book, book.coverUrl, coverAttempt)
                        }
                    }
                    androidx.compose.runtime.key(coverAttempt) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            onError = {
                                if (coverAttempt < 2) coverAttempt++
                                else if (baseFailed) coverFailed = true
                            },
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
                // 顶部只留收起左（「更多」整个删掉，无在听人数、无分享假入口、不重复入口）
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
                }
            }
            // 下半：书名 / 章节名 / 字幕 / 功能行 / 进度 / 主控
            Column(
                Modifier.fillMaxWidth().weight(1f).navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = 18.dp),
            ) {
                if (vm.playerError != null || vm.playerBuffering) {
                    Text(
                        vm.playerError ?: "缓冲中…",
                        color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                // 换源候选（原「更多」里，按钮删后放失败提示下）：有候选才显示，可点选同集续播
                if (vm.switchingSource || vm.switchCandidates.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("换源", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                        if (vm.switchingSource) {
                            Text("正在找其他源…", color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp)
                        }
                        vm.switchCandidates.forEach { candidate ->
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { vm.manualSwitchSource(candidate) }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                Text(candidate.sourceName, color = Palette.HomeGoldLight, fontSize = 12.sp)
                            }
                        }
                    }
                }
                // 只保留书名和章节名（用户 2026-12-24）：第一行书名大字，
                // 第二行章节名，标签/作者/演播行全删；收藏标删（功能行已有加入书架）。
                // 两行居中（用户 2026-12-25「把字体放到中间」）；再往下移 14dp、
                // 字加大、书名强调金色（同日「往下点，字大点，强调色」）。
                Spacer(Modifier.height(14.dp))
                Text(
                    cleanBookTitle(book.title),
                    color = Palette.HomeGoldLight, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 36.sp,
                    modifier = Modifier.fillMaxWidth()
                        .clickable { vm.openDetail(book) },
                )
                Spacer(Modifier.height(10.dp))
                // 第二行章节名：剥掉与书名重复的前缀，只留集名
                Text(
                    stripChapterBookPrefix(
                        book.title,
                        chapter?.title ?: vm.playerChapterTitle
                            .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                    ),
                    color = Palette.HomeGoldLight.copy(alpha = 0.78f), fontSize = 17.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                vm.currentSubtitle?.let { subtitle ->
                    Spacer(Modifier.height(18.dp))
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp,
                        lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.weight(1f))
                // 功能行五入口带小字（照参考图）：定时 / 跳过头尾(开启橙色) / 倍速 / 目录 / 加入书架
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerLabeledTool(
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
                        icon = Icons.Rounded.FastForward,
                        label = "跳过头尾",
                        active = skipOn,
                        activeColor = Palette.HomeGoldLight,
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
                        icon = Icons.Rounded.Speed,
                        label = if (vm.player.speed != 1f) "倍速 ${speedBadgeText(vm.player.speed)}" else "倍速",
                        active = vm.player.speed != 1f,
                    ) { panel = Panel.Speed }
                    PlayerLabeledTool(
                        icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        label = "目录",
                        active = false,
                    ) { panel = Panel.Chapters }
                    val inShelf = vm.isInShelf(book.id)
                    PlayerLabeledTool(
                        icon = if (inShelf) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        label = if (inShelf) "已加书架" else "加入书架",
                        active = inShelf,
                    ) { vm.toggleShelf(book) }
                    PlayerLabeledTool(
                        icon = Icons.Rounded.GraphicEq,
                        label = "音效",
                        active = vm.settings.audioFxPreset != "original",
                        activeColor = Palette.HomeGoldLight,
                    ) { panel = Panel.AudioFx }
                }
                Spacer(Modifier.height(16.dp))
                // 进度条（照参考图整行，±15 移到底部主控两端）
                val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
                    ?: chapter?.durationSec ?: 0
                Column(Modifier.fillMaxWidth()) {
                    ProgressBar(
                        positionSec = vm.player.positionSec,
                        durationSec = durationSec,
                        onSeek = { vm.seek(it) },
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                        Text(
                            fmtTime(vm.player.positionSec),
                            color = Color.White.copy(alpha = 0.82f), fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            fmtTime(durationSec),
                            color = Color.White.copy(alpha = 0.82f), fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                // 主控（照参考图）：后退15 / 上一集 / 橙色大圆播放 / 下一集 / 前进15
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
                    PlayPauseButton(playing = vm.player.playing, buffering = vm.playerBuffering, iconColor = Color.White) {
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
                Text(notice, color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "撤销",
                    color = Palette.HomeGoldLight,
                    fontSize = 12.sp,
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
                        vm.downloadMessage?.let { msg ->
                            Text(msg, color = Palette.HomeGoldLight, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                        }
                        // 打开目录定位正在播放集（2026-12-25 真机：播第12集弹层却从第1集开始）：
                        // 按当前集在列表中的位置算初始滚动，首帧即居中，不先闪顶部再跳。
                        // key 带当前集+总集数：章节后加载到/切集后重开都重新定位。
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
                        LazyColumn(Modifier.height(380.dp), state = chapterListState) {
                            items(vm.currentChapters, key = { it.index }, contentType = { "chapter" }) { ch ->
                                val current = ch.index == vm.player.chapterIndex
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (current) {
                                                sheetAccent.copy(alpha = 0.20f)
                                            } else {
                                                Color.Transparent
                                            },
                                        )
                                        .clickable {
                                            vm.playBook(book, ch.index, 0, vm.currentChapters.toList())
                                            panel = Panel.None
                                        }
                                        .padding(vertical = 12.dp, horizontal = 8.dp),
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
                                        stripChapterBookPrefix(book.title, ch.title),
                                        fontSize = 14.sp,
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
                                    // 下载本集（原「更多」里，按钮删后放目录行尾，不重复入口）
                                    val downloaded = vm.isDownloaded(book.id, ch.index)
                                    IconButton(
                                        onClick = { vm.toggleDownload(book, ch) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                            contentDescription = if (downloaded) "已下载，点击删除" else "下载本集",
                                            tint = if (downloaded) sheetAccent else Color.White.copy(alpha = 0.7f),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            }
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
                                    active = vm.player.sleepMinutes == m &&
                                        vm.player.sleepEpisodes == 0,
                                    activeColor = sheetAccent,
                                    inactiveColor = Color.White.copy(alpha = 0.12f),
                                    inactiveTextColor = Color.White.copy(alpha = 0.78f),
                                ) { vm.setSleep(m) }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "按集数停（睡前听几集）",
                            color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp,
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
                                    inactiveColor = Color.White.copy(alpha = 0.12f),
                                    inactiveTextColor = Color.White.copy(alpha = 0.78f),
                                ) { vm.setSleepEpisodes(n) }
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
                    Panel.Skip -> {
                        SheetTitle("跳过头尾", Icons.Rounded.FastForward, iconTint = sheetAccent, textColor = Color.White)
                        Spacer(Modifier.height(8.dp))
                        // 识别状态（真数据）：识别中/已识别秒数/未识别回退手动
                        val detection = vm.skipDetection
                        Text(
                            when (vm.skipStatus) {
                                AppViewModel.SkipStatus.Analyzing -> "正在识别片头片尾…"
                                AppViewModel.SkipStatus.Ready -> "已识别：片头 ${fmtTime(detection?.introSec ?: 0)} · 片尾 ${fmtTime(detection?.outroSec ?: 0)}"
                                AppViewModel.SkipStatus.Failed -> "未识别到共同片头片尾，用手动秒数"
                                AppViewModel.SkipStatus.Unknown -> "打开自动识别后开始分析相邻几集"
                            },
                            color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(16.dp))
                        SkipSettingRow(
                            title = "自动跳片头",
                            auto = vm.settings.autoSkipIntro,
                            manualSec = vm.settings.skipIntroSec,
                            detectedSec = detection?.introSec,
                            accent = sheetAccent,
                            onAuto = { vm.setAutoSkipIntro(it) },
                            onManual = { vm.setManualSkipIntro(it) },
                        )
                        Spacer(Modifier.height(20.dp))
                        SkipSettingRow(
                            title = "自动跳片尾",
                            auto = vm.settings.autoSkipOutro,
                            manualSec = vm.settings.skipOutroSec,
                            detectedSec = detection?.outroSec,
                            accent = sheetAccent,
                            onAuto = { vm.setAutoSkipOutro(it) },
                            onManual = { vm.setManualSkipOutro(it) },
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "手动选秒数即切手动；长按功能行「跳过头尾」可快速开关。设置自动保存。",
                            color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                        )
                    }
                    Panel.AudioFx -> {
                        SheetTitle("音效", Icons.Rounded.GraphicEq, iconTint = sheetAccent, textColor = Color.White)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "软件音效，蓝牙也生效；原声为直通。当前：${AudioFxPresets.byId(vm.settings.audioFxPreset).name}",
                            color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp,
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
                                    inactiveColor = Color.White.copy(alpha = 0.12f),
                                    inactiveTextColor = Color.White.copy(alpha = 0.78f),
                                ) { vm.updateSettings { it.copy(audioFxPreset = preset.id) } }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "强度", color = Color.White, fontSize = 15.sp,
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
                            color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                        )
                    }
                    Panel.None -> Unit
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/**
 * 简洁播放页（用户 2026-12-26 选定第三张参考图，921×2048≈360×800dp 量比例）：
 * 边距 28dp、封面 304dp 方形圆角 8dp（2026-12-26 照原图对齐：书名顶距约 59dp、
 * 封面顶距约 185dp、字幕约 565dp、进度约 639dp、主控中心约 697dp，360×800dp 口径）；
 * 顶部左书名 21sp 常规粗细 + 章节 13sp 压灰，右上收起（参考图右上图标位，
 * 不做投屏假入口）；中间方形封面卡片（宽=屏宽-56dp、轻阴影）；
 * 封面下字幕当前行 15sp + 下一行 13sp 灰（无字幕不占位，弹性间距吸收）；
 * 细进度轨 3dp 可拖 + 时间两端 11sp；主控上一集/播放/下一集无圆底大图标；
 * 底部五功能图标+小字（定时/倍速/目录/书架/跳过头尾，全真功能，
 * 无弹幕/评论/订阅）。背景封面模糊+取色压暗（深色）/提亮（浅色，深字）。
 * 播放状态与弹层全复用经典页同一套，不复制状态。
 */
@Composable
private fun SimplePlayerContent(
    vm: AppViewModel,
    book: Book,
    chapter: Chapter?,
    nextChapter: Chapter?,
    baseColor: Color,
    onPanel: (Panel) -> Unit,
) {
    val dark = Palette.isDark
    val bg = if (dark) darkenForContrast(baseColor, 0.42f) else lighten(baseColor, 0.84f)
    val fg = if (dark) Color.White else Palette.Text
    val muted = if (dark) Color.White.copy(alpha = 0.48f) else Palette.Text2
    val accent = if (dark) Palette.HomeGoldLight else Palette.Primary
    val durationSec = vm.player.durationSec.toInt().takeIf { it > 0 }
        ?: chapter?.durationSec ?: 0
    val skipOn = vm.settings.autoSkipIntro || vm.settings.autoSkipOutro ||
        vm.settings.skipIntroSec > 0 || vm.settings.skipOutroSec > 0
    val inShelf = vm.isInShelf(book.id)

    Box(Modifier.fillMaxSize().background(bg)) {
        // 背景：封面大模糊 + 取色渐变罩，换书跟色（低 API 无模糊时只剩取色底，仍成立）
        if (book.coverUrl != null) {
            val context = LocalContext.current
            AsyncImage(
                model = remember(book.coverUrl) {
                    coverRequest(context, book, book.coverUrl, 0, sizePx = 256)
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(48.dp)
                    .graphicsLayer { alpha = if (dark) 0.92f else 0.5f },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                // 照原图：封面色大面积模糊透出，左上深、右侧亮的斜向渐变，不均匀压暗
                Brush.linearGradient(
                    0f to bg.copy(alpha = if (dark) 0.62f else 0.35f),
                    0.55f to bg.copy(alpha = if (dark) 0.18f else 0.12f),
                    1f to bg.copy(alpha = if (dark) 0.42f else 0.28f),
                ),
            ),
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 28.dp)
                .padding(top = 30.dp, bottom = 4.dp),
        ) {
            // 顶部：左书名纯书名+章节名，右上收起
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        cleanBookTitle(book.title),
                        color = fg, fontSize = 21.sp, fontWeight = FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 27.sp,
                        modifier = Modifier.clickable { vm.openDetail(book) },
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        stripChapterBookPrefix(
                            book.title,
                            chapter?.title ?: vm.playerChapterTitle
                                .ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" },
                        ),
                        color = muted, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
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
            // 换源候选与经典页同入口：有候选才显示
            if (vm.switchingSource || vm.switchCandidates.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("换源", color = muted, fontSize = 12.sp)
                    if (vm.switchingSource) {
                        Text("正在找其他源…", color = muted, fontSize = 12.sp)
                    }
                    vm.switchCandidates.forEach { candidate ->
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(fg.copy(alpha = 0.12f))
                                .clickable { vm.manualSwitchSource(candidate) }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(candidate.sourceName, color = accent, fontSize = 12.sp)
                        }
                    }
                }
            }
            // 弹性间距上多下少：封面和下半整体下移，底部不留空（2026-12-26 用户）
            Spacer(Modifier.weight(1.35f))
            // 方形封面卡片：升大图同经典页，失败回退原图，再失败书名占位
            var coverFailed by remember(book.coverUrl) { mutableStateOf(book.coverUrl == null) }
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .shadow(18.dp, RoundedCornerShape(8.dp))
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(book.coverColor)),
            ) {
                if (coverFailed) {
                    Text(
                        cleanBookTitle(book.title),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp,
                        modifier = Modifier.padding(24.dp),
                    )
                }
                if (book.coverUrl != null && !coverFailed) {
                    val context = LocalContext.current
                    var coverAttempt by remember(book.coverUrl) { mutableIntStateOf(0) }
                    val coverModel = remember(book.coverUrl, coverAttempt) {
                        if (coverAttempt == 0) {
                            coverRequest(context, book, upgradeCoverUrl(book.coverUrl), 0, sizePx = 1080)
                                .newBuilder().crossfade(200).build()
                        } else {
                            coverRequest(context, book, book.coverUrl, coverAttempt)
                        }
                    }
                    androidx.compose.runtime.key(coverAttempt) {
                        AsyncImage(
                            model = coverModel,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            onError = {
                                if (coverAttempt < 1) coverAttempt++
                                else coverFailed = true
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(0.65f))
            // 字幕两行：当前行亮、下一行灰；无字幕只留小间距不空一大块
            val subtitle = vm.currentSubtitle
            if (subtitle != null) {
                Text(
                    subtitle, color = fg, fontSize = 15.sp, lineHeight = 21.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                vm.nextSubtitle?.let { next ->
                    Spacer(Modifier.height(3.dp))
                    Text(
                        next, color = muted, fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(14.dp))
            } else {
                Spacer(Modifier.height(4.dp))
            }
            // 细进度轨 2dp 无拖动点照原图（触摸区 36dp 仍可拖），时间两端
            ProgressBar(
                positionSec = vm.player.positionSec,
                durationSec = durationSec,
                onSeek = { vm.seek(it) },
                trackHeight = 2.dp,
                activeColor = fg,
                trackColor = fg.copy(alpha = 0.28f),
                thumbColor = fg,
                thumbBorderColor = Color.Transparent,
                thumbBaseSize = 0f,
                showThumb = false,
                touchHeight = 36.dp,
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    fmtTime(vm.player.positionSec),
                    color = muted, fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    fmtTime(durationSec),
                    color = muted, fontSize = 11.sp,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            Spacer(Modifier.height(4.dp))
            // 主控三键无圆底（照原图放大图量）：播放字形26dp、上下集字形19.2dp、三键中心距约74dp（间距20dp），触控区保留好点
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkipButton(
                    icon = SimpleSkipPrevIcon, contentDescription = "上一集",
                    enabled = vm.player.chapterIndex > 0, tint = fg,
                    touchSize = 48.dp, iconSize = 20.dp,
                ) { vm.jumpChapter(-1) }
                Spacer(Modifier.width(20.dp))
                Box(
                    Modifier.size(60.dp).clip(CircleShape)
                        .clickable { vm.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (vm.playerBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(30.dp),
                            color = fg, strokeWidth = 3.dp,
                        )
                    } else Icon(
                        if (vm.player.playing) SimplePauseIcon else SimplePlayIcon,
                        contentDescription = if (vm.player.playing) "暂停" else "播放",
                        tint = fg,
                        modifier = Modifier.size(27.dp)
                            .offset(x = if (vm.player.playing) 0.dp else 1.dp),
                    )
                }
                Spacer(Modifier.width(20.dp))
                SkipButton(
                    icon = SimpleSkipNextIcon, contentDescription = "下一集",
                    enabled = nextChapter != null, tint = fg,
                    touchSize = 48.dp, iconSize = 20.dp,
                ) { vm.jumpChapter(1) }
            }
            Spacer(Modifier.height(16.dp))
            // 底部五功能（全真入口，弹层与经典页共用）
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SimplePlayerTool(
                    icon = SimpleTimerIcon,
                    label = when {
                        vm.player.sleepEpisodes > 0 -> "剩${vm.player.sleepEpisodes}集"
                        vm.player.sleepMinutes > 0 -> fmtTime(vm.player.sleepRemainSec)
                        else -> "定时"
                    },
                    active = vm.player.sleepMinutes > 0 || vm.player.sleepEpisodes > 0,
                    fg = fg, accent = accent,
                ) { onPanel(Panel.Sleep) }
                SimplePlayerTool(
                    icon = SimpleSpeedIcon,
                    label = if (vm.player.speed != 1f) {
                        "倍速 ${speedBadgeText(vm.player.speed)}"
                    } else {
                        "倍速"
                    },
                    active = vm.player.speed != 1f,
                    fg = fg, accent = accent,
                ) { onPanel(Panel.Speed) }
                SimplePlayerTool(
                    icon = SimpleListIcon,
                    label = "目录",
                    active = false,
                    fg = fg, accent = accent,
                ) { onPanel(Panel.Chapters) }
                SimplePlayerTool(
                    icon = SimpleBookmarkIcon,
                    label = if (inShelf) "已加书架" else "加入书架",
                    active = inShelf,
                    fg = fg, accent = accent,
                ) { vm.toggleShelf(book) }
                SimplePlayerTool(
                    icon = SimpleSkipIntroIcon,
                    label = "跳过头尾",
                    active = skipOn,
                    fg = fg, accent = accent,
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
                    icon = SimpleFxIcon,
                    label = "音效",
                    active = vm.settings.audioFxPreset != "original",
                    fg = fg, accent = accent,
                ) { onPanel(Panel.AudioFx) }
            }
        }
    }
}

/** 简洁页底部功能：图标 20dp + 小字 10sp，开启态强调色（经典页功能行同逻辑小一档） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimplePlayerTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    fg: Color,
    accent: Color,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) accent else fg.copy(alpha = 0.88f)
    Column(
        Modifier.width(48.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            label, color = tint, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/**
 * 进度条加粗好拖：8dp 粗轨（已播纯白 / 未播 28% 白，圆角端），
 * 拖动点 20dp 白圆、按住/拖动时放大到 26dp 并带轻阴影；
 * Slider 触摸区 48dp 高，手指不用精准压在细线上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgressBar(
    positionSec: Float,
    durationSec: Int,
    onSeek: (Float) -> Unit,
    // 简洁样式细轨参数；默认即经典粗轨白字版，经典页不变
    trackHeight: androidx.compose.ui.unit.Dp = 8.dp,
    activeColor: Color = Color.White,
    trackColor: Color = Color.White.copy(alpha = 0.28f),
    thumbColor: Color = Color.White,
    thumbBorderColor: Color = Palette.HomeGoldLight,
    thumbBaseSize: Float = 20f,
    touchHeight: androidx.compose.ui.unit.Dp = 48.dp,
    // 简洁页照原图只细线无拖动点（拖动功能保留）；经典页默认有拖动点不变
    showThumb: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val thumbSize by animateFloatAsState(
        targetValue = if (dragged || pressed) thumbBaseSize + 6f else thumbBaseSize,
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
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(36.dp)
                .graphicsLayer { if (forward) scaleX = -1f },
        )
        Text(
            "15",
            color = Color.White.copy(alpha = 0.95f), fontSize = 10.sp,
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
private fun PlayPauseButton(playing: Boolean, buffering: Boolean = false, iconColor: Color, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "playScale",
    )
    Box(
        Modifier.size(80.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Palette.HomeGoldLight)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = iconColor.copy(alpha = 0.14f)),
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(40.dp),
                color = iconColor, strokeWidth = 3.5.dp,
            )
        } else Icon(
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
    tint: Color = Color.White,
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

/** 功能行带小字入口（照参考图）：图标 28dp + 小字 13sp 中等字重，开启态橙色。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerLabeledTool(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = Color.White,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tint = if (active) activeColor else Color.White.copy(alpha = 0.92f)
    Column(
        Modifier.width(48.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(5.dp))
        Text(
            label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/** 跳过头尾自定义行：自动识别开关 + 手动秒数 chips + 5 秒步进（真生效落盘） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkipSettingRow(
    title: String,
    auto: Boolean,
    manualSec: Int,
    detectedSec: Int?,
    accent: Color,
    onAuto: (Boolean) -> Unit,
    onManual: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    auto && detectedSec != null -> "已识别 ${fmtTime(detectedSec)}，自动跳过"
                    auto -> "识别中或未识别到，暂用手动 ${manualSec} 秒"
                    manualSec > 0 -> "手动跳过 ${manualSec} 秒"
                    else -> "已关闭"
                },
                color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp,
            )
        }
        Switch(
            checked = auto,
            onCheckedChange = onAuto,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.22f),
                uncheckedBorderColor = Color.Transparent,
            ),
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
                inactiveColor = Color.White.copy(alpha = 0.12f),
                inactiveTextColor = Color.White.copy(alpha = 0.78f),
            ) { onManual(sec) }
        }
        // 自定义步进：每次 ±5 秒，0–180
        Chip(
            "−5s", active = false, activeColor = accent,
            inactiveColor = Color.White.copy(alpha = 0.12f),
            inactiveTextColor = Color.White.copy(alpha = 0.78f),
        ) { onManual((manualSec - 5).coerceAtLeast(0)) }
        Chip(
            "+5s", active = false, activeColor = accent,
            inactiveColor = Color.White.copy(alpha = 0.12f),
            inactiveTextColor = Color.White.copy(alpha = 0.78f),
        ) { onManual((manualSec + 5).coerceAtMost(180)) }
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
    // 不限图床：尺寸 token 一律升 1080（xmcdn columns/rows、_290x290、?w=&h= 等）。
    // 原先只认 xmcdn.com，封面来自其他源/无尺寸参数时原样返回、与列表同 URL
    // 命中小图缓存，是真机内缩卡的诱因之一。
    return url
        .replace(Regex("columns=\\d+"), "columns=1080")
        .replace(Regex("rows=\\d+"), "rows=1080")
        .replace(Regex("([_/!\\-])\\d+x\\d+(?=[./?&#]|$)"), "$1" + "1080x1080")
        .replace(Regex("([?&](?:w|width)=)\\d+"), "$1" + "1080")
        .replace(Regex("([?&](?:h|height)=)\\d+"), "$1" + "1080")
}
