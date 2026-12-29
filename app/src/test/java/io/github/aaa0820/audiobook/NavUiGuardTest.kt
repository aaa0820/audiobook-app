package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.UiTokens
import io.github.aaa0820.audiobook.ui.clampSeekSeconds
import io.github.aaa0820.audiobook.ui.episodeIndexWidthDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 导航/UI 线守卫：底部留白动态算、进度拖动预览松手 seek、双击退出 state、
 * 列表 key 带位置防重复崩、详情集号列宽、空状态返回、过期注释不回潮。
 */
class NavUiGuardTest {

    private val ui = File("src/main/java/io/github/aaa0820/audiobook/ui")
    private fun src(name: String) = File(ui, name).readText()

    @Test
    fun bottomPaddingFollowsNavBarAndMiniPlayer() {
        // 手势导航 inset 24：无迷你条 24+底栏78+16，有迷你条再+58
        assertEquals(118, UiTokens.bottomContentPaddingDp(24, withChrome = true, miniVisible = false))
        assertEquals(176, UiTokens.bottomContentPaddingDp(24, withChrome = true, miniVisible = true))
        // 三键导航 inset 48、无迷你条也不遮挡末行
        assertEquals(142, UiTokens.bottomContentPaddingDp(48, withChrome = true, miniVisible = false))
        // 全屏页（收藏/作者/插件）无底栏：只留 inset+16
        assertEquals(64, UiTokens.bottomContentPaddingDp(48, withChrome = false, miniVisible = true))
        assertEquals(16, UiTokens.bottomContentPaddingDp(0, withChrome = false, miniVisible = false))
        // 异常负 inset 不少留
        assertEquals(94, UiTokens.bottomContentPaddingDp(-10, withChrome = true, miniVisible = false))
        // 旧固定 232dp 不回潮
        val all = ui.listFiles { f -> f.extension == "kt" }.orEmpty()
            .joinToString("\n") { it.readText() }
        assertFalse("固定 232dp 底部留白已删", all.contains("232.dp"))
        assertTrue(src("AppRoot.kt").contains("UiTokens.miniPlayerVisible = miniVisible"))
    }

    @Test
    fun seekValueClamped() {
        assertEquals(50f, clampSeekSeconds(50f, 100), 0.001f)
        assertEquals(100f, clampSeekSeconds(150f, 100), 0.001f)
        assertEquals(0f, clampSeekSeconds(-5f, 100), 0.001f)
        // 时长未知：上限按 1 秒，Slider valueRange 不空、值不越界
        assertEquals(1f, clampSeekSeconds(5f, 0), 0.001f)
        assertEquals(0f, clampSeekSeconds(Float.NaN, 100), 0.001f)
    }

    @Test
    fun progressDragPreviewsAndSeeksOnRelease() {
        val player = src("PlayerScreen.kt")
        assertFalse("拖动不直连 seek", player.contains("onValueChange = onSeek"))
        assertTrue(player.contains("onValueChangeFinished"))
        assertTrue(player.contains("dragValue"))
        assertTrue("预览时间跟手", player.contains("scrubPreview ?: vm.player.positionSec"))
        assertTrue("value 钳制", player.contains("value = displaySec"))
    }

    @Test
    fun doubleBackUsesState() {
        val root = src("AppRoot.kt")
        assertTrue(root.contains("var lastBackAt by remember { mutableLongStateOf(0L) }"))
        assertFalse(root.contains("var lastBackAt = remember { 0L }"))
    }

    @Test
    fun listKeysCarryPositionAgainstDuplicates() {
        val sub = src("SubscriptionScreen.kt")
        // 听更新 / 订阅 / 顶部横滑订阅
        assertTrue(sub.contains("ep.chapterIndex}#\$pos"))
        assertTrue(sub.contains("key = { pos, sub -> \"\${sub.albumId}#\$pos\" }"))
        assertTrue(sub.contains("key(sub.albumId, subPos)"))
        val xm = src("XimalayaScreens.kt")
        // 收藏 / 作者专辑
        assertTrue(xm.contains("key = { pos, fav -> \"\${fav.trackId}#\$pos\" }"))
        assertTrue(xm.contains("key = { pos, album -> \"\${album.albumId}#\$pos\" }"))
        // 详情/播放目录 index 重复同样不崩
        assertTrue(src("SearchDetail.kt").contains("key = { pos, ch -> \"\${ch.index}#\$pos\" }"))
        assertTrue(src("PlayerScreen.kt").contains("key = { pos, ch -> \"\${ch.index}#\$pos\" }"))
    }

    @Test
    fun episodeIndexWidthByDigits() {
        assertEquals(18, episodeIndexWidthDp(1))
        assertEquals(18, episodeIndexWidthDp(2))
        assertEquals(26, episodeIndexWidthDp(3))
        assertEquals(34, episodeIndexWidthDp(4))
        assertEquals(42, episodeIndexWidthDp(5))
        assertEquals(18, episodeIndexWidthDp(0))
        val detail = src("SearchDetail.kt")
        assertTrue(detail.contains("episodeIndexWidthDp(indexDigits).dp"))
        // 作者行可收缩、演播封顶，长名不互相挤出屏
        assertTrue(detail.contains("Modifier.weight(1f, fill = false)"))
        assertTrue(detail.contains("Modifier.widthIn(max = 150.dp)"))
    }

    @Test
    fun navBarPaddingAndEmptyStateBack() {
        // 详情底栏 / 源登录 / 喜马登录 / 诊断页吃导航栏 inset
        assertTrue(src("SearchDetail.kt").contains(".background(Palette.HomeBg).navigationBarsPadding()"))
        assertTrue(src("SourceLogin.kt").contains(".navigationBarsPadding()"))
        assertTrue(src("XimalayaScreens.kt").contains(".navigationBarsPadding()"))
        assertTrue(src("ProfileScreen.kt").contains(".navigationBarsPadding()"))
        // 空状态明确返回按钮（详情/播放）
        assertTrue(src("SearchDetail.kt").contains("没有选中的书"))
        assertTrue(src("PlayerScreen.kt").contains("还没开始听"))
        assertTrue(src("SearchDetail.kt").contains(".clickable { vm.goBack() }"))
        assertTrue(src("PlayerScreen.kt").contains(".clickable { vm.goBack() }"))
    }

    @Test
    fun mineExpandedSurvivesLazyRecycle() {
        assertTrue(src("MineScreen.kt").contains("rememberSaveable(title)"))
    }

    @Test
    fun staleCommentsGone() {
        val home = src("HomeShelf.kt")
        assertFalse(home.contains("底栏首页/书架/我的三入口"))
        assertFalse(home.contains("中间大圆角搜索框"))
        assertFalse(home.contains("播放量永不显示"))
        val root = src("AppRoot.kt")
        assertFalse(root.contains("左下悬浮胶囊"))
        // 搜索返回口径：先弹来处栈，栈空兜底回首页（与 goBack 实现一致）
        val back = src("BackLogic.kt")
        assertTrue(back.contains("先弹真实来处栈"))
        assertTrue(back.contains("只有栈空才走这里回首页"))
    }
}
