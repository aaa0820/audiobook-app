package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.source.MusicFreeEngine
import io.github.aaa0820.audiobook.source.SourceMapping
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * MusicFree 运行时纯逻辑自测：item->Book/Chapter 映射、
 * 能力标签归一、axios config 转换、probe 元信息解析、选择器分组。
 * QuickJS 真跑（Promise 泵/axios 垫片/插件脚本）本机无 SDK 不能验，
 * JS 垫片逻辑已用 Node + mock 宿主自测，QuickJS 行为待 CI/真机验。
 */
class MusicFreeTest {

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
        // id 是稳定身份，不含整段 JSON（易变字段变了 id 不变）
        assertEquals("musicfree/测试|mf:album:id:id:album-1", book.id)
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

    /* ---------------- 书/章稳定身份 ---------------- */

    @Test
    fun stableBookIdIgnoresVolatileFields() {
        val before = MusicFreeEngine.mapItemBook(
            "k", "源",
            JSONObject(
                """{"id":"a1","platform":"插件甲","title":"三体","playCount":100,
                    "updated":"2026-01-01","artwork":"https://cdn.example.com/1.jpg",
                    "worksNum":42}""",
            ),
            "album",
        )
        val after = MusicFreeEngine.mapItemBook(
            "k", "源",
            JSONObject(
                """{"id":"a1","platform":"插件甲","title":"三体","playCount":99999,
                    "updated":"2026-12-29","artwork":"https://cdn.example.com/2.jpg",
                    "cover":"https://cdn.example.com/3.jpg","worksNum":100}""",
            ),
            "album",
        )
        assertEquals(before.id, after.id)
        assertEquals("k|mf:album:id:插件甲:id:a1", before.id)
        // bookUrl 仍是完整 JSON 透传，易变字段原样保留
        assertEquals(99999, JSONObject(after.bookUrl).getInt("playCount"))
        assertEquals("album", JSONObject(after.bookUrl).getString("_mfType"))
    }

    @Test
    fun stableBookIdDistinguishesDifferentBooks() {
        fun idOf(json: String, mfType: String): String =
            MusicFreeEngine.stableBookId("k", JSONObject(json), mfType)

        // 不同 id / 同 id 不同 platform / 同 id 不同类型，都是不同的书
        assertTrue(idOf("""{"id":"a1"}""", "album") != idOf("""{"id":"a2"}""", "album"))
        assertTrue(
            idOf("""{"id":"a1","platform":"甲"}""", "album") !=
                idOf("""{"id":"a1","platform":"乙"}""", "album"),
        )
        assertTrue(idOf("""{"id":"a1"}""", "album") != idOf("""{"id":"a1"}""", "playlist"))
        // 别名字段：albumId/bookId/playlistId/trackId 按类型取
        assertEquals(
            "k|mf:album:id:albumId:77",
            idOf("""{"albumId":77,"trackId":"first-track"}""", "album"),
        )
        assertEquals(
            "k|mf:playlist:id:playlistId:p9",
            idOf("""{"playlistId":"p9"}""", "playlist"),
        )
        assertEquals(
            "k|mf:music:id:trackId:t9",
            idOf("""{"trackId":"t9","albumId":"a1"}""", "music"),
        )
        // 占位 id（0/空）当没有，退到哈希，不全书撞一个 id
        assertTrue(idOf("""{"id":0,"title":"甲"}""", "album").contains(":h:"))
        assertTrue(
            idOf("""{"id":0,"title":"甲"}""", "album") !=
                idOf("""{"id":0,"title":"乙"}""", "album"),
        )
    }

