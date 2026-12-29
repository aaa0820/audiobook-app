package io.github.aaa0820.audiobook

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.aaa0820.audiobook.data.ThemeMode
import io.github.aaa0820.audiobook.ui.AppTheme
import io.github.aaa0820.audiobook.ui.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 深色模式文字回归：2026-12-24 真机插件页源名黑字看不清，
 * 根因不写 color 的 Text/Icon 用 LocalContentColor 默认黑色。
 * AppTheme 必须把默认内容色设为 Palette.Text。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DarkThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun darkThemeDefaultContentColorIsLight() {
        var seen: Color? = null
        composeRule.setContent {
            AppTheme(ThemeMode.Dark) {
                seen = LocalContentColor.current
                Text("博看有声")
            }
        }
        composeRule.runOnIdle {
            assertEquals(Palette.Text, seen)
            assertTrue("深色默认文字应为浅色", (seen?.red ?: 0f) > 0.8f)
            assertTrue(Palette.isDark)
        }
    }

    @Test
    fun lightThemeDefaultContentColorIsDark() {
        var seen: Color? = null
        composeRule.setContent {
            AppTheme(ThemeMode.Light) {
                seen = LocalContentColor.current
                Text("博看有声")
            }
        }
        composeRule.runOnIdle {
            assertEquals(Palette.Text, seen)
            assertTrue("浅色默认文字应为深色", (seen?.red ?: 1f) < 0.3f)
        }
    }

    @Test
    fun pureWhiteThemeIsWhiteBgDarkText() {
        var seen: Color? = null
        composeRule.setContent {
            AppTheme(ThemeMode.PureWhite) {
                seen = LocalContentColor.current
                Text("纯白")
            }
        }
        composeRule.runOnIdle {
            assertEquals(Color.White, Palette.Bg)
            assertEquals(Color.White, Palette.HomeBg)
            assertTrue(Palette.isPureWhite)
            assertTrue(!Palette.isDark)
            assertTrue("纯白默认文字应为深色", (seen?.red ?: 1f) < 0.3f)
            // 纯白底+砖红强调（2026-12-28 用户选砖红）：选中浅砖红底，
            // 关键按钮/进度砖红白字，其余仍全部浅色
            assertEquals("纯白主色砖红", Color(0xFFB5503C), Palette.Primary)
            assertEquals("纯白强调砖红", Color(0xFFB5503C), Palette.Accent)
            assertEquals("纯白按钮字白", Color.White, Palette.OnPrimary)
            assertTrue("纯白次层应为浅色", Palette.Surface2.red > 0.9f)
            // 选中底浅砖红不刺眼：三通道红>绿>蓝且整体浅
            assertTrue(Palette.AccentSoft.red > 0.9f && Palette.AccentSoft.red > Palette.AccentSoft.green)
            assertTrue(Palette.AccentText.red > Palette.AccentText.green)
        }
        // 播放页纯白接线：白底+深字前景+动态背景关闭；前景走 Palette.Text
        // （纯白档即 0xFF1A1A1A，见 Theme.apply），不写死颜色（StyleConsistencyTest 守卫）
        val player = File("src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt").readText()
        assertTrue(player.contains("if (pureWhite) Color.White else darkenForContrast"))
        assertTrue(player.contains("if (!pureWhite) SimpleGradientBackground"))
        assertTrue(player.contains("(if (Palette.isPureWhite) Palette.Text else Color.White)"))
        assertTrue(player.contains("if (Palette.isPureWhite) Palette.AccentText else Palette.AccentLight"))
        // 设置入口有纯白档
        val profile = File("src/main/java/io/github/aaa0820/audiobook/ui/ProfileScreen.kt").readText()
        assertTrue(profile.contains("ThemeMode.PureWhite -> \"纯白\""))
        // 纯白播放页轻提示/选中芯片浅色，换源弹层浅底
        assertTrue(player.contains("if (Palette.isPureWhite) Palette.Surface2"))
        assertTrue(player.contains("activeColor: Color = if (Palette.isPureWhite) Palette.Primary"))
        val detail = File("src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt").readText()
        assertTrue(detail.contains("containerColor = Palette.Surface"))
        assertTrue(detail.contains("contentColor = Palette.OnPrimary"))
    }

    @Test
    fun noHardcodedBlackTextInUi() {
        val uiDir = File("src/main/java/io/github/aaa0820/audiobook/ui")
        val offenders = uiDir.listFiles { f -> f.extension == "kt" }.orEmpty()
            .filter { it.name != "Theme.kt" }
            .flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    if (line.contains("color = Color.Black") || line.contains("tint = Color.Black")) {
                        "${f.name}:${i + 1}"
                    } else null
                }
            }
        assertTrue("硬编码黑色文字/图标: $offenders", offenders.isEmpty())
    }
}
