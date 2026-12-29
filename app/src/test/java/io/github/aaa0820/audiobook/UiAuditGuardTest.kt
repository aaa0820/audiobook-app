package io.github.aaa0820.audiobook

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.aaa0820.audiobook.ui.Palette
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * 界面+性能审查分项 C 守卫（2026-12-28）：
 * 前景（字/图标/进度）必须走 Palette.PrimaryText（砖红，白底 5.0:1），
 * 不直接拿 Primary/Accent 当字色（深色档底色与前景色不同值）；
 * 列表行去重防重复 key 崩、聚合 derivedStateOf 防陈旧/反复比较、
 * 设置页拆 Lazy item、滑杆松手落盘、日志/分享图 IO 不上主线程。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiAuditGuardTest {

    private val ui = File("src/main/java/io/github/aaa0820/audiobook/ui")
    private fun src(name: String) = File(ui, name).readText()

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    @Test
    fun primaryTextReadableInAllThemes() {
        // 纯白：砖红强调，前景/按钮字对底可读
        Palette.apply(dark = false, pureWhite = true)
        assertTrue("纯白主色砖红", Palette.Primary.red > Palette.Primary.green)
        assertTrue(
            "纯白前景对白底 >=4.5:1，实际 ${contrast(Palette.PrimaryText, Palette.Bg)}",
            contrast(Palette.PrimaryText, Palette.Bg) >= 4.5f,
        )
        assertTrue(contrast(Palette.OnPrimary, Palette.Primary) >= 4.5f)
        // 浅色：前景与原 Primary 同值，对白卡 >=4.5:1
        Palette.apply(dark = false, pureWhite = false)
        assertTrue(contrast(Palette.PrimaryText, Palette.Surface) >= 4.5f)
        // 深色：前景对深底 >=4.5:1
        Palette.apply(dark = true, pureWhite = false)
        assertTrue(contrast(Palette.PrimaryText, Palette.Bg) >= 4.5f)
        Palette.apply(dark = false, pureWhite = false)
    }

    @Test
    fun noPrimaryOrAccentAsForegroundOutsidePlayer() {
        // PlayerScreen 归播放分项，本守卫只管其余界面
        val offenders = ui.listFiles { f -> f.extension == "kt" }.orEmpty()
            .filter { it.name !in setOf("Theme.kt", "PlayerScreen.kt", "AppViewModel.kt") }
            .flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    val bad = line.contains("color = Palette.Primary,") ||
                        line.contains("color = Palette.Primary)") ||
                        line.contains("color = Palette.Accent,") ||
                        line.contains("selected -> Palette.Primary") &&
                        !line.contains("PrimaryText") ||
                        line.contains("color: Color = Palette.Primary,")
                    if (bad) "${f.name}:${i + 1}: ${line.trim()}" else null
                }
            }
        assertTrue("Primary/Accent 不作前景（纯白隐形）: $offenders", offenders.isEmpty())
        // M3 默认前景（TextButton/滑杆/开关）走 PrimaryText
        val theme = src("Theme.kt")
        assertTrue(theme.contains("primary = Palette.PrimaryText"))
        assertTrue(theme.contains("remember(dark, mode) { Palette.apply"))
    }

    @Test
    fun listRowsDedupedAndAggDerived() {
        val home = src("HomeShelf.kt")
        assertTrue(home.contains("vm.homeBooks.distinctBy { it.id }.chunked(3)"))
        assertTrue(home.contains("vm.xmHomeBooks.distinctBy { it.albumId }.chunked(3)"))
        assertTrue(home.contains("vm.shelf.distinctBy { it.key }.chunked(3)"))
        val detail = src("SearchDetail.kt")
        assertTrue(detail.contains("vm.searchResults.distinctBy { it.id }.chunked(3)"))
        assertFalse("聚合不用 remember(groups.toList())", detail.contains("remember(groups.toList()"))
        assertTrue(detail.contains("derivedStateOf { groups.associate"))
        // 行内书卡按 id key，封面重试状态不串书
        assertTrue(src("Components.kt").contains("key(book.id)"))
        assertTrue(home.contains("key(book.id)"))
    }

    @Test
    fun coverRetryCappedAndDescriptionNotDuplicated() {
        val components = src("Components.kt")
        assertTrue(components.contains("attempt < if (upgrade) 2 else 1"))
        assertTrue(components.contains("contentDescription: String? = null"))
        assertFalse(components.contains("contentDescription = book.title"))
        // 迷你胶囊无文字入口，封面带书名标签
        assertTrue(src("AppRoot.kt").contains("contentDescription = book.title"))
        // 请求 key 带 bookUrl，换源 Referer 不复用旧请求
        assertTrue(components.contains("remember(book.coverUrl, book.bookUrl, attempt, upgrade)"))
    }

    @Test
    fun settingsLazySplitAndSliderCommitsOnFinish() {
        val profile = src("ProfileScreen.kt")
        // 设置展开在我的页：六组各一个 Lazy item，不再整页一个 item（屏外全组合）
        val mine = src("MineScreen.kt")
        assertTrue(
            "我的页设置 Lazy item >=7，实际 ${mine.split("        item {").size - 1}",
            mine.split("        item {").size - 1 >= 7,
        )
        assertTrue(profile.contains("onValueChangeFinished"))
        assertFalse(
            "滑杆拖动不逐 tick 落盘",
            profile.contains("onValueChange = { v ->\n                        vm.updateSettings"),
        )
    }

    @Test
    fun mainThreadIoMovedOff() {
        val profile = src("ProfileScreen.kt")
        assertFalse(
            "诊断日志不在组合期主线程读文件",
            profile.contains("mutableStateOf(io.github.aaa0820.audiobook.player.DiagLog.readAll())"),
        )
        assertTrue(profile.contains("Dispatchers.IO"))
        val achievement = src("AchievementScreen.kt")
        assertTrue(achievement.contains("private suspend fun shareAchievement"))
        assertTrue(achievement.contains("Dispatchers.IO"))
    }
}
