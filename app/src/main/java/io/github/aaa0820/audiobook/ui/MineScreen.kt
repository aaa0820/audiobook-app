package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.DAILY_GOAL_OPTIONS
import io.github.aaa0820.audiobook.data.Levels
import io.github.aaa0820.audiobook.data.fmtListenParts
import io.github.aaa0820.audiobook.data.fmtListenShort
import io.github.aaa0820.audiobook.data.goalEncouragement
import io.github.aaa0820.audiobook.data.goalPercent
import io.github.aaa0820.audiobook.data.toBook

/**
 * 「我的」（2026-12-25 照 ts-agk 参考图）：浅灰底、浅灰渐变大圆角卡。
 * 全部真数据：历史「书+天」行汇总（vm.mineStats）——今日/近7天/累计/
 * 听过本数/一周柱状/按源分析/按书排行；每日目标是真设置
 * （settings.dailyGoalMinutes，默认 30 分），目标环百分比真算。
 * 用户 2026-12-25 红圈删底部入口列表：插件走首页源胶囊、历史走书架、
 * 头像行整行进编辑资料（换头像/改名字，等级入口在编辑页），设置在首页顶行右钮（唯一入口）。
 * 尺寸量图换算（921px≈360dp）：卡边距 15dp、圆角 18dp、目标环 64dp、
 * 三小卡高约 62dp、环形图 92dp、目标胶囊高 32dp。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MineScreen(vm: AppViewModel, padding: PaddingValues) {
    val growth = vm.growth
    val level = Levels.of(growth.total)
    val next = Levels.next(growth.total)
    val mine = vm.mineStats
    val goalMin = vm.settings.dailyGoalMinutes
    val goalPct = goalPercent(mine.todaySec, goalMin)
    LazyColumn(
        state = vm.profileListState,
        modifier = Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg),
        contentPadding = PaddingValues(
            start = 15.dp, end = 15.dp, top = 10.dp,
            bottom = UiTokens.BottomContentPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            // 顶栏「‹ 我的」，返回回首页（底栏页）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回",
                    tint = Palette.Text,
                    modifier = Modifier.size(24.dp)
                        .clip(CircleShape)
                        .clickable { vm.selectTab(Screen.Home) }
                        .padding(2.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text("我的", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
            }
        }
        item {
            // 头像/昵称/等级小行：整行点进编辑资料换头像和名字；与统计卡同中性灰色调
            // （2026-12-25 用户「听友这块同色调」：不用等级绿框/蓝灰头像底）
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Palette.AccentSoft, Palette.Surface),
                        ),
                    )
                    .border(1.dp, Palette.HomeOutline, RoundedCornerShape(16.dp))
                    .clickable { vm.screen = Screen.ProfileEdit }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MineAvatar(vm.account.nickname, vm.avatarFile)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            vm.account.nickname, fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold, color = Palette.AccentText,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(Palette.AccentSoft)
                                .border(1.dp, Palette.AccentLight, RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                "LV${level.lv} ${level.title}",
                                color = Palette.AccentText, fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { Levels.progressInLevel(growth.total) },
                        modifier = Modifier.fillMaxWidth().height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = Palette.PrimaryText,
                        trackColor = Palette.AccentSoft,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        if (next != null) {
                            "成长值 ${growth.total} · 距 LV${next.lv} ${next.title} 还差 ${next.threshold - growth.total}"
                        } else {
                            "成长值 ${growth.total} · 已满级"
                        },
                        color = Palette.AccentText.copy(alpha = 0.75f), fontSize = 12.sp,
                    )
                }
                Icon(
                    Icons.Rounded.ChevronRight, contentDescription = "编辑资料",
                    tint = Palette.AccentText.copy(alpha = 0.75f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        item {
            // 喜马账号卡：登录后头像昵称UID+关注/粉丝/订阅/收藏四计数
            XimalayaAccountCard(vm)
        }
        item {
            // 今日收听大卡：大字时长 + 目标环 + 三小卡 + 一周柱状
            MineCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("今日收听", fontSize = 13.sp, color = Palette.AccentText)
                        Spacer(Modifier.height(4.dp))
                        val (num, unit) = fmtListenParts(mine.todaySec)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                num, fontSize = 36.sp, fontWeight = FontWeight.Bold,
                                color = Palette.AccentText,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                unit, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                color = Palette.AccentText,
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            goalEncouragement(mine.todaySec, goalMin),
                            fontSize = 13.sp, color = Palette.Muted,
                        )
                    }
                    GoalRing(goalPct)
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MineMiniStat(fmtListenParts(mine.weekSec), "本周", Modifier.weight(1f))
                    MineMiniStat(fmtListenParts(mine.totalSec), "累计", Modifier.weight(1f))
                    MineMiniStat("${mine.bookCount}" to "本", "听过", Modifier.weight(1f))
                }
                Spacer(Modifier.height(18.dp))
                WeekBars(mine.week.map { it.label to it.sec }, mine.week.map { it.isToday })
                Spacer(Modifier.height(10.dp))
                Text(
                    "数据仅保存在本机 · 每日目标 $goalMin 分钟",
                    fontSize = 12.sp, color = Palette.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            // 收听类型分析：按源环形图 + 明细（真数据）
            MineCard {
                MineCardTitle("收听类型分析")
                Spacer(Modifier.height(14.dp))
                if (mine.bySource.isEmpty()) {
                    Text("暂无收听记录", fontSize = 13.sp, color = Palette.Muted)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SourceDonut(
                            mine.bySource.map { it.sec },
                            fmtListenParts(mine.totalSec),
                        )
                        Spacer(Modifier.width(18.dp))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            mine.bySource.take(6).forEachIndexed { i, s ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(9.dp).clip(CircleShape)
                                            .background(MINE_SOURCE_COLORS[i % MINE_SOURCE_COLORS.size]),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        s.name, fontSize = 14.sp, color = Palette.Text,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        "${s.percent}%", fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Palette.AccentText,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        fmtListenShort(s.sec), fontSize = 13.sp,
                                        color = Palette.Muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            // 收听排行：按书累计时长（书名已净化），点进详情
            MineCard {
                MineCardTitle("收听排行")
                if (mine.ranking.isEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("暂无收听记录", fontSize = 13.sp, color = Palette.Muted)
                } else {
                    mine.ranking.forEachIndexed { i, b ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    vm.history.firstOrNull { it.bookKey == b.bookKey }
                                        ?.let { vm.openDetail(it.toBook()) }
                                }
                                .padding(top = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape)
                                    .background(
                                        if (i < 3) Palette.AccentLight
                                        else Palette.AccentSoft,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${i + 1}", fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (i < 3) Palette.RankText
                                    else Palette.AccentText,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    b.title, fontSize = 15.sp, color = Palette.Text,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${fmtListenShort(b.sec)} · ${b.percent}%",
                                    fontSize = 12.sp, color = Palette.Muted,
                                )
                            }
                            Icon(
                                Icons.Rounded.ChevronRight, contentDescription = null,
                                tint = Palette.Muted, modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        item {
            // 每日目标：真设置，点选即存本机，目标环随之重算
            MineCard {
                MineCardTitle("每日目标")
                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DAILY_GOAL_OPTIONS.forEach { m ->
                        val active = m == goalMin
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (active) Palette.AccentSoft else Palette.Surface,
                                )
                                .border(
                                    1.dp,
                                    if (active) Palette.AccentLight else Palette.HomeOutline,
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable {
                                    vm.updateSettings { it.copy(dailyGoalMinutes = m) }
                                }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "$m 分", fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                color = if (active) Palette.AccentText else Palette.Muted,
                            )
                        }
                    }
                }
            }
        }
    }

}

private val MINE_SOURCE_COLORS get() = Palette.ChartColors

/**
 * 「我的」头像：浅砖红环 + 自定义头像图（无图时砖红渐变底+昵称首字），
 * 右下小相机角标只作提示；整行一个入口进编辑资料，头像本身不单独点击。
 */
