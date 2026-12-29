package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.XimalayaFavorite
import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.mergeXimalayaFavorites
import io.github.aaa0820.audiobook.data.mergeXimalayaSubscriptions
import io.github.aaa0820.audiobook.data.parseXimalayaAuthor
import io.github.aaa0820.audiobook.data.parseXimalayaFavorites
import io.github.aaa0820.audiobook.source.DetailPoll
import io.github.aaa0820.audiobook.source.SourceMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * 源数据线守卫（2026-12-29 逻辑+bug 修复批）：
 * 喜马 merge/解析去重、空 bookUrl 丢弃、章节截断标不完整、
 * pollState 超限报错、SourceData persist 串行与加密失败不静默（静态）。
 */
class SourceDataLineGuardTest {

    private fun sub(id: Long, title: String, unread: Int = 0) =
        XimalayaSubscription(albumId = id, title = title, unreadNum = unread)

    @Test
    fun mergeSubscriptionsDedupesBothSidesFreshWins() {
        val existing = listOf(sub(1, "旧一"), sub(2, "旧二"), sub(1, "旧一重复"), sub(0, "坏行"))
        val fresh = listOf(sub(2, "新二", unread = 5), sub(3, "新三"), sub(3, "新三后行"), sub(-1, "坏行"))
        val merged = mergeXimalayaSubscriptions(existing, fresh)
        // 位置取首次出现，值 fresh 优先且同侧后行覆盖，坏行丢弃
        assertEquals(listOf(1L, 2L, 3L), merged.map { it.albumId })
        assertEquals("旧一重复", merged[0].title)
        assertEquals("新二", merged[1].title)
        assertEquals(5, merged[1].unreadNum)
        assertEquals("新三后行", merged[2].title)
    }

    @Test
    fun mergeFavoritesDedupesByTrackId() {
        fun fav(track: Long, album: Long, title: String) =
            XimalayaFavorite(trackId = track, albumId = album, title = title)
        val merged = mergeXimalayaFavorites(
            existing = listOf(fav(9, 1, "旧"), fav(9, 1, "旧重复"), fav(0, 1, "坏")),
            fresh = listOf(fav(9, 1, "新"), fav(10, 2, "新集"), fav(10, 2, "新集重复")),
        )
        assertEquals(listOf(9L, 10L), merged.map { it.trackId })
        assertEquals("新", merged[0].title)
        assertEquals("新集重复", merged[1].title)
    }

    @Test
    fun favoritesAndAuthorParseDedupe() {
        val favJson = """{"ret":0,"data":{"maxPageId":1,"dataList":[
            {"resourceType":1,"trackId":9,"albumId":123,"title":"第1集"},
            {"resourceType":1,"trackId":9,"albumId":123,"title":"第1集重复"},
            {"resourceType":1,"trackId":10,"albumId":123,"title":"第2集"}]}}"""
        val (favs, _) = parseXimalayaFavorites(favJson)
        assertEquals(listOf(9L, 10L), favs.map { it.trackId })

        val authorJson = """{"ret":200,"data":{"uid":7,
            "pubPageInfo":{"totalCount":3,"pubInfoList":[
              {"id":100,"title":"甲","anchorNickName":"主播"},
              {"id":100,"title":"甲重复","anchorNickName":"主播"},
              {"id":101,"title":"乙","anchorNickName":"主播"}]}}}"""
        val author = parseXimalayaAuthor(authorJson, 7)!!
        assertEquals(listOf(100L, 101L), author.albums.map { it.albumId })
    }

    @Test
    fun emptyBookUrlBooksDropped() {
        val books = SourceMapping.mapBookList(
            "src", "测试源", null,
            """[{"title":"有地址","url":"b1"},
                {"title":"没地址"},
                {"title":"空地址","url":"  "},
                {"url":"b2"}]""",
        )
        assertEquals(listOf("b1", "b2"), books.map { it.bookUrl })
    }

    @Test
    fun chapterTruncationMarksIncomplete() {
        val original = Book(
            id = "src|b1", title = "书", author = "", narrator = "",
            sourceName = "源", category = "", chapterCount = 99_999,
            coverColor = 0, intro = "", plays = "", rating = "", updated = "",
            sourceKey = "src", bookUrl = "b1",
        )
        fun chapters(n: Int) = (0 until n).map {
            Chapter(index = it, title = "第${it + 1}集", durationSec = 0, url = "c$it")
        }
        val full = SourceMapping.buildDetail(
            "src", "源", null, original, "书", "", "", "", "",
            chapters(10), chapterOrderDesc = false,
        )
        assertTrue(full.complete)
        assertEquals(10, full.book.chapterCount)

        val over = SourceMapping.buildDetail(
            "src", "源", null, original, "书", "", "", "", "",
            chapters(SourceMapping.MAX_CHAPTERS + 5), chapterOrderDesc = false,
        )
        assertFalse("截断必须标不完整", over.complete)
        assertEquals(SourceMapping.MAX_CHAPTERS, over.chapters.size)
        // 总集数不按截断值显示，保留已知总数
        assertEquals(99_999, over.book.chapterCount)

        // 超限部分全是重复行：没有真截断，仍完整
        val dupOnly = SourceMapping.buildDetail(
            "src", "源", null, original, "书", "", "", "", "",
            chapters(SourceMapping.MAX_CHAPTERS) +
                Chapter(index = 0, title = "重复", durationSec = 0, url = "c0"),
            chapterOrderDesc = false,
        )
        assertTrue(dupOnly.complete)
    }

    @Test
    fun pollStateOversizeThrowsNotTruncates() {
        val big = "x".repeat(DetailPoll.MAX_POLL_STATE_CHARS + 1)
        try {
            DetailPoll.parsePending(
                """{"status":"pending","pollState":"$big"}""",
            )
            fail("pollState 超限应报错，不静默截断")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("轮询状态过长"))
        }
        val exact = "x".repeat(DetailPoll.MAX_POLL_STATE_CHARS)
        assertEquals(
            exact,
            DetailPoll.parsePending(
                """{"status":"pending","pollState":"$exact"}""",
            )!!.pollState,
        )
    }

    /**
     * SourceData 静态守卫：persist 单线程保序；设置加密先于改内存
     * （失败回滚）；加密/落盘失败有日志。桌面单测跑不了 Keystore，
     * 用源码顺序断言防回归（同仓既有守卫口径）。
     */
    @Test
    fun sourceDataPersistSerializedAndEncryptFailureNotSilent() {
        val src = File(
            "src/main/java/io/github/aaa0820/audiobook/data/SourceData.kt",
        ).readText()
        assertTrue(src.contains("Dispatchers.IO.limitedParallelism(1)"))
        val setterAt = src.indexOf("fun setSettingValue")
        val encryptAt = src.indexOf("val encrypted = SecretBox.encrypt(value)", setterAt)
        val mutateAt = src.indexOf("settingValues.getOrPut(sourceKey)", setterAt)
        assertTrue("加密必须在改内存之前", encryptAt in 0 until mutateAt)
        assertTrue(src.contains("logPersistFailure(\"setting encrypt\")"))
        assertTrue(src.contains("logPersistFailure(\"cookie encrypt\")"))
        assertTrue(src.contains("logPersistFailure(\"datastore edit\")"))
        // 日志不带值：logPersistFailure 只拼环节名
        assertFalse(src.contains("Log.w(\"SourceData\", \"persist failed: \$key"))
    }
}
