package io.github.aaa0820.audiobook.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.Levels
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.data.fmtListen
import io.github.aaa0820.audiobook.data.fmtListenLong
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.launch

/**
 * 收听成就页（照用户 2026-12-24 参考图简单干净版）：顶部返回+收听成就+分享图标；
 * 累计收听大字真算自历史；「我的书架」三列封面网格，书名一行省略、
 * 进度细条、该书收听时长；点书进详情。底部「晒我的收听成就」本地生成
 * 分享图+文案走系统分享。不要公开开关/喜马DNA等平台元素。
 *
 * 口径：累计 = 历史 listenedSec 合计；每本书时长 = 该书历史 listenedSec；
 * 进度 = (书架已听集数 + 本集进度) / 总集数（本集进度取同集历史记录，无则 0）。
 */
@Composable
fun AchievementScreen(vm: AppViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val stats = vm.stats
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sharing by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    // 分享图绘制+PNG 压缩+写文件走 IO（900x1200 主线程做会卡一帧以上），
    // 防连点重复生成
    val share = {
        if (!sharing) {
            sharing = true
            scope.launch {
                try {
                    shareAchievement(context, vm)
                } finally {
                    sharing = false
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().padding(padding)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 104.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
        ) {
            item(span = { GridItemSpan(3) }) {
                Column {
                    SubPageHead("收听成就", onBack = { vm.goBack() }) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(999.dp))
                                .clickable { share() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.IosShare, contentDescription = "分享成就",
                                tint = Palette.Text, modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("累计收听", color = Palette.Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        fmtListenLong(stats.totalSec),
                        fontSize = 34.sp, fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    val level = Levels.of(vm.growth.total)
                    Text(
                        "${vm.account.nickname} · LV${level.lv} ${level.title} · 连续收听 ${stats.streakDays} 天",
                        color = Palette.Muted, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    // 统计并入成就页（我的页已删）：今日/累计/连续真算自历史
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(fmtListen(stats.todaySec), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("今日收听", color = Palette.Muted, fontSize = 12.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(fmtListen(stats.totalSec), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("累计收听", color = Palette.Muted, fontSize = 12.sp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("${stats.streakDays} 天", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text("连续收听", color = Palette.Muted, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = Palette.Outline)
                    Spacer(Modifier.height(14.dp))
                    Text("我的书架", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (vm.shelf.isEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    Text(
                        "书架还是空的，去首页挑一本加入书架吧",
                        color = Palette.Muted, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 20.dp),
                    )
                }
            }
            items(vm.shelf, key = { it.key }, contentType = { "shelfBook" }) { item ->
                val book = item.toBook()
                val listenedSec = vm.listenedSecOf(item.key)
                val progress = item.progress.coerceIn(0f, 1f)
                Column(Modifier.clickable { vm.openDetail(book) }) {
                    Cover(
                        book, 0.dp, 0.dp, titleSize = 13,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        cleanBookTitle(book.title), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = Palette.PrimaryText,
                        trackColor = Palette.Surface2,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        fmtListenLong(listenedSec),
                        color = Palette.Muted, fontSize = 11.sp,
                    )
                }
            }
        }
        // 底部晒成就按钮（灰色大胶囊，本地生成分享图）
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Palette.Bg)
                .padding(horizontal = 28.dp, vertical = 16.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Palette.Primary)
                    .clickable { share() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "晒我的收听成就", color = Palette.OnPrimary,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * 本地生成成就分享图（900×1200 PNG 存 cacheDir）+ 文案，走系统分享。
 * 图上数字与成就页同口径真算；生成失败时退回纯文案分享，不假装成功。
 */
private suspend fun shareAchievement(context: Context, vm: AppViewModel) {
    val stats = vm.stats
    val level = Levels.of(vm.growth.total)
    val text = "我在听书累计收听 ${fmtListenLong(stats.totalSec)}，" +
        "连续收听 ${stats.streakDays} 天，LV${level.lv} ${level.title}。" +
        "书架 ${vm.shelf.size} 本，今日收听 ${fmtListen(stats.todaySec)}。"
    val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
        val bitmap = drawAchievementBitmap(vm)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "achievement.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    val intent = Intent(Intent.ACTION_SEND).apply {
        if (uri != null) {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            type = "text/plain"
        }
        putExtra(Intent.EXTRA_TEXT, text)
        putExtra(Intent.EXTRA_SUBJECT, "我的收听成就")
    }
    context.startActivity(Intent.createChooser(intent, "晒我的收听成就"))
}

private fun drawAchievementBitmap(vm: AppViewModel): Bitmap {
    val stats = vm.stats
    val level = Levels.of(vm.growth.total)
    val bitmap = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = android.graphics.Color.parseColor("#F7F7F7")
    canvas.drawRect(0f, 0f, 900f, 1200f, paint)
    // 顶部等级色带
    paint.color = level.colorDeep.toInt()
    canvas.drawRect(0f, 0f, 900f, 14f, paint)

    paint.color = android.graphics.Color.parseColor("#8A8A8A")
    paint.textSize = 34f
    canvas.drawText("累计收听", 72f, 130f, paint)

    paint.color = android.graphics.Color.parseColor("#1A1A1A")
    paint.textSize = 84f
    paint.isFakeBoldText = true
    canvas.drawText(fmtListenLong(stats.totalSec), 72f, 232f, paint)
    paint.isFakeBoldText = false

    paint.color = android.graphics.Color.parseColor("#595959")
    paint.textSize = 36f
    canvas.drawText(
        "${vm.account.nickname} · LV${level.lv} ${level.title}",
        72f, 300f, paint,
    )
    canvas.drawText(
        "连续收听 ${stats.streakDays} 天 · 今日 ${fmtListen(stats.todaySec)} · 书架 ${vm.shelf.size} 本",
        72f, 356f, paint,
    )

    // 书架前 6 本：封面色块 + 书名 + 时长（与成就页同口径）
    val books: List<Book> = vm.shelf.take(6).map { it.toBook() }
    val cellW = 228f
    val gap = 36f
    books.forEachIndexed { i, book ->
        val col = i % 3
        val row = i / 3
        val x = 72f + col * (cellW + gap)
        val y = 430f + row * 330f
        paint.color = Palette.placeholderColor(book.coverColor).toArgb() // 旧占位色映射收口 Palette
        canvas.drawRoundRect(RectF(x, y, x + cellW, y + cellW), 24f, 24f, paint)
        paint.color = android.graphics.Color.WHITE
        paint.textSize = 34f
        paint.isFakeBoldText = true
        val clean = cleanBookTitle(book.title)
        val title = if (clean.length > 5) clean.take(5) else clean
        canvas.drawText(title, x + 20f, y + 56f, paint)
        paint.isFakeBoldText = false
        paint.color = android.graphics.Color.parseColor("#1A1A1A")
        paint.textSize = 32f
        val name = if (clean.length > 7) clean.take(7) + "…" else clean
        canvas.drawText(name, x, y + cellW + 48f, paint)
        paint.color = android.graphics.Color.parseColor("#8A8A8A")
        paint.textSize = 28f
        val listened = vm.listenedSecOf(book.id)
        canvas.drawText(fmtListenLong(listened), x, y + cellW + 92f, paint)
    }

    paint.color = android.graphics.Color.parseColor("#8A8A8A")
    paint.textSize = 30f
    canvas.drawText("听书 · 我的收听成就", 72f, 1140f, paint)
    return bitmap
}
