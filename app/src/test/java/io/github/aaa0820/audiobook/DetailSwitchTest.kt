package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.HistoryEntity
import io.github.aaa0820.audiobook.data.ShelfEntity
import io.github.aaa0820.audiobook.ui.mergedHistoryRowsForSwitch
import io.github.aaa0820.audiobook.ui.mergedShelfRowForSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情换源入口位置（2026-12-28 用户）：源名标签上点换源，
 * 右上胶囊去掉不重复；弹层/保进度断言见 DetailManualSwitchRemovedTest。
 */
class DetailSwitchTest {
    @Test fun switchEntryOnSourceTagOnly() {
        val detail = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(detail.contains("SourceSwitchChip(book.sourceName)"))
        // 全页只有一个换源入口图标（源名标签内），右上胶囊已删
        assertTrue(detail.split("contentDescription = \"换源\"").size == 2)
    }

    // 换源后书：id 是新源 id，coverBookId 指回原书（coverKey=原书 id）
    private val switched = Book(
        id = "new|url2", title = "三体", author = "刘慈欣", narrator = "演播",
        sourceName = "新源", category = "", chapterCount = 300,
        coverColor = 0, intro = "", plays = "", rating = "", updated = "",
        sourceKey = "new", bookUrl = "url2", coverBookId = "old|url1",
    )
    private val identityKeys = setOf("old|url1", "new|url2")

    private fun shelfRow(key: String, updatedAt: Long, chapterIndex: Int) = ShelfEntity(
        key = key, sourceKey = key.substringBefore('|'), bookUrl = "u",
        urlAsIs = false, title = "三体", author = "刘慈欣", narrator = "演播",
        sourceName = "源", category = "", coverUrl = null, coverColor = 0,
        intro = "", plays = "", playsCount = 0, rating = "", updatedText = "",
        tags = "", chapterCount = 313, chapterIndex = chapterIndex,
        chapterTitle = "第${chapterIndex + 1}集", durationSec = 600,
        positionSec = 30, progress = 0.1f, updatedAt = updatedAt,
    )

    private fun historyRow(bookKey: String, day: Long, updatedAt: Long, listened: Int) =
        HistoryEntity(
            key = "$bookKey|$day", bookKey = bookKey, dayEpoch = day,
            sourceKey = bookKey.substringBefore('|'), bookUrl = "u",
            urlAsIs = false, title = "三体", author = "刘慈欣", narrator = "演播",
            sourceName = "源", coverUrl = null, coverColor = 0,
            chapterCount = 313, chapterIndex = 9, chapterTitle = "第10集",
            durationSec = 600, positionSec = 30, progress = 0.05f,
            listenedSec = listened, updatedAt = updatedAt,
        )

    @Test
    fun shelfMergeUnifiesAllIdentityKeysKeepingLatest() {
        // 原书 id 行（旧）+ 新源 id 行（新）：合并成 coverKey 一行，
        // 展示字段取最新行，源/断点换新源对位
        val rows = listOf(
            shelfRow("old|url1", updatedAt = 100, chapterIndex = 9),
            shelfRow("new|url2", updatedAt = 200, chapterIndex = 20),
            shelfRow("other|book", updatedAt = 300, chapterIndex = 1),
        )
        val merged = mergedShelfRowForSwitch(
            rows, identityKeys, switched, chapterCount = 300,
            matchedIndex = 9, chapterTitle = "第10集", durationSec = 600,
            positionSec = 120, nowMs = 999,
        )!!
        assertEquals("old|url1", merged.key)
        assertEquals("new", merged.sourceKey)
        assertEquals("url2", merged.bookUrl)
        assertEquals(9, merged.chapterIndex)
        assertEquals(120, merged.positionSec)
        assertEquals(999, merged.updatedAt)
        // 无匹配行不凭空加书架
        assertNull(
            mergedShelfRowForSwitch(
                listOf(shelfRow("other|book", 1, 0)), identityKeys, switched,
                300, 0, "", 0, 0, 1,
            ),
        )
    }

    @Test
    fun historyMergeAllDaysAllKeysListenedSumsPerDay() {
        // 三天、两种 key：逐天合并到 coverKey，同日收听秒数相加，
        // 最新行断点对位新源，旧天保留当时集号
        val rows = listOf(
            historyRow("old|url1", day = 10, updatedAt = 100, listened = 600),
            historyRow("new|url2", day = 10, updatedAt = 150, listened = 300),
            historyRow("old|url1", day = 11, updatedAt = 200, listened = 900),
            historyRow("new|url2", day = 12, updatedAt = 300, listened = 60),
            historyRow("other|book", day = 12, updatedAt = 400, listened = 9999),
        )
        val merged = mergedHistoryRowsForSwitch(
            rows, identityKeys, switched, chapterCount = 300,
            matchedIndex = 9, chapterTitle = "第10集", durationSec = 600,
            positionSec = 120, nowMs = 999,
        )
        assertEquals(3, merged.size)
        assertTrue(merged.all { it.bookKey == "old|url1" && it.sourceKey == "new" })
        assertEquals(900, merged.first { it.dayEpoch == 10L }.listenedSec)
        val latest = merged.first { it.dayEpoch == 12L }
        assertEquals("old|url1|12", latest.key)
        assertEquals(120, latest.positionSec)
        assertEquals(999, latest.updatedAt)
        assertEquals(200, merged.first { it.dayEpoch == 11L }.updatedAt)
    }

    @Test
    fun switchMigrationWiredForManualAutoAndUndo() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 手动/自动/撤销三条路径都走同一迁移，不再只迁 coverKey 今日行
        assertTrue(vm.split("migrateSwitchIdentity(").size - 1 >= 4)
        assertTrue(vm.contains("db.historyDao().deleteByBook(it)"))
        assertTrue(vm.contains("db.shelfDao().delete(it)"))
    }
}
