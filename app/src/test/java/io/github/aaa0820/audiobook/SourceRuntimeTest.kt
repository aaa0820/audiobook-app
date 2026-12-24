package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import com.dokar.quickjs.binding.toJsObject
import io.github.aaa0820.audiobook.source.DeclarativeInterpreter
import io.github.aaa0820.audiobook.source.QuickJsSourceEngine
import io.github.aaa0820.audiobook.source.HtmlEngine
import io.github.aaa0820.audiobook.source.SourceCrypto
import io.github.aaa0820.audiobook.source.SourceMapping
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 源运行时纯逻辑自测：HTML 选择器、声明式 json/html 映射（官方 fanqie/bilibili/
 * nianyin/tingshuwang 形态样本）、模板变量、crypto 向量、duration、字幕解析。
 * QuickJS eval 与真网络不在单测范围（CI/真机验）。
 */
class SourceRuntimeTest {

    private fun sampleBook() = Book(
        id = "src|book1",
        title = "原书名",
        author = "原作者",
        narrator = "原主播",
        sourceName = "测试源",
        category = "",
        chapterCount = 0,
        coverColor = 0xFF46536E,
        coverUrl = "https://cdn.example.com/old.jpg",
        intro = "原简介",
        plays = "",
        rating = "",
        updated = "",
        sourceKey = "src",
        bookUrl = "book1",
        urlAsIs = true,
    )

    /* ---------------- HTML 选择器 / extract ---------------- */

    @Test
    fun htmlExtractSubset() {
        val html = """
            <div class="s-tit"><a href="/a">甲</a><a href="/b">乙</a></div>
            <div id="main"><span class="item hot">丙</span><span class="item">丁</span></div>
        """.trimIndent()
        assertEquals(listOf("甲", "乙"), HtmlEngine.extract(html, ".s-tit a"))
        assertEquals(listOf("/a", "/b"), HtmlEngine.extract(html, ".s-tit a", "href"))
        assertEquals(listOf("丙", "丁"), HtmlEngine.extract(html, "#main span.item"))
        assertEquals(listOf("丙"), HtmlEngine.extract(html, "span.hot"))
    }

    @Test
    fun selectorChildVsDescendantAndNthOfType() {
        val html = """
            <div class="a"><span>直子</span><div><span>孙子</span></div></div>
            <div class="info"><h4><a>书名</a></h4><p>状态：连载</p><p>作者：张三</p><p>播音：李四</p></div>
        """.trimIndent()
        val root = HtmlEngine.parse(html)
        assertEquals(
            listOf("直子"),
            HtmlEngine.select(root, ".a > span").map { it.text() },
        )
        assertEquals(
            listOf("直子", "孙子"),
            HtmlEngine.select(root, ".a span").map { it.text() },
        )
        assertEquals(
            "作者：张三",
            HtmlEngine.selectFirst(root, ".info > p:nth-of-type(2)")?.text(),
        )
        assertEquals(
            "播音：李四",
            HtmlEngine.selectFirst(root, ".info > p:nth-of-type(3)")?.text(),
        )
    }

    @Test
    fun selectorNotAttrAndMeta() {
        val html = """
            <html><head><meta name="description" content="简介文本"></head>
            <body>
            <script src="x.js">videourl:'bad'</script>
            <script>var cfg = { videourl: 'https://cdn.example.com/a.mp3' };</script>
            <meta name="_b" content="123"><meta property="_c" content="abc">
            </body></html>
        """.trimIndent()
        val root = HtmlEngine.parse(html)
        val scripts = HtmlEngine.select(root, "script:not([src])")
        assertEquals(1, scripts.size)
        assertTrue(scripts[0].innerHtml().contains("cdn.example.com"))
        assertEquals(
            "简介文本",
            HtmlEngine.selectFirst(root, "meta[name=\"description\"]")?.attr("content"),
        )
        assertEquals("123", HtmlEngine.metaContent(root, "_b"))
        assertEquals("abc", HtmlEngine.metaContent(root, "_c"))
    }

    @Test
    fun htmlImplicitCloseAndEntities() {
        val html = "<ul><li>一<li>二 &amp; 三<li>四</ul><p>段落一<p>段落二"
        assertEquals(listOf("一", "二 & 三", "四"), HtmlEngine.extract(html, "li"))
        assertEquals(listOf("段落一", "段落二"), HtmlEngine.extract(html, "p"))
    }

