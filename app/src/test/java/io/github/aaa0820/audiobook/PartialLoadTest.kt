package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.DetailCacheCodec
import io.github.aaa0820.audiobook.data.DetailCacheData
import io.github.aaa0820.audiobook.data.DetailDiskCache
import io.github.aaa0820.audiobook.source.DetailPartial
import io.github.aaa0820.audiobook.source.SourceMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

/**
 * 目录/首页部分加载（2026-12-25 用户「第一次不能只缓冲一部分目录吗」
 * 「分区也可以先加载一部分，看的话再缓冲」）：
 * 真分页首块先出、续块低优先；全量源首批 60 先出；部分不进缓存；
 * 首页只拉当前分类、看过的分类缓存、滚动揭示续载。
 */
@RunWith(RobolectricTestRunner::class)
class PartialLoadTest {
    private fun book(chapterCount: Int = 1501) = Book(
        id = "s1|u1", title = "第九特区", author = "作者", narrator = "头陀渊",
        sourceName = "喜马", category = "有声书", chapterCount = chapterCount,
        coverColor = 0xFFC79A4B, coverUrl = "https://x/c.jpg",
        intro = "简介", plays = "", rating = "", updated = "连载中",
        sourceKey = "s1", bookUrl = "u1",
    )

    private fun detailJson(n: Int, desc: Boolean = false): String {
        val chapters = (0 until n).joinToString(",") { i ->
            """{"title":"第${i + 1}集","url":"https://x/$i","duration":600}"""
        }
        val order = if (desc) """"chapterOrder":"desc",""" else ""
        return """{"title":"第九特区",$order"chapters":[$chapters]}"""
    }

    @Test
    fun fullReturnEmitsFirstBatch60ThenComplete1501() {
        val partials = mutableListOf<io.github.aaa0820.audiobook.source.BookDetail>()
        val detail = SourceMapping.mapDetails(
            "s1", "喜马", null, book(), detailJson(1501),
        ) { partials += it }
        // 首批只发一次、正序前缀 60 集、标记未完整、总集数不被部分覆盖
        assertEquals(1, partials.size)
        assertEquals(DetailPartial.FIRST_BATCH, partials[0].chapters.size)
        assertFalse(partials[0].complete)
        assertEquals(1501, partials[0].book.chapterCount)
        assertEquals(0, partials[0].chapters.first().index)
        assertEquals(59, partials[0].chapters.last().index)
        assertTrue(detail.complete)
        assertEquals(1501, detail.chapters.size)
        assertEquals(1500, detail.chapters.last().index)
    }

    @Test
    fun descOrderEmitsNoPartial() {
        val partials = mutableListOf<io.github.aaa0820.audiobook.source.BookDetail>()
        val detail = SourceMapping.mapDetails(
            "s1", "喜马", null, book(), detailJson(1501, desc = true),
        ) { partials += it }
        // 倒序前缀 index 对不上正序位置，宁可等全量不发部分
        assertTrue(partials.isEmpty())
        assertTrue(detail.chapterOrderDesc)
        assertEquals(1501, detail.chapters.size)
    }

    @Test
    fun smallDirectoryEmitsNoPartial() {
        val partials = mutableListOf<io.github.aaa0820.audiobook.source.BookDetail>()
        SourceMapping.mapDetails("s1", "喜马", null, book(30), detailJson(30)) {
            partials += it
        }
        assertTrue(partials.isEmpty())
    }

    @Test
    fun partialNeverEntersDiskCache() {
        val chapters = (0 until 60).map { i ->
            Chapter(index = i, title = "第${i + 1}集", durationSec = 600, url = "https://x/$i")
        }
        val partial = DetailCacheData(book(), chapters, false, 123L, complete = false)
        // 编码带 complete=0，解码直接拒；落盘 save 也拒
        assertNull(DetailCacheCodec.decode(DetailCacheCodec.encode(partial)))
        val dir = Files.createTempDirectory("partial-cache-test").toFile()
        try {
            val cache = DetailDiskCache(dir)
            cache.save(partial)
            assertNull(cache.load("s1|u1"))
            cache.save(partial.copy(complete = true))
            assertEquals(60, cache.load("s1|u1")!!.chapters.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun musicFreePagingChunksAndPaidNoPaging() {
        val mf = File(
            "src/main/java/io/github/aaa0820/audiobook/source/MusicFreeEngine.kt",
        ).readText()
        // 真分页分块：首块目标 100、续块 500 低优先级、签名防重复页
        assertTrue(mf.contains("DetailPartial.FIRST_PAGE_TARGET"))
        assertTrue(mf.contains("DetailPartial.CHUNK"))
        assertTrue(mf.contains("withContext(JsPriority.Low)"))
        assertTrue(mf.contains("prevSignature"))
        assertTrue(mf.contains("maxItems > 0 && musicList.length >= maxItems"))
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 付费源禁止真分页（请求次数不增加）；部分不进完整缓存
        assertTrue(vm.contains("allowPaging = !source.paid"))
        assertTrue(vm.contains("detailPartialLoading"))
        assertTrue(vm.contains("pending.await().second"))
        assertTrue(vm.contains("if (!(detailPartialLoading && detailBook?.id == book.id))"))
    }

    @Test
    fun homeLazyCategoryCacheAndRevealWindow() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 只拉当前分类；看过的分类 10 分钟缓存切回零请求；付费不自动刷新
        assertTrue(vm.contains("homeCategoryCache"))
        assertTrue(vm.contains("HOME_CATEGORY_CACHE_MS"))
        assertTrue(vm.contains("if (!fresh && !pointsSaverApplies(source))"))
        assertTrue(vm.contains("const val HOME_REVEAL_ROWS = 6"))
        val home = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/HomeShelf.kt",
        ).readText()
        // 首批揭示 6 行，滚动接近尾部才揭示/拉下一页；脚部不再自动拉页
        assertTrue(home.contains("vm.homeBooks.distinctBy { it.id }.chunked(3).take(revealRows)"))
        assertTrue(home.contains("snapshotFlow"))
        assertFalse(home.contains("LaunchedEffect(list.size, vm.homeEndReached)"))
    }
}