@Composable
private fun MineAvatar(nickname: String, avatarFile: java.io.File?) {
    Box(Modifier.size(48.dp)) {
        Box(
            Modifier.size(44.dp)
                .clip(CircleShape)
                .background(Palette.AccentLight)
                .padding(2.5.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(Palette.AccentLight, Palette.Accent),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                nickname.take(1).ifEmpty { "听" },
                // 砖红渐变底上走 OnPrimary（浅色白字/深色近黑字）保对比
                color = Palette.OnPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            )
            if (avatarFile != null) {
                AsyncImage(
                    model = avatarFile,
                    contentDescription = "头像",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd)
                .offset(x = (-1).dp, y = (-1).dp)
                .size(17.dp)
                .clip(CircleShape)
                .background(Palette.Accent)
                .border(1.5.dp, Palette.Surface, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.PhotoCamera, contentDescription = null,
                tint = Palette.OnPrimary, modifier = Modifier.size(10.dp),
            )
        }
    }
}

/** 浅灰渐变大圆角卡（照参考图） */
@Composable
private fun MineCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Palette.AccentSoft, Palette.Surface),
                ),
            )
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun MineCardTitle(title: String) {
    Text(
        title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
        color = Palette.AccentText,
    )
}

/** 目标进度环：百分比真算，环弧截断到 100% */
@Composable
private fun GoalRing(percent: Int) {
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Palette.HomeOutline,
                startAngle = -90f, sweepAngle = 360f, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val sweep = 360f * percent.coerceIn(0, 100) / 100f
            if (sweep > 0f) {
                drawArc(
                    color = Palette.PrimaryText,
                    startAngle = -90f, sweepAngle = sweep, useCenter = false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$percent%", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = Palette.AccentText,
            )
            Text("目标", fontSize = 11.sp, color = Palette.Muted)
        }
    }
}