    @Test
    fun stableBookIdHashFallbackCanonical() {
        fun idOf(json: String): String =
            MusicFreeEngine.stableBookId("k", JSONObject(json), "album")

        val base = idOf(
            """{"title":"无名书","artist":"作者甲","playCount":100,
                "artwork":"https://cdn.example.com/1.jpg","updated":"2026-01-01",
                "musicList":[{"id":"c1"}]}""",
        )
        assertTrue(base.startsWith("k|mf:album:h:"))
        // 易变字段变化 + 键序不同 + 数字写法不同，哈希不变
        assertEquals(
            base,
            idOf(
                """{"musicList":[{"id":"c1"},{"id":"c2"}],"updated":"2026-12-29",
                    "cover":"https://cdn.example.com/9.jpg","plays":555,
                    "artist":"作者甲","title":"无名书"}""",
            ),
        )
        assertEquals(
            idOf("""{"title":"甲","extra":1}"""),
            idOf("""{"extra":1.0,"title":"甲"}"""),
        )
        // _mfType 标记不进哈希：搜索 item 与存量 bookUrl 算出同一 id
        assertEquals(
            base,
            MusicFreeEngine.stableBookIdForBookUrl(
                "k",
                """{"title":"无名书","artist":"作者甲","_mfType":"album",
                    "playCount":777}""",
            ),
        )
        // 非易变字段不同就是不同的书
        assertTrue(base != idOf("""{"title":"另一本","artist":"作者甲"}"""))
        // 非 MusicFree bookUrl 不给稳定 id
        assertNull(MusicFreeEngine.stableBookIdForBookUrl("k", "https://example.com/b1"))
        assertNull(MusicFreeEngine.stableBookIdForBookUrl("k", """{"id":"a1"}"""))
        assertNull(MusicFreeEngine.stableBookIdForBookUrl("", """{"id":"a1","_mfType":"album"}"""))
    }

    @Test
    fun legacyIdMatchesStoredBook() {
        val book = MusicFreeEngine.mapItemBook(
            "k", "源",
            JSONObject(
                """{"id":"a1","title":"三体","playCount":99999,
                    "artwork":"https://cdn.example.com/2.jpg"}""",
            ),
            "album",
        )
        // 旧 id 嵌的是旧 JSON（播放量/封面都不同），仍认得出同一本书
        val legacyId = "k|" + JSONObject(
            """{"id":"a1","title":"三体","playCount":100,
                "artwork":"https://cdn.example.com/1.jpg","_mfType":"album"}""",
        ).toString()
        assertTrue(MusicFreeEngine.legacyIdMatches(legacyId, book))
        assertTrue(MusicFreeEngine.legacyIdMatches(book.id, book))
        assertTrue(MusicFreeEngine.legacyIdMatches("k|${book.bookUrl}", book))
        // 不同书 / 不同源 / 垃圾 id 不误认
        val otherLegacy = "k|" + JSONObject(
            """{"id":"a2","title":"三体","_mfType":"album"}""",
        ).toString()
        assertFalse(MusicFreeEngine.legacyIdMatches(otherLegacy, book))
        assertFalse(MusicFreeEngine.legacyIdMatches("other|${book.bookUrl}", book))
        assertFalse(MusicFreeEngine.legacyIdMatches("", book))
        assertFalse(MusicFreeEngine.legacyIdMatches("k|not-json", book))
        // 存量书迁移目标 id 与新书 id 一致
        val stored = book.copy(id = legacyId)
        assertEquals(book.id, MusicFreeEngine.stableIdForStoredBook(stored))
        assertNull(
            MusicFreeEngine.stableIdForStoredBook(
                stored.copy(bookUrl = "https://example.com/b1"),
            ),
        )
    }

