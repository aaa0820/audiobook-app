package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-28 真机两处：首页迷你胶囊消失又出现反复闪；
 * 插件管理开关巨大、卡、点不了关闭。
 */
class MiniPluginFixTest {

    private fun read(path: String) = File(path).readText()

    @Test
    fun closedMiniCapsuleNotResurrectedByHistoryFlow() {
        val vm = read(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        )
        // 关闭先立防复活标记，恢复逻辑查标记，显式播放清除
        assertTrue(vm.contains("private var miniClosedByUser = false"))
        assertTrue(
            vm.contains(
                "if (restoredOnce || miniClosedByUser || playerBook != null) return",
            ),
        )
        val close = vm.substringAfter("fun closeMiniPlayer()")
            .substringBefore("fun handlePlaybackFailure")
        assertTrue(close.indexOf("miniClosedByUser = true") in 0 until
            close.indexOf("flushProgress()"))
        assertTrue(vm.contains("miniClosedByUser = false"))
        // 胶囊压在磨砂/Haze 层之上，不被内容层盖住闪烁
        val root = read(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppRoot.kt",
        )
        assertTrue(root.contains(".zIndex(2f)"))
        assertTrue(root.contains("showChrome && vm.currentBook != null"))
    }

    @Test
    fun pluginSwitchCompactAndToggleFastPath() {
        val plugin = read(
            "src/main/java/io/github/aaa0820/audiobook/ui/PluginScreen.kt",
        )
        // 紧凑开关 42x24/滑块18，Material 大开关不再用
        assertTrue(plugin.contains("private fun CompactSwitch("))
        assertTrue(plugin.contains("Modifier.size(width = 42.dp, height = 24.dp)"))
        assertFalse(plugin.contains("material3.Switch"))
        assertTrue(plugin.contains("role = Role.Switch"))
        // 位置动画只在拖动时，点开关不整表弹簧
        assertTrue(plugin.contains("draggingKey == null ||"))
        // 源 key 派生状态，不每帧重建列表重启 effect
        assertTrue(plugin.contains("derivedStateOf { vm.sources.map { it.key } }"))
        // VM 快路径：启停只补丁不全量恢复
        val vm = read(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        )
        assertTrue(vm.contains("快路径：只是启停/当前源/排序/付费标记变了"))
        assertTrue(vm.contains("if (patched != cur) sources[i] = patched"))
    }
}
