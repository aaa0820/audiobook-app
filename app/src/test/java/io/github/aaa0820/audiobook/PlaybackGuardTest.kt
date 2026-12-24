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
}
