package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.MusicFreeEngine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * MusicFree 运行时纯逻辑自测：rawLrc 解析、item->Book/Chapter 映射、
 * 能力标签归一、axios config 转换、probe 元信息解析、选择器分组。
 * QuickJS 真跑（Promise 泵/axios 垫片/插件脚本）本机无 SDK 不能验，
 * JS 垫片逻辑已用 Node + mock 宿主自测，QuickJS 行为待 CI/真机验。
 */
class MusicFreeTest {

    /* ---------------- rawLrc / getLyric ---------------- */

    @Test
    fun rawLrcParsing() {
        val lines = MusicFreeEngine.parseRawLrc(
            """
            [ti:歌名]
            [ar:歌手]
            [00:01.00]第一行
            [00:05.50]第二行
            [01:02.345]第三行
            """.trimIndent(),
        )
        assertEquals(3, lines.size)
        assertEquals(1.0, lines[0].startSec, 0.001)
        assertEquals(5.5, lines[0].endSec, 0.001)
        assertEquals("第一行", lines[0].text)
        assertEquals(5.5, lines[1].startSec, 0.001)
        assertEquals(15.5, lines[1].endSec, 0.001)
        assertEquals(62.345, lines[2].startSec, 0.001)
        assertEquals(65.345, lines[2].endSec, 0.001)
    }

    @Test
    fun rawLrcMultiTimestampAndOffset() {
        val lines = MusicFreeEngine.parseRawLrc(
            "[offset:500]\n[00:10.00][00:20.00]重复行\n[00:15.00]中间行",
        )
        assertEquals(3, lines.size)
        assertEquals(10.5, lines[0].startSec, 0.001)
        assertEquals(15.5, lines[1].startSec, 0.001)
        assertEquals(20.5, lines[2].startSec, 0.001)
        assertEquals("重复行", lines[2].text)
        assertTrue(MusicFreeEngine.parseRawLrc("").isEmpty())
        assertTrue(MusicFreeEngine.parseRawLrc("[ti:只有元信息]").isEmpty())
    }

    @Test
    fun lyricResultLinesPriority() {
        val fromLines = MusicFreeEngine.parseLyricResult(
            JSONObject(
                """{"rawLrc":"[00:01.00]旧行","lines":[
                     {"time":2.0,"lyric":"第一行","translation":"line one"},
                     {"time":6.0,"text":"第二行"},
                     {"time":9.0,"lyric":"  "}
                   ]}""",
            ),
        )
        assertEquals(2, fromLines.size)
        assertEquals(2.0, fromLines[0].startSec, 0.001)
        assertEquals(6.0, fromLines[0].endSec, 0.001)
        assertEquals("第二行", fromLines[1].text)

        val fromRaw = MusicFreeEngine.parseLyricResult(
            JSONObject("""{"rawLrc":"[00:03.00]只有原文"}"""),
        )
        assertEquals(1, fromRaw.size)
        assertEquals(3.0, fromRaw[0].startSec, 0.001)

        assertTrue(MusicFreeEngine.parseLyricResult(JSONObject("{}")).isEmpty())
    }

    /* ---------------- item -> Book / Chapter ---------------- */

    @Test
    fun albumItemMapping() {
        val item = JSONObject(
            """{"id":"album-1","title":"三体","artist":"刘慈欣","artwork":"//cdn.example.com/c.jpg",
                "description":"简介","worksNum":42,"isPaid":true,"trackId":"keep-me"}""",
        )
        val book = MusicFreeEngine.mapItemBook("musicfree/测试", "测试插件", item, "album")
        assertEquals("三体", book.title)
        assertEquals("刘慈欣", book.author)
        assertEquals("https://cdn.example.com/c.jpg", book.coverUrl)
        assertEquals(42, book.chapterCount)
        assertEquals("paid", book.paidState)
        assertTrue(book.urlAsIs)
        assertEquals("musicfree/测试", book.sourceKey)
        // bookUrl 是原始 item JSON + _mfType 标记，插件字段原样保留
        val stored = JSONObject(book.bookUrl)
        assertEquals("album", stored.getString("_mfType"))
        assertEquals("keep-me", stored.getString("trackId"))
        assertEquals("musicfree/测试|${book.bookUrl}", book.id)
    }

