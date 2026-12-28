package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.mergeCookieHeaders
import io.github.aaa0820.audiobook.source.DetailPoll
import io.github.aaa0820.audiobook.source.SourceMapping
import io.github.aaa0820.audiobook.source.YqpParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 元气听书公开插件文档对照（2026-12-28 审计）：
 * ①章节规范化 ②capabilities.prefetch/download ③详情 pending 轮询
 * ⑤type=radio 不进听书链路 ⑥Cookie 合并登录优先。
 * ④文稿已按用户要求删除，不加回（此处只守播放链路无文稿依赖）。
 */
class YuanqiCompatTest {

    private fun book() = Book(
        id = "s1|u1", title = "书", author = "作者", narrator = "主播",
        sourceName = "源", category = "有声书", chapterCount = 0,
        coverColor = 0xFFC79A4B, coverUrl = null,
        intro = "", plays = "", rating = "", updated = "",
        sourceKey = "s1", bookUrl = "u1",
    )

    /* ① 章节规范化：去重→desc 反转→0 起连续 index */

    @Test
    fun descDedupReverseReindexAndEmptyTitlesNumberedAsc() {
        val detail = SourceMapping.mapDetails(
            "s1", "源", null, book(),
            """{"chapterOrder":"desc","chapters":[
              {"title":"","url":"c3"},
              {"title":"第二集","url":"c2"},
              {"title":"重复的第二集","url":"c2"},
              {"title":"","url":"c1"}
            ]}""",
        )
        assertTrue(detail.chapterOrderDesc)
        // 去重留第一次出现的 c2；反转后早→新；空标题按正序位置补集号
        assertEquals(listOf("c1", "c2", "c3"), detail.chapters.map { it.url })
        assertEquals(listOf("第1集", "第二集", "第3集"), detail.chapters.map { it.title })
        assertEquals(listOf(0, 1, 2), detail.chapters.map { it.index })
    }

    @Test
    fun jsOrderFieldCompatAndAscUnchanged() {
        val desc = SourceMapping.mapDetails(
            "s1", "源", null, book(),
            """{"order":"DESC","chapters":[
              {"title":"第2集","url":"c2"},{"title":"第1集","url":"c1"}]}""",
        )
        assertTrue(desc.chapterOrderDesc)
        assertEquals(listOf("c1", "c2"), desc.chapters.map { it.url })

        val asc = SourceMapping.mapDetails(
            "s1", "源", null, book(),
            """{"chapters":[{"title":"第1集","url":"c1"},{"title":"第2集","url":"c2"}]}""",
        )
        assertFalse(asc.chapterOrderDesc)
        assertEquals(listOf("c1", "c2"), asc.chapters.map { it.url })
        assertEquals(listOf(0, 1), asc.chapters.map { it.index })
    }

    /* ② capabilities：默认 true、download/prefetch 独立 */

    private fun zipOf(files: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun parseManifest(extra: String): io.github.aaa0820.audiobook.source.YqpManifest {
        val parsed = YqpParser.parse(
            zipOf(
                mapOf(
                    "yuanqi-plugin.json" to
                        """{"format":"yuanqi.plugin/v1","id":"com.test.a","name":"源A",""" +
                        """"version":"1.0.0",$extra"modules":["modules/m.json"]}""",
                    "modules/m.json" to
                        """{"format":"yuanqi.module/v1","id":"m","name":"测试源",""" +
                        """"runtime":"javascript","script":"modules/m.js"}""",
                    "modules/m.js" to "function search(ctx){return []}",
                ),
            ),
        )
        return parsed.plugins[0].manifest
    }

    @Test
    fun capabilitiesDefaultTrueAndIndependent() {
        val plain = parseManifest("")
        assertTrue(plain.downloadAllowed)
        assertTrue(plain.prefetchAllowed)
        assertFalse(plain.isRadio)

        val noDownload = parseManifest(
            """"capabilities":{"download":false,"prefetch":true},""",
        )
        assertFalse(noDownload.downloadAllowed)
        assertTrue(noDownload.prefetchAllowed)

        val noPrefetch = parseManifest(""""capabilities":{"prefetch":false},""")
        assertTrue(noPrefetch.downloadAllowed)
        assertFalse(noPrefetch.prefetchAllowed)

        // 占位源恢复：落盘清单原文找回约束
        val meta = YqpParser.manifestMetaFromJson(
            """{"type":"radio","capabilities":{"download":false,"prefetch":false}}""",
        )
        assertEquals("radio", meta.type)
        assertFalse(meta.downloadAllowed)
        assertFalse(meta.prefetchAllowed)
    }

    @Test
    fun prefetchAndDownloadGatesWiredInViewModel() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 预缓存调度 + 详情预取址都受 prefetch=false 拦；下载受 download=false 拦
        assertTrue(vm.contains("source?.prefetchAllowed == false"))
        assertTrue(vm.contains("if (!source.prefetchAllowed) return"))
        assertTrue(vm.contains("downloadAllowed == false"))
        assertTrue(vm.contains("该来源不支持下载"))
    }

    /* ③ pending 轮询纯逻辑 */

