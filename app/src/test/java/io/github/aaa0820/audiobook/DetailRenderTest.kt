package io.github.aaa0820.audiobook

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.source.SourceMapping
import io.github.aaa0820.audiobook.ui.DetailContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 点书进详情渲染回归：2026-12-24 真机 v1.0.17 点书直接闪退，
 * 根因详情返回按钮 Modifier.padding(start = (-14).dp) 负 padding 抛
 * IllegalArgumentException。Robolectric 真组合 DetailContent 覆盖首帧，
 * 含源异常数据（空字段/空标签/超长标题/坏封面地址/错误态）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class DetailRenderTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun book(
        title: String = "第九特区 | 头陀渊演播",
        author: String = "头陀渊讲故事",
        narrator: String = "头陀渊讲故事",
        intro: String = "简介".repeat(50),
        tags: List<String> = emptyList(),
        category: String = "",
        coverUrl: String? = null,
        plays: String = "",
        playsCount: Long = 0,
    ) = Book(
        id = "ximalaya|https://www.ximalaya.com/album/1",
        title = title,
        author = author,
        narrator = narrator,
        sourceName = "喜马拉雅",
        category = category,
        chapterCount = 2,
        coverColor = 0xFF46536E,
        coverUrl = coverUrl,
        intro = intro,
        plays = plays,
        playsCount = playsCount,
        rating = "",
        updated = "",
        tags = tags,
        sourceKey = "ximalaya",
        bookUrl = "https://www.ximalaya.com/album/1",
    )

    private val chapters = listOf(
        Chapter(0, "第1集", 840, url = "xm:1", urlAsIs = true, paidState = "free"),
        Chapter(1, "第2集 ".repeat(30), 0, url = "xm:2", urlAsIs = true),
    )

    @Test
    fun detailRendersAndBackPlayWork() {
        var backed = false
        var played = -1
        composeRule.setContent {
            DetailContent(
                book = book(),
                chapters = chapters,
                padding = PaddingValues(0.dp),
                onBack = { backed = true },
                onPlay = { idx, _, _ -> played = idx },
            )
        }
        composeRule.onNodeWithText("章节列表 (2集)").assertExists() // Robolectric 小屏下目录区在首屏外，存在即渲染成功
        composeRule.onNodeWithText("立即播放").assertExists()
        composeRule.onNodeWithContentDescription("返回").performClick()
        assertTrue(backed)
        composeRule.onNodeWithText("立即播放").performClick()
        assertEquals(0, played)
    }

    @Test
    fun detailRendersAbnormalSourceData() {
        composeRule.setContent {
            DetailContent(
                book = book(
                    title = "超长标题".repeat(60),
                    author = "",
                    narrator = "",
                    intro = "",
                    tags = listOf("", "  "),
                    category = "",
                    coverUrl = "https://invalid.example.com/%zz cover.jpg",
                ),
                chapters = chapters,
                padding = PaddingValues(0.dp),
            )
        }
        composeRule.onNodeWithText("章节列表 (2集)").assertExists() // Robolectric 小屏下目录区在首屏外，存在即渲染成功
        composeRule.onNodeWithText("简介").assertDoesNotExist() // 无简介不显示该区（照 ts-agk 图）
    }

    @Test
    fun detailShowsPlaysOnlyWithRealData() {
        // 2026-12-25 用户更正「显示」：详情页显示播放量，源给真数据才显示
        composeRule.setContent {
            DetailContent(
                book = book(playsCount = 400_000_000),
                chapters = chapters,
                padding = PaddingValues(0.dp),
            )
        }
        composeRule.onNodeWithText("4.0亿").assertExists()
        composeRule.onNodeWithText("2集").assertExists()
    }

    @Test
    fun detailErrorStateShowsRetry() {
        var retried = false
        composeRule.setContent {
            DetailContent(
                book = book(),
                chapters = emptyList(),
                padding = PaddingValues(0.dp),
                error = "源「喜马拉雅」details 执行失败：boom",
                onRetry = { retried = true },
            )
        }
        composeRule.onNodeWithText("重试").assertExists().performClick()
        assertTrue(retried)
    }

    @Test
    fun detailLoadingStateRenders() {
        composeRule.setContent {
            DetailContent(
                book = book(),
                chapters = emptyList(),
                padding = PaddingValues(0.dp),
                loading = true,
            )
        }
        composeRule.onNodeWithText("正在加载目录…").assertExists()
    }
}

/** 纯逻辑回归：负 padding 扫描 + details 异常数据映射不崩 */
class DetailDataTest {

    @Test
    fun detailPlaysTextFormatting() {
        assertEquals("4.0亿", io.github.aaa0820.audiobook.ui.detailPlaysText(400_000_000, ""))
        assertEquals("1.5万", io.github.aaa0820.audiobook.ui.detailPlaysText(15_000, ""))
        assertEquals("999", io.github.aaa0820.audiobook.ui.detailPlaysText(999, ""))
        assertEquals("3.2亿", io.github.aaa0820.audiobook.ui.detailPlaysText(0, "播放量：3.2亿"))
        assertEquals(null, io.github.aaa0820.audiobook.ui.detailPlaysText(0, ""))
        assertEquals(null, io.github.aaa0820.audiobook.ui.detailPlaysText(0, "0"))
    }

    @Test
    fun noNegativePaddingAnywhere() {
        val root = File("src/main/java")
        assertTrue("找不到源码目录: ${root.absolutePath}", root.isDirectory)
        val bad = mutableListOf<String>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (Regex("""\.padding\([^)]*\(\s*-""").containsMatchIn(line)) {
                    bad += "${f.name}:${i + 1}: ${line.trim()}"
                }
            }
        }
        assertTrue("负 padding 会闪退，左移/右移用 offset: $bad", bad.isEmpty())
    }

    @Test
    fun mapDetailsAbnormalData() {
        val original = Book(
            id = "src|b1", title = "原书名", author = "", narrator = "",
            sourceName = "源", category = "", chapterCount = 0,
            coverColor = 0xFF46536E, intro = "", plays = "", rating = "",
            updated = "", sourceKey = "src", bookUrl = "b1", urlAsIs = true,
        )
        // 空字段、null、重复章节、坏时长、超长标题
        val json = """{"title":"","author":null,"chapters":[
            {"title":"","url":"u1","duration":"abc"},
            {"title":"${"长".repeat(500)}","url":"u1","duration":-5},
            {"url":"u2"},
            "not-an-object"
        ]}"""
        val detail = SourceMapping.mapDetails("src", "源", null, original, json)
        assertEquals("原书名", detail.book.title)
        assertEquals(2, detail.chapters.size)
        assertEquals("第1集", detail.chapters[0].title)
        assertEquals(listOf(0, 1), detail.chapters.map { it.index })
        // 非对象返回抛中文错（UI 进错误态），不崩进程
        try {
            SourceMapping.mapDetails("src", "源", null, original, "[]")
            throw AssertionError("应抛 IllegalStateException")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("格式不对"))
        }
    }
}