    /* ---------------- 声明式 HTML 映射（nianyin / tingshuwang 形态） ---------------- */

    @Test
    fun declarativeHtmlBookList() {
        val mapping = JSONObject(
            """
            {
              "items": ".category-list > ul li",
              "title": ".info > h4 > a",
              "url": {"selector": ".info > h4 > a", "attribute": "href", "absoluteUrl": true},
              "author": {"selector": ".info > p:nth-of-type(2)", "stripPrefix": "作者："},
              "narrator": {"selector": ".info > p:nth-of-type(3)", "stripPrefix": "播音："},
              "cover": {"selector": ".img > a > img", "attribute": "src", "absoluteUrl": true}
            }
            """.trimIndent(),
        )
        val body = """
            <div class="category-list"><ul>
              <li>
                <div class="img"><a href="/book/1"><img src="/cover/1.jpg"></a></div>
                <div class="info"><h4><a href="/book/1">书名一</a></h4>
                <p>状态：连载</p><p>作者：张三</p><p>播音：李四</p></div>
              </li>
              <li>
                <div class="img"><a href="/book/2"><img src="//cdn.example.com/2.jpg"></a></div>
                <div class="info"><h4><a href="/book/2">书名二</a></h4>
                <p>状态：完结</p><p>作者：王五</p><p>播音：赵六</p></div>
              </li>
            </ul></div>
        """.trimIndent()
        val books = DeclarativeInterpreter.mapHtmlBooks(
            "nianyin/m", "念音网", "https://www.nianyin.com/", mapping, body,
        )
        assertEquals(2, books.size)
        assertEquals("书名一", books[0].title)
        assertEquals("https://www.nianyin.com/book/1", books[0].bookUrl)
        assertEquals("nianyin/m|https://www.nianyin.com/book/1", books[0].id)
        assertEquals("张三", books[0].author)
        assertEquals("李四", books[0].narrator)
        assertEquals("https://www.nianyin.com/cover/1.jpg", books[0].coverUrl)
        assertEquals("https://cdn.example.com/2.jpg", books[1].coverUrl)
    }

    @Test
    fun declarativeHtmlDetailDescOrder() {
        val mapping = JSONObject(
            """
            {
              "title": "h1.bookname",
              "author": ".book-details .author a",
              "narrator": ".book-details .announcer a",
              "description": {"selector": "meta[name=\"description\"]", "attribute": "content"},
              "chapters": {
                "items": ".chapter-list-data > li > a",
                "title": "self",
                "url": {"selector": "self", "attribute": "href", "absoluteUrl": true},
                "order": "desc"
              }
            }
            """.trimIndent(),
        )
        val body = """
            <html><head><meta name="description" content="简介文本"></head><body>
            <h1 class="bookname">听书名</h1>
            <div class="book-details">
              <span class="author"><a>作者甲</a></span>
              <span class="announcer"><a>主播乙</a></span>
            </div>
            <ul class="chapter-list-data">
              <li><a href="/play/2">第2集</a></li>
              <li><a href="/play/1">第1集</a></li>
              <li><a href="/play/1">第1集重复</a></li>
            </ul>
            </body></html>
        """.trimIndent()
        val detail = DeclarativeInterpreter.mapHtmlDetail(
            "src", "听书网", "https://m.tingshuwang.cc/", sampleBook(), mapping, body,
        )
        assertEquals("听书名", detail.book.title)
        assertEquals("作者甲", detail.book.author)
        assertEquals("主播乙", detail.book.narrator)
        assertEquals("简介文本", detail.book.intro)
        // 倒序只标记、保持源顺序；重复 url 去重
        assertTrue(detail.chapterOrderDesc)
        assertEquals(listOf("第2集", "第1集"), detail.chapters.map { it.title })
        assertEquals("https://m.tingshuwang.cc/play/2", detail.chapters[0].url)
        assertEquals(2, detail.book.chapterCount)
    }

