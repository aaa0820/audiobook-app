package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 详情页手动换源入口已删；播放失败自动换源保留（2026-12-25 用户指令） */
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
        assertTrue(vm.contains("fun manualSwitchSource(candidate: SwitchCandidate)"))
    }
}
