package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.episodeRangeIndexOf
import io.github.aaa0820.audiobook.ui.episodeRanges
import io.github.aaa0820.audiobook.ui.showEpisodeRangeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 选集区间（2026-12-28 参考图）：100 集分段、详情+播放页目录同步入口 */
class EpisodeRangeTest {

    @Test fun rangesChunkBy100() {
        val ranges = episodeRanges(3434)
        assertEquals(35, ranges.size)
        assertEquals("1-100", ranges.first().label)
        assertEquals("101-200", ranges[1].label)
        assertEquals("3401-3434", ranges.last().label)
        assertEquals(3400, ranges.last().startIndex)
        assertEquals(3433, ranges.last().endIndex)
    }

    @Test fun rangesEdgeCases() {
        assertTrue(episodeRanges(0).isEmpty())
        assertTrue(episodeRanges(-5).isEmpty())
        assertEquals(listOf("1-100"), episodeRanges(100).map { it.label })
        assertEquals(listOf("1-100", "101-101"), episodeRanges(101).map { it.label })
    }

    @Test fun rangeIndexOfChapter() {
        assertEquals(0, episodeRangeIndexOf(0, 3434))
        assertEquals(0, episodeRangeIndexOf(99, 3434))
        assertEquals(1, episodeRangeIndexOf(100, 3434))
        assertEquals(34, episodeRangeIndexOf(3433, 3434))
        assertEquals(-1, episodeRangeIndexOf(-1, 3434))
        assertEquals(-1, episodeRangeIndexOf(3434, 3434))
    }

    @Test fun entryOnlyForBigCatalogs() {
        assertFalse(showEpisodeRangeEntry(100))
        assertTrue(showEpisodeRangeEntry(101))
        assertTrue(showEpisodeRangeEntry(3434))
    }

    @Test fun detailAndPlayerBothWired() {
        val detail = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        val player = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt",
        ).readText()
        // 详情：章节列表旁胶囊 + 弹层 + pending 滚动定位（未补全等补到）
        assertTrue(detail.contains("EpisodeRangeCapsule"))
        assertTrue(detail.contains("EpisodeRangeSheet"))
        assertTrue(detail.contains("pendingRange"))
        // 播放页目录：同胶囊 + 弹层内区间网格 + pending 滚动定位
        assertTrue(player.contains("EpisodeRangeCapsule"))
        assertTrue(player.contains("EpisodeRangeGrid"))
        assertTrue(player.contains("pendingChapterRange"))
    }
}
