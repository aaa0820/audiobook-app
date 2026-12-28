package io.github.aaa0820.audiobook

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.aaa0820.audiobook.ui.DynamicColorFallback
import io.github.aaa0820.audiobook.ui.contrastRatio
import io.github.aaa0820.audiobook.ui.darkenForContrast
import io.github.aaa0820.audiobook.ui.dynamicAccentColor
import io.github.aaa0820.audiobook.ui.deriveCoverColors
import io.github.aaa0820.audiobook.ui.dynamicBackgroundColor
import io.github.aaa0820.audiobook.ui.dynamicDirectoryCardColor
import io.github.aaa0820.audiobook.ui.dynamicDirectoryColor
import io.github.aaa0820.audiobook.ui.dynamicGradientColor
import io.github.aaa0820.audiobook.ui.dynamicGradientColors
import io.github.aaa0820.audiobook.ui.pickCoverColors
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 动态取色（2026-12-26 耐看版）：背景低饱和晕染、强调色只用小元素、对比度兜底 */
class DynamicColorTest {

    @Test fun accentFollowsCoverHueWithContrast() {
        // 红/紫/绿封面：强调色保持各自色相主导通道，且与压深背景对比度 ≥3.2
        val cases = listOf(
            Color(0xFFB03030) to { c: Color -> c.red > c.green && c.red > c.blue },
            Color(0xFF6A3FB5) to { c: Color -> c.blue > c.red && c.blue > c.green },
            Color(0xFF2E7D4F) to { c: Color -> c.green > c.red && c.green > c.blue },
        )
        for ((base, hueOk) in cases) {
            val bg = dynamicBackgroundColor(base)
            val accent = dynamicAccentColor(base, bg)
            assertTrue("色相跟随封面 $base -> $accent", hueOk(accent))
            assertTrue("强调色对比度≥3.2", contrastRatio(accent, bg) >= 3.2f)
            // 耐看钳制：背景饱和度≤0.36、明度0.18–0.34；强调色饱和度≤0.38
            assertTrue("背景饱和克制", saturation(bg) <= 0.37f)
            assertTrue("背景明度钳制", value(bg) in 0.17f..0.35f)
            assertTrue("强调色饱和度克制", saturation(accent) <= 0.39f)
            assertTrue("背景够深保白字", bg.luminance() <= 0.07f)
            assertTrue("白字对比度≥4.5", contrastRatio(Color.White, bg) >= 4.5f)
        }
    }

    @Test fun purpleBlueBackgroundHueFollowsNotGray() {
        // 2026-12-27 用户两图：紫封面背景灰褐、蓝封面背景灰，色相跟不上。
        // 放开后背景主导通道跟随封面、饱和度明显高于旧 0.18 上限、白字仍可读
        val purpleBg = dynamicBackgroundColor(Color(0xFF6A3FB5))
        assertTrue("紫背景蓝通道主导", purpleBg.blue > purpleBg.red && purpleBg.blue > purpleBg.green)
        assertTrue("紫背景不再灰", saturation(purpleBg) > 0.25f)
        val blueBg = dynamicBackgroundColor(Color(0xFF2B5EB8))
        assertTrue("蓝背景蓝通道主导", blueBg.blue > blueBg.green && blueBg.blue > blueBg.red)
        assertTrue("蓝背景不再灰", saturation(blueBg) > 0.25f)
        assertTrue(contrastRatio(Color.White, purpleBg) >= 4.5f)
        assertTrue(contrastRatio(Color.White, blueBg) >= 4.5f)
        // 目录色同步放开：紫目录色相跟随
        val purpleDir = dynamicDirectoryColor(Color(0xFF6A3FB5))
        assertTrue(purpleDir.blue > purpleDir.green)
        assertTrue(contrastRatio(Color.White, purpleDir) >= 4.5f)
    }

    @Test fun brightAndGrayCoversStayReadable() {
        // 浅色封面：背景压深到白字可读；灰封面不硬造色相
        val brightBg = darkenForContrast(Color(0xFFF5E9C8), 0.42f)
        assertTrue(brightBg.luminance() <= 0.16f)
        assertTrue(contrastRatio(Color.White, brightBg) >= 4.5f)
        val grayAccent = dynamicAccentColor(Color(0xFF808080), dynamicBackgroundColor(Color(0xFF808080)))
        val spread = maxOf(grayAccent.red, grayAccent.green, grayAccent.blue) -
            minOf(grayAccent.red, grayAccent.green, grayAccent.blue)
        assertTrue("灰封面保持中性", spread < 0.05f)
        assertTrue("回退深灰够深", DynamicColorFallback.luminance() <= 0.16f)
    }