    @Test
    fun declarativeHtmlDetailFallsBackToBook() {
        // nianyin/ting15 形态：details html 只有 description + chapters
        val mapping = JSONObject(
            """
            {
              "description": ".intro > p",
              "chapters": {
                "items": ".plist > ul li a",
                "title": "self",
                "url": {"selector": "self", "attribute": "href", "absoluteUrl": true}
              }
            }
            """.trimIndent(),
        )
        val body = """
            <div class="intro"><p>详情简介</p></div>
            <div class="plist"><ul><li><a href="/p/1">第一集</a></li></ul></div>
        """.trimIndent()
        val detail = DeclarativeInterpreter.mapHtmlDetail(
            "src", "念音网", "https://www.nianyin.com/", sampleBook(), mapping, body,
        )
        assertEquals("原书名", detail.book.title)
        assertEquals("原作者", detail.book.author)
        assertEquals("详情简介", detail.book.intro)
        assertEquals(1, detail.chapters.size)
        assertEquals("https://www.nianyin.com/p/1", detail.chapters[0].url)
    }

    /* ---------------- 声明式 JSON 映射（fanqie / bilibili 形态） ---------------- */

    @Test
    fun declarativeJsonBookListFanqie() {
        val mapping = JSONObject(
            """
            {"items":"data.books","title":"title","url":"bookId","urlAsIs":true,
             "author":"author","narrator":"narrator","cover":"cover","description":"abstract"}
            """.trimIndent(),
        )
        val body = """
            {"data":{"books":[
              {"title":"三体","bookId":12345,"author":"刘慈欣","narrator":"主播",
               "cover":"//cdn.example.com/c.jpg","abstract":"简介"},
              {"title":"三体","bookId":12345,"author":"刘慈欣","narrator":"主播",
               "cover":"","abstract":"重复条目应去重"}
            ]}}
        """.trimIndent()
        val books = DeclarativeInterpreter.mapJsonBooks(
            "fanqie/m", "番茄畅听", "https://example.com/", mapping, body,
        )
        assertEquals(1, books.size)
        // 数字 id 转字符串不要带 .0
        assertEquals("12345", books[0].bookUrl)
        assertEquals("fanqie/m|12345", books[0].id)
        assertTrue(books[0].urlAsIs)
        assertEquals("https://cdn.example.com/c.jpg", books[0].coverUrl)
        assertEquals("简介", books[0].intro)
    }

    @Test
    fun declarativeJsonDetailBilibili() {
        val mapping = JSONObject(
            """
            {"title":"data.title","author":"data.owner.name","narrator":"data.owner.name",
             "description":"data.desc",
             "chapters":{"items":"data.pages","title":"part","titleFallback":"data.title",
                         "url":"cid","urlAsIs":true,"duration":"duration","order":"asc"}}
            """.trimIndent(),
        )
        val body = """
            {"data":{"title":"有声小说<em>合集</em>","owner":{"name":"UP主"},"desc":"简介",
             "pages":[
               {"part":"第一集","cid":111,"duration":754},
               {"part":"","cid":222,"duration":"12:34"}
             ]}}
        """.trimIndent()
        val detail = DeclarativeInterpreter.mapJsonDetail(
            "src", "哔哩哔哩", "https://api.bilibili.com/", sampleBook(), mapping, body,
        )
        assertEquals("有声小说 合集", detail.book.title)
        assertEquals("UP主", detail.book.author)
        assertEquals(2, detail.chapters.size)
        assertEquals("111", detail.chapters[0].url)
        assertTrue(detail.chapters[0].urlAsIs)
        assertEquals(754, detail.chapters[0].durationSec)
        // 章节标题为空时用 titleFallback（根路径 data.title）
        assertEquals("有声小说 合集", detail.chapters[1].title)
        assertEquals(754, detail.chapters[1].durationSec)
        assertTrue(!detail.chapterOrderDesc)
    }

    @Test
    fun jsonPathWithArrayIndex() {
        val root = JSONObject(
            """{"data":{"dash":{"audio":[{"baseUrl":"https://cdn.example.com/a.m4s"}]}}}""",
        )
        assertEquals(
            "https://cdn.example.com/a.m4s",
            SourceMapping.valueToString(
                SourceMapping.jsonPath(root, "data.dash.audio.0.baseUrl"),
            ),
        )
        assertEquals(null, SourceMapping.jsonPath(root, "data.dash.video.0.baseUrl"))
        assertEquals("12345", SourceMapping.valueToString(12345.0))
        assertEquals("1.5", SourceMapping.valueToString(1.5))
    }