    @Test
    fun musicAndPlaylistItemMapping() {
        val music = MusicFreeEngine.mapItemBook(
            "k",
            "源",
            JSONObject(
                """{"id":"m1","title":"单曲","artist":{"name":"歌手甲"},
                    "artwork":"https://cdn.example.com/m.jpg","album":"某专辑"}""",
            ),
            "music",
        )
        assertEquals(1, music.chapterCount)
        assertEquals("歌手甲", music.author)
        assertEquals("music", JSONObject(music.bookUrl).getString("_mfType"))

        val playlist = MusicFreeEngine.mapItemBook(
            "k",
            "源",
            JSONObject(
                """{"id":"p1","title":"歌单","coverImg":"https://cdn.example.com/p.jpg",
                    "musicList":[{"id":"a"},{"id":"b"}]}""",
            ),
            "playlist",
        )
        assertEquals(2, playlist.chapterCount)
        assertEquals("https://cdn.example.com/p.jpg", playlist.coverUrl)
        assertEquals("playlist", JSONObject(playlist.bookUrl).getString("_mfType"))

        val artistArray = MusicFreeEngine.mapItemBook(
            "k",
            "源",
            JSONObject("""{"id":"x","title":"合唱","artist":["甲",{"name":"乙"}]}"""),
            "music",
        )
        assertEquals("甲、乙", artistArray.author)
    }

    @Test
    fun chapterMapping() {
        val chapter = MusicFreeEngine.mapChapter(
            JSONObject(
                """{"id":"c1","title":"第1集","duration":754,"book_id":"b9","isPaid":true}""",
            ),
            0,
        )
        assertEquals("第1集", chapter.title)
        assertEquals(754, chapter.durationSec)
        assertTrue(chapter.urlAsIs)
        assertTrue(chapter.paid)
        assertEquals("paid", chapter.paidState)
        // url 是原始 item JSON，取址字段透传
        assertEquals("b9", JSONObject(chapter.url).getString("book_id"))

        val msDuration = MusicFreeEngine.mapChapter(
            JSONObject("""{"id":"c2","title":"第2集","duration":754000}"""),
            1,
        )
        assertEquals(754, msDuration.durationSec)

        val noTitle = MusicFreeEngine.mapChapter(JSONObject("""{"id":"c3"}"""), 2)
        assertEquals("第3集", noTitle.title)
        assertEquals("", noTitle.paidState) // 未声明不编造免费
    }

    /* ---------------- 能力标签 / probe 元信息 ---------------- */

    @Test
    fun capabilitiesNormalization() {
        assertEquals(
            listOf("搜索", "播放", "歌词", "推荐", "专辑", "歌单", "榜单"),
            MusicFreeEngine.capabilitiesFromMethods(
                listOf(
                    "search", "getMediaSource", "getLyric",
                    "getRecommendPlaylistTags", "getRecommendPlaylistsByTag",
                    "getAlbumInfo", "getMusicSheetInfo", "getTopLists",
                ),
            ),
        )
        assertEquals(
            listOf("搜索", "播放"),
            MusicFreeEngine.capabilitiesFromMethods(listOf("search", "getMediaSource")),
        )
        assertTrue(MusicFreeEngine.capabilitiesFromMethods(emptyList()).isEmpty())
    }

    @Test
    fun parseMetaFull() {
        val meta = MusicFreeEngine.parseMeta(
            JSONObject(
                """{"platform":"测试插件","version":"2.0.2","author":"作者甲",
                    "description":"描述","srcUrl":"https://example.com/p.js",
                    "supportedSearchType":["Album","music","album"],
                    "defaultSearchType":"Album",
                    "userVariables":[
                      {"key":"token","name":"令牌","hint":"填令牌"},
                      {"key":"host","name":"服务器","hint":"https://…"},
                      {"key":"","name":"无 key 跳过"}
                    ],
                    "methods":["search","getMediaSource","getAlbumInfo","getLyric"]}""",
            ),
        )
        assertEquals("测试插件", meta.platform)
        assertEquals("2.0.2", meta.version)
        assertEquals("作者甲", meta.author)
        assertEquals(listOf("album", "music"), meta.supportedSearchType)
        assertEquals("album", meta.defaultSearchType)
        assertEquals(listOf("搜索", "播放", "歌词", "专辑"), meta.capabilities)
        assertEquals(2, meta.userVariables.size)
        assertEquals("token", meta.userVariables[0].key)
        assertEquals("令牌", meta.userVariables[0].title)
        assertEquals("text", meta.userVariables[0].type)
        assertEquals("填令牌", meta.userVariables[0].placeholder)
        assertTrue(meta.userVariables[0].secret)
        assertTrue(!meta.userVariables[1].secret)
    }

