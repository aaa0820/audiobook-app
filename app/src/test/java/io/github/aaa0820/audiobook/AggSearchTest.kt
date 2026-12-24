package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.ui.bookSubLine
import io.github.aaa0820.audiobook.ui.rankByKeyword
import org.junit.Assert.assertEquals
import org.junit.Test

/** 聚合搜索排序：书名/作者命中靠前，其余保持源顺序，不丢结果 */
class AggSearchTest {

    private fun book(title: String, author: String, narrator: String = "") = Book(
        id = title, title = title, author = author, narrator = narrator,
        sourceName = "源", category = "", chapterCount = 0, coverColor = 0,
        intro = "", plays = "", rating = "", updated = "",
    )

    @Test
    fun authorMatchRanksFirst() {
        val books = listOf(
            book("无关的书", "别人"),
            book("三体", "刘慈欣"),
            book("刘慈欣短篇集", "合集"),
            book("另一本", "路人", narrator = "刘慈欣"),
        )
        val ranked = rankByKeyword(books, "刘慈欣")
        assertEquals(
            listOf("三体", "刘慈欣短篇集", "另一本", "无关的书"),
            ranked.map { it.title },
        )
    }

    @Test
    fun subLineSeparatesAuthorAndNarrator() {
        assertEquals("刘慈欣 著 · 三体宇宙 演播", bookSubLine("刘慈欣", "三体宇宙"))
        assertEquals("三体宇宙 演播", bookSubLine("", "三体宇宙"))
        assertEquals("刘慈欣 著", bookSubLine("刘慈欣", ""))
        assertEquals("", bookSubLine(" ", ""))
    }

    @Test
    fun emptyKeywordKeepsOrder() {
        val books = listOf(book("甲", "a"), book("乙", "b"))
        assertEquals(books, rankByKeyword(books, " "))
    }
}