    /* ---------------- 模板 / steps 提取 / rewrite ---------------- */

    @Test
    fun templateVariables() {
        val vars = mapOf(
            "keyword" to "三体",
            "page" to "2",
            "bookUrl" to "BV1xx",
            "chapterUrl" to "111",
            "baseUrl" to "https://example.com/gateway/",
            "vars.aid" to "999",
        )
        assertEquals(
            "https://example.com/gateway/v1/content?q=%E4%B8%89%E4%BD%93&page=2",
            DeclarativeInterpreter.renderTemplate(
                "\${baseUrl}v1/content?q=\${urlencode(keyword)}&page=\${page}",
                vars,
            ),
        )
        assertEquals(
            "aid=999&bvid=BV1xx&cid=111&missing=",
            DeclarativeInterpreter.renderTemplate(
                "aid=\${vars.aid}&bvid=\${bookUrl}&cid=\${chapterUrl}&missing=\${vars.nope}",
                vars,
            ),
        )
        assertEquals(
            "https://www.nianyin.com/?s=ting-search-wd-%E4%B8%89%E4%BD%93-p-2.html",
            DeclarativeInterpreter.renderTemplate(
                "https://www.nianyin.com/?s=ting-search-wd-\${urlencode(keyword)}-p-\${page}.html",
                vars,
            ),
        )
    }

    @Test
    fun extractVarsJsonMetaHtml() {
        val vars = mutableMapOf<String, String>()
        DeclarativeInterpreter.extractVars(
            """{"data":{"aid":4242}}""",
            JSONObject("""{"json":{"aid":"data.aid"}}"""),
            vars,
        )
        assertEquals("4242", vars["vars.aid"])

        DeclarativeInterpreter.extractVars(
            """<meta name="_b" content="123"><meta property="_c" content="abc">""",
            JSONObject("""{"meta":{"_b":"_b","_c":"_c"}}"""),
            vars,
        )
        assertEquals("123", vars["vars._b"])
        assertEquals("abc", vars["vars._c"])

        val extract = JSONObject(
            """{"html":{"audioUrl":{"selector":"script:not([src])","attribute":"html",""" +
                """"regex":"videourl\\s*:\\s*'([^']+)'"}}}""",
        )
        DeclarativeInterpreter.extractVars(
            """<script src="x.js">videourl:'bad'</script>""" +
                """<script>var cfg={videourl: 'https://cdn.example.com/a.mp3'};</script>""",
            extract,
            vars,
        )
        assertEquals("https://cdn.example.com/a.mp3", vars["vars.audioUrl"])
    }

    @Test
    fun audioRewritePrefix() {
        val audio = JSONObject(
            """
            {"rewrite":[{"from":"https://cloud.guoguo.org.cn/nyts.php?uid=",
                          "to":"https://oss-links.guoguo.org.cn/uploads/"}]}
            """.trimIndent(),
        )
        assertEquals(
            "https://oss-links.guoguo.org.cn/uploads/abc.mp3",
            DeclarativeInterpreter.applyRewrite(
                "https://cloud.guoguo.org.cn/nyts.php?uid=abc.mp3",
                audio,
            ),
        )
        assertEquals(
            "https://other.example.com/a.mp3",
            DeclarativeInterpreter.applyRewrite("https://other.example.com/a.mp3", audio),
        )
    }

    /* ---------------- JS 返回映射 ---------------- */

    @Test
    fun jsBookListAndDetailsMapping() {
        val books = SourceMapping.mapBookList(
            "src",
            "测试源",
            "https://example.com/books/",
            """{"items":[{"title":"书一","url":"/b/1","cover":"cover.jpg","author":"甲"},
                          {"title":"书二","url":"id-2","urlAsIs":true}]}""",
        )
        assertEquals(2, books.size)
        assertEquals("src|/b/1", books[0].id)
        assertEquals("https://example.com/books/cover.jpg", books[0].coverUrl)
        assertTrue(books[1].urlAsIs)
        assertEquals("src", books[1].sourceKey)
        assertEquals("id-2", books[1].bookUrl)

        val detail = SourceMapping.mapDetails(
            "src",
            "测试源",
            "https://example.com/",
            sampleBook(),
            """
            {"title":"","chapterOrder":"desc","chapters":[
              {"title":"第2集","url":"c2","duration":600},
              {"title":"第1集","url":"c1","duration":"10:00"},
              {"title":"重复","url":"c1","duration":1}
            ]}
            """.trimIndent(),
        )
        assertEquals("原书名", detail.book.title)
        assertTrue(detail.chapterOrderDesc)
        assertEquals(listOf("第2集", "第1集"), detail.chapters.map { it.title })
        assertEquals(600, detail.chapters[1].durationSec)
    }

