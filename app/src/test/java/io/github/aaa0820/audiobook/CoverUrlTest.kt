package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.upgradeCoverUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** 封面升大图不限图床，避免与列表小图同 URL 命中小图缓存触发内缩卡 */
class CoverUrlTest {

    @Test
    fun xmcdnColumnsRowsUpgraded() {
        assertEquals(
            "https://imagev2.xmcdn.com/a.jpg!op_type=3&columns=1080&rows=1080",
            upgradeCoverUrl("https://imagev2.xmcdn.com/a.jpg!op_type=3&columns=290&rows=290"),
        )
    }

    @Test
    fun genericSizeTokenUpgraded() {
        assertEquals(
            "https://cdn.example.com/cover_1080x1080.jpg",
            upgradeCoverUrl("https://cdn.example.com/cover_290x290.jpg"),
        )
        assertEquals(
            "https://cdn.example.com/c.jpg?w=1080&h=1080",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?w=200&h=200"),
        )
    }

    @Test
    fun noSizeTokenUnchanged() {
        assertEquals(
            "https://cdn.example.com/cover.jpg",
            upgradeCoverUrl("https://cdn.example.com/cover.jpg"),
        )
    }
}

/** 封面请求头防防盗链：移动 UA + Referer（书页优先，无书页用图床根） */
class CoverHeadersTest {
    private fun book(bookUrl: String) = io.github.aaa0820.audiobook.data.Book(
        id = "1", title = "修罗武神", author = "", narrator = "", sourceName = "",
        category = "", chapterCount = 0, coverColor = 0, coverUrl = "https://img.example.com/c.jpg",
        intro = "", plays = "", rating = "", updated = "", bookUrl = bookUrl,
    )

    @Test
    fun refererPrefersBookPage() {
        val h = io.github.aaa0820.audiobook.ui.coverHeaders(book("https://site.example.com/book/1"))
        assertEquals("https://site.example.com/book/1", h["Referer"])
        org.junit.Assert.assertTrue(h["User-Agent"]!!.contains("Mobile"))
    }

    @Test
    fun refererFallsBackToCoverOrigin() {
        val h = io.github.aaa0820.audiobook.ui.coverHeaders(book("internal-id"))
        assertEquals("https://img.example.com/", h["Referer"])
    }
}
