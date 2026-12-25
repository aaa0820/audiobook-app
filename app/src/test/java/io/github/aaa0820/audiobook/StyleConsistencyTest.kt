package io.github.aaa0820.audiobook

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 全 App 风格统一 + 详情首帧优化防回归（2026-12-24 自检批次） */
class StyleConsistencyTest {
    private val ui = File("src/main/java/io/github/aaa0820/audiobook/ui")
    private fun uiText() = ui.listFiles { f -> f.extension == "kt" }
        .orEmpty().joinToString("\n") { it.readText() }

    @Test
    fun noFractionalFontSizesOrOddRadii() {
        val text = uiText()
        assertFalse("半档字号应归一到整数档", Regex("""fontSize = \d+\.5\.sp""").containsMatchIn(text))
        assertFalse(text.contains("RoundedCornerShape(14.dp)"))
        assertFalse(text.contains("RoundedCornerShape(6.dp)"))
    }

    @Test
    fun semanticColorsAndBottomPaddingUseTokens() {
        val outsideTheme = ui.listFiles { f -> f.extension == "kt" && f.name != "Theme.kt" }
            .orEmpty().joinToString("\n") { it.readText() }
        // 播放器橙/等级色等封面派生色除外，删除/开关/提醒走 Palette 语义色
        assertFalse(outsideTheme.contains("Color(0xFFD64545)"))
        assertFalse(outsideTheme.contains("Color(0xFFF97316)"))
        assertFalse(outsideTheme.contains("bottom = 232.dp"))
        assertTrue(uiText().contains("UiTokens.BottomContentPadding"))
    }

    @Test
    fun detailFirstFrameOptimizationsStay() {
        val vm = File(ui, "AppViewModel.kt").readText()
        assertTrue("已拉过的书应同步复用详情缓存", vm.contains("cachedChapters != null"))
        assertTrue(vm.contains("详情缓存全源复用"))
        val detail = File(ui, "SearchDetail.kt").readText()
        assertTrue("目录首批 60 行", detail.contains("mutableStateOf(60)"))
        val cover = File(ui, "CoverColor.kt").readText()
        assertTrue("取色延后首帧", cover.contains("delay(120)"))
        assertTrue("取色小图", cover.contains(".size(128)"))
        assertFalse("无引用取色函数已删", cover.contains("fun rememberCoverColor"))
    }

    @Test
    fun subPageHeadDoesNotClipTrailingText() {
        val components = File(ui, "Components.kt").readText()
        assertTrue("页头最小高度防大字体裁切", components.contains("heightIn(min = 56.dp)"))
        assertTrue("右侧动作自适应宽度", components.contains("widthIn(min = 48.dp)"))
        assertFalse("右侧动作不能再是 40dp 固定框", components.contains("Box(Modifier.size(40.dp), contentAlignment"))
        val level = File(ui, "LevelScreen.kt").readText()
        assertTrue("等级页顶部留白 18dp", level.contains("PaddingValues(top = 18.dp"))
        assertTrue("规则单行不竖排", level.contains("\"规则\", fontSize = 15.sp, lineHeight = 22.sp"))
    }

    @Test
    fun noMockDataInMain() {
        assertFalse(File("src/main/java/io/github/aaa0820/audiobook/data/MockData.kt").exists())
    }

    @Test
    fun historyRowIsLargeAndFilled() {
        val history = File(ui, "HistoryScreen.kt").readText()
        assertTrue("历史封面加大", history.contains("Cover(book, 76.dp, 100.dp"))
        assertTrue("历史书名 18sp", history.contains("cleanBookTitle(book.title), fontSize = 18.sp"))
        assertTrue("历史章节 14sp", history.contains("fontSize = 14.sp, lineHeight = 20.sp"))
        assertTrue("历史时间 13sp", history.contains("fmtRelativeTime(item.updatedAt), color = Palette.Muted, fontSize = 13.sp"))
        assertTrue("章节剥书名前缀", history.contains("stripChapterBookPrefix(book.title, item.chapterTitle)"))
    }
}
