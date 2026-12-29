package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.KeepPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 防暂停全链审计守卫（2026-12-29 用户「不要再出现暂停情况了」）：
 * 意图模型纯判定 + 服务看门狗/错误恢复/集尾补推进接线扫描。
 * 用户自己暂停与配置停播绝不顶起，外部打停必须恢复。
 */
class KeepPlayingTest {

    @Test
    fun userPauseNeverResumed() {
        assertTrue(KeepPlaying.isUserPauseReason(KeepPlaying.REASON_USER))
        assertTrue(KeepPlaying.isUserPauseReason(KeepPlaying.REASON_REMOTE))
        assertFalse(KeepPlaying.isUserPauseReason(KeepPlaying.REASON_FOCUS_LOSS))
        assertFalse(KeepPlaying.isUserPauseReason(KeepPlaying.REASON_NOISY))
        // 用户/远程/集尾/焦点都不立即抢恢复
        for (reason in listOf(
            KeepPlaying.REASON_USER, KeepPlaying.REASON_REMOTE,
            KeepPlaying.REASON_END, KeepPlaying.REASON_FOCUS_LOSS,
        )) {
            assertFalse(
                KeepPlaying.resumeImmediatelyAfterKnock(
                    reason, false, false, false, true,
                ),
            )
        }
    }

