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
            Screen.Profile,
            BackLogic.target(Screen.Player, Screen.Profile, null, null),
        )
    }

    @Test
    fun detailBackToOriginList() {
        assertEquals(
            Screen.Search,
            BackLogic.target(Screen.Detail, Screen.Home, Screen.Search, null),
        )
        assertEquals(
            Screen.History,
            BackLogic.target(Screen.Detail, Screen.Profile, Screen.History, null),
        )
        assertEquals(
            Screen.Shelf,
            BackLogic.target(Screen.Detail, Screen.Shelf, null, null),
        )
    }

    @Test
    fun searchAndProfileSubPages() {
        assertEquals(
            Screen.Home,
            BackLogic.target(Screen.Search, Screen.Home, null, null),
        )
        for (sub in listOf(
            Screen.History, Screen.Sources, Screen.PlaybackSettings,
            Screen.Level, Screen.Achievement,
        )) {
            assertEquals(Screen.Profile, BackLogic.target(sub, Screen.Profile, null, null))
        }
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
