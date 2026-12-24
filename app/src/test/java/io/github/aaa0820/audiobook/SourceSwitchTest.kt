package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.episodeNumber
import io.github.aaa0820.audiobook.data.matchChapterIndex
import io.github.aaa0820.audiobook.data.matchSameBook
import io.github.aaa0820.audiobook.data.normalizeBookTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceSwitchTest {
    private fun book(title: String, author: String = "", narrator: String = "", count: Int = 0) =
        Book(
            id = title, title = title, author = author, narrator = narrator,
            sourceName = "源", category = "", chapterCount = count,
            coverColor = 0, intro = "", plays = "", rating = "", updated = "",
        )

    private fun chapters(vararg titles: String) =
        titles.mapIndexed { i, t -> Chapter(index = i, title = t, durationSec = 0) }

    @Test
    fun normalizeStripsBracketsAndSuffix() {
        assertEquals("大奉打更人", normalizeBookTitle("大奉打更人（头陀渊演播）"))
        assertEquals("三体", normalizeBookTitle("三体 有声剧"))
    }

    @Test
    fun matchSameBookPrefersAuthor() {
        val original = book("三体", author = "刘慈欣", count = 313)
        val candidates = listOf(
            book("三体2：黑暗森林", author = "刘慈欣"),
            book("三体", author = "别人"),
            book("三体（刘慈欣）", author = "刘慈欣", count = 300),
        )
        assertEquals("三体（刘慈欣）", matchSameBook(candidates, original)?.title)
        assertNull(matchSameBook(listOf(book("球状闪电")), original))
    }

    @Test
    fun episodeNumbers() {
        assertEquals(12, episodeNumber("第12集 身后的脚步"))
        assertEquals(12, episodeNumber("第十二章 风起"))
        assertEquals(1234, episodeNumber("第一千二百三十四集"))
        assertEquals(1, episodeNumber("001 牢狱之灾"))
        assertNull(episodeNumber("序章"))
    }

    @Test
    fun matchChapterByEpisodeThenTitle() {
        val list = chapters("第1集 牢狱之灾", "第2集 税银案", "第3集 妖物")
        assertEquals(1, matchChapterIndex(list, "002 税银案", 1, 3))
        assertEquals(2, matchChapterIndex(list, "妖物", 0, 3))
        // 集号对不上且集数差太多：不兜底
        val short = chapters("第1集 a")
        assertEquals(-1, matchChapterIndex(short, "第99集 zzz", 0, 100))
    }
}