@Composable
private fun MineMiniStat(parts: Pair<String, String>, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                parts.first, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                color = Palette.Text,
            )
            Spacer(Modifier.width(2.dp))
            Text(
                parts.second, fontSize = 12.sp, color = Palette.Muted,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 12.sp, color = Palette.Muted)
    }
}

/** 一周柱状：近 7 天（含今天），今天深灰柱，其余浅灰/浅线，高度按周内最大真算 */
@Composable
private fun WeekBars(days: List<Pair<String, Int>>, isToday: List<Boolean>) {
    val maxSec = days.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth()) {
        days.forEachIndexed { i, (label, sec) ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.height(44.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val h = if (sec <= 0) 3.dp
                    else (10 + 34 * sec / maxSec).dp
                    Box(
                        Modifier.width(22.dp).height(h)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                when {
                                    isToday[i] -> Palette.PrimaryText
                                    sec > 0 -> Palette.AccentLight
                                    else -> Palette.HomeOutline
                                },
                            ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    label, fontSize = 12.sp,
                    fontWeight = if (isToday[i]) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday[i]) Palette.AccentText else Palette.Muted,
                )
            }
        }
    }
}

/** 按源环形图：中心总时长，弧段按各源占比真算 */
@Composable
private fun SourceDonut(secs: List<Int>, totalParts: Pair<String, String>) {
    Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 15.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val total = secs.sum().coerceAtLeast(1)
            var start = -90f
            secs.forEachIndexed { i, sec ->
                val sweep = 360f * sec / total
                if (sweep > 0f) {
                    drawArc(
                        color = MINE_SOURCE_COLORS[i % MINE_SOURCE_COLORS.size],
                        startAngle = start, sweepAngle = sweep, useCenter = false,
                        topLeft = Offset(inset, inset), size = arcSize,
                        style = Stroke(width = stroke),
                    )
                }
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    totalParts.first, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    color = Palette.AccentText,
                )
                Text(
                    totalParts.second, fontSize = 11.sp, color = Palette.AccentText,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Text("总时长", fontSize = 11.sp, color = Palette.Muted)
        }
    }
}
