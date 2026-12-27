package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.FollowCodec
import io.github.aaa0820.audiobook.data.FollowState
import io.github.aaa0820.audiobook.data.PlaybackGuard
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
        assert(vm.contains("driftSec > 2f")) { "恢复播放 seek 应只在偏差大/回退时" }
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
        // 通知控件五键顺序：上一集/后退15/快进15/下一集槽位
        val service = File(root, "player/PlaybackService.kt").readText()
        val prevIdx = service.indexOf("SLOT_BACK_SECONDARY")
        val replayIdx = service.indexOf("SLOT_BACK)")
        val forwardIdx = service.indexOf("SLOT_FORWARD)")
        val nextIdx = service.indexOf("SLOT_FORWARD_SECONDARY")
        assert(prevIdx in 0 until replayIdx && replayIdx < forwardIdx && forwardIdx < nextIdx) {
            "通知控件槽位顺序应为上一集/后退15/快进15/下一集"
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
    }
}
