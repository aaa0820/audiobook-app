package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.KeepPlaying
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-30 连播日志：428 集预取地址没备好（失败静默无痕），
 * 集尾取址等满单请求 45s callTimeout 才失败，自动换源又等全部
 * 源搜完（35s）才试已搜到的候选，连播干等约 80s 才出声。
 */
class AdvanceResolveFailTest {
    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun transitionRenewsWhileUiResolvesNext() {
        // 意图还在+停集尾解析/换源：续期保持前台
        assertTrue(KeepPlaying.transitionRenewDue(true, true, 0))
        assertTrue(
            KeepPlaying.transitionRenewDue(
                true, true, KeepPlaying.TRANSITION_MAX_RENEWALS - 1,
            ),
        )
        // 封顶防界面真死了常驻耗电
        assertFalse(
            KeepPlaying.transitionRenewDue(
                true, true, KeepPlaying.TRANSITION_MAX_RENEWALS,
            ),
        )
        // 用户暂停/已不在集尾不续
        assertFalse(KeepPlaying.transitionRenewDue(false, true, 0))
        assertFalse(KeepPlaying.transitionRenewDue(true, false, 0))
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("KeepPlaying.transitionRenewDue("))
    }

    @Test fun prefetchNextEpisodeRetriesAndLogs() {
        val prefetch = src("player/Prefetch.kt")
        // 预取失败留痕，不再静默 continue 集尾才发现
        assertTrue(prefetch.contains("prefetch resolve fail idx="))
        assertTrue(prefetch.contains("prefetch resolve retry idx="))
        assertTrue(prefetch.contains("NEXT_EPISODE_RETRY_DELAYS_MS"))
        // freshAudio 失败区分有没有过期旧地址兜底
        assertTrue(prefetch.contains("freshAudio fail idx="))
    }

    @Test fun resolveBudgetCappedAt30s() {
        val yqp = src("source/QuickJsSourceEngine.kt")
        assertTrue(yqp.contains("\"resolveAudio\" -> 30_000L"))
        val mf = src("source/MusicFreeEngine.kt")
        assertTrue(mf.contains("RESOLVE_BUDGET_MS = 30_000L"))
        assertTrue(mf.contains("budgetMs = RESOLVE_BUDGET_MS"))
    }

    @Test fun autoSwitchRacesCandidates() {
        val vm = src("ui/AppViewModel.kt")
        // 搜到一个试一个，不等全部源搜完
        assertTrue(vm.contains("arrivals.receive()"))
        assertTrue(vm.contains("autoSwitch try source="))
        // 换成后取消剩余搜索，不白占 JS 队列
        assertTrue(vm.contains("searchJobs.forEach { it.cancel() }"))
        // 旧的等全部搜完写法不再回来（只查自动换源函数内；
        // 详情手动换源要列全候选，等全部搜完是另一回事）
        val autoSwitch = vm.substringAfter("private fun handlePlaybackFailure")
        assertFalse(autoSwitch.contains("}.mapNotNull { it.await() }"))
    }
}