    @Test
    fun noisyRespectsDeviceSettings() {
        // 有线拔出：设置开着暂停=用户配置不恢复；关着被误伤立即恢复
        assertFalse(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_NOISY, fromBluetooth = false,
                pauseOnHeadsetUnplug = true,
                pauseOnBluetoothDisconnect = false,
                simultaneousEnhanced = false,
            ),
        )
        assertTrue(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_NOISY, fromBluetooth = false,
                pauseOnHeadsetUnplug = false,
                pauseOnBluetoothDisconnect = true,
                simultaneousEnhanced = false,
            ),
        )
        // 蓝牙断开按蓝牙开关，不被有线开关误伤
        assertTrue(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_NOISY, fromBluetooth = true,
                pauseOnHeadsetUnplug = true,
                pauseOnBluetoothDisconnect = false,
                simultaneousEnhanced = false,
            ),
        )
        assertFalse(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_NOISY, fromBluetooth = true,
                pauseOnHeadsetUnplug = false,
                pauseOnBluetoothDisconnect = true,
                simultaneousEnhanced = false,
            ),
        )
        // 增强模式全恢复；系统抑制恢复
        assertTrue(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_NOISY, true, true, true, true,
            ),
        )
        assertTrue(
            KeepPlaying.resumeImmediatelyAfterKnock(
                KeepPlaying.REASON_SUPPRESSED, false, true, true, false,
            ),
        )
    }

    @Test
    fun focusResumeDelayedAndCapped() {
        val knock = 1_000_000L
        val transient = KeepPlaying.FocusLossKind.Transient
        // 已知暂时丢失（同时听自管监听）：20 秒内不抢（等焦点
        // 自己回来自动续），满 20 秒还没回来才抢一次，封顶不变
        assertFalse(
            KeepPlaying.focusResumeDue(knock, knock + 19_000, emptyList(), transient),
        )
        assertTrue(
            KeepPlaying.focusResumeDue(knock, knock + 20_000, emptyList(), transient),
        )
        // 10 分钟窗内抢满 3 次停下，不与打断方无限互抢
        val recent = listOf(knock, knock + 1_000, knock + 2_000)
        assertFalse(
            KeepPlaying.focusResumeDue(knock, knock + 30_000, recent, transient),
        )
        // 窗口外的旧记录不占额度
        val old = listOf(knock - KeepPlaying.FOCUS_RESUME_WINDOW_MS - 1)
        assertTrue(
            KeepPlaying.focusResumeDue(knock, knock + 30_000, old, transient),
        )
        assertFalse(
            KeepPlaying.focusResumeDue(0, knock + 60_000, emptyList(), transient),
        )
        // 永久丢失（其他 App 抢占）永不抢回，等用户手动点播放；
        // 类别未知（普通模式 Media3 不暴露 change）也不抢：
        // 暂时打断焦点回来自动续，长通话不再 20 秒被抢一次
        for (kind in listOf(
            KeepPlaying.FocusLossKind.Permanent,
            KeepPlaying.FocusLossKind.Unknown,
        )) {
            assertFalse(
                KeepPlaying.focusResumeDue(knock, knock + 20_000, emptyList(), kind),
            )
            assertFalse(
                KeepPlaying.focusResumeDue(knock, knock + 600_000, emptyList(), kind),
            )
        }
        // AudioManager change 数值映射：LOSS 永久，TRANSIENT/
        // CAN_DUCK 暂时，其余未知
        assertEquals(
            KeepPlaying.FocusLossKind.Permanent,
            KeepPlaying.focusLossKind(KeepPlaying.FOCUS_CHANGE_LOSS),
        )
        assertEquals(
            KeepPlaying.FocusLossKind.Transient,
            KeepPlaying.focusLossKind(KeepPlaying.FOCUS_CHANGE_LOSS_TRANSIENT),
        )
        assertEquals(
            KeepPlaying.FocusLossKind.Transient,
            KeepPlaying.focusLossKind(
                KeepPlaying.FOCUS_CHANGE_LOSS_TRANSIENT_CAN_DUCK,
            ),
        )
        assertEquals(
            KeepPlaying.FocusLossKind.Unknown,
            KeepPlaying.focusLossKind(KeepPlaying.FOCUS_CHANGE_GAIN),
        )
    }

    @Test
    fun stallEscalates() {
        assertEquals(
            KeepPlaying.StallAction.Wait, KeepPlaying.stallAction(5, 0),
        )
        assertEquals(
            KeepPlaying.StallAction.Resume, KeepPlaying.stallAction(6, 0),
        )
        assertEquals(
            KeepPlaying.StallAction.Wait, KeepPlaying.stallAction(17, 1),
        )
        assertEquals(
            KeepPlaying.StallAction.Reload, KeepPlaying.stallAction(18, 1),
        )
        assertEquals(
            KeepPlaying.StallAction.Reresolve, KeepPlaying.stallAction(36, 2),
        )
        // 之后每 30 秒再重新取址，网络恢复即续播
        assertEquals(
            KeepPlaying.StallAction.Wait, KeepPlaying.stallAction(65, 3),
        )
        assertEquals(
            KeepPlaying.StallAction.Reresolve, KeepPlaying.stallAction(66, 3),
        )
        assertTrue(KeepPlaying.fakePlayingDue(3))
        assertFalse(KeepPlaying.fakePlayingDue(2))
        // 退避表拉长覆盖网络恢复，不再几秒就停死
        assertTrue(KeepPlaying.ERROR_RETRY_DELAYS_SEC.sum() >= 40)
        assertTrue(KeepPlaying.ADVANCE_RETRY_DELAYS_MS.sum() >= 40_000)
    }

    @Test
    fun serviceWatchdogWired() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val service = File(root, "player/PlaybackService.kt").readText()
        val vm = File(root, "ui/AppViewModel.kt").readText()
        // 意图看门狗在服务侧跑（界面被清 VM tick 全死也救）
        assertTrue(service.contains("startKeepPlayingWatchdog()"))
        assertTrue(service.contains("keepPlayingTick()"))
        assertTrue(service.contains("wantPlaying = false"))
        assertTrue(service.contains("KeepPlaying.focusResumeDue"))
        // 焦点类别区分：同时听自管监听记暂时/永久，永久清标记
        // 不抢回等手动；普通模式 pwr 焦点丢失记 Unknown 不抢
        assertTrue(service.contains("lastFocusLossKind"))
        assertTrue(service.contains("KeepPlaying.focusLossKind(change)"))
        assertTrue(service.contains("focusLossPermanent noGrab"))
        assertTrue(
            service.contains("KeepPlaying.FocusLossKind.Unknown"),
        )
        assertTrue(service.contains("KeepPlaying.stallAction"))
        assertTrue(service.contains("serviceErrorRecovery()"))
        assertTrue(service.contains("endedUnhandledMediaId"))
        // 分钟定时/夜间/儿童锁服务侧停播（界面被清也触发）
        assertTrue(service.contains("sleepDeadlineMs"))
        assertTrue(service.contains("keepPlaying childLock stop"))
        assertTrue(service.contains("keepPlaying nightPause stop"))
        // 同时听 CAN_DUCK 不暂停；后台上下集服务自己跳不死键
        assertTrue(service.contains("AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit"))
        assertTrue(service.contains("fun serviceJump(delta: Int)"))
        // 跳片头服务侧不再 5 秒 seek 兜底（seek 进未缓冲停落点）
        assertFalse(service.contains("delay(5_000)\n                val pending = fallbackIntroPending"))
        // 快照带已知总集数+定时截止，闭包末尾拉新目录确认
        assertTrue(vm.contains("knownTotal = maxOf(book.chapterCount"))
        assertTrue(vm.contains("sleepDeadlineMs = if (player.sleepRemainSec > 0)"))
        assertTrue(vm.contains("mayFetchDetail"))
        assertTrue(vm.contains("eng.details(src, bk)"))
        // 失败延迟重试/目录刷新延迟重试/音质失败回滚/清缓存保当前集
        assertTrue(vm.contains("scheduleFailureRetry(errorText)"))
        assertTrue(vm.contains("目录刷新失败，30秒后自动重试"))
        assertTrue(vm.contains("qualitySwitch failed revert="))
        assertTrue(vm.contains("prefetchManager.clearCache(keepKey)"))
        // 控制器断线重连+暂停意图不丢
        val controller = File(root, "player/PlayerController.kt").readText()
        assertTrue(controller.contains("controller?.isConnected == true"))
        assertTrue(controller.contains("pendingPause"))
        assertTrue(controller.contains("lastPlayWhenReadyReason"))
    }

    @Test
    fun sourceCapsuleAndSettingsInMine() {
        val root = File("src/main/java/io/github/aaa0820/audiobook/ui")
        val home = File(root, "HomeShelf.kt").readText()
        val mine = File(root, "MineScreen.kt").readText()
        // 首页换源胶囊照漫读参考图：圆图标+源名+下拉，两版首页共用一颗
        assertTrue(home.contains("private fun SourceSwitchCapsule"))
        assertTrue(home.contains(".height(52.dp)"))
        assertTrue(home.contains("HomeSourceCapsuleOverlay"))
        assertTrue(home.contains("Icons.Rounded.KeyboardArrowDown"))
        assertTrue(home.contains("vm.homeBuiltinXimalaya -> \"喜马拉雅\""))
        // 设置展开在我的页（一级二级），首页顶行无齿轮防重复，不跳独立设置页
        assertFalse(home.contains("Screen.PlaybackSettings"))
        assertFalse(home.contains("Icons.Rounded.Settings"))
        assertFalse(mine.contains("vm.screen = Screen.PlaybackSettings"))
        assertTrue(mine.contains("SettingsGroupCard("))
        assertTrue(mine.contains("PlaybackSettingsGroup(vm)"))
    }
}
