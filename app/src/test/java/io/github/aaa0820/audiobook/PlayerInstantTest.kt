package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.chapterSheetInitialPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 点迷你进播放器先出字后出图、点播放等一下才响应（2026-12-25 录屏）防回归 */
class PlayerInstantTest {
    private fun src(path: String) = File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun coverFirstFrameUsesCachedBaseLayer() {
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("底层原图"))
        assertTrue(player.contains("crossfade(200)"))
        assertTrue(src("ui/AppRoot.kt").contains("预加载播放器大图"))
    }

    @Test fun playTapRespondsImmediatelyWithBuffering() {
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("playerBuffering"))
        assertTrue(vm.contains("STATE_BUFFERING"))
        assertTrue(vm.contains("点播立即响应"))
        assertTrue(!vm.contains("if (playerLoading) return"))
    }

    /** 缓冲过的集再点还转圈（2026-12-25）：免取址/不重装/转圈延迟三处防回归 */
    @Test fun cachedChapterPlaysWithoutResolveOrSpinnerFlash() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        // 已完整缓冲免 resolveAudio（地址过期/重启也不等源）
        assertTrue(prefetch.contains("fun cachedAudio"))
        assertTrue(prefetch.contains("isFullyCached"))
        assertTrue(prefetch.contains("STATE_COMPLETED"))
        assertTrue(vm.contains("prefetchManager.cachedAudio(book.id, idx)"))
        // 同一集已装载直接 seek+resume，不重走 prepare
        assertTrue(vm.contains("mediaKeyLoaded == sameKey"))
        // 转圈延迟显示，界面不再被 playerLoading 立即点亮
        assertTrue(vm.contains("BUFFERING_SPINNER_DELAY_MS = 450L"))
        assertTrue(vm.contains("scheduleBufferingSpinner()"))
        assertTrue(!src("ui/PlayerScreen.kt").contains("playerLoading || vm.playerBuffering"))
        assertTrue(!src("ui/AppRoot.kt").contains("playerLoading || vm.playerBuffering"))
        // 起播门槛低于默认 2.5 秒
        assertTrue(src("player/PlaybackService.kt").contains("setBufferDurationsMs(15_000, 50_000, 800, 1_500)"))
    }

    /** 目录弹层定位不到播放集（2026-12-25 真机播第12集弹层从第1集开始） */
    @Test fun chapterSheetOpensCenteredOnCurrentChapter() {
        // 第12集（下标11）：首个可见第9集（下标8）滚过38dp，当前集居中
        assertEquals(8 to 38, chapterSheetInitialPosition(11))
        assertEquals(0 to 0, chapterSheetInitialPosition(0))
        assertEquals(0 to 0, chapterSheetInitialPosition(2))
        assertEquals(0 to 0, chapterSheetInitialPosition(-1))
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("rememberLazyListState("))
        assertTrue(player.contains("initialFirstVisibleItemIndex = initialIndex"))
        assertTrue(player.contains("indexOfFirst"))
        // 当前集高亮底色，不只靠字色
        assertTrue(player.contains("sheetAccent.copy(alpha = 0.20f)"))
    }
}