    @Test
    fun stableChapterKeyIgnoresVolatileFields() {
        val before = MusicFreeEngine.stableChapterKey(
            """{"id":"c1","title":"第1集","playCount":10,"artwork":"a.jpg"}""",
        )
        val after = MusicFreeEngine.stableChapterKey(
            """{"id":"c1","title":"第1集","playCount":999,"cover":"b.jpg"}""",
        )
        assertEquals(before, after)
        assertTrue(
            before != MusicFreeEngine.stableChapterKey("""{"id":"c2","title":"第2集"}"""),
        )
        // 无集级 id 退哈希；albumId 全书同值不作章节身份
        assertEquals(
            MusicFreeEngine.stableChapterKey("""{"title":"第1集","albumId":"a1"}"""),
            MusicFreeEngine.stableChapterKey(
                """{"albumId":"a1","title":"第1集","plays":5}""",
            ),
        )
        assertTrue(
            MusicFreeEngine.stableChapterKey("""{"title":"第1集","albumId":"a1"}""") !=
                MusicFreeEngine.stableChapterKey("""{"title":"第2集","albumId":"a1"}"""),
        )
        // 非 JSON 章节 url 不给键，调用方回退原 url
        assertNull(MusicFreeEngine.stableChapterKey("https://example.com/c1"))
        assertNull(MusicFreeEngine.stableChapterKey(""))
    }

    @Test
    fun buildDetailKeepsStableIdAndDedupsChapters() {
        val legacyBook = Book(
            id = "k|legacy-json", title = "三体", author = "", narrator = "",
            sourceName = "源", category = "", chapterCount = 0,
            coverColor = SourceMapping.DEFAULT_COVER_COLOR, intro = "",
            plays = "", rating = "", updated = "", sourceKey = "k",
            bookUrl = """{"id":"a1","title":"三体","_mfType":"album"}""",
            urlAsIs = true,
        )
        val detail = SourceMapping.buildDetail(
            sourceKey = "k", sourceName = "源", baseUrl = null,
            original = legacyBook, title = "三体", author = "", narrator = "",
            cover = "", description = "",
            chapters = listOf(
                Chapter(
                    index = 0, title = "第1集", durationSec = 60,
                    url = """{"id":"c1","playCount":10}""", urlAsIs = true,
                ),
                // 同集易变字段不同：去重只留一集
                Chapter(
                    index = 1, title = "第1集", durationSec = 60,
                    url = """{"id":"c1","playCount":999}""", urlAsIs = true,
                ),
                Chapter(
                    index = 2, title = "第2集", durationSec = 60,
                    url = """{"id":"c2","playCount":10}""", urlAsIs = true,
                ),
            ),
            chapterOrderDesc = false,
        )
        // 详情不把稳定 id 打回旧式整段 JSON id，旧书在此迁移
        assertEquals("k|mf:album:id:id:a1", detail.book.id)
        assertEquals(2, detail.chapters.size)
        // 章节 url 原样透传不改
        assertEquals("""{"id":"c1","playCount":10}""", detail.chapters[0].url)

        // 非 MusicFree 书 id 仍按旧公式重建
        val plain = SourceMapping.buildDetail(
            sourceKey = "src", sourceName = "源", baseUrl = null,
            original = legacyBook.copy(
                id = "src|b1", sourceKey = "src",
                bookUrl = "b1", urlAsIs = false,
            ),
            title = "三体", author = "", narrator = "", cover = "",
            description = "",
            chapters = listOf(Chapter(index = 0, title = "第1集", durationSec = 60, url = "c1")),
            chapterOrderDesc = false,
        )
        assertEquals("src|b1", plain.book.id)
    }

    /* ---------------- 能力标签 / probe 元信息 ---------------- */

