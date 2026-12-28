package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.BackLogic
import io.github.aaa0820.audiobook.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
        // 插件/设置/等级回来处底栏页：首页进回首页，我的进回我的；成就回等级；登录回插件
        for (sub in listOf(
            Screen.Sources, Screen.PlaybackSettings, Screen.Level,
        )) {
            assertEquals(Screen.Home, BackLogic.target(sub, Screen.Home, null, null))
            assertEquals(Screen.Profile, BackLogic.target(sub, Screen.Profile, null, null))
        }
        assertEquals(
            Screen.Level,
            BackLogic.target(Screen.Achievement, Screen.Home, null, null),
        )
        assertEquals(
            Screen.Sources,
            BackLogic.target(Screen.SourceLogin, Screen.Home, null, null),
        )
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
        // 编辑资料返回回「我的」
        assertEquals(
            Screen.Profile,
            BackLogic.target(Screen.ProfileEdit, Screen.Profile, null, null),
        )
        // 首页返回 null = 双击退出
        assertNull(BackLogic.target(Screen.Home, Screen.Home, null, null))
    }
}