    @Test
    fun pendingParseClampAndReadyCompat() {
        assertNull(DetailPoll.parsePending("""{"chapters":[]}"""))
        assertNull(DetailPoll.parsePending("""{"status":"ready","chapters":[]}"""))
        val pending = DetailPoll.parsePending(
            """{"status":"pending","message":"提取中","retryAfterMs":999999,""" +
                """"progress":150,"pollState":"task-1"}""",
        )!!
        assertEquals("提取中", pending.message)
        assertEquals(30_000L, pending.retryAfterMs)
        assertEquals(100, pending.progress)
        assertEquals("task-1", pending.pollState)
        // retryAfterMs 缺省 3000、下限 1000
        assertEquals(
            3_000L,
            DetailPoll.parsePending("""{"status":"pending"}""")!!.retryAfterMs,
        )
        assertEquals(
            1_000L,
            DetailPoll.parsePending(
                """{"status":"pending","retryAfterMs":10}""",
            )!!.retryAfterMs,
        )
        try {
            DetailPoll.parsePending("""{"status":"weird"}""")
            fail("不支持的 status 应报错，不当空目录")
        } catch (expected: IllegalStateException) {
            // 预期
        }
    }

    @Test
    fun pendingBackoffIncreasingAndCapped() {
        // 首次按插件提示；后续递增退避与提示取较大，30s 封顶
        assertEquals(5_000L, DetailPoll.nextDelayMs(0, 5_000))
        assertEquals(3_000L, DetailPoll.nextDelayMs(1, 1_000))
        assertEquals(6_000L, DetailPoll.nextDelayMs(2, 1_000))
        assertEquals(12_000L, DetailPoll.nextDelayMs(3, 1_000))
        assertEquals(24_000L, DetailPoll.nextDelayMs(4, 1_000))
        assertEquals(30_000L, DetailPoll.nextDelayMs(5, 1_000))
        assertEquals(30_000L, DetailPoll.nextDelayMs(9, 1_000))
        assertEquals(20_000L, DetailPoll.nextDelayMs(2, 20_000))
        assertEquals(5 * 60_000L, DetailPoll.MAX_WAIT_MS)
    }

    @Test
    fun pendingPollingWiredInEngine() {
        val engine = File(
            "src/main/java/io/github/aaa0820/audiobook/source/QuickJsSourceEngine.kt",
        ).readText()
        assertTrue(engine.contains("DetailPoll.parsePending(json)"))
        assertTrue(engine.contains("pollState = pollState"))
        assertTrue(engine.contains("DetailPoll.MAX_WAIT_MS"))
        assertTrue(engine.contains("AppForeground.isForeground"))
    }

    /* 三层缓存链（2026-12-28 用户「详情已加载到播放页还要加载、
       缓存过也要几秒」）：目录落盘复用到播放、取址在途去重、预热 */

    @Test
    fun cacheChainReuseWired() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 目录层：fetchDetail 吃落盘缓存，点播/取址传 minChapters，
        // 付费后台补目录只吃缓存不走网络，过期后台刷新
        assertTrue(vm.contains("detailDiskCache.load(book.id)"))
        assertTrue(vm.contains("minChapters = chapterIndex + 1"))
        assertTrue(vm.contains("allowNetwork = allowNetwork"))
        assertTrue(vm.contains("refreshDiskDetailInBackground(book)"))
        // 播放列表同步复用详情目录，不等协程
        assertTrue(vm.contains("previousPlayerBookId != book.id"))
        // 地址层：在途取址去重共享
        assertTrue(vm.contains("inFlightResolve"))
        assertTrue(vm.contains("resolveChapterAudioInternal(bookId, chapterIndex)"))
        // 音频层：启动预热
        assertTrue(vm.contains("prefetchManager.warmUp()"))
        val prefetch = File(
            "src/main/java/io/github/aaa0820/audiobook/player/Prefetch.kt",
        ).readText()
        assertTrue(prefetch.contains("fun warmUp()"))
        assertTrue(prefetch.contains("PARTIAL_CACHE_MIN_AHEAD_BYTES = 64L * 1024"))
    }

    /* ⑤ 电台插件不进听书链路 */

    @Test
    fun radioTypeParsedAndExcludedFromBookFlows() {
        val radio = parseManifest(""""type":"radio",""")
        assertTrue(radio.isRadio)
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("it.enabled && !it.isRadio"))
        assertTrue(vm.contains("sources.filter { it.enabled && !it.isRadio }"))
    }

    /* ⑥ Cookie 合并：登录新值优先，访客独有保留 */

    @Test
    fun cookieMergeLoginWinsGuestKept() {
        assertEquals(
            "guest=1; sid=login; theme=dark",
            mergeCookieHeaders("guest=1; sid=old; theme=dark", "sid=login"),
        )
        assertEquals(
            "a=1; b=2",
            mergeCookieHeaders("a=1", "b=2"),
        )
        assertEquals("a=1", mergeCookieHeaders("a=1", null))
        assertEquals("a=1", mergeCookieHeaders(null, "a=1"))
        assertEquals("a=1", mergeCookieHeaders("a=1", ""))
        assertNull(mergeCookieHeaders(null, null))
        assertNull(mergeCookieHeaders("", ""))
        // 值含等号不截断
        assertEquals(
            "tok=abc==; sid=2",
            mergeCookieHeaders("tok=abc==", "sid=2"),
        )
    }

    @Test
    fun cookieMergeWiredInHttpAndAudio() {
        val bridge = File(
            "src/main/java/io/github/aaa0820/audiobook/source/SyncHttpBridge.kt",
        ).readText()
        assertTrue(bridge.contains("mergeCookieHeaders("))
        assertFalse(bridge.contains("cookieJar(object"))
        val prefetch = File(
            "src/main/java/io/github/aaa0820/audiobook/player/Prefetch.kt",
        ).readText()
        assertTrue(prefetch.contains("mergeCookieHeaders("))
    }
}
