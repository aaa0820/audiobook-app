package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.fmtRelativeTime
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.data.stripChapterBookPrefix
import io.github.aaa0820.audiobook.data.toBook

/**
 * 播放历史分区（书架页「历史」页签，用户 2026-12-24：历史转回书架、
 * 与藏书分开）：点一条从断点继续播放，行尾 × 删该条历史。
 * 「我的」不再有历史入口，不重复。
 */
fun LazyListScope.historyItems(vm: AppViewModel) {
    val history = vm.historyBooks
    item(key = "history-head") {
        Text(
            "${history.size} 条 · 点一条从断点继续播放",
            color = Palette.Muted, fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (history.isEmpty()) {
            Text(
                "还没有收听记录，去首页挑一本开始听吧",
                color = Palette.Muted, fontSize = 15.sp,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
    // 真懒加载：历史再多只组合可见行
    itemsIndexed(history, key = { _, item -> item.bookKey }, contentType = { _, _ -> "history" }) { index, item ->
            val book = item.toBook()
            Row(
                Modifier.fillMaxWidth()
                    .clickable { vm.playBook(book, item.chapterIndex, item.positionSec) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(book, 76.dp, 100.dp, titleSize = 13)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            cleanBookTitle(book.title), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(fmtRelativeTime(item.updatedAt), color = Palette.Muted, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${stripChapterBookPrefix(book.title, item.chapterTitle).ifEmpty { "第 ${item.chapterIndex + 1} 集" }} · 已听 ${fmtTime(item.positionSec)}" +
                            if (item.durationSec > 0) " / ${fmtTime(item.durationSec)}" else "",
                        color = Palette.Muted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(7.dp))
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                        color = Palette.PrimaryText,
                        trackColor = Palette.Surface2,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(999.dp))
                        .clickable { vm.deleteHistory(item.bookKey) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "删除这条历史",
                        tint = Palette.Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (index < history.lastIndex) {
                HorizontalDivider(color = Palette.Outline, modifier = Modifier.padding(start = 92.dp))
            }
    }
}
