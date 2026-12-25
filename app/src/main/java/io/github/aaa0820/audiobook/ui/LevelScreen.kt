package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.LevelDef
import io.github.aaa0820.audiobook.data.Levels
import kotlin.math.abs

/**
 * 等级页（照用户 2026-12-24 参考图「我的等级」简单干净版）：
 * 顶部返回+我的等级+规则；六边形称号徽章横滑看相邻等级（本地绘制）；
 * 昵称、大字 LVx 称号、成长值进度+已收听天数+明细；权益卡只做本地化妆
 * （头像框/昵称徽章/称号展示，不要月票/折扣/购买）；每日任务进度真算、
 * 完成打勾、成长值真加。假账号只存本机。
 */
@Composable
fun LevelScreen(vm: AppViewModel, padding: PaddingValues) {
    val growth = vm.growth
    val current = Levels.of(growth.total)
    val next = Levels.next(growth.total)
    val stats = vm.stats
    val pagerState = rememberPagerState(
        initialPage = current.lv - 1,
        pageCount = { Levels.all.size },
    )
    val viewed = Levels.all[pagerState.currentPage]
    var showRules by remember { mutableStateOf(false) }
    var showDetail by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding)
            .background(Color(current.colorLight).copy(alpha = 0.45f)),
        // 顶部留白与首页一致（18dp）；状态栏安全区由 AppRoot statusBarsPadding 统一吃
        contentPadding = PaddingValues(top = 18.dp, bottom = 36.dp),
    ) {
        item {
            Box(Modifier.padding(horizontal = 10.dp)) {
                SubPageHead("我的等级", onBack = { vm.goBack() }) {
                    Text(
                        "规则", fontSize = 15.sp, lineHeight = 22.sp,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.clickable { showRules = true }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // 徽章横滑：左右露出相邻等级，当前页放大；高度留足缩放余量不溢出压标题
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 96.dp),
                pageSpacing = 18.dp,
                modifier = Modifier.fillMaxWidth().height(204.dp),
            ) { page ->
                val offset = abs(
                    (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction,
                ).coerceAtMost(1f)
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            val scale = 1f - offset * 0.22f
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - offset * 0.45f
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LevelBadge(Levels.all[page], Modifier.size(172.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Levels.all.indices.forEach { i ->
                    Box(
                        Modifier.size(if (i == pagerState.currentPage) 7.dp else 6.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pagerState.currentPage) {
                                    Color(current.colorDeep)
                                } else {
                                    Palette.Outline
                                },
                            ),
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(18.dp))

            Column(Modifier.padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(vm.account.nickname, vm.account.avatarColor, current, 30.dp, vm.avatarFile)
                    Spacer(Modifier.width(9.dp))
                    Text(vm.account.nickname, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    if (viewed.lv == current.lv) {
                        Spacer(Modifier.width(8.dp))
                        Text("当前等级", color = Palette.accentOnBg(current.colorDeep), fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "LV${viewed.lv} ${viewed.title}",
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { Levels.progressInLevel(growth.total) },
                    modifier = Modifier.fillMaxWidth().height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = Palette.accentOnBg(current.colorDeep),
                    trackColor = Color(current.colorLight),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "已收听${stats.listenDays}天，已获得${growth.total}" +
                            (next?.let { "/${it.threshold}" } ?: "") + "成长值",
                        color = Palette.Text2, fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        Modifier.clickable { showDetail = true }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("明细", color = Palette.Text2, fontSize = 13.sp)
                        Icon(
                            Icons.Rounded.ChevronRight, contentDescription = null,
                            tint = Palette.Muted, modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (viewed.lv > current.lv) {
                    Text(
                        "距 LV${viewed.lv} ${viewed.title} 还差 ${viewed.threshold - growth.total} 成长值",
                        color = Palette.Muted, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            // 权益卡（本地化妆，无月票/折扣/购买）
            Column(
                Modifier.padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Palette.Surface)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "我的 LV${viewed.lv} 权益",
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (viewed.lv > current.lv) {
                        Icon(
                            Icons.Rounded.Lock, contentDescription = null,
                            tint = Palette.Muted, modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("未解锁", color = Palette.Muted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth()) {
                    BenefitCell(
                        Icons.Rounded.Face, "${viewed.title}头像框",
                        "LV${viewed.lv} 尊享", viewed, Modifier.weight(1f),
                    )
                    BenefitCell(
                        Icons.Rounded.MilitaryTech, "昵称徽章",
                        "LV${viewed.lv} ${viewed.title}", viewed, Modifier.weight(1f),
                    )
                    BenefitCell(
                        Icons.Rounded.EmojiEvents, "称号展示",
                        "成就页显示", viewed, Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))

            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("每日任务", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    "完成任务加成长值，每天零点刷新",
                    color = Palette.Muted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
        }
        items(vm.tasks.size, key = { vm.tasks[it].title }, contentType = { "task" }) { i ->
            val task = vm.tasks[i]
            Column(
                Modifier.padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Palette.Surface)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(task.title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "+${task.reward}",
                                color = Palette.accentOnBg(current.colorDeep),
                                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            "${task.desc} · ${task.progress}/${task.target}",
                            color = Palette.Muted, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    if (task.done) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Check, contentDescription = null,
                                tint = Palette.accentOnBg(current.colorDeep),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                "已完成", color = Palette.accentOnBg(current.colorDeep),
                                fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            )
                        }
                    } else {
                        Box(
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .background(Color(current.colorLight))
                                .clickable {
                                    vm.tab = if (task.id == "shelf1") {
                                        Screen.Shelf
                                    } else {
                                        Screen.Home
                                    }
                                    vm.screen = vm.tab
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                task.actionLabel, color = Palette.accentOnBg(current.colorDeep),
                                fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
                    .clickable { vm.screen = Screen.Achievement },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.EmojiEvents, contentDescription = null,
                    tint = Palette.Text2, modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text("收听成就", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Icon(
                    Icons.Rounded.ChevronRight, contentDescription = null,
                    tint = Palette.Muted, modifier = Modifier.size(19.dp),
                )
            }
        }
    }

    if (showRules) {
        AlertDialog(
            onDismissRequest = { showRules = false },
            title = { Text("等级规则") },
            text = {
                Column {
                    Text(
                        "成长值 = 累计收听分钟（1 分钟 1 点）+ 累计收听天数 × 20" +
                            " + 听完集数 × 5 + 每日任务奖励累计。",
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Levels.all.forEach { lv ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(
                                "LV${lv.lv} ${lv.title}", fontSize = 13.sp,
                                fontWeight = if (lv.lv == current.lv) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (lv.threshold == 0) "起始" else "${lv.threshold} 成长值",
                                color = Palette.Muted, fontSize = 13.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "权益是本地化妆（头像框/昵称徽章/称号展示），账号与等级只存本机，不联网。",
                        color = Palette.Muted, fontSize = 12.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showRules = false }) { Text("知道了") }
            },
        )
    }
    if (showDetail) {
        AlertDialog(
            onDismissRequest = { showDetail = false },
            title = { Text("成长值明细") },
            text = {
                Column {
                    DetailRow("收听时长", "${growth.listenMinutes} 分钟", "+${growth.fromMinutes}")
                    DetailRow("收听天数", "${growth.listenDays} 天 × 20", "+${growth.fromDays}")
                    DetailRow("听完集数", "${growth.finishedEpisodes} 集 × 5", "+${growth.fromFinished}")
                    DetailRow("每日任务奖励", "累计", "+${growth.taskBonus}")
                    HorizontalDivider(
                        color = Palette.Outline,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    DetailRow("成长值合计", "LV${current.lv} ${current.title}", "${growth.total}", bold = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetail = false }) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun DetailRow(label: String, detail: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            label, fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        Text(detail, color = Palette.Muted, fontSize = 13.sp)
        Spacer(Modifier.width(14.dp))
        Text(
            value, fontSize = 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun BenefitCell(
    icon: ImageVector,
    title: String,
    sub: String,
    level: LevelDef,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(54.dp).clip(CircleShape)
                .background(Color(level.colorLight)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, contentDescription = null,
                tint = Palette.accentOnBg(level.colorDeep), modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = Palette.Muted, fontSize = 11.sp)
    }
}

/**
 * 等级徽章本地绘制（照参考图六边形+称号竖排+人物剪影+底部水波）：
 * 六边形底色随等级，称号两字竖排圆标在左上，人物剪影居中深色。
 */
@Composable
fun LevelBadge(level: LevelDef, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val hex = Path().apply {
                moveTo(w * 0.28f, 0f)
                lineTo(w * 0.72f, 0f)
                lineTo(w, h * 0.5f)
                lineTo(w * 0.72f, h)
                lineTo(w * 0.28f, h)
                lineTo(0f, h * 0.5f)
                close()
            }
            drawPath(hex, Color.White)
            val inner = Path().apply {
                moveTo(w * 0.30f, h * 0.035f)
                lineTo(w * 0.70f, h * 0.035f)
                lineTo(w * 0.965f, h * 0.5f)
                lineTo(w * 0.70f, h * 0.965f)
                lineTo(w * 0.30f, h * 0.965f)
                lineTo(w * 0.035f, h * 0.5f)
                close()
            }
            drawPath(inner, Color(level.colorLight))
            // 底部水波
            val waveColor = Color(level.colorDeep).copy(alpha = 0.22f)
            for (row in 0..2) {
                val y = h * (0.78f + row * 0.07f)
                val wave = Path().apply {
                    moveTo(w * 0.18f, y)
                    var x = w * 0.18f
                    while (x < w * 0.82f) {
                        quadraticBezierTo(x + w * 0.04f, y - h * 0.035f, x + w * 0.08f, y)
                        x += w * 0.08f
                    }
                }
                drawPath(wave, waveColor, style = Stroke(width = 2.2f))
            }
            // 人物剪影：帽 + 头 + 长袍
            val deep = Color(level.colorDeep)
            val cx = w * 0.55f
            // 帽
            drawRect(deep, Offset(cx - w * 0.075f, h * 0.20f), androidx.compose.ui.geometry.Size(w * 0.15f, h * 0.055f))
            drawRect(deep, Offset(cx - w * 0.045f, h * 0.145f), androidx.compose.ui.geometry.Size(w * 0.09f, h * 0.06f))
            // 头
            drawCircle(Color.White.copy(alpha = 0.95f), w * 0.058f, Offset(cx, h * 0.30f))
            // 长袍
            val robe = Path().apply {
                moveTo(cx - w * 0.09f, h * 0.375f)
                lineTo(cx + w * 0.09f, h * 0.375f)
                lineTo(cx + w * 0.20f, h * 0.52f)
                lineTo(cx + w * 0.13f, h * 0.90f)
                lineTo(cx - w * 0.13f, h * 0.90f)
                lineTo(cx - w * 0.20f, h * 0.52f)
                close()
            }
            drawPath(robe, deep)
            // 袖口留白
            val sleeve = Path().apply {
                moveTo(cx - w * 0.045f, h * 0.56f)
                lineTo(cx + w * 0.045f, h * 0.56f)
                lineTo(cx + w * 0.035f, h * 0.66f)
                lineTo(cx - w * 0.035f, h * 0.66f)
                close()
            }
            drawPath(sleeve, Color.White.copy(alpha = 0.92f))
        }
        // 称号竖排圆标
        Column(
            Modifier.align(Alignment.TopStart).offset(x = 34.dp, y = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            level.title.forEach { ch ->
                Box(
                    Modifier.size(27.dp).clip(CircleShape)
                        .background(Color(level.colorDeep).copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ch.toString(), color = Color.White, fontSize = 14.sp)
                }
                Spacer(Modifier.height(3.dp))
            }
        }
    }
}