    @Test
    fun parseMetaMissingPlatform() {
        try {
            MusicFreeEngine.parseMeta(JSONObject("""{"version":"1.0"}"""))
            fail("缺 platform 应抛错")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("platform"))
        }
        val minimal = MusicFreeEngine.parseMeta(JSONObject("""{"platform":"只有名字"}"""))
        assertEquals("未知版本", minimal.version)
        assertNull(minimal.author)
        assertNull(minimal.defaultSearchType)
        assertTrue(minimal.supportedSearchType.isEmpty())
        assertTrue(minimal.userVariables.isEmpty())
    }

    /* ---------------- axios config 转换 ---------------- */

    @Test
    fun axiosConfigConversion() {
        val options = MusicFreeEngine.axiosToHttpOptions(
            JSONObject(
                """{"url":"/api/search","baseURL":"https://example.com/",
                    "method":"post",
                    "params":{"q":"三 体","page":1,"arr":[1,2],"nested":{"a":"b"},"skip":null},
                    "headers":{"common":{"Accept":"application/json","X-Token":"t"},
                               "post":{"Content-Type":"application/json"},
                               "X-Custom":"v"},
                    "data":{"keyword":"三体"}}""",
            ),
        )
        assertEquals("POST", options.getString("method"))
        val url = options.getString("url")
        assertTrue(url.startsWith("https://example.com/api/search?"))
        assertTrue(url.contains("q=%E4%B8%89%20%E4%BD%93"))
        assertTrue(url.contains("page=1"))
        assertTrue(url.contains("arr%5B%5D=1"))
        assertTrue(url.contains("arr%5B%5D=2"))
        assertTrue(url.contains("nested%5Ba%5D=b"))
        assertTrue(!url.contains("skip"))
        val headers = options.getJSONObject("headers")
        assertEquals("application/json", headers.getString("Accept"))
        assertEquals("t", headers.getString("X-Token"))
        assertEquals("v", headers.getString("X-Custom"))
        assertEquals("application/json", options.getString("contentType"))
        assertEquals("三体", JSONObject(options.getString("body")).getString("keyword"))
    }

    @Test
    fun axiosConfigForms() {
        // 绝对地址忽略 baseURL；GET 丢 body
        val get = MusicFreeEngine.axiosToHttpOptions(
            JSONObject(
                """{"url":"http://example.com/a?x=1","baseURL":"https://other.example.com",
                    "method":"get","params":{"y":2},"data":"ignored"}""",
            ),
        )
        assertEquals("http://example.com/a?x=1&y=2", get.getString("url"))
        assertTrue(!get.has("body"))

        // 字符串 data + auth
        val auth = MusicFreeEngine.axiosToHttpOptions(
            JSONObject(
                """{"url":"https://example.com/login","method":"post","data":"a=1",
                    "contentType":"application/x-www-form-urlencoded",
                    "auth":{"username":"u","password":"p"}}""",
            ),
        )
        assertEquals("a=1", auth.getString("body"))
        assertEquals(
            "Basic dTpw",
            auth.getJSONObject("headers").getString("Authorization"),
        )

        // // 补 https
        val protocolRelative = MusicFreeEngine.axiosToHttpOptions(
            JSONObject("""{"url":"//cdn.example.com/x"}"""),
        )
        assertEquals("https://cdn.example.com/x", protocolRelative.getString("url"))
        assertEquals("GET", protocolRelative.getString("method"))
    }

    @Test
    fun nullFieldsNotLiteralNullString() {
        // 驱动/axios 垫片会传显式 JSON null，org.json optString 会给 "null" 字符串
        val meta = MusicFreeEngine.parseMeta(
            JSONObject(
                """{"platform":"插件","version":null,"author":null,"srcUrl":null,
                    "supportedSearchType":null,"defaultSearchType":null,
                    "userVariables":[{"key":"k","name":null,"hint":null}],
                    "methods":[]}""",
            ),
        )
        assertEquals("未知版本", meta.version)
        assertNull(meta.author)
        assertNull(meta.srcUrl)
        assertNull(meta.defaultSearchType)
        assertEquals("k", meta.userVariables[0].title)
        assertNull(meta.userVariables[0].placeholder)

        val options = MusicFreeEngine.axiosToHttpOptions(
            JSONObject(
                """{"url":"https://example.com/a","baseURL":null,"method":"get",
                    "params":null,"data":null,"contentType":null,"auth":null}""",
            ),
        )
        assertEquals("https://example.com/a", options.getString("url"))
        assertTrue(!options.has("body"))
        assertTrue(!options.has("contentType"))
    }

    /* ---------------- 选择器分组 ---------------- */

    @Test
    fun selectorGroupSplitting() {
        assertEquals(
            listOf(".a", ".b > .c"),
            MusicFreeEngine.splitSelectorGroups(".a, .b > .c"),
        )
        assertEquals(
            listOf("a[href=\",\"]", "span"),
            MusicFreeEngine.splitSelectorGroups("a[href=\",\"], span"),
        )
        assertEquals(
            listOf("li:not(.x, .y)"),
            MusicFreeEngine.splitSelectorGroups("li:not(.x, .y)"),
        )
        assertTrue(MusicFreeEngine.splitSelectorGroups("").isEmpty())
    }

    @Test
    fun userVariablesSettingsDirect() {
        val settings = MusicFreeEngine.userVariablesToSettings(
            JSONArray(
                """[{"key":"cookie","name":"Cookie","hint":"粘贴 Cookie"},
                    {"key":"cookie","name":"重复跳过"}]""",
            ),
        )
        assertEquals(1, settings.size)
        assertTrue(settings[0].secret)
        assertEquals("粘贴 Cookie", settings[0].placeholder)
    }
}
