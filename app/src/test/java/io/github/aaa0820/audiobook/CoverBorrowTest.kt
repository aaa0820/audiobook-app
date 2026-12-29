package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.CoverBorrowRules
import io.github.aaa0820.audiobook.data.CoverEnhanceCodec
import io.github.aaa0820.audiobook.data.CoverEnhanceEntry
import io.github.aaa0820.audiobook.data.CoverEnhanceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 借封面防串台（2026-12-26 实测）：书名精确相等才借，续作 700 图
 * （仙武帝尊续作）必须拒；哔哩横版不用；方形 ≥700 优先、人对得上加分。
 */
class CoverBorrowTest {

    private fun book(
        title: String,
        author: String = "",
        narrator: String = "",
        sourceName: String = "听书网",
        sourceKey: String = "tingshu",
        coverUrl: String? = "https://img.example.com/400.jpg",
    ) = Book(
        id = "$sourceKey|$title", title = title, author = author,
        narrator = narrator, sourceName = sourceName, category = "",
        chapterCount = 0, coverColor = 0, coverUrl = coverUrl,
        intro = "", plays = "", rating = "", updated = "",
        sourceKey = sourceKey, bookUrl = "https://example.com/book",
    )

    @Test
    fun exactTitleAccepted() {
        val original = book("诡秘之主", author = "爱潜水的乌贼")
        val candidate = book(
            "诡秘之主", author = "爱潜水的乌贼",
            sourceName = "喜马拉雅", sourceKey = "ximalaya",
            coverUrl = "https://imagev2.xmcdn.com/a.jpg",
        )
        assertTrue(CoverBorrowRules.isBorrowCandidate(original, candidate))
    }

    @Test
    fun sequelRejected() {
        // 实测坑：仙武帝尊借到的 700 图是续作的，精确相等规则必须拒
        val original = book("仙武帝尊")
        for (title in listOf("仙武帝尊2", "仙武帝尊 第二部", "仙武帝尊续", "仙武帝尊之万域之王")) {
            val candidate = book(
                title, sourceName = "书音FM", sourceKey = "shuyin",
                coverUrl = "https://img2.kuwo.cn/star/albumcover/700/a.jpg",
            )
            assertFalse(title, CoverBorrowRules.isBorrowCandidate(original, candidate))
        }
    }

    @Test
    fun narratorSuffixTitleAccepted() {
        // 源常把演播拼进书名，清洗后精确相等可借
        val original = book("大奉打更人")
        val candidate = book(
            "大奉打更人 | 头陀渊领衔多人有声剧",
            sourceName = "喜马拉雅", sourceKey = "ximalaya",
            coverUrl = "https://imagev2.xmcdn.com/a.jpg",
        )
        assertTrue(CoverBorrowRules.isBorrowCandidate(original, candidate))
    }

    @Test
    fun bilibiliCoverRejected() {
        val original = book("三体")
        val byName = book(
            "三体", sourceName = "哔哩哔哩", sourceKey = "bilibili",
            coverUrl = "https://i0.hdslb.com/bfs/archive/a.jpg",
        )
        val byHost = book(
            "三体", sourceName = "某源", sourceKey = "other",
            coverUrl = "https://i1.hdslb.com/bfs/archive/a.jpg",
        )
        assertFalse(CoverBorrowRules.isBorrowCandidate(original, byName))
        assertFalse(CoverBorrowRules.isBorrowCandidate(original, byHost))
    }

    @Test
    fun sameSourceAndNoCoverRejected() {
        val original = book("剑来")
        val sameSource = book("剑来", sourceName = "听书网", sourceKey = "tingshu")
        val noCover = book(
            "剑来", sourceName = "书音FM", sourceKey = "shuyin", coverUrl = null,
        )
        assertFalse(CoverBorrowRules.isBorrowCandidate(original, sameSource))
        assertFalse(CoverBorrowRules.isBorrowCandidate(original, noCover))
    }

    @Test
    fun sizeAcceptance() {
        assertTrue(CoverBorrowRules.coverSizeAcceptable(700, 700))
        assertTrue(CoverBorrowRules.coverSizeAcceptable(960, 960))
        assertTrue(CoverBorrowRules.coverSizeAcceptable(700, 1000))
        // 短边不足 600 不借（换画风还糊）
        assertFalse(CoverBorrowRules.coverSizeAcceptable(400, 400))
        assertFalse(CoverBorrowRules.coverSizeAcceptable(599, 900))
        // 横版不用
        assertFalse(CoverBorrowRules.coverSizeAcceptable(1280, 720))
        // 探不到尺寸不借
        assertFalse(CoverBorrowRules.coverSizeAcceptable(0, 0))
    }

    @Test
    fun scorePrefersPersonMatchAndSquare() {
        val original = book("重生八零", narrator = "某人")
        val matched = book(
            "重生八零", narrator = "某人演播",
            sourceName = "书音FM", sourceKey = "shuyin",
        )
        val unmatched = book(
            "重生八零", narrator = "别人",
            sourceName = "喜马拉雅", sourceKey = "ximalaya",
        )
        assertTrue(
            CoverBorrowRules.borrowScore(original, matched, 700, 700) >
                CoverBorrowRules.borrowScore(original, unmatched, 700, 700),
        )
        assertEquals(-1, CoverBorrowRules.borrowScore(original, matched, 400, 400))
        assertTrue(CoverBorrowRules.isIdeal(original, matched, 700, 700))
        assertFalse(CoverBorrowRules.isIdeal(original, unmatched, 960, 960))
    }

    @Test
    fun sourceOrderPutsShuyinXimalayaFirst() {
        // 听友 2026-12-29 已移出合包、无借封面优先序，与其余源同档保持原序
        val order = CoverBorrowRules.orderSourcesForBorrow(
            listOf("275听书", "喜马拉雅", "有听网", "书音FM", "听友听书"),
        )
        assertEquals(listOf(3, 1, 0, 2, 4), order)
    }

    @Test
    fun cacheCodecRoundTripAndTtl() {
        val entry = CoverEnhanceEntry(
            bookId = "tingshu|剑来", kind = CoverEnhanceKind.Borrowed,
            url = "https://img2.kuwo.cn/star/albumcover/700/a.jpg",
            refererBookUrl = "https://example.com/book",
            fromSourceName = "书音FM", width = 700, height = 700,
            savedAtMs = 1_000_000L,
        )
        assertEquals(entry, CoverEnhanceCodec.decode(CoverEnhanceCodec.encode(entry)))
        assertTrue(entry.isFresh(1_000_000L + 29L * 24 * 3600 * 1000))
        assertFalse(entry.isFresh(1_000_000L + 31L * 24 * 3600 * 1000))
        val negative = entry.copy(kind = CoverEnhanceKind.None)
        assertTrue(negative.isFresh(1_000_000L + 6L * 24 * 3600 * 1000))
        assertFalse(negative.isFresh(1_000_000L + 8L * 24 * 3600 * 1000))
        assertNull(CoverEnhanceCodec.decode("not json"))
        assertNull(CoverEnhanceCodec.decode("{}"))
    }
}
