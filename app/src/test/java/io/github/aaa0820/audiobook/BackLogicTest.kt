package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.BackLogic
import io.github.aaa0820.audiobook.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 返回逻辑逐条自检（用户 2026-12-24 真机反馈后定版） */
class BackLogicTest {

    @Test
    fun playerBackToOrigin() {
        // 详情进播放器 -> 回详情；迷你播放器进 -> 回当时页；无来处回底栏页
        assertEquals(
            Screen.Detail,
            BackLogic.target(Screen.Player, Screen.Home, Screen.Home, Screen.Detail),
        )
        assertEquals(
            Screen.Shelf,
            BackLogic.target(Screen.Player, Screen.Shelf, null, Screen.Shelf),
        )
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Player, Screen.Home, null, null),
        )
    }

    @Test
    fun detailBackToOriginList() {
        assertEquals(
            Screen.Search,
            BackLogic.target(Screen.Detail, Screen.Home, Screen.Search, null),
        )
        assertEquals(
            Screen.Shelf,
            BackLogic.target(Screen.Detail, Screen.Shelf, Screen.Shelf, null),
        )
        assertEquals(
            Screen.Shelf,
            BackLogic.target(Screen.Detail, Screen.Shelf, null, null),
        )
    }

    @Test
    fun detailFromPlayerFallbackNeverLoops() {
        // 2026-12-28 录屏：详情↔播放互跳退不出去。栈退空后详情来处=播放页，
        // 兜底必须回底栏页，绝不回播放页（否则与播放来处=详情互指无限循环）
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Detail, Screen.Home, Screen.Player, Screen.Detail),
        )
        assertEquals(
            Screen.Shelf,
            BackLogic.target(Screen.Detail, Screen.Shelf, Screen.Player, Screen.Detail),
        )
    }

    @Test
    fun searchAndSubPages() {
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Search, Screen.Home, null, null),
        )
        // 详情从首页进返回回首页（首页单网格，无分类全部列表页）
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Detail, Screen.Home, Screen.Home, null),
        )
        // 插件回来处底栏页：首页进回首页，我的进回我的；登录回插件
        assertEquals(Screen.Home, BackLogic.target(Screen.Sources, Screen.Home, null, null))
        assertEquals(Screen.Profile, BackLogic.target(Screen.Sources, Screen.Profile, null, null))
        assertEquals(
            Screen.Sources,
            BackLogic.target(Screen.SourceLogin, Screen.Home, null, null),
        )
    }

    @Test
    fun backStackEntriesCarryPageSnapshots() {
        // 详情A -> 作者 -> 详情B 返回不串书：栈条目带详情/作者/播放快照，
        // 同页换书显式压栈，返回恢复；同身份条目才跳过
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("ArrayDeque<BackStackEntry>()"))
        assertFalse(vm.contains("ArrayDeque<Screen>()"))
        assertTrue(vm.contains("data class DetailPageSnapshot("))
        assertTrue(vm.contains("data class AuthorPageSnapshot("))
        assertTrue(vm.contains("pushBackEntry(captureEntry(old))"))
        assertTrue(vm.contains("pushBackEntry(captureEntry(Screen.Detail))"))
        assertTrue(vm.contains("pushBackEntry(captureEntry(Screen.XimalayaAuthor))"))
        assertTrue(vm.contains("restoreEntry(top)"))
        assertTrue(vm.contains("if (entry != null) restoreEntry(entry)"))
        assertTrue(vm.contains("samePageIdentity(entry, captureEntry(screen))"))
        // 播放快照不覆盖正在播的书
        assertTrue(vm.contains("if (playerBook == null) playerBook = entry.playerBook"))
    }

    @Test
    fun tabsBackHomeAndHomeExits() {
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Shelf, Screen.Shelf, null, null),
        )
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Profile, Screen.Profile, null, null),
        )
        // 首页返回 null = 双击退出
        assertNull(BackLogic.target(Screen.Home, Screen.Home, null, null))
    }
}
