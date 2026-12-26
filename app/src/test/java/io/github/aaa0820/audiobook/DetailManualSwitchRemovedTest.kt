package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情页手动换源入口已删；播放失败自动换源保留（2026-12-25 用户指令）。
 * 播放页换源候选胶囊行已删、后台直接换（2026-12-26 用户「这些不显示，后台直接换」）。
 */
class DetailManualSwitchRemovedTest {

    @Test
    fun detailTopBarOnlyHasBack() {
        val ui = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(ui.contains("contentDescription = \"返回\""))
        assertFalse(ui.contains("contentDescription = \"换源\""))
        assertFalse(ui.contains("onOpenSwitch"))
        assertFalse(ui.contains("DetailSwitchSheet"))
    }

    @Test
    fun playbackFailureAutoSwitchStays() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertFalse(vm.contains("fun openDetailSwitch()"))
        assertFalse(vm.contains("fun selectDetailSwitch("))
        assertTrue(vm.contains("private fun handlePlaybackFailure(errorText: String)"))
        assertTrue(vm.contains("matchSameBook(books, book)"))
        assertTrue(vm.contains("matchChapterIndex("))
        // 后台直接换：无手动选候选入口、无候选列表状态；成功只有短暂轻提示
        assertFalse(vm.contains("fun manualSwitchSource("))
        assertFalse(vm.contains("switchCandidates"))
        assertTrue(vm.contains("showSkipNotice(\"已换到「\${candidate.sourceName}」继续播放\")"))
        // 省积分：自动换源仍只去免费源
        assertTrue(vm.contains("PointsSaver.filterAutoCandidates("))
        // 只换源不换封面（2026-12-26 用户要求）：换源书保留原书显示，
        // 借封面/超分缓存按原书 coverKey 走不重置
        assertTrue(vm.contains("keepOriginalDisplay(original.book, fullBook)"))
        assertTrue(vm.contains("coverEnhanceCache.load(book.coverKey)"))
        assertTrue(vm.contains("playerBook?.coverKey == entry.bookId"))
        assertFalse(vm.contains("startChapter(fullBook, chapters, idx, resumePos)"))
    }

    @Test
    fun playerShowsNoSwitchCandidateRow() {
        val ui = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt",
        ).readText()
        // 经典+简洁两页都不显示换源候选胶囊行
        assertFalse(ui.contains("switchCandidates"))
        assertFalse(ui.contains("manualSwitchSource"))
        assertFalse(ui.contains("正在找其他源"))
        assertFalse(ui.contains("vm.switchingSource"))
        // 增强封面按原书 coverKey 匹配，换源后不串图不重置
        assertTrue(ui.contains("it.bookId == book.coverKey"))
        assertTrue(ui.contains("it.bookId == targetBook.coverKey"))
    }
}
