package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 选集区间（2026-12-28 用户参考图「剧集列表 (共3434集) [选集区间]」）：
 * 大目录按每 100 集分段（1-100 / 101-200 …），点区间快速定位到该段首集。
 * 详情目录与播放页目录共用同一套分段/胶囊/网格，两处口径一致。
 */
internal data class EpisodeRange(val startIndex: Int, val endIndex: Int) {
    /** 展示文案：集号从 1 起，如「101-200」 */
    val label: String get() = "${startIndex + 1}-${endIndex + 1}"
}

/** 每段集数 */
internal const val EPISODE_RANGE_CHUNK = 100

/** 总集数分段：3434 集 → 35 段，末段 3401-3434；total<=0 返回空 */
internal fun episodeRanges(total: Int, chunk: Int = EPISODE_RANGE_CHUNK): List<EpisodeRange> {
    if (total <= 0 || chunk <= 0) return emptyList()
    return (0 until total step chunk).map { start ->
        EpisodeRange(start, minOf(start + chunk, total) - 1)
    }
}

/** 某集（0 起下标）落在第几段，未知/越界返回 -1 */
internal fun episodeRangeIndexOf(chapterIndex: Int, total: Int, chunk: Int = EPISODE_RANGE_CHUNK): Int {
    if (chapterIndex < 0 || total <= 0 || chunk <= 0 || chapterIndex >= total) return -1
    return chapterIndex / chunk
}

/** 只有超过一段才值得出入口（<=100 集一屏滚完，不加多余元素） */
internal fun showEpisodeRangeEntry(total: Int): Boolean = total > EPISODE_RANGE_CHUNK

/** 「选集区间」胶囊（照参考图：浅底 + 列表图标 + 文字） */
@Composable
internal fun EpisodeRangeCapsule(
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.FormatListNumbered,
            contentDescription = "选集区间",
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "选集区间", color = fg, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

/**
 * 区间网格：3 列胶囊，当前集所在段高亮。
 * [currentChapterIndex] <0 时不高亮；点段回调该段（调用方负责滚动定位）。
 */
@Composable
internal fun EpisodeRangeGrid(
    total: Int,
    currentChapterIndex: Int,
    chipBg: Color,
    chipFg: Color,
    activeBg: Color,
    activeFg: Color,
    onPick: (EpisodeRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ranges = remember(total) { episodeRanges(total) }
    val activeIndex = episodeRangeIndexOf(currentChapterIndex, total)
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        itemsIndexed(ranges, key = { _, r -> r.startIndex }) { idx, range ->
            val active = idx == activeIndex
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(if (active) activeBg else chipBg)
                    .clickable { onPick(range) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    range.label,
                    color = if (active) activeFg else chipFg,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
