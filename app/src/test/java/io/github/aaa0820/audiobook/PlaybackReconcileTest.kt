package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.parseMediaKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 明明在播放却显示暂停态+目录空白（2026-12-26 真机，谁让他修仙的595集）防回归：
 * UI 重建/重启恢复时服务还在播，mediaKeyLoaded 为空挡住 tick 同步，
 * playerChapters 也没跟着回来。认领服务媒体+补拉目录两处守卫。
 */
class PlaybackReconcileTest {
    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun parseMediaKeyHandlesQualityAndColonsInBookId() {
        assertEquals("book1" to 0, parseMediaKey("book1:0"))
        assertEquals("book1" to 35, parseMediaKey("book1:35@high"))
        assertEquals("src:https://x/y" to 12, parseMediaKey("src:https://x/y:12@lossless"))
        assertNull(parseMediaKey(null))
        assertNull(parseMediaKey(""))
        assertNull(parseMediaKey("nocolon"))
        assertNull(parseMediaKey(":3"))
        assertNull(parseMediaKey("book:abc"))
        assertNull(parseMediaKey("book:-1"))
    }

    @Test fun reconcileAdoptsServiceMediaAndSyncsPlaying() {
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("fun reconcileServicePlayback()") ||
            vm.contains("private fun reconcileServicePlayback()"))
        // 连上服务、tick 兜底、恢复断点后三处都认领
        assertTrue(vm.contains("controller.connected.collect"))
        assertTrue(vm.contains("if (mediaKeyLoaded == null) reconcileServicePlayback()"))
        assertTrue(vm.contains("mediaKeyLoaded = mediaId"))
        assertTrue(vm.contains("playing = controller.playWhenReady"))
        // 外部恢复播放也同步回 UI 图标
        assertTrue(vm.contains("外部恢复播放同步回 UI"))
    }

    @Test fun chaptersBackfilledAfterRestoreAndOnSheetOpen() {
        val vm = src("ui/AppViewModel.kt")
        val player = src("ui/PlayerScreen.kt")
        assertTrue(vm.contains("fun ensurePlayerChapters(allowPaidFetch: Boolean = false)"))
        // 付费源不自动补拉耗积分，用户开目录才拉
        assertTrue(vm.contains("pointsSaverApplies(sourceByKey(book.sourceKey))"))
        assertTrue(player.contains("vm.ensurePlayerChapters(allowPaidFetch = true)"))
        // 目录为空显示加载中，不再只剩标题一片空白
        assertTrue(player.contains("目录加载中…"))
    }
}
