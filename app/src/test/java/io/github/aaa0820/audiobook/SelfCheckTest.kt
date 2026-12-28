package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2026-12-26 全面自检防回归：状态同步/死代码/性能接线 */
class SelfCheckTest {
    private fun src(path: String) = File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun navigationAndPlaybackState() {
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("backStack"))
        assertTrue(vm.contains("switchJob?.cancel(); switchingSource = false"))
        assertTrue(vm.contains("播放服务未连接"))
        assertTrue(src("player/PlayerController.kt").contains("连接失败可重试"))
    }

    @Test fun deadCodeRemoved() {
        val all = listOf("ui/AppViewModel.kt", "data/Models.kt", "data/SourceData.kt", "player/AudioFx.kt")
            .joinToString("\n") { src(it) }
        assertFalse(all.contains("fun saveProfile"))
        assertFalse(all.contains("val homeSortLabel"))
        assertFalse(all.contains("data class ShelfItem"))
        assertFalse(all.contains("fun hasCookiesFor"))
        assertFalse(all.contains("fun processFrame"))
    }

    @Test fun lazyListsAndPerf() {
        assertTrue(src("ui/HomeShelf.kt").contains("vm.shelf.distinctBy { it.key }.chunked(3)"))
        assertFalse(src("ui/HomeShelf.kt").contains("userScrollEnabled = false"))
        assertTrue(src("ui/HistoryScreen.kt").contains("itemsIndexed(history"))
        assertTrue(src("ui/CoverColor.kt").contains("Coil.imageLoader(context)"))
        assertTrue(src("data/Models.kt").contains("CHAPTER_BRACKET_REGEX"))
    }
}
