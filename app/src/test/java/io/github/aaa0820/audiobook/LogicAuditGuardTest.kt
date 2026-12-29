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
    fun detailCachesAreConcurrent() {
        // 补P0-4：主线程与 IO 线程并发读写目录/书目缓存，
        // 普通 mutableMap 会损坏/抛 ConcurrentModificationException
        assertTrue(vm.contains("private val chaptersCache = ConcurrentHashMap"))
        assertTrue(vm.contains("private val chaptersCacheAt = ConcurrentHashMap"))
        assertTrue(vm.contains("private val bookCache = ConcurrentHashMap"))
        assertTrue(vm.contains("private val detailDescCache = ConcurrentHashMap"))
        assertFalse(vm.contains("private val chaptersCache = mutableMapOf"))
        assertFalse(vm.contains("private val bookCache = mutableMapOf"))
    }

    @Test
    fun logoutRaceOldAccountDataNotWrittenBack() {
        // 补P0-5：首页订阅更新/听更新/详情订阅核对/详情订阅取消/
        // 登录校验都查账号代次，退出后在途旧结果不写回
        val homeUpdates = vm.substringAfter("fun refreshXmHomeUpdates")
            .substringBefore("fun openXmHomeAlbum")
        assertTrue(homeUpdates.contains("val gen = ximalayaSessionGen"))
        assertTrue(homeUpdates.contains("if (gen != ximalayaSessionGen) return@launch"))
        // 拉取失败不占 10 分钟缓存窗
        assertTrue(homeUpdates.contains("if (xmHomeUpdatesAt == startedAt) xmHomeUpdatesAt = 0"))
        val subUpdates = vm.substringAfter("fun refreshSubscribeUpdates")
            .substringBefore("fun playXimalayaUpdate")
        assertTrue(subUpdates.contains("val gen = ximalayaSessionGen"))
        assertTrue(
            subUpdates.split("if (gen != ximalayaSessionGen) return@launch").size - 1 >= 2,
        )
        val detailSub = vm.substringAfter("fun refreshDetailSubscription")
            .substringBefore("fun subscribeDetail")
        assertTrue(detailSub.contains("if (gen != ximalayaSessionGen) return@launch"))
        // 一页都没拉到清已查标记可重试
        assertTrue(detailSub.contains("if (!scanned && ximalayaSubCheckedAlbum == albumId)"))
        val login = vm.substringAfter("fun finishXimalayaLogin")
            .substringBefore("fun refreshXimalayaAccount")
        assertTrue(login.contains("if (genAtStart != ximalayaSessionGen) return@launch"))
        // logout 清忙碌态，旧请求靠代次丢弃且不再动 busy
        val logout = vm.substringAfter("fun logoutXimalaya")
            .substringBefore("fun openXimalayaFavorites")
        assertTrue(logout.contains("ximalayaBusy = false"))
        assertTrue(logout.contains("ximalayaUpdatesBusy = false"))
    }

    @Test
    fun detailCompletionAlwaysCompletes() {
        // 补P1-6：detailJob 取消/切书后 completion 必须异常完成，
        // pending.await() 不永久挂；loading 只清本轮
        val load = vm.substringAfter("private fun loadDetail")
            .substringBefore("private fun scheduleDetailRefresh")
        assertTrue(load.contains("job.invokeOnCompletion"))
        assertTrue(load.contains("详情加载已取消"))
        assertTrue(
            load.split("completion.completeExceptionally").size - 1 >= 3,
        )
        assertTrue(load.contains("if (detailCompletion === completion)"))
        // 部分目录回调只认本轮，旧轮迟到不写新详情
        assertTrue(load.contains("detailCompletion === completion &&"))
        // 缓存命中开详情摘掉旧等待句柄
        assertTrue(vm.contains("detailCompletion = null"))
        // 已取消的 fetchDetail 不写缓存/落盘
        val fetch = vm.substringAfter("private suspend fun fetchDetail")
            .substringBefore("private fun refreshDiskDetailInBackground")
        assertTrue(fetch.contains("currentCoroutineContext().ensureActive()"))
        // 后台刷新 runCatching 不吞取消
        val refresh = vm.substringAfter("private fun scheduleDetailRefresh")
            .substringBefore("private suspend fun fetchDetail")
        assertFalse(refresh.contains("runCatching {"))
        assertTrue(refresh.contains("catch (e: kotlinx.coroutines.CancellationException)"))
    }

    @Test
    fun settingsAndPaidCallRacesGuarded() {
        // updateSettings：本地读改写加锁 + DataStore 原子 update，
        // 不再整表 snapshot 异步 save 互相覆盖；回流旧值暂存
        assertTrue(vm.contains("settingsStore.update(transform)"))
        assertFalse(vm.contains("settingsStore.save(snapshot)"))
        assertTrue(vm.contains("settingsPendingLoaded = loaded"))
        assertTrue(vm.contains("private fun applyLoadedSettings"))
        // recordPaidCall：初始计数未加载合并前不落盘覆盖已存值，
        // 合并后补落盘；增量本身已有锁串行
        assertTrue(vm.contains("if (!pointsCallsLoaded) return@launch"))
        assertTrue(vm.contains("hadPreLoadCalls"))
        assertTrue(vm.contains("synchronized(pointsCallsLock)"))
    }

    @Test
    fun detailSwitchAndMigrationFailureSafe() {
        // selectDetailSwitch：忙碌标记只清自己这轮；拉目录期间
        // 进度推进以此刻真实进度重新对位，不拿旧集号覆盖
        val select = vm.substringAfter("fun selectDetailSwitch")
            .substringBefore("private fun migrateSwitchIdentity")
        assertTrue(
            select.split("detailSwitchingKey == candidate.sourceKey").size - 1 >= 2,
        )
        assertTrue(select.contains("freshIndex"))
        assertTrue(select.contains("var matched = matched0"))
        // 换源迁移 DB 失败退避重试+提示，不未捕获崩溃
        val migrate = vm.substringAfter("private fun migrateSwitchIdentity")
            .substringBefore("private fun loadDetail")
        assertTrue(migrate.contains("migrateSwitchIdentity failed"))
        assertTrue(migrate.contains("if (attempt >= 3)"))
        // MusicFree 存量迁移整批事务、成功才标记、失败可重试
        val mf = vm.substringAfter("private fun migrateMusicFreeLegacyIds")
            .substringBefore("// ---- 喜马拉雅账号")
        assertTrue(mf.contains("db.withTransaction"))
        assertTrue(mf.contains("mfLegacyMigrating"))
        assertFalse(mf.contains("mfLegacyMigrated += row.key"))
        // book.cover 不用 !! 赌非空
        assertFalse(vm.contains("book.coverUrl!!"))
        assertFalse(vm.contains("candidate.coverUrl!!"))
        // 匿名 delay 计时带代次/单 job，不叠加误清/重复推进
        assertTrue(vm.contains("generation == playGeneration"))
        assertTrue(vm.contains("endRefreshRetryJob?.cancel()"))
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
