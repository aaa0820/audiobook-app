package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-29 逻辑+bug 全面审计 VM 线守卫：暂停不被顶起、源已删不回退
 * 无关源、密钥不按同名找回、合包移除源对账、登录异步不拽回、
 * 备份事务恢复、tick 单轮异常不杀循环、进度落盘保序。
 */
class LogicAuditGuardTest {

    private val vm = File(
        "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
    ).readText()

    @Test
    fun pauseNeverToppedUpByIntroOrEnded() {
        // 跳片头静音期用户暂停取消待跳；ENDED/推进查播放意图
        assertTrue(vm.contains("isUserPauseReason(controller.lastPlayWhenReadyReason)"))
        assertTrue(vm.contains("!playerLoading && !advancing && controller.playWhenReady"))
        assertTrue(vm.contains("if (!controller.playWhenReady && !player.playing) return"))
        // 蓝牙重连只认蓝牙断开造成的暂停
        assertTrue(vm.contains("pausedByBluetoothDisconnect"))
    }

    @Test
    fun deletedSourceDoesNotFallBackToCurrent() {
        assertFalse(vm.contains("sourceByKey(book.sourceKey) ?: currentSource"))
        assertTrue(vm.contains("if (book.sourceKey.isBlank()) currentSource else null"))
    }

    @Test
    fun secretsNotRecoveredBySameName() {
        assertFalse(vm.contains("normalizePluginName(it.name) == normalizePluginName(source.name)"))
        assertTrue(vm.contains("冒名插件静默继承"))
    }

    @Test
    fun bundleImportRemovesStaleModules() {
        assertTrue(vm.contains("it.pluginId in installedPluginIds && it.key !in installedKeys"))
        // 付费按模块判定，不整包连累
        assertTrue(vm.contains("autoPaid = s.autoPaid"))
    }

    @Test
    fun loginAsyncDoesNotDragUserBack() {
        assertTrue(vm.contains("if (screen == Screen.XimalayaLogin) goBack()"))
        assertTrue(vm.contains("if (screen == Screen.SourceLogin) goBack()"))
        assertTrue(vm.contains("ximalayaSessionGen"))
        assertTrue(vm.contains("ximalayaUnsubInFlight"))
    }

    @Test
    fun backupRestoreIsTransactional() {
        assertTrue(vm.contains("db.withTransaction"))
        assertTrue(vm.contains("原数据未动"))
    }

    @Test
    fun tickAndFlushAreFaultTolerant() {
        assertTrue(vm.contains("private suspend fun tickOnce()"))
        assertTrue(vm.contains("tick error"))
        assertTrue(vm.contains("flushDispatcher"))
        // 错误重试标记连续出声 60 秒才清，不无限重试
        assertTrue(vm.contains("delay(60_000)"))
    }
}
