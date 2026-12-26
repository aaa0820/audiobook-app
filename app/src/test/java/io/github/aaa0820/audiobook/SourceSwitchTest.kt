package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.episodeNumber
import io.github.aaa0820.audiobook.data.keepOriginalDisplay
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
    fun switchKeepsOriginalCoverAndTitle() {
        // 只换音频来源：封面/书名/作者/演播保留原书，播放字段用新源
        val original = book("大奉打更人", author = "卖报小郎君", narrator = "芊微", count = 1754)
            .copy(id = "ximalaya|47517749", sourceKey = "ximalaya",
                bookUrl = "47517749", coverUrl = "https://img/orig.jpg", coverColor = 0xFF112233)
        val switched = book("大奉打更人（芊微演播）", author = "别人", narrator = "别人", count = 1700)
            .copy(id = "shuyin|99", sourceKey = "shuyin",
                bookUrl = "99", coverUrl = "https://img/new.jpg", coverColor = 0xFF445566)
        val merged = keepOriginalDisplay(original, switched)
        assertEquals("大奉打更人", merged.title)
        assertEquals("卖报小郎君", merged.author)
        assertEquals("芊微", merged.narrator)
        assertEquals("https://img/orig.jpg", merged.coverUrl)
        assertEquals(0xFF112233, merged.coverColor)
        // 音频来源字段是新源的
        assertEquals("shuyin|99", merged.id)
        assertEquals("shuyin", merged.sourceKey)
        assertEquals("99", merged.bookUrl)
        assertEquals(1700, merged.chapterCount)
        // 借封面/超分缓存按原书走，不重置
        assertEquals(original.id, merged.coverKey)
        // 连续再换源：封面身份仍是最初那本书，不被中间源覆盖
        val third = book("大奉打更人", count = 1600)
            .copy(id = "tingyou|7", sourceKey = "tingyou", coverUrl = "https://img/third.jpg")
        val merged2 = keepOriginalDisplay(merged, third)
        assertEquals("https://img/orig.jpg", merged2.coverUrl)
        assertEquals(original.id, merged2.coverKey)
        assertEquals("tingyou", merged2.sourceKey)
        // 未换源的书 coverKey 就是自身 id
        assertEquals(original.id, original.coverKey)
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
