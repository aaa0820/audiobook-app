package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.matchSameBook
import io.github.aaa0820.audiobook.data.mergeXimalayaSubscriptions
import io.github.aaa0820.audiobook.data.parseXimalayaAuthor
import io.github.aaa0820.audiobook.data.parseXimalayaDiscover
import io.github.aaa0820.audiobook.data.parseXimalayaFavorites
import io.github.aaa0820.audiobook.data.parseXimalayaSubscriptions
import io.github.aaa0820.audiobook.ui.episodeRangeIndexOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 打包前自检批次（2026-12-28）：去金残留/订阅两分区/喜马首页/作者页/换源/选集区间 */
class PreReleaseAuditTest {

    private fun sub(id: Long, unread: Int = 0) = XimalayaSubscription(
        albumId = id, title = "书$id", unreadNum = unread,
    )

    @Test fun mergeSubscriptionsRefreshesStaleRowsAndKeepsLaterPages() {
        val merged = mergeXimalayaSubscriptions(
            existing = listOf(sub(1, unread = 0), sub(2), sub(3)),
            fresh = listOf(sub(1, unread = 9), sub(4)),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), merged.map { it.albumId })
        assertEquals(9, merged[0].unreadNum)
    }

    @Test fun parsersDedupeById() {
        val subs = parseXimalayaSubscriptions(
            """{"data":{"hasMore":true,"albumResults":[
              {"albumId":1,"albumTitle":"甲"},{"albumId":1,"albumTitle":"甲"}]}}""",
        )
        assertEquals(1, subs.first.size)
        assertTrue(subs.second)
        val favs = parseXimalayaFavorites(
            """{"data":{"maxPageId":2,"dataList":[
              {"trackId":7,"albumId":1,"title":"集"},{"trackId":7,"albumId":1,"title":"集"}]}}""",
        )
        assertEquals(1, favs.first.size)
        val discover = parseXimalayaDiscover(
            """{"ret":200,"data":{"albums":[
              {"albumId":5,"albumTitle":"甲"},{"albumId":5,"albumTitle":"甲"}]}}""",
        )
        assertEquals(1, discover!!.size)
        val author = parseXimalayaAuthor(
            """{"ret":200,"data":{"uid":9,"pubPageInfo":{"totalCount":2,"pubInfoList":[
              {"id":5,"title":"甲"},{"id":5,"title":"甲"}]}}}""",
            uid = 9,
        )
        assertEquals(1, author!!.albums.size)
    }

    @Test fun episodeRangeIndexOfRejectsBadChunk() {
        assertEquals(-1, episodeRangeIndexOf(10, 3434, chunk = 0))
        assertEquals(-1, episodeRangeIndexOf(10, 3434, chunk = -100))
    }

    @Test fun matchSameBookRejectsEmptyNormalizedTitle() {
        fun book(title: String) = Book(
            id = title, title = title, author = "", narrator = "",
            sourceName = "", category = "", chapterCount = 0,
            coverColor = 0, coverUrl = null, intro = "", plays = "",
            rating = "", updated = "",
        )
        // 候选名归一化后为空串时 contains 恒真，旧实现误判同名
        assertNull(matchSameBook(listOf(book("（完结）")), book("宿命之环")))
    }

    @Test fun noDuplicateSubscriptionEntry() {
        val ui = File("src/main/java/io/github/aaa0820/audiobook/ui")
        val all = ui.listFiles { f -> f.extension == "kt" }
            .orEmpty().joinToString("\n") { it.readText() }
        assertFalse("第二套订阅列表入口已删", all.contains("openXimalayaList"))
        assertFalse("订阅/收藏双分区旧页已删", all.contains("ximalayaListTab"))
        assertTrue("首页订阅更新直达订阅页", all.contains("vm.openSubscribeTab(0)"))
        assertTrue("我的订阅计数直达订阅页", all.contains("vm.openSubscribeTab(1)"))
        assertTrue("订阅页可取消订阅", all.contains("vm.unsubscribeXimalaya(sub)"))
        assertTrue("收藏页保留", all.contains("vm.openXimalayaFavorites()"))
    }

    @Test fun goldHexOnlyInThemePlaceholderMapping() {
        val main = File("src/main/java/io/github/aaa0820/audiobook")
        val hits = main.walkTopDown()
            .filter { it.extension == "kt" }
            .filter { it.readText().contains("0xFFC79A4B") }
            .map { it.name }
            .toList()
        assertEquals(listOf("Theme.kt"), hits)
    }

    @Test fun systemBackupExcludesLoginAndSourceSecrets() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        listOf("backup_rules.xml", "data_extraction_rules.xml").forEach { name ->
            val xml = File("src/main/res/xml/$name").readText()
            assertTrue(name, xml.contains("ximalaya_account.preferences_pb"))
            assertTrue(name, xml.contains("source_data.preferences_pb"))
            assertTrue(name, xml.contains("path=\"sources/\""))
            assertTrue(name, xml.contains("path=\"audiobook.db\""))
        }
    }

    @Test fun subscribeRefreshStateAndLogoutCleanupStay() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue("订阅分页状态同步", vm.contains("ximalayaSubsHasMore = hasMore"))
        assertTrue("空更新也走缓存", vm.contains("ximalayaUpdatesAt > 0"))
        assertTrue("强制刷新不吞点击", vm.contains("ximalayaUpdatesForcePending"))
        assertTrue("登出清听更新", vm.contains("ximalayaUpdates.clear()"))
        assertTrue("登出清源 Cookie", vm.contains("SourceData.clearCookiesFor"))
        assertTrue("作者页竞态序号", vm.contains("ximalayaAuthorSeq"))
        assertTrue("换源迟到结果不串页", vm.contains("if (detailBook?.id != original.id) return@launch"))
    }
}
