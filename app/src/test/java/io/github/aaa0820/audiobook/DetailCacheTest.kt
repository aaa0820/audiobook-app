package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.DetailCacheCodec
import io.github.aaa0820.audiobook.data.DetailCacheData
import io.github.aaa0820.audiobook.data.DetailDiskCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

/** 目录落盘缓存：重启再进同书秒开，不干等源多页抓章（2026-12-25） */
@RunWith(RobolectricTestRunner::class)
class DetailCacheTest {
    private fun book(id: String = "s1|u1") = Book(
        id = id, title = "大奉打更人", author = "卖报小郎君", narrator = "头陀渊",
        sourceName = "喜马拉雅", category = "有声书", chapterCount = 1501,
        coverColor = 0xFFC79A4B, coverUrl = "https://x/c.jpg",
        intro = "简介", plays = "4.0亿", playsCount = 400_000_000,
        rating = "", updated = "连载中", tags = listOf("系统流", "爆笑"),
        sourceKey = "s1", bookUrl = "u1", paidState = "vip",
    )

    private fun chapters(n: Int) = (0 until n).map { i ->
        Chapter(
            index = i, title = "第${i + 1}集", durationSec = 600 + i,
            url = "https://x/sound/$i", urlAsIs = i % 2 == 0,
            publishedAt = "2024年1月1日", paid = i > 10, vip = i > 20,
            paidState = if (i <= 10) "free" else "vip",
        )
    }

    @Test
    fun codecRoundTrip1501Chapters() {
        val data = DetailCacheData(book(), chapters(1501), true, 1_000_000L)
        val decoded = DetailCacheCodec.decode(DetailCacheCodec.encode(data))!!
        assertEquals(data.book, decoded.book)
        assertEquals(1501, decoded.chapters.size)
        assertEquals(data.chapters[0], decoded.chapters[0])
        assertEquals(data.chapters[1500], decoded.chapters[1500])
        assertTrue(decoded.chapterOrderDesc)
        assertTrue(decoded.isFresh(1_000_000L + 9 * 60 * 1000L))
        assertFalse(decoded.isFresh(1_000_000L + 11 * 60 * 1000L))
    }

    @Test
    fun codecRejectsBadData() {
        assertNull(DetailCacheCodec.decode(null))
        assertNull(DetailCacheCodec.decode("not json"))
        assertNull(DetailCacheCodec.decode("""{"bookId":"x","chapters":[]}"""))
    }

    @Test
    fun diskCacheSaveLoadRemoveAndPruneBySource() {
        val dir = Files.createTempDirectory("detail-cache-test").toFile()
        try {
            val cache = DetailDiskCache(dir)
            val data = DetailCacheData(book(), chapters(3), false, 123L)
            cache.save(data)
            val loaded = cache.load("s1|u1")!!
            assertEquals(3, loaded.chapters.size)
            assertEquals("大奉打更人", loaded.book.title)
            assertNull(cache.load("s1|other"))
            // 源更新/删除清该源缓存，其他源不受影响
            val other = DetailCacheData(
                book("s2|u2").copy(sourceKey = "s2"), chapters(2), false, 124L,
            )
            cache.save(other)
            cache.removeBySource("s1")
            assertNull(cache.load("s1|u1"))
            assertEquals(2, cache.load("s2|u2")!!.chapters.size)
            cache.remove("s2|u2")
            assertNull(cache.load("s2|u2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun detailLoadsDiskCacheBeforeNetworkAndRefreshesLowPriority() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 落盘先显、过期后台低优先级刷新、付费源不自动刷新扣分
        assertTrue(vm.contains("detailDiskCache.load(book.id)"))
        assertTrue(vm.contains("scheduleDetailRefresh(book)"))
        assertTrue(vm.contains("fetchDetail(book, forceNetwork = true, priority = JsPriority.Low)"))
        assertTrue(vm.contains("!pointsSaverApplies(sourceByKey(book.sourceKey))"))
        // 映射在 Default 线程、详情高优先级插队
        assertTrue(vm.contains("withContext(Dispatchers.Default + effectivePriority)"))
        // 章节不可变列表整体替换，不逐条通知
        assertTrue(vm.contains("var detailChapters by mutableStateOf<List<Chapter>>"))
        assertFalse(vm.contains("detailChapters.addAll"))
    }
}
