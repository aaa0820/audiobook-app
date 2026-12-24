package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.fmtRelativeTime
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.data.fmtTime

/**
 * 播放历史子页（从「我的」进，用户 2026-12-24 定：记录统计搬「我的」，
 * 历史列表也进「我的」）：收听历史列表，点任意一条从断点继续播放。
 * 统计三栏在「我的」顶部，此页不重复。
 */
@Composable
fun HistoryScreen(vm: AppViewModel, padding: PaddingValues) {
    val history = vm.historyBooks
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 32.dp),
    ) {
        item {
            SubPageHead("播放历史", onBack = { vm.screen = Screen.Profile })
            Text(
                "${history.size} 条 · 点一条从断点继续播放",
                color = Palette.Muted, fontSize = 12.5.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (history.isEmpty()) {
            item {
                Text(
                    "还没有收听记录，去首页挑一本开始听吧",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        itemsIndexed(history, key = { _, h -> h.bookKey }) { index, item ->
            val book = item.toBook()
            Row(
                Modifier.fillMaxWidth()
                    .clickable { vm.playBook(book, item.chapterIndex, item.positionSec) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(book, 48.dp, 64.dp, titleSize = 10)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            book.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(fmtRelativeTime(item.updatedAt), color = Palette.Muted, fontSize = 11.5.sp)
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "${item.chapterTitle.ifEmpty { "第 ${item.chapterIndex + 1} 集" }} · 已听 ${fmtTime(item.positionSec)}" +
                            if (item.durationSec > 0) " / ${fmtTime(item.durationSec)}" else "",
                        color = Palette.Muted, fontSize = 12.sp, maxLines = 1,
                    )
                    Spacer(Modifier.height(7.dp))
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(999.dp)),
                        color = Palette.Primary,
                        trackColor = Palette.Surface2,
                    )
                }
            }
            if (index < history.lastIndex) {
                HorizontalDivider(color = Palette.Outline, modifier = Modifier.padding(start = 60.dp))
            }
        }
    }
}
