package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.AdvanceLogic
import io.github.aaa0820.audiobook.data.FollowCodec
import io.github.aaa0820.audiobook.data.FollowState
import io.github.aaa0820.audiobook.data.PlaybackGuard
import io.github.aaa0820.audiobook.player.AdvanceLocks
import io.github.aaa0820.audiobook.player.SilenceSkipTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 照参考图补的设置：夜间暂停/儿童锁/追更纯逻辑 + 真生效入口源码扫描 */
class PlaybackGuardTest {

    @Test
    fun childLockCrossNight() {
        val start = PlaybackGuard.minuteOfDay(22, 30)
        val end = PlaybackGuard.minuteOfDay(7, 0)
        assertTrue(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(23, 0), start, end))
        assertTrue(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(2, 0), start, end))
        assertTrue(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(6, 59), start, end))
        assertFalse(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(7, 0), start, end))
        assertFalse(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(12, 0), start, end))
        assertFalse(PlaybackGuard.isChildLocked(PlaybackGuard.minuteOfDay(22, 29), start, end))
    }

    @Test
    fun nightPauseMinute() {
        assertTrue(
            PlaybackGuard.isNightPauseMinute(
                PlaybackGuard.minuteOfDay(2, 0), PlaybackGuard.minuteOfDay(2, 0),
            ),
        )
        assertFalse(
            PlaybackGuard.isNightPauseMinute(
                PlaybackGuard.minuteOfDay(2, 1), PlaybackGuard.minuteOfDay(2, 0),
            ),
        )
        assertEquals("2:00", PlaybackGuard.fmtClock(2, 0))
        assertEquals("22:30", PlaybackGuard.fmtClock(22, 30))
    }

    @Test
    fun followCodecAndRefresh() {
        val states = mapOf("src|url1" to FollowState(100, 3), "src|url2" to FollowState(50, 0))
        val (date, decoded) = FollowCodec.decode(FollowCodec.encode("2026-12-24", states))
        assertEquals("2026-12-24", date)
        assertEquals(states, decoded)
        assertEquals(FollowState(103, 3), FollowCodec.refreshed(100, 103))
        assertEquals(FollowState(100, 0), FollowCodec.refreshed(100, 98))
        assertEquals(FollowState(100, 0), FollowCodec.refreshed(0, 100))
    }

    @Test
    fun settingsWiredToRealBehavior() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("checkPlaybackGuards")) { "夜间暂停/儿童锁未接 tick" }
        assert(vm.contains("childLockedNow")) { "儿童锁未拦播放" }
        assert(vm.contains("maybeCheckFollowUpdates")) { "追更未刷新" }
        assert(vm.contains("onAudioDevicesRemoved")) { "蓝牙断开未监听" }
        val service = File(root, "player/PlaybackService.kt").readText()
        assert(service.contains("applyAudioFocusMode")) { "同时听未接音频焦点" }
        assert(service.contains("bluetoothNextChapter")) { "蓝牙下一集开关未接" }
        val settings = File(root, "ui/ProfileScreen.kt").readText()
        assert(settings.contains("listOf(0, 1, 3, 5, 9)")) { "预缓冲应可调到 9 集" }
        assert(settings.contains("追更数量")) { "缺追更数量设置" }
        assert(settings.contains("儿童锁")) { "缺儿童锁设置" }
    }

    @Test
    fun togglePlayNoSeekStutterAndSkipSmartWiring() {
        // 2026-12-27「点播放点暂停会顿」：恢复播放不得无条件 seek（整数秒 vs 毫秒永不相等）
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(!vm.contains("if (pos != controller.positionMs")) { "恢复播放仍无条件 seek 会顿" }
        assert(vm.contains("resumePositionSec(")) { "恢复播放落点应只认播放器真实位置" }
        assert(!vm.contains("driftSec")) { "不许拿 UI 旧位置比偏差 seek 回旧断点" }
        // 跳头尾智能化：两集先锁定、付费只用已缓存地址、设置状态显示
        assert(vm.contains("lockSkipDetection")) { "两集锁定未接" }
        assert(vm.contains("paidSaver")) { "付费源分析应只用已缓存地址" }
        val analyzer = File(root, "player/SkipAnalyzer.kt").readText()
        assert(analyzer.contains("onPartial")) { "分析器应支持两集先锁定回调" }
        val settings = File(root, "ui/ProfileScreen.kt").readText()
        assert(settings.contains("自动识别跳片头")) { "设置缺自动识别开关" }
        assert(settings.contains("已锁定")) { "设置缺识别状态显示" }
        // 2026-12-27 −1/+1 微调：锁定值微调存本书、复验不覆盖、长按连加
        assert(vm.contains("fun adjustSkipIntro") && vm.contains("fun adjustSkipOutro")) {
            "缺 −1/+1 微调入口"
        }
        assert(vm.contains("userIntroSec = result.userIntroSec ?: prev?.userIntroSec")) {
            "复验锁定应透传保留用户微调值"
        }
        assert(vm.contains("d.userIntroSec ?: d.introSec")) { "生效秒数应优先用户微调值" }
        val stepper = File(root, "ui/SkipStepper.kt").readText()
        assert(stepper.contains("detectTapGestures") && stepper.contains("delay(400)")) {
            "微调按钮应支持长按连加"
        }
        assert(settings.contains("SkipSecondStepper")) { "设置页缺微调步进器" }
        // 2026-12-27 播放页回详情：书名/封面（两样式）点按回当前书详情
        assert(vm.contains("fun openPlayerBookDetail")) { "缺播放页回详情入口" }
        val player = File(root, "ui/PlayerScreen.kt").readText()
        assert(player.split("openPlayerBookDetail").size - 1 >= 4) {
            "两样式书名+封面共四处应可回详情"
        }
        assert(player.contains("SkipSecondStepper")) { "播放页跳头尾弹层缺微调步进器" }
    }

    @Test
    fun rapidChapterJumpGenerationGuard() {
        // 2026-12-27「听了上一集再听下一集会暂停」：连续切集旧任务作废，
        // 迟到结果/异常/外部暂停回调不得覆盖新集
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("playGeneration")) { "起播代次守卫缺失" }
        assert(vm.contains("if (generation != playGeneration) return@launch")) {
            "旧集迟到异常应被代次守卫拦下"
        }
        assert(vm.contains("if (generation != playGeneration) return")) {
            "旧集取址迟到不应装进播放器"
        }
        assert(vm.contains("controller.currentMediaId == mediaKeyLoaded")) {
            "外部暂停同步应核对媒体归属"
        }
        // 通知控件五键顺序（2026-12-28 换位）：后退15/上一集/暂停/下一集/快进15，
        // 上下集靠中间（BACK/FORWARD 槽），±15 在外侧（SECONDARY 槽）
        val service = File(root, "player/PlaybackService.kt").readText()
        val replayIdx = service.indexOf("SLOT_BACK_SECONDARY")
        val prevIdx = service.indexOf("SLOT_BACK)")
        val nextIdx = service.indexOf("SLOT_FORWARD)")
        val forwardIdx = service.indexOf("SLOT_FORWARD_SECONDARY")
        assert(replayIdx in 0 until prevIdx && prevIdx < nextIdx && nextIdx < forwardIdx) {
            "通知控件槽位顺序应为后退15/上一集/下一集/快进15"
        }
        // provider 拼装同序：seekBack 在上一集前、下一集在 seekForward 前
        val provider = service.substringAfter("private class FiveButtonNotificationProvider(")
        assert(provider.indexOf("seekBack?.let") in 0 until provider.indexOf("\"上一集\"")) {
            "通知 provider 后退15 应在上一集前"
        }
        assert(provider.indexOf("\"下一集\"") in 0 until provider.indexOf("seekForward?.let")) {
            "通知 provider 下一集应在快进15前"
        }
        // ±15 必须走自定义命令：默认 provider 过滤 Player 命令按钮只剩三键
        assert(service.contains("setSessionCommand(SessionCommand(ACTION_SEEK_BACK_15")) {
            "后退15未走自定义命令，通知会被过滤"
        }
        assert(service.contains("setSessionCommand(SessionCommand(ACTION_SEEK_FORWARD_15")) {
            "快进15未走自定义命令，通知会被过滤"
        }
        assert(service.contains("FiveButtonNotificationProvider")) { "五键通知 provider 缺失" }
        assert(service.contains("setMediaNotificationProvider(FiveButtonNotificationProvider")) {
            "五键通知 provider 未安装"
        }
        assert(service.contains("setSubtitle(displaySubtitle")) { "通知副标题章节名未填" }
        assert(service.contains("setArtist(displaySubtitle")) { "通知第二行章节名未填" }
        // 假播放看门狗 + 封面回退上一张（切集通知显示播放中却没声、封面丢默认图标）
        assert(vm.contains("fakePlayingTicks")) { "假播放看门狗缺失" }
        assert(service.contains("lastGoodBitmap")) { "通知封面失败应回退上一张成功封面" }
    }

    @Test
    fun introSkipDoesNotStopPlayback() {
        // 2026-12-27「跳完片头自动停止了」三道守卫：
        // 片头落点安全化、片尾判定守卫、切集迟到事件宽限、缓冲卡死自愈
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("safeIntroStartSec(")) { "片头落点未安全化" }
        assert(vm.contains("introSkip = true")) { "跳片头起播路径未标记" }
        assert(vm.contains("outroTriggerReady(")) { "片尾判定未走守卫" }
        assert(vm.contains("staleEnded")) { "切集迟到 ENDED 未守卫" }
        assert(vm.contains("bufferingStuckTicks")) { "缓冲卡死看门狗缺失" }
        // 374集：缓冲看门狗原地seek重置加载、每6秒seek永远缓冲不完
        assert(!vm.contains("controller.seekTo(posNow.toLong())")) {
            "缓冲看门狗不许原地seek重置加载"
        }
        assert(vm.contains("introSeekDecision(")) { "跳片头未等缓冲到落点" }
        assert(vm.contains("bufferedPositionMs")) { "未核对已缓冲位置" }
        assert(vm.contains("lastStartAtMs = System.currentTimeMillis()")) {
            "起播时刻未记录，迟到事件守卫无从判断"
        }
        // 2026-12-27「跳到20秒就不播放了」：跳片头不带位置冷启动，
        // 0 秒静音起播、出声后 seek 落点、到位恢复音量
        assert(vm.contains("val deferIntroSeek = introSkip && startSec > 0")) {
            "跳片头未走延迟 seek"
        }
        assert(vm.contains("startPositionSec = if (deferIntroSeek) 0L")) {
            "跳片头仍带位置装载，未缓冲区间会卡死"
        }
        assert(vm.contains("maybeApplyPendingIntroSeek()")) { "延迟跳片头未推进" }
        assert(vm.contains("controller.setVolume(0f)")) { "延迟跳片头未静音起播" }
        assert(vm.contains("cancelPendingIntroSeek()")) {
            "用户暂停/seek 未取消延迟跳片头，音量可能不恢复"
        }
        // 2026-12-28「跳完了，片头也不播放」落点00:23暂停：seek 后
        // 被外部打停守卫自动恢复，用户主动暂停清守卫不被顶起
        assert(vm.contains("introGuardShouldResume(")) { "跳片头守卫未接线" }
        assert(vm.contains("introGuardKey = targetKey")) { "seek 落点未立守卫" }
        assert(vm.contains("introGuardKey = null")) { "守卫未清理" }
        assert(vm.contains("introGuardKey == null")) {
            "守卫期内外部暂停同步仍把 UI 打成暂停"
        }
        // 服务侧硬守卫+App内诊断日志（v1.0.116 落点仍暂停、用户问日志在哪）
        assert(vm.contains("PlaybackService.armIntroGuard(target)")) { "服务守卫未武装" }
        assert(vm.indexOf("armIntroGuard(target)") < vm.indexOf("controller.seekTo(target.toLong())")) { "守卫必须先于seek武装" }
        assert(vm.contains("PlaybackService.disarmIntroGuard()")) { "用户暂停未解除服务守卫" }
        assert(vm.contains("DiagLog.log(")) { "诊断事件未落盘" }
        val service = File(root, "player/PlaybackService.kt").readText()
        assert(service.contains("serviceGuard forcePlay")) { "服务侧强制恢复未接线" }
        assert(service.contains("maybeFallbackIntroSeek()")) { "服务兜底跳片头未等缓冲" }
        assert(service.contains("PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS")) {
            "焦点丢失未区分处理"
        }
        val profile = File(root, "ui/ProfileScreen.kt").readText()
        assert(profile.contains("fun DiagLogScreen")) { "诊断日志页缺失" }
        assert(profile.contains("复制全部")) { "诊断日志不能复制" }
        val controller = File(root, "player/PlayerController.kt").readText()
        assert(controller.contains("onPlayWhenReadyChanged")) {
            "playWhenReady 被打停不上报，守卫只能等 tick"
        }
    }

    @Test
    fun externalReviewSixIssuesFixed() {
        // 2026-12-27 外部审查6条核实后修复的接线守卫
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val prefetch = File(root, "player/Prefetch.kt").readText()
        // 1 切集不删已预缓冲完成的那集
        assert(prefetch.contains("downloadIndex.getDownload(key)")) { "schedule 未查完成态就删" }
        assert(prefetch.contains("STATE_COMPLETED ||")) { "下载完成未摘 activeKeys" }
        val detail = File(root, "ui/SearchDetail.kt").readText()
        // 2 目录定位 header 变化/倒序部分加载重定位
        assert(detail.contains("locatedHeaderItems != headerItems")) { "header 变化未重定位" }
        assert(detail.contains("descOrder && partialLoading")) { "倒序部分加载仍提前定位" }
        val vm = File(root, "ui/AppViewModel.kt").readText()
        // 3 夜间暂停触发日期落盘
        assert(vm.contains("saveNightPauseFiredDate(today)")) { "夜间暂停日期未落盘" }
        // 4 借封面/超分开关即时生效
        assert(vm.contains("before.coverBorrow != settings.coverBorrow")) { "封面开关未即时触发" }
        val service = File(root, "player/PlaybackService.kt").readText()
        // 5 handler 未注册不回退 seek 本集末尾
        assert(!service.contains("super.seekToNext()")) { "上下集仍回退 super.seekToNext" }
        // 6 通知封面只回退同一封面，不跨书串图
        assert(service.contains("sameCoverUri(lastGoodUri!!, raw)")) { "封面回退未校验同图" }
    }

    @Test
    fun detailPlayerNavNeverLoops() {
        // 2026-12-28 录屏：详情目录↔播放页反复互跳退不出去
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("private fun collapseTo(target: Screen)")) { "详情↔播放未做栈折叠" }
        assert(vm.contains("collapseTo(Screen.Detail)")) { "封面回详情仍新压一层" }
        assert(vm.contains("detailOrigin = null")) { "兜底来处未清，互指循环" }
        val detail = File(root, "ui/SearchDetail.kt").readText()
        assert(detail.contains("已暂停")) { "暂停时目录仍标正在播放" }
    }

    @Test
    fun advanceAtStaleListEndRefreshesAndWatchdog() {
        // 2026-12-28 第353集播到集尾暂停、下一集灰色：旧目录/部分前缀
        // 把当前集误认最后一集。已知总集数没听完，下一集必须放行
        assertTrue(AdvanceLogic.hasNext(352, 353, 900))
        assertTrue(AdvanceLogic.hasNext(352, 900, 900))
        assertFalse(AdvanceLogic.hasNext(899, 900, 900))
        // 末尾刷新：已知更多集必刷；免费源到末尾一律刷一次确认
        // （v1.0.114 仍停：靠缓存年龄判定，起播每集刷时间戳年龄
        // 永远只有一集时长，刷新永不触发）；付费源不白刷；同集只刷一次
        assertTrue(AdvanceLogic.shouldRefreshAtEnd(353, 900, 0, false, false))
        assertTrue(
            AdvanceLogic.shouldRefreshAtEnd(
                353, 353, AdvanceLogic.END_REFRESH_STALE_MS + 1, false, false,
            ),
        )
        assertTrue(AdvanceLogic.shouldRefreshAtEnd(353, 353, 60_000, false, false))
        assertFalse(
            AdvanceLogic.shouldRefreshAtEnd(
                353, 353, AdvanceLogic.END_REFRESH_STALE_MS + 1, true, false,
            ),
        )
        assertFalse(AdvanceLogic.shouldRefreshAtEnd(353, 900, 0, false, true))
        // ENDED tick 兜底：集尾+未处理+没暂停才补推进
        assertTrue(AdvanceLogic.endedWatchdogReady(505_000, 505_000, 60_000, true, false))
        assertFalse(AdvanceLogic.endedWatchdogReady(505_000, 505_000, 60_000, false, false))
        assertFalse(AdvanceLogic.endedWatchdogReady(505_000, 505_000, 60_000, true, true))
        assertFalse(AdvanceLogic.endedWatchdogReady(20_000, 505_000, 60_000, true, false))
        assertFalse(AdvanceLogic.endedWatchdogReady(505_000, 505_000, 1_000, true, false))
        // 接线：末尾刷新、tick 兜底、按钮放行、目录刷新同步播放列表
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("refreshChaptersThenPlay(book, fromIndex + 1)")) {
            "播完在列表末尾未刷新目录就停"
        }
        assert(vm.contains("AdvanceLogic.endedWatchdogReady")) { "ENDED 无 tick 兜底" }
        // v1.0.114 仍停追加守卫：起播不刷目录时间戳、末尾刷新超时+
        // 失败重试封顶、推进加载卡死自愈、真末尾明示、诊断日志
        // 只查 startChapter 段：loadDetail 真拉目录完成时写时间戳是合法的
        val startChapterSeg = vm.substringAfter("val generation = playGeneration")
            .substringBefore("bookCache[book.id] = book")
        assert(!startChapterSeg.contains("chaptersCacheAt[book.id] = System.currentTimeMillis()\n        }")) {
            "起播仍刷目录时间戳，末尾刷新判定失效"
        }
        assert(startChapterSeg.contains("if (chaptersCacheAt[book.id] == null)")) {
            "起播时间戳应只在缺失时补写"
        }
        assert(vm.contains("withTimeoutOrNull(25_000)")) { "末尾刷新无超时，挂住永久停集尾" }
        assert(vm.contains("endRefreshAttempts")) { "刷新失败无重试计数" }
        assert(vm.contains("watchdog reset stuck advance")) { "推进加载卡死无自愈" }
        assert(vm.contains("已是最后一集")) { "真末尾停下不明示原因" }
        assert(vm.contains("DiagLog")) { "连播无诊断日志点" }
        assert(vm.contains("fun hasNextChapter()")) { "下一集放行未按已知总集数" }
        val player = File(root, "ui/PlayerScreen.kt").readText()
        assert(player.contains("enabled = hasNextChapter")) { "下一集按钮仍按已加载列表灰死" }
        assert(!player.contains("enabled = nextChapter != null")) { "下一集旧禁用条件残留" }
    }

    @Test
    fun serviceFallbackAdvanceAndThreeLocks() {
        // 防误跳三道锁：①集ID对上 ②起播1.5秒内不算播完 ③2秒内不重复推进
        assertTrue(AdvanceLocks.endedAccepted("b:363", "b:363", 60_000, 0, 100_000))
        assertFalse(AdvanceLocks.endedAccepted("b:362", "b:363", 60_000, 0, 100_000))
        assertFalse(AdvanceLocks.endedAccepted(null, "b:363", 60_000, 0, 100_000))
        assertFalse(AdvanceLocks.endedAccepted("b:363", "b:363", 1_499, 0, 100_000))
        assertTrue(AdvanceLocks.endedAccepted("b:363", "b:363", 1_500, 0, 100_000))
        assertFalse(
            AdvanceLocks.endedAccepted("b:363", "b:363", 60_000, 99_000, 100_000),
        )
        assertTrue(
            AdvanceLocks.endedAccepted("b:363", "b:363", 60_000, 98_000, 100_000),
        )
        // 静音跳参数：300ms 才裁、保留 100ms（默认 2 秒对句间停顿不生效）；
        // 片头音乐/报幕不是静音，不能替代智能秒数 seek（见 AdvanceBridge 评估）
        assertEquals(300_000L, SilenceSkipTuning.MIN_SILENCE_US)
        assertEquals(100_000L, SilenceSkipTuning.MAX_KEEP_US)
        // 接线：服务先接 ENDED、界面没人接兜底解析下一集（3 次重试）、
        // transitioning 前台保持 30 秒超时、快照发布/注销
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val service = File(root, "player/PlaybackService.kt").readText()
        assert(service.contains("Player.STATE_ENDED -> handleEnded()")) {
            "服务未先接 STATE_ENDED"
        }
        assert(service.contains("PlaybackQueueBridge.endedHandler")) {
            "服务未先问界面接不接"
        }
        assert(service.contains("for (attempt in 1..3)")) { "兜底解析无 3 次重试" }
        assert(service.contains("TRANSITION_TIMEOUT_MS = 30_000L")) {
            "过渡前台保持无 30 秒超时"
        }
        assert(service.contains("startInForegroundRequired || transitioning")) {
            "过渡期未保持前台"
        }
        assert(service.contains("SilenceSkipTuning.MIN_SILENCE_US")) {
            "跳静音未调灵敏参数"
        }
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("publishQueueSnapshot()")) { "起播未发布队列快照" }
        assert(vm.contains("PlaybackQueueBridge.endedHandler = { mediaId ->")) {
            "界面未注册 ENDED 接管"
        }
        assert(vm.contains("PlaybackQueueBridge.endedHandler = null")) {
            "VM 清除未注销接管，服务兜底永不触发"
        }
        assert(vm.contains("AdvanceLocks.endedAccepted")) { "界面推进未走三道锁" }
        assert(vm.contains("PlaybackQueueBridge.clear()")) { "关胶囊未作废快照" }
        // 服务兜底取址（2026-12-29 日志 399 集 giveUp noAddress）：
        // 预取窗口只在界面在时滚动，界面被清后连播几集耗尽——
        // 服务 miss 必须凭桥上闭包真走源解析，推进后滚动预解析补窗口，
        // 不能只干等重试同一张空缓存表
        val bridge = File(root, "player/AdvanceBridge.kt").readText()
        assert(bridge.contains("var addressResolver")) { "桥上无服务兜底取址闭包" }
        assert(bridge.contains("addressResolver = null")) {
            "关胶囊未作废取址闭包"
        }
        assert(vm.contains("PlaybackQueueBridge.addressResolver =")) {
            "发布快照未注册取址闭包"
        }
        // onCleared 只注销 endedHandler，绝不注销取址闭包——
        // 注销了界面一被清服务又只能等预取缓存、窗口耗尽必停
        val onClearedSeg = vm.substringAfter("override fun onCleared()")
            .substringBefore("super.onCleared()")
        assert(!onClearedSeg.contains("addressResolver")) {
            "onCleared 注销了取址闭包，服务兜底取址失效"
        }
        assert(service.contains("serviceAdvance resolveViaSource")) {
            "服务缓存 miss 未真走源解析"
        }
        assert(service.contains("serviceAdvance preResolve")) {
            "服务推进后未滚动预解析补窗口"
        }
        assert(service.contains("snapshot.prefetchAllowed")) {
            "滚动预解析未守付费省积分/prefetch=false"
        }
        assert(service.contains("serviceAdvance staleAddress")) {
            "源解析失败无过期旧地址最后兜底"
        }
    }
}