    @Test
    fun audioMappingForms() {
        assertEquals(
            "https://example.com/a.mp3",
            SourceMapping.mapAudio("https://example.com/", "\"https://example.com/a.mp3\"").url,
        )
        val withHeaders = SourceMapping.mapAudio(
            "https://example.com/base/",
            """{"url":"audio/a.mp3","headers":{"Referer":"https://example.com/"}}""",
        )
        assertEquals("https://example.com/base/audio/a.mp3", withHeaders.url)
        assertEquals("https://example.com/", withHeaders.headers["Referer"])
        assertEquals(
            "https://cdn.example.com/x.mp3",
            SourceMapping.mapAudio(null, """{"url":"//cdn.example.com/x.mp3"}""").url,
        )
    }

    @Test
    fun resolveUrlForms() {
        assertEquals(
            "https://cdn.example.com/c.jpg",
            SourceMapping.resolveUrl("//cdn.example.com/c.jpg", "https://example.com/"),
        )
        assertEquals(
            "https://example.com/img/c.jpg",
            SourceMapping.resolveUrl("/img/c.jpg", "https://example.com/books/list.html"),
        )
        assertEquals(
            "https://example.com/books/c.jpg",
            SourceMapping.resolveUrl("c.jpg", "https://example.com/books/list.html"),
        )
        assertEquals(
            "https://example.com/c.jpg",
            SourceMapping.resolveUrl("../c.jpg", "https://example.com/books/list.html"),
        )
    }

    /* ---------------- duration / 字幕 ---------------- */

    @Test
    fun durationParsing() {
        assertEquals(754, SourceMapping.parseDurationSec(754))
        assertEquals(754, SourceMapping.parseDurationSec("754"))
        assertEquals(754, SourceMapping.parseDurationSec("12:34"))
        assertEquals(3723, SourceMapping.parseDurationSec("1:02:03"))
        assertEquals(3723, SourceMapping.parseDurationSec("1小时2分3秒"))
        assertEquals(754, SourceMapping.parseDurationSec("12分34秒"))
        assertEquals(90, SourceMapping.parseDurationSec(90.4))
        assertEquals(0, SourceMapping.parseDurationSec(""))
        assertEquals(0, SourceMapping.parseDurationSec(null))
        assertEquals(0, SourceMapping.parseDurationSec("未知"))
    }

    @Test
    fun subtitleParsingForms() {
        val fromArray = SourceMapping.parseSubtitles(
            """[{"start":1.5,"end":3.0,"text":"第一行"},
                {"startSec":"00:04.000","endSec":"00:06.500","content":"第二行"}]""",
        )
        assertEquals(2, fromArray.size)
        assertEquals(1.5, fromArray[0].startSec, 0.001)
        assertEquals("第二行", fromArray[1].text)
        assertEquals(6.5, fromArray[1].endSec, 0.001)

        val fromItems = SourceMapping.parseSubtitles(
            """{"items":[{"start":0,"end":2,"text":"你好"}]}""",
        )
        assertEquals(1, fromItems.size)

        val fromSrt = SourceMapping.parseSubtitles(
            """
            1
            00:00:01,000 --> 00:00:03,500
            第一句

            2
            00:00:04,000 --> 00:00:06,000
            第二句
            """.trimIndent(),
        )
        assertEquals(2, fromSrt.size)
        assertEquals(3.5, fromSrt[0].endSec, 0.001)
        assertEquals("第二句", fromSrt[1].text)

        val fromLrc = SourceMapping.parseSubtitles(
            "[00:01.00]第一行\n[00:05.50]第二行",
        )
        assertEquals(2, fromLrc.size)
        assertEquals(5.5, fromLrc[0].endSec, 0.001)
        assertEquals("第二行", fromLrc[1].text)

        assertTrue(SourceMapping.parseSubtitles("null").isEmpty())
        assertTrue(SourceMapping.parseSubtitles("").isEmpty())
    }

