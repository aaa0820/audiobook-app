package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.parseMediaKey
import io.github.aaa0820.audiobook.ui.resumePositionSec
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
        assertTrue(vm.contains("private fun reconcileServicePlayback(force: Boolean = false)"))
        // 连上服务、tick 兜底、恢复断点后三处都认领
        assertTrue(vm.contains("controller.connected.collect"))
        assertTrue(vm.contains("if (mediaKeyLoaded == null) reconcileServicePlayback()"))
        assertTrue(vm.contains("mediaKeyLoaded = mediaId"))
        assertTrue(vm.contains("playing = controller.playWhenReady"))
        // 外部恢复播放也同步回 UI 图标
        assertTrue(vm.contains("外部恢复播放同步回 UI"))
    }

    /**
     * 听完又返回去了（2026-12-29 日志）：服务兜底连播到 389 集
     * 480 秒，界面旧断点 55 秒，点播放被 seek 回 50 秒重听。
     * 续播落点只认播放器真实位置，暂停久了也只回退设置秒数。
     */
    @Test fun resumeNeverSeeksBackToStaleUiPosition() {
        assertEquals(480f, resumePositionSec(480f, false, 5), 0.01f)
        assertEquals(475f, resumePositionSec(480f, true, 5), 0.01f)
        assertEquals(0f, resumePositionSec(3f, true, 5), 0.01f)
        assertEquals(480f, resumePositionSec(480f, true, 0), 0.01f)
        val vm = src("ui/AppViewModel.kt")
        // togglePlay 不许再拿 UI 位置比偏差 seek 回旧断点
        assertTrue(!vm.contains("driftSec"))
        assertTrue(vm.contains("resumePositionSec("))
        // 点播放/点播前先认领服务当前集，tick 发现服务集号在前也认领
        assertTrue(vm.contains("reconcileServicePlayback(force = true)"))
        assertTrue(vm.contains("serviceIdx > player.chapterIndex"))
        // 换源后历史 bookKey=原 coverKey、mediaId=新源 id 也要认得出
        assertTrue(vm.contains("it.coverKey == bookId"))
        assertTrue(vm.contains("\"${'$'}{it.sourceKey}|${'$'}{it.bookUrl}\" == bookId"))
        // 认领后落盘真实进度，下次恢复不拿旧断点
        assertTrue(vm.contains("reconcile claim idx="))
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