    @Test fun extractionOrderAndFallbackWired() {
        val cover = File("src/main/java/io/github/aaa0820/audiobook/ui/CoverColor.kt").readText()
        // 按面积权重取色（dominant/muted 优先，不再 vibrant 优先），
        // 450ms 平滑过渡，失败回退深灰
        assertTrue(cover.contains("pickCoverColors"))
        assertTrue(!cover.contains("vibrantSwatch"))
        assertTrue(cover.contains("share >= 0.08f"))
        assertTrue(cover.contains("family.share < 0.04f"))
        assertTrue(cover.contains("tween(durationMillis = 450)"))
        assertTrue(cover.contains("extractFailed"))
        assertTrue(cover.contains("DynamicColorFallback"))
        // 耐看钳制数值写死守卫，防以后又调回音乐式鲜艳
        assertTrue(cover.contains("minOf(s * 0.70f, 0.36f)"))
        assertTrue(cover.contains("v.coerceIn(0.18f, 0.34f)"))
        assertTrue(cover.contains("(s * 0.55f).coerceIn(0.18f, 0.38f)"))
        val player = File("src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt").readText()
        // 纯白主题关动态取色走白底，其余主题才走 dynamicBackgroundColor
        assertTrue(player.contains("val animatedBg = if (pureWhite) Color.White else dynamicBackgroundColor(baseColor)"))
        assertTrue(player.contains("alpha = 0.26f"))
        // 多色渐变+漂移守卫：3色提取、14秒来回、色标±0.06、暂停停漂
        assertTrue(cover.contains("按面积权重取色"))
        assertTrue(cover.contains("deriveCoverColors"))
        assertTrue(player.contains("SimpleGradientBackground(coverColors, playing = vm.player.playing)"))
        assertTrue(player.contains("dt / 14000f"))
        assertTrue(player.contains("(phase - 0.5f) * 0.12f"))
        assertTrue(player.contains("if (!playing) return@LaunchedEffect"))
        assertTrue(player.contains("tint = fg,"))
        assertTrue(!player.contains("subtitleAccent"))
    }

    @Test fun gradientStopsMutedDistinctAndReadable() {
        // 录屏式多色：青绿/粉红/棕紫三色标低饱和、明度钳制、白字对比≥4.5
        val bases = listOf(Color(0xFF2E8B7A), Color(0xFFD96A85), Color(0xFF7A5A8B))
        val stops = bases.mapIndexed { i, c -> dynamicGradientColor(c, i) }
        for (stop in stops) {
            assertTrue("渐变饱和克制", saturation(stop) <= 0.37f)
            assertTrue("渐变明度钳制", value(stop) in 0.20f..0.47f)
            assertTrue("白字对比≥4.5", contrastRatio(Color.White, stop) >= 4.5f)
        }
        // 三色标色相可区分（主导通道不同），不是单色平涂
        assertTrue(stops[0].green >= stops[0].red)
        assertTrue(stops[1].red > stops[1].green)
        assertTrue(stops[2].blue > stops[2].green)
        // 单色派生凑满3色且互不相同；灰封面不硬造色相
        val derived = deriveCoverColors(Color(0xFFB03030))
        assertTrue(derived.size == 3 && derived.toSet().size == 3)
        val gray = deriveCoverColors(Color(0xFF808080))
        assertTrue(gray.all { saturation(it) < 0.05f })
    }

