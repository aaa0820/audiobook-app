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
