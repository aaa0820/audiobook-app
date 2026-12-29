package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.AdvanceLocks
import io.github.aaa0820.audiobook.player.BoundedMap
import io.github.aaa0820.audiobook.player.KeepPlaying
import io.github.aaa0820.audiobook.player.PendingPlaybackIntent
import io.github.aaa0820.audiobook.player.headerHostPathKey
import io.github.aaa0820.audiobook.player.isManualDownloadData
import io.github.aaa0820.audiobook.player.resolvedAddressFresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 播放服务线审计修复守卫：跳片头静音期暂停、错误恢复跨轮封顶、
 * 缓冲卡死连跳、giveUp 无限重试、ENDED 暂停推进、焦点/蓝牙/
 * 儿童锁顶起、音量残留、控制器断开假成功、Prefetch 串源/限容/
 * 未来时间戳/手动下载恢复。纯判定 + 接线源码扫描。
 */
class PlaybackServiceAuditTest {

    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test
    fun introPendingCancelledOnPause() {
        // 静音等待期意图停了必须取消待跳，不顶起用户暂停
        assertTrue(KeepPlaying.introPendingShouldCancel(wantPlaying = false))
        assertFalse(KeepPlaying.introPendingShouldCancel(wantPlaying = true))
        val service = src("player/PlaybackService.kt")
        val seek = service.substringAfter("private fun maybeFallbackIntroSeek()")
            .substringBefore("override fun onCreate()")
        assertTrue(seek.contains("KeepPlaying.introPendingShouldCancel(wantPlaying)"))
        assertTrue(seek.contains("clearFallbackIntroPending()"))
        // 焦点打停（意图还在）原地等，不 seek+play 跟焦点抢
        assertTrue(seek.contains("if (!player.playWhenReady)"))
        // 用户暂停清 pending 恢复音量
        assertTrue(service.contains("private fun onExternalPause()"))
        assertTrue(service.contains("clearFallbackIntroPending()\n        cancelPendingFocusResume()"))
    }