    @Test fun directoryColorFollowsCoverMutedAndReadable() {
        // 目录跟随封面（2026-12-26 深红底图）：红封面出深红、色相跟随，
        // 低饱和耐看、明度钳制、白字对比≥6；当前集卡同色系略亮
        val dir = dynamicDirectoryColor(Color(0xFFB03030))
        assertTrue("深红跟随", dir.red > dir.green && dir.red > dir.blue)
        assertTrue("饱和克制", saturation(dir) <= 0.63f)
        assertTrue("明度钳制", value(dir) in 0.20f..0.47f)
        assertTrue("白字对比≥6", contrastRatio(Color.White, dir) >= 6f)
        val card = dynamicDirectoryCardColor(dir)
        assertTrue("当前集卡略亮", card.luminance() > dir.luminance())
        assertTrue("卡同色系", card.red > card.green && card.red > card.blue)
        // 蓝/绿封面同样跟随；浅色封面压深保白字
        assertTrue(dynamicDirectoryColor(Color(0xFF3050B0)).blue >
            dynamicDirectoryColor(Color(0xFF3050B0)).red)
        assertTrue(contrastRatio(Color.White, dynamicDirectoryColor(Color(0xFFF5E9C8))) >= 6f)
        // 接线：只简洁页目录用 directoryColor，经典与其余弹层走 sheetColor
        val player = File("src/main/java/io/github/aaa0820/audiobook/ui/PlayerScreen.kt").readText()
        assertTrue(player.contains("panel == Panel.Chapters && simpleStyle"))
        assertTrue(player.contains("directoryCardColor"))
        assertTrue(player.contains("else {\n                sheetColor"))
    }

    @Test fun smallAreaRedSealDoesNotDominateWhiteCover() {
        // 雪中悍刀行式封面：主体浅灰/中灰/深灰蓝，只有 2% 高饱和红印章。
        // 旧 vibrant 优先取成深红；按面积取主色必须是浅灰家族，目录出灰调。
        val pixels = buildList {
            repeat(700) { add(Color(0xFFDACDCD)) } // 浅灰主体 70%
            repeat(180) { add(Color(0xFF766F76)) } // 中灰
            repeat(100) { add(Color(0xFF242834)) } // 深灰蓝
            repeat(20) { add(Color(0xFFC0272D)) } // 红印章 2%
        }
        val picked = pickCoverColors(pixels)
        assertTrue("主色浅灰低饱和", saturation(picked.first()) < 0.12f)
        assertTrue("主色不是红", picked.first().red - picked.first().green < 0.08f)
        // 红不进渐变三色
        assertTrue("渐变无高饱和红", picked.all { saturation(it) < 0.35f })
        val dir = dynamicDirectoryColor(picked.first())
        assertTrue("目录灰调低饱和", saturation(dir) < 0.12f)
        val spread = maxOf(dir.red, dir.green, dir.blue) -
            minOf(dir.red, dir.green, dir.blue)
        assertTrue("目录通道接近灰", spread < 0.06f)
        assertTrue("目录白字对比≥6", contrastRatio(Color.White, dir) >= 6f)
        // 背景/强调同样灰调
        assertTrue(saturation(dynamicBackgroundColor(picked.first())) < 0.12f)
        assertTrue(
            saturation(dynamicAccentColor(picked.first(), dynamicBackgroundColor(picked.first()))) < 0.16f,
        )
    }

    @Test fun largeAreaVibrantStillWins() {
        // 鲜艳色面积够大（60% 红）时仍当主色，不是把 vibrant 一刀切掉
        val pixels = buildList {
            repeat(600) { add(Color(0xFFB03030)) }
            repeat(400) { add(Color(0xFFF2EDE8)) }
        }
        val picked = pickCoverColors(pixels)
        assertTrue("大面积红主导", picked.first().red > picked.first().green + 0.15f)
        assertTrue(
            "目录深红跟随",
            dynamicDirectoryColor(picked.first()).red > dynamicDirectoryColor(picked.first()).green,
        )
    }

    @Test fun neutralGradientStopTintedByChromaticCover() {
        // 2026-12-28 我的治愈系游戏：蓝封面第三色标取黑色区出灰带。
        // 主色有彩时中性次色染主色相；白封面整组中性不硬造色相
        val stops = dynamicGradientColors(
            listOf(Color(0xFF6D9DD9), Color(0xFF18365E), Color(0xFF050505)),
        )
        assertTrue("中性色标不再灰", saturation(stops[2]) > 0.18f)
        assertTrue("中性色标跟蓝", stops[2].blue > stops[2].red)
        assertTrue(stops.all { contrastRatio(Color.White, it) >= 4.5f })
        val grayStops = dynamicGradientColors(
            listOf(Color(0xFFDACDCD), Color(0xFF766F76), Color(0xFF242834)),
        )
        assertTrue("白封面不硬造色相", grayStops.all { saturation(it) < 0.20f })
    }

    private fun saturation(c: Color): Float {
        val max = maxOf(c.red, c.green, c.blue)
        val min = minOf(c.red, c.green, c.blue)
        return if (max == 0f) 0f else (max - min) / max
    }

    private fun value(c: Color): Float = maxOf(c.red, c.green, c.blue)
}

