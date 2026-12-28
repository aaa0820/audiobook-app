package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情页手动换源（2026-12-28 用户「加个换源」，推翻 12-25 删入口）：
 * 源名标签点换源开弹层列其他源同名书（右上胶囊已删不重复），切换保留集数/秒数进度；
 * 播放失败自动换源保留，播放页仍不显示候选胶囊行
 * （2026-12-26 用户「这些不显示，后台直接换」不变）。
 */
class DetailManualSwitchRemovedTest {

    @Test
    fun detailHasSwitchEntryAndSheet() {
        val ui = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(ui.contains("contentDescription = \"返回\""))
        assertTrue(ui.contains("SourceSwitchChip(book.sourceName)"))
        assertTrue(ui.contains("contentDescription = \"换源\""))
        assertTrue(ui.contains("onOpenSwitch"))
        assertTrue(ui.contains("DetailSwitchSheet"))
        assertTrue(ui.contains("正在找其他源同名书"))
        assertTrue(ui.contains("保留第"))
    }

    @Test
    fun manualSwitchPreservesProgressAndAutoSwitchStays() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("fun openDetailSwitch()"))
        assertTrue(vm.contains("fun selectDetailSwitch("))
        // 同名匹配+集号定位复用自动换源纯函数
        assertTrue(vm.contains("matchSameBook(books, book)"))
        assertTrue(vm.contains("matchChapterIndex("))
        // 保留进度：书架/历史断点迁新源，正在播同集断点续播
        assertTrue(vm.contains("保留第 \${matched + 1} 集进度"))
        assertTrue(vm.contains("startChapter(switched, chapters, matched, resumePos)"))
        // 省积分：手动换源同样跳过付费源并明示
        assertTrue(vm.contains("省积分已跳过"))
        // 自动换源保留：后台直接换、无候选行、成功短暂轻提示
        assertTrue(vm.contains("private fun handlePlaybackFailure(errorText: String)"))
        assertTrue(vm.contains("showSkipNotice(\"已换到「\${candidate.sourceName}」继续播放\")"))
        assertTrue(vm.contains("PointsSaver.filterAutoCandidates("))
        // 只换源不换封面：手动/自动都保留原书显示
        assertTrue(vm.contains("keepOriginalDisplay(original, fullBook)"))
        assertTrue(vm.contains("keepOriginalDisplay(original.book, fullBook)"))
    }

    @Test
    fun playerShowsNoSwitchCandidateRow() {
        val ui = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt",
        ).readText()
        assertFalse(ui.contains("switchCandidates"))
        assertFalse(ui.contains("manualSwitchSource"))
        assertFalse(ui.contains("正在找其他源"))
        assertFalse(ui.contains("vm.switchingSource"))
        assertTrue(ui.contains("it.bookId == book.coverKey"))
        assertTrue(ui.contains("it.bookId == targetBook.coverKey"))
    }
}
