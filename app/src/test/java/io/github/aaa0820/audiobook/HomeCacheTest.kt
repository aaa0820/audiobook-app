package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.HomeCacheCodec
import io.github.aaa0820.audiobook.data.HomeCacheData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** 首页缓存：冷启动先显后刷，不再每次白等 discover（2026-12-25） */
@RunWith(RobolectricTestRunner::class)
class HomeCacheTest {
    private fun book(id: String) = Book(
        id = id, title = "书$id", author = "作者", narrator = "演播",
        sourceName = "源", category = "小说", chapterCount = 100,
        coverColor = 0xFF112233, coverUrl = "https://x/$id.jpg",
        intro = "简介", plays = "", playsCount = 0, rating = "",
        updated = "连载中", sourceKey = "s1", bookUrl = "u$id",
    )

    @Test
    fun codecRoundTripAndFreshness() {
        val data = HomeCacheData(
            stamp = "s1|1.0|/p", savedAtMs = 1_000_000L, categoryId = "male",
            books = listOf(book("1"), book("2")),
            sections = mapOf("sec1" to listOf(book("3"))),
        )
        val decoded = HomeCacheCodec.decode(HomeCacheCodec.encode(data))!!
        assertEquals(data.stamp, decoded.stamp)
        assertEquals(listOf("1", "2"), decoded.books.map { it.id })
        assertEquals("https://x/3.jpg", decoded.sections["sec1"]!!.first().coverUrl)
        assertTrue(decoded.isFresh(1_000_000L + 9 * 60 * 1000L))
        assertFalse(decoded.isFresh(1_000_000L + 11 * 60 * 1000L))
        assertNull(HomeCacheCodec.decode(null))
        assertNull(HomeCacheCodec.decode("not json"))
        assertNull(HomeCacheCodec.decode("""{"stamp":"","books":[]}"""))
    }

    @Test
    fun homeShowsCacheBeforeNetwork() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 先显缓存再决定取不取书；新鲜不取、过期静默刷、失败不盖屏
        assertTrue(vm.contains("val shownCache = source != null && applyHomeCache()"))
        assertTrue(vm.contains("isFresh(System.currentTimeMillis())"))
        assertTrue(vm.contains("loadHomePage(reset = true, silent = shownCache)"))
        assertTrue(vm.contains("if (homeBooks.isEmpty()) homeError"))
        assertTrue(vm.contains("saveHomeCache()"))
    }
}
