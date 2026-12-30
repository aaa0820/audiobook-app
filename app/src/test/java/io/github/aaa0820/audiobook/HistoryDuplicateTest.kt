package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.HistoryEntity
import io.github.aaa0820.audiobook.ui.dedupeHistoryForDisplay
import io.github.aaa0820.audiobook.ui.planDuplicateHistoryMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 历史重复+点不了（2026-12-30 真机录屏）：同书同集两条历史，
 * 点 × 无反应。根因三件：historyBooksCache 普通 var 不触发
 * 重组、同书双身份行、删后 flush 落盘复活。
 */
class HistoryDuplicateTest {
    private fun row(
        bookKey: String,
        sourceKey: String,
        bookUrl: String,
        positionSec: Int,
        updatedAt: Long,
        listened: Int = 60,
        narrator: String = "有声的紫襟",
        title: String = "我的治愈系游戏",
    ) = HistoryEntity(
        key = "$bookKey|20000", bookKey = bookKey, dayEpoch = 20000,
        sourceKey = sourceKey, bookUrl = bookUrl, urlAsIs = false,
        title = title, author = "", narrator = narrator,
        sourceName = "源", coverUrl = null, coverColor = 0,
        chapterCount = 1521, chapterIndex = 429,
        chapterTitle = "第430集", durationSec = 597,
        positionSec = positionSec, progress = 0.12f,
        listenedSec = listened, updatedAt = updatedAt,
    )

    // 真机两行：coverKey 身份行（源字段已是书音）+ 书音 id 行
    private val coverRow = row(
        "tingyou|4626171151", "shuyinfm", "73656", 74, updatedAt = 200,
    )
    private val sourceRow = row(
        "shuyinfm|73656", "shuyinfm", "73656", 67, updatedAt = 100,
    )

    @Test
    fun displayDedupesSameBookTwoIdentities() {
        val display = dedupeHistoryForDisplay(listOf(coverRow, sourceRow))
        assertEquals(1, display.size)
        assertEquals(74, display.first().positionSec)
    }

    @Test
    fun mergePlanUnifiesToCoverKeySummingListened() {
        val (merged, deleteKeys) = planDuplicateHistoryMerge(
            listOf(coverRow, sourceRow),
        )
        assertEquals(setOf("shuyinfm|73656"), deleteKeys)
        assertEquals(1, merged.size)
        assertEquals("tingyou|4626171151", merged.first().bookKey)
        assertEquals(120, merged.first().listenedSec)
        assertEquals(74, merged.first().positionSec)
    }

    @Test
    fun sameTitleDifferentNarratorNotMerged() {
        val other = row(
            "x|1", "x", "1", 10, updatedAt = 300, narrator = "别人",
        )
        val (merged, deleteKeys) = planDuplicateHistoryMerge(
            listOf(coverRow, other),
        )
        assertTrue(merged.isEmpty())
        assertTrue(deleteKeys.isEmpty())
        assertEquals(
            2, dedupeHistoryForDisplay(listOf(coverRow, other)).size,
        )
    }

    @Test
    fun historyBooksIsComposeStateAndDeleteHasTombstone() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 普通 var 缓存不触发重组是点 × 无反应的主因
        assertTrue(
            vm.contains(
                "var historyBooks by mutableStateOf<List<HistoryEntity>>",
            ),
        )
        assertTrue(!vm.contains("historyBooksCache"))
        // 删后同集落盘不复活 + 界面先行移除
        assertTrue(vm.contains("deletedHistoryTombstones"))
        assertTrue(vm.contains("historyBooks = historyBooks.filter"))
        // 同书异身份点行走已装载快路径
        assertTrue(vm.contains("sameBookLoaded"))
    }
}