    @Test
    fun capabilitiesNormalization() {
        assertEquals(
            listOf("搜索", "播放", "推荐", "专辑", "歌单", "榜单"),
            MusicFreeEngine.capabilitiesFromMethods(
                listOf(
                    "search", "getMediaSource",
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
                    "methods":["search","getMediaSource","getAlbumInfo"]}""",
            ),
        )
        assertEquals("测试插件", meta.platform)
        assertEquals("2.0.2", meta.version)
        assertEquals("作者甲", meta.author)
        assertEquals(listOf("album", "music"), meta.supportedSearchType)
        assertEquals("album", meta.defaultSearchType)
        assertEquals(listOf("搜索", "播放", "专辑"), meta.capabilities)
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

    /* ---------------- 插件常驻（起播优化） ---------------- */

    @Test
    fun residentCacheLruEviction() {
        val cache = MusicFreeEngine.ResidentCache<String>(3)
        assertTrue(cache.put("a", "A").isEmpty())
        assertTrue(cache.put("b", "B").isEmpty())
        assertTrue(cache.put("c", "C").isEmpty())
        // get 刷新顺序：a 变最新，塞 d 淘汰最久没用的 b
        assertEquals("A", cache.get("a"))
        assertEquals(listOf("B"), cache.put("d", "D"))
        assertEquals(3, cache.size)
        assertNull(cache.get("b"))
        // 同 key 替换返回旧实例供 close
        assertEquals(listOf("A"), cache.put("a", "A2"))
        // remove 只删同实例，防误删新装入的
        assertFalse(cache.remove("a", "A"))
        assertTrue(cache.remove("a", "A2"))
        assertNull(cache.get("a"))
    }

    @Test
    fun scriptHashStableAndDistinct() {
        val script = "module.exports = { platform: 'x' };"
        assertEquals(
            MusicFreeEngine.scriptHash(script),
            MusicFreeEngine.scriptHash(script),
        )
        assertTrue(
            MusicFreeEngine.scriptHash(script) !=
                MusicFreeEngine.scriptHash("$script // 更新一版"),
        )
        assertEquals(64, MusicFreeEngine.scriptHash(script).length)
    }

    @Test
    fun invokeCodeResetsPerCallState() {
        val code = MusicFreeEngine.buildInvokeCode(
            """{"op":"resolveAudio","item":{"id":"c1"}}""",
            """{"token":"t"}""",
        )
        // args/userVariables 注入 + 每调用状态重置 + 入口触发
        assertTrue(code.contains("\"op\":\"resolveAudio\""))
        assertTrue(code.contains("env.userVariables = nextVars"))
        assertTrue(code.contains("__mfTimers = []"))
        assertTrue(code.contains("__mfHostCalls = 0"))
        assertTrue(code.contains("__mfState = { state: \"pending\""))
        assertTrue(code.contains("__mfInvoke()"))
        // 全局被改坏自检标记（Kotlin 侧据此淘汰重建重试）
        assertTrue(code.contains("__mfResidentStale"))
    }

    @Test
    fun residentWiring() {
        val mf = File(
            "src/main/java/io/github/aaa0820/audiobook/source/MusicFreeEngine.kt",
        ).readText()
        // 常驻键 = source.key + 脚本哈希；probe（source=null）不常驻
        assertTrue(mf.contains("source?.let { it.key + \"|\" + scriptHash(script) }"))
        assertTrue(mf.contains("ResidentCache<Resident>(MAX_RESIDENT)"))
        assertTrue(mf.contains("private const val MAX_RESIDENT = 3"))
        // __hostCall 读可变 session 引用，每调用切换
        assertTrue(mf.contains("val active = resident.session"))
        assertTrue(mf.contains("resident.session = session"))
        // settled 报错保留、其余淘汰：keepResident 分级 + finally 淘汰 close
        assertTrue(mf.contains("class SettledPluginException"))
        assertTrue(mf.contains("catch (e: SettledPluginException)"))
        assertTrue(mf.contains("if (cacheKey == null || !keepResident)"))
        // stale 自愈重试只在复用实例上
        assertTrue(mf.contains("if (!reused || cacheKey == null || !isStaleResidentError(t)) throw t"))
        // driver 定义/入口分离：不再拼 args 占位，入口带代次守卫
        assertFalse(mf.contains("__MF_ARGS_JSON__"))
        assertTrue(mf.contains("function __mfInvoke()"))
        assertTrue(mf.contains("gen !== __mfGen"))
        assertTrue(mf.contains("var __mfArgs = {};"))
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
