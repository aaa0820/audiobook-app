package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.upgradeCoverUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 封面升大图（2026-12-26 实测各图床规则）：xmcdn !后缀整体换 1080 JPEG、
 * 酷我 albumcover 升 700 档、hdslb 剥 @后缀回原图、imageView2 升 1080，
 * 通用尺寸 token 升 1080 且顺带质量升 90；无尺寸 token 的普通 URL 不变
 * （听友/275/听书网/有听网无大图，原图即上限）。
 */
class CoverUrlTest {

    private val xmcdn1080 = "!op_type=3&columns=1080&rows=1080&magick=jpg"

    @Test
    fun xmcdnColumnsRowsUpgraded() {
        // 搜索封面 columns=290 形态：!后缀整体替换（magick=jpg 124KB，png 版 1.21MB）
        assertEquals(
            "https://imagev2.xmcdn.com/a.jpg$xmcdn1080",
            upgradeCoverUrl("https://imagev2.xmcdn.com/a.jpg!op_type=3&columns=290&rows=290"),
        )
    }

    @Test
    fun xmcdnNameLargeUpgraded() {
        // 详情 coverLarge 的 !name=large 形态（290×290）：旧规则不认曾降级小图
        assertEquals(
            "https://imagev2.xmcdn.com/group1/M00/xx.jpg$xmcdn1080",
            upgradeCoverUrl("https://imagev2.xmcdn.com/group1/M00/xx.jpg!name=large"),
        )
    }

    @Test
    fun xmcdnNoSuffixAppended() {
        // 发现页无参数原图（1779×1779）：追加后缀取 1080，够用且省流量
        assertEquals(
            "https://fdfs.xmcdn.com/group1/M00/xx.jpg$xmcdn1080",
            upgradeCoverUrl("https://fdfs.xmcdn.com/group1/M00/xx.jpg"),
        )
    }

    @Test
    fun xmcdnLookalikeHostUnchanged() {
        assertEquals(
            "https://xmcdn.com.evil.com/a.jpg",
            upgradeCoverUrl("https://xmcdn.com.evil.com/a.jpg"),
        )
        assertEquals(
            "https://notxmcdn.com/a.jpg",
            upgradeCoverUrl("https://notxmcdn.com/a.jpg"),
        )
    }

    @Test
    fun kuwoAlbumcoverUpgradedTo700() {
        // 书音FM 酷我：/240/ → /700/ 实测 700×700
        assertEquals(
            "https://img2.kuwo.cn/star/albumcover/700/12/34.jpg",
            upgradeCoverUrl("https://img2.kuwo.cn/star/albumcover/240/12/34.jpg"),
        )
        // 已是 700 或更高档不降级
        assertEquals(
            "https://img2.kuwo.cn/star/albumcover/700/12/34.jpg",
            upgradeCoverUrl("https://img2.kuwo.cn/star/albumcover/700/12/34.jpg"),
        )
        assertEquals(
            "https://img2.kuwo.cn/star/albumcover/1000/12/34.jpg",
            upgradeCoverUrl("https://img2.kuwo.cn/star/albumcover/1000/12/34.jpg"),
        )
    }

    @Test
    fun hdslbSuffixStrippedToOriginal() {
        // 哔哩：剥 @\d+w_\d+h 后缀回原图（实测可达 1920 宽）
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/xx.jpg",
            upgradeCoverUrl("https://i0.hdslb.com/bfs/archive/xx.jpg@320w_200h_1c.webp"),
        )
        assertEquals(
            "https://i1.hdslb.com/bfs/face/yy.png",
            upgradeCoverUrl("https://i1.hdslb.com/bfs/face/yy.png@672w_378h_1c_!web-search-common-cover.avif"),
        )
        // query 保留
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/xx.jpg?foo=1",
            upgradeCoverUrl("https://i0.hdslb.com/bfs/archive/xx.jpg@320w_200h_1c.webp?foo=1"),
        )
        // 非 hdslb 的 @ 不动
        assertEquals(
            "https://cdn.example.com/a@320w_200h.jpg",
            upgradeCoverUrl("https://cdn.example.com/a@320w_200h.jpg"),
        )
    }

    @Test
    fun imageView2UpgradedWithQuality() {
        assertEquals(
            "https://cdn.example.com/c.jpg?imageView2/2/w/1080/h/1080/q/90",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?imageView2/2/w/290/h/290/q/75"),
        )
        // 质量已 ≥90 不降
        assertEquals(
            "https://cdn.example.com/c.jpg?imageView2/2/w/1080/h/1080/q/95",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?imageView2/2/w/290/h/290/q/95"),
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
        // 非 xmcdn 的 columns/rows 同样升
        assertEquals(
            "https://cdn.example.com/c.jpg?columns=1080&rows=1080",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?columns=290&rows=290"),
        )
    }

    @Test
    fun qualityRaisedOnlyWhenSizeHit() {
        // 命中尺寸顺带升 q/quality 到 90（只升不降）
        assertEquals(
            "https://cdn.example.com/c.jpg?w=1080&h=1080&q=90",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?w=200&h=200&q=75"),
        )
        assertEquals(
            "https://cdn.example.com/cover_1080x1080.jpg?quality=90",
            upgradeCoverUrl("https://cdn.example.com/cover_290x290.jpg?quality=80"),
        )
        assertEquals(
            "https://cdn.example.com/c.jpg?w=1080&q=95",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?w=200&q=95"),
        )
        // 未命中尺寸不改 URL（防破坏签名/缓存）
        assertEquals(
            "https://cdn.example.com/cover.jpg?q=75",
            upgradeCoverUrl("https://cdn.example.com/cover.jpg?q=75"),
        )
    }

    @Test
    fun noSizeTokenUnchanged() {
        assertEquals(
            "https://cdn.example.com/cover.jpg",
            upgradeCoverUrl("https://cdn.example.com/cover.jpg"),
        )
        // 听友/275/听书网/有听网无大图可拿：原图即上限，原样返回
        assertEquals(
            "https://img.tingyou.example.com/book/123/cover.jpg",
            upgradeCoverUrl("https://img.tingyou.example.com/book/123/cover.jpg"),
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