    @Test
    fun errorRecoveryRoundsCappedWithBackoff() {
        assertTrue(KeepPlaying.errorRecoveryAllowed(0))
        assertTrue(KeepPlaying.errorRecoveryAllowed(2))
        assertFalse(KeepPlaying.errorRecoveryAllowed(3))
        assertFalse(KeepPlaying.errorRecoveryAllowed(10))
        // 跨轮退避放大
        assertEquals(0L, KeepPlaying.errorRecoveryRoundDelayMs(1))
        assertTrue(
            KeepPlaying.errorRecoveryRoundDelayMs(2) <
                KeepPlaying.errorRecoveryRoundDelayMs(3),
        )
        // 出声满 60 秒才清账，刚出声又报错不刷额度
        assertFalse(KeepPlaying.errorRecoveryClears(59_999))
        assertTrue(KeepPlaying.errorRecoveryClears(60_000))
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("errorRecoveryMediaId != mediaId"))
        assertTrue(service.contains("KeepPlaying.errorRecoveryAllowed(errorRecoveryRounds)"))
        assertTrue(service.contains("errorRecoveryRounds++"))
        assertTrue(service.contains("KeepPlaying.errorRecoveryRoundDelayMs(recoveryRound)"))
        assertTrue(service.contains("recoveryLedger cleared sounding60s"))
        assertTrue(service.contains("stopRecoveryCapped(\"errorRounds\")"))
    }

    @Test
    fun consecutiveRecoverySkipsCappedAtTwo() {
        assertTrue(KeepPlaying.recoverySkipAllowed(0))
        assertTrue(KeepPlaying.recoverySkipAllowed(1))
        assertFalse(KeepPlaying.recoverySkipAllowed(2))
        assertEquals(2, KeepPlaying.MAX_CONSECUTIVE_RECOVERY_SKIPS)
        val service = src("player/PlaybackService.kt")
        // 真正装载下一集才计数，giveUp 不白占跳集额度
        assertTrue(service.contains("if (recoverySkip) consecutiveRecoverySkips++"))
        assertTrue(service.contains("stopRecoveryCapped(\"consecutiveSkips\")"))
        // 自然连播不走 recoverySkip，不占额度
        assertTrue(service.contains("fallbackAdvance(snapshot, mediaId!!)"))
    }

    @Test
    fun giveUpRetryCountedIntervalGrowsAndCaps() {
        assertFalse(KeepPlaying.giveUpExhausted(4))
        assertTrue(KeepPlaying.giveUpExhausted(5))
        val delays = (1..6).map { KeepPlaying.giveUpRetryDelayMs(it) }
        assertEquals(delays.sorted(), delays)
        assertEquals(300_000L, delays.last())
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("giveUpRounds++"))
        assertTrue(service.contains("KeepPlaying.giveUpRetryDelayMs(giveUpRounds)"))
        assertTrue(service.contains("now < giveUpNextRetryAtMs"))
        assertTrue(service.contains("serviceAdvance giveUp capped stop"))
        // 成功装载清 giveUp 账本
        assertTrue(service.contains("giveUpRounds = 0\n            giveUpMediaId = null"))
    }

    @Test
    fun endedDoesNotAdvanceWhenPaused() {
        assertFalse(
            AdvanceLocks.endedAccepted(
                "b:1", "b:1", 60_000, 0, 100_000, wantPlaying = false,
            ),
        )
        assertTrue(
            AdvanceLocks.endedAccepted(
                "b:1", "b:1", 60_000, 0, 100_000, wantPlaying = true,
            ),
        )
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("serviceEnded paused noAdvance"))
        assertTrue(service.contains("serviceAdvance paused noAdvance"))
        assertTrue(service.contains("wantPlaying = wantPlaying"))
    }

    @Test
    fun focusAndBluetoothNeverTopManualPauseOrChildLock() {
        // 焦点回来：手动暂停清标记/意图后不续，儿童锁不续
        assertTrue(KeepPlaying.focusGainShouldResume(true, true, false))
        assertFalse(KeepPlaying.focusGainShouldResume(false, true, false))
        assertFalse(KeepPlaying.focusGainShouldResume(true, false, false))
        assertFalse(KeepPlaying.focusGainShouldResume(true, true, true))
        // 蓝牙重连：断开打停或自动播放+意图在播才续
        assertTrue(
            KeepPlaying.bluetoothReconnectShouldResume(
                true, false, false, false, false, false, true,
            ),
        )
        assertTrue(
            KeepPlaying.bluetoothReconnectShouldResume(
                false, true, true, false, false, false, true,
            ),
        )
        // 手动暂停（标记已清、意图停）不续；儿童锁不续
        assertFalse(
            KeepPlaying.bluetoothReconnectShouldResume(
                false, true, false, false, false, false, true,
            ),
        )
        assertFalse(
            KeepPlaying.bluetoothReconnectShouldResume(
                true, true, true, true, false, false, true,
            ),
        )
        val service = src("player/PlaybackService.kt")
        // 焦点内部暂停不污染 wantPlaying
        assertTrue(service.contains("focusInternalPause = true"))
        assertTrue(service.contains("keepPlaying focusInternalPause want kept"))
        assertTrue(service.contains("KeepPlaying.focusGainShouldResume("))
        assertTrue(service.contains("KeepPlaying.bluetoothReconnectShouldResume("))
        assertTrue(service.contains("bluetoothReconnect childLocked"))
        // 已打停状态下手动暂停经转发层改意图+清待恢复标记
        assertTrue(service.contains("override fun pause()"))
        assertTrue(service.contains("pausedByBluetooth = false\n        pausedByFocusLoss = false"))
        // 焦点待恢复取消，焦点回来不自续顶起手动暂停
        assertTrue(service.contains("cancelPendingFocusResume()"))
        assertTrue(service.contains("focusPendingResume cancelled"))
        // 配置停播被打停状态也执行（儿童锁焦点回来不顶起）
        assertTrue(service.contains("if (wantPlaying) {\n            val deadline"))
    }

    @Test
    fun volumeRestoredOnStopAndLoad() {
        val service = src("player/PlaybackService.kt")
        assertTrue(service.contains("private fun restoreVolume()"))
        assertTrue(service.contains("private fun clearFallbackIntroPending()"))
        // 服务装载：跳片头静音否则恢复 1（推进/跳集两处）
        assertEquals(
            2,
            service.split("if (intro > 0) player.volume = 0f else restoreVolume()")
                .size - 1,
        )
        // 外部装载/停播经转发层恢复
        assertTrue(service.contains("override fun setMediaItem(mediaItem: MediaItem)"))
        assertTrue(service.contains("override fun stop()"))
        assertTrue(service.contains("override fun clearMediaItems()"))
        val controller = src("player/PlayerController.kt")
        // 控制器装载/暂停/停播恢复音量
        assertTrue(controller.split("volume = 1f").size - 1 >= 3)
    }

    @Test
    fun controllerDisconnectedPlayNotFakeSuccess() {
        val controller = src("player/PlayerController.kt")
        assertTrue(controller.contains("if (c == null || !c.isConnected)"))
        assertTrue(controller.contains("pendingIntent.onPlayAttempt()"))
        // pending 意图互斥：断开暂停后点播放/恢复，旧暂停作废
        val intent = PendingPlaybackIntent()
        intent.onPause(connected = false)
        assertTrue(intent.pendingPause)
        intent.onPlayAttempt()
        assertEquals(PendingPlaybackIntent.Action.None, intent.consume())
        intent.onPause(connected = false)
        intent.onResume(connected = false)
        assertEquals(PendingPlaybackIntent.Action.Resume, intent.consume())
        // 已连接执行的暂停/停播不留 pending，重连不误暂停
        intent.onPause(connected = true)
        assertEquals(PendingPlaybackIntent.Action.None, intent.consume())
        intent.onStop(connected = true)
        assertEquals(PendingPlaybackIntent.Action.None, intent.consume())
        // 断开停播重连真停；之后点播放覆盖
        intent.onStop(connected = false)
        assertEquals(PendingPlaybackIntent.Action.Stop, intent.consume())
        intent.onStop(connected = false)
        intent.onResume(connected = false)
        assertEquals(PendingPlaybackIntent.Action.Resume, intent.consume())
        // consume 后清账，不重复执行
        assertEquals(PendingPlaybackIntent.Action.None, intent.consume())
    }

    @Test
    fun prefetchHeadersTightenedAndBounded() {
        // host+path 兜底：同资源签名变化命中，别的路径不串源
        assertEquals(
            "cdn.example.com/a/b.mp3",
            headerHostPathKey("https://cdn.example.com/a/b.mp3?sign=1"),
        )
        assertEquals(
            headerHostPathKey("https://cdn.example.com/a/b.mp3?sign=1"),
            headerHostPathKey("https://cdn.example.com/a/b.mp3?sign=2"),
        )
        assertFalse(
            headerHostPathKey("https://cdn.example.com/a/b.mp3") ==
                headerHostPathKey("https://cdn.example.com/other/c.mp3"),
        )
        assertNull(headerHostPathKey("not a url"))
        // 注册表限容 LRU
        val map = BoundedMap<String, Int>(3)
        for (i in 1..5) map.put("k$i", i)
        assertEquals(3, map.size())
        assertNull(map.get("k1"))
        assertEquals(5, map.get("k5"))
        map.get("k3")
        map.put("k6", 6)
        assertEquals(3, map.get("k3"))
        val prefetch = src("player/Prefetch.kt")
        assertTrue(prefetch.contains("headersByHostPath"))
        assertFalse(prefetch.contains("headersByHost["))
        assertTrue(prefetch.contains("MAX_HEADER_ENTRIES = 300"))
    }

    @Test
    fun resolvedFutureTimestampInvalidAndManualRestore() {
        val now = 1_000_000L
        assertTrue(resolvedAddressFresh(now - 1_000, now, 600_000))
        assertFalse(resolvedAddressFresh(now + 1, now, 600_000))
        assertFalse(resolvedAddressFresh(now + 86_400_000, now, 600_000))
        assertFalse(resolvedAddressFresh(now - 600_000, now, 600_000))
        // 手动/预取标记区分，旧无标记按手动保护
        assertTrue(isManualDownloadData("manual".toByteArray()))
        assertFalse(isManualDownloadData("prefetch".toByteArray()))
        assertTrue(isManualDownloadData(null))
        val prefetch = src("player/Prefetch.kt")
        assertTrue(prefetch.contains("at > nowMs"))
        assertTrue(prefetch.contains("resolvedAddressFresh("))
        assertTrue(prefetch.contains("restoreDownloadRegistration(downloads)"))
        assertTrue(prefetch.contains("restoreDownloadRegistration(downloadManager.currentDownloads)"))
        assertTrue(prefetch.contains(".setData(DOWNLOAD_DATA_MANUAL)"))
        assertTrue(prefetch.contains(".setData(DOWNLOAD_DATA_PREFETCH)"))
        assertTrue(prefetch.contains("sharedManualKeys"))
    }
}
