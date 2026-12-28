package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.AdvanceLocks
import io.github.aaa0820.audiobook.player.downsampledRate
import io.github.aaa0820.audiobook.player.introGuardPastLanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-28 播放全链审查（分项B）修复守卫：
 * 跳片头守卫越落点解除、PCM 抽稀真实采样率、三道锁时钟回拨、
 * 取消不复活、事件归属、地址表共享/串行落盘、诊断日志异步。
 */
class PlaybackAuditBTest {

    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test
    fun introGuardPastLandingDisarms() {
        // 落点 23 秒：28 秒起守卫使命完成，通知栏暂停不许被强制恢复
        assertFalse(introGuardPastLanding(23f, 23))
        assertFalse(introGuardPastLanding(27.9f, 23))
        assertTrue(introGuardPastLanding(28f, 23))
        assertTrue(introGuardPastLanding(120f, 23))
        // 未武装（target=0）永不算越落点
        assertFalse(introGuardPastLanding(120f, 0))
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("introGuardPastLanding("))
        // 守卫先武装再 seek 的已验顺序不许破坏
        val vm = src("ui/AppViewModel.kt")
        assertTrue(
            vm.indexOf("armIntroGuard(target)") <
                vm.indexOf("controller.seekTo(target.toLong())"),
        )
    }

    @Test
    fun pcmDownsampledRateIsRealRate() {
        // 整数步长抽稀后真实采样率：标错会让识别秒数系统性放大
        assertEquals(8820, downsampledRate(44100))
        assertEquals(11025, downsampledRate(22050))
        assertEquals(8000, downsampledRate(48000))
        assertEquals(8000, downsampledRate(24000))
        assertEquals(8000, downsampledRate(16000))
        assertEquals(8000, downsampledRate(8000))
        assertEquals(8000, downsampledRate(0))
        val extractor = src("player/MediaCodecPcmExtractor.kt")
        assertTrue(extractor.contains("PcmClip(FloatArray(out.size) { out[it] }, outRate)"))
    }

    @Test
    fun advanceLocksClockSkewDoesNotStall() {
        // 时钟回拨：sinceStart/lastAdvance 为负差时放行（集 ID 锁仍在）
        assertTrue(AdvanceLocks.endedAccepted("b:1", "b:1", -60_000, 0, 100_000))
        assertTrue(
            AdvanceLocks.endedAccepted("b:1", "b:1", 60_000, 200_000, 100_000),
        )
        // 正常宽限/去重不放松
        assertFalse(AdvanceLocks.endedAccepted("b:1", "b:1", 1_000, 0, 100_000))
        assertFalse(
            AdvanceLocks.endedAccepted("b:1", "b:1", 60_000, 99_500, 100_000),
        )
        assertFalse(AdvanceLocks.endedAccepted("b:0", "b:1", -60_000, 0, 100_000))
    }

    @Test
    fun cancellationNeverResurrectsPlayback() {
        val vm = src("ui/AppViewModel.kt")
        // startChapter 入口+装载前双查取消
        val start = vm.substringAfter("private suspend fun startChapter")
            .substringBefore("private fun publishQueueSnapshot")
        assertTrue(start.split("currentCoroutineContext().ensureActive()").size - 1 >= 2)
        // 自动换源/详情换源/跳头尾分析不吞 CancellationException
        assertTrue(vm.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        val prefetch = src("player/Prefetch.kt")
        val fresh = prefetch.substringAfter("suspend fun freshAudio")
        assertTrue(fresh.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        // 手动下载取消后不复活
        assertTrue(vm.contains("if (key !in manualDownloadKeys) return@launch"))
    }

    @Test
    fun playerEventCarriesMediaId() {
        val controller = src("player/PlayerController.kt")
        assertTrue(controller.contains("c.currentMediaItem?.mediaId"))
        // release 后迟到连接回调作废
        assertTrue(controller.contains("connectGeneration"))
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("staleError ignored"))
        assertTrue(vm.contains("loadingError ignored"))
    }

    @Test
    fun resolvedTableSharedAndPersistSerialized() {
        val prefetch = src("player/Prefetch.kt")
        // 界面/服务两个 Manager 共用同一地址表
        assertTrue(prefetch.contains("sharedResolved"))
        assertTrue(prefetch.contains("synchronized(sharedResolved)"))
        // 落盘串行+原子写，clear 删文件同队列
        assertTrue(prefetch.contains("persistExecutor"))
        assertTrue(prefetch.contains("tmp.renameTo(resolvedFile)"))
        assertTrue(prefetch.contains("persistResolvedDelete()"))
        // 状态回调切主线程
        assertTrue(prefetch.contains("private fun emitState("))
        assertFalse(prefetch.contains("onStateChanged?.invoke("))
    }

    @Test
    fun diagLogWritesOffMainThread() {
        val diag = src("player/DiagLog.kt")
        assertTrue(diag.contains("ThreadPoolExecutor"))
        assertTrue(diag.contains("writer.execute"))
        // log() 本体不直接写文件
        val logBody = diag.substringAfter("fun log(msg: String)")
            .substringBefore("fun readAll")
        assertTrue(
            logBody.indexOf("writer.execute") in 0 until logBody.indexOf("appendText"),
        )
    }

    @Test
    fun serviceTransitionEndsOnStopDecision() {
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("fun notifyAdvanceStopped()"))
        assertTrue(service.contains("mainHandler.removeCallbacksAndMessages(null)"))
        val vm = src("ui/AppViewModel.kt")
        // 定时停/真末尾/刷新确认末尾都通知服务解除过渡
        assertTrue(vm.split("notifyAdvanceStopped()").size - 1 >= 4)
        // onCleared 只注销自己注册的 handler
        assertTrue(vm.contains("endedHandler === endedHandlerRef"))
        assertTrue(vm.contains("chapterJumpHandler === chapterJumpHandlerRef"))
    }
}
