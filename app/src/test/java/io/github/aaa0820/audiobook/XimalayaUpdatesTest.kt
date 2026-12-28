package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.XimalayaUpdateEpisode
import io.github.aaa0820.audiobook.data.cleanEpisodeTitle
import io.github.aaa0820.audiobook.data.filterXimalayaUpdates
import io.github.aaa0820.audiobook.data.groupXimalayaUpdates
import io.github.aaa0820.audiobook.data.normalizeEpochMs
import io.github.aaa0820.audiobook.data.parseXimalayaAlbumTracks
import io.github.aaa0820.audiobook.data.parseXimalayaTrackTotal
import io.github.aaa0820.audiobook.data.updateDayLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId

/** 订阅页（2026-12-28 参考图「单独加个订源」：听更新/订阅；历史收藏书签已删） */
class XimalayaUpdatesTest {

    private val sub = XimalayaSubscription(
        albumId = 123, title = "宿命之环", narrator = "8082原班",
        coverUrl = "https://imagev2.xmcdn.com/a.jpg", unreadNum = 99,
        lastUpdateAt = 1_700_000_000_000,
    )

    @Test fun parseLatestTracksWithIndex() {
        val json = """
            {"ret":0,"tracks":{"totalCount":190,"maxPageId":10,"list":[
              {"trackId":11,"title":"宿命之环 第189集 袭击（1）","duration":900,
               "createdAt":1700000000000},
              {"trackId":12,"title":"第190集 袭击（2）（咨询主播）","duration":960,
               "createdAt":1700003600},
              {"trackId":0,"title":"坏行"}
            ]}}
        """.trimIndent()
        assertEquals(190, parseXimalayaTrackTotal(json))
        val rows = parseXimalayaAlbumTracks(json, sub, startIndex = 188)
        assertEquals(2, rows.size)
        assertEquals(188, rows[0].chapterIndex)
        assertEquals("第189集 袭击（1）", rows[0].episodeTitle)
        assertEquals(189, rows[1].chapterIndex)
        assertEquals("第190集 袭击（2）", rows[1].episodeTitle)
        // 秒级时间戳归一成毫秒
        assertEquals(1_700_003_600_000, rows[1].publishedAt)
    }

    @Test fun normalizeAndClean() {
        assertEquals(1_700_000_000_000, normalizeEpochMs(1_700_000_000))
        assertEquals(1_700_000_000_000, normalizeEpochMs(1_700_000_000_000))
        assertEquals(0, normalizeEpochMs(123))
        assertEquals("第1集 开始", cleanEpisodeTitle("宿命之环 | 第1集 开始", "宿命之环"))
    }

    @Test fun dayGroupingAndFilter() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = java.time.LocalDateTime.of(2026, 12, 28, 18, 0)
            .atZone(zone).toInstant().toEpochMilli()
        val today = now - 3600_000
        val yesterday = now - 25L * 3600_000
        assertEquals("今天", updateDayLabel(today, now, zone))
        assertEquals("昨天", updateDayLabel(yesterday, now, zone))
        assertEquals("更早", updateDayLabel(0, now, zone))
        val eps = listOf(
            XimalayaUpdateEpisode(1, 1, "宿命之环", "8082原班", episodeTitle = "第190集", publishedAt = today),
            XimalayaUpdateEpisode(2, 2, "神秘复苏", "紫襟", episodeTitle = "第10集", publishedAt = yesterday),
        )
        val groups = groupXimalayaUpdates(eps, now)
        assertEquals(listOf("今天", "昨天"), groups.map { it.first })
        assertEquals(1, filterXimalayaUpdates(eps, "紫襟").size)
        assertEquals(2, filterXimalayaUpdates(eps, "").size)
    }

    @Test fun subscribePageWiring() {
        val root = File("src/main/java/io/github/aaa0820/audiobook/ui/AppRoot.kt").readText()
        assertTrue("底栏订阅入口", root.contains("NavItem(\"订阅\", Icons.Rounded.Headphones"))
        assertTrue("订阅页路由", root.contains("Screen.Subscribe -> SubscriptionScreen"))
        val screen = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SubscriptionScreen.kt",
        ).readText()
        assertTrue("两分区", screen.contains("listOf(\"听更新\", \"订阅\")"))
        listOf("HistoryTab", "FavoritesTab", "BookmarksTab").forEach {
            assertTrue("已删分区 $it", !screen.contains(it))
        }
        assertTrue("点集播放", screen.contains("vm.playXimalayaUpdate"))
        val back = File("src/main/java/io/github/aaa0820/audiobook/ui/BackLogic.kt").readText()
        assertTrue("订阅返回首页", back.contains("Screen.Subscribe, Screen.Shelf, Screen.Profile -> Screen.Home"))
    }
}