    /* ---------------- crypto 向量 ---------------- */

    @Test
    fun cryptoVectors() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", SourceCrypto.md5("abc"))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            SourceCrypto.sha256("abc"),
        )
        assertEquals("aGVsbG8g5LiW55WM", SourceCrypto.base64Encode("hello 世界"))
        assertEquals("hello 世界", SourceCrypto.base64Decode("aGVsbG8g5LiW55WM"))
        assertEquals("hello 世界", SourceCrypto.base64Decode("aGVsbG8g5LiW55WM\n"))

        // AES-128-ECB/PKCS5，key="0123456789abcdef"（openssl 同口径向量）
        assertEquals(
            "hello world",
            SourceCrypto.aesEcbDecrypt("gWm+1O9JqIdFWcWyANqt5w==", "0123456789abcdef"),
        )
        assertEquals(
            "gWm+1O9JqIdFWcWyANqt5w==",
            SourceCrypto.aesEcbEncrypt("hello world", "0123456789abcdef"),
        )
        // 短 key 补零往返
        val cipher = SourceCrypto.aesEcbEncrypt("补零密钥测试", "short")
        assertEquals("补零密钥测试", SourceCrypto.aesEcbDecrypt(cipher, "short"))

        // DES-ECB/PKCS5 往返（审计无脚本使用，但须真实现）
        val desCipher = SourceCrypto.desEncrypt("hello des", "12345678")
        assertEquals("hello des", SourceCrypto.desDecrypt(desCipher, "12345678"))
        val desShort = SourceCrypto.desEncrypt("短密钥", "k")
        assertEquals("短密钥", SourceCrypto.desDecrypt(desShort, "k"))
    }

    /* ---------------- QuickJS 代码拼接与返回值归一化 ---------------- */

    @Test
    fun jsCodeAssemblyIncludesPreludeScriptAndInvocation() {
        // 回归 v1.0.24：拼接的 + 被行尾注释吃掉时 evaluate 只跑 prelude，
        // 返回 console 对象报 JsObject 转 String 失败，全部 JS 源入口一起坏。
        val engine = QuickJsSourceEngine()
        val fields = JSONObject().put("keyword", "价格\$100").put("page", 1)
        val script = "function discover(ctx) { return [{ title: '甲' }]; }"
        for (entry in listOf("discover", "search", "details", "resolveAudio", "subtitles")) {
            val code = engine.buildJsCode(fields, script, entry)
            assertTrue(code.contains("__hostCall"))
            assertTrue(code.contains("价格\$100"))
            assertTrue(code.contains(script))
            assertTrue(code.contains("typeof $entry"))
            assertTrue(code.contains("JSON.stringify"))
            assertTrue(code.indexOf(script) > code.indexOf("__hostCall"))
            assertTrue(code.indexOf("typeof $entry") > code.indexOf(script))
        }
    }

    @Test
    fun jsResultNormalizationCoversStringObjectArray() {
        val engine = QuickJsSourceEngine()
        assertEquals("[{\"title\":\"甲\"}]", engine.normalizeJsResult("[{\"title\":\"甲\"}]"))
        assertEquals("null", engine.normalizeJsResult(null))
        val obj = JSONObject(
            engine.normalizeJsResult(
                mapOf("title" to "甲", "chapters" to listOf(mapOf("title" to "第1集"))).toJsObject(),
            ),
        )
        assertEquals("甲", obj.getString("title"))
        assertEquals("第1集", obj.getJSONArray("chapters").getJSONObject(0).getString("title"))
        val arr = org.json.JSONArray(
            engine.normalizeJsResult(listOf(mapOf("title" to "乙"), 3, true, null)),
        )
        assertEquals("乙", arr.getJSONObject(0).getString("title"))
        assertEquals(3, arr.getInt(1))
        assertTrue(arr.getBoolean(2))
        assertTrue(arr.isNull(3))
    }
}
