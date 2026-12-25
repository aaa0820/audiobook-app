package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.source.SourceMapping
import io.github.aaa0820.audiobook.source.YqpParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** x-rumi 扩展：结构化字段 / sections / login / settings 解析与映射 */
class RumiExtensionsTest {

    private fun pilotPackage(): ByteArray {
        val manifest = """
            {"format":"yuanqi.plugin/v1","id":"com.rumi.ximalaya","name":"喜马拉雅",
             "version":"2.1.0","modules":["modules/ximalaya.json"]}
        """.trimIndent()
        val module = """
            {"format":"yuanqi.module/v1","id":"ximalaya","name":"喜马拉雅",
             "runtime":"javascript","script":"modules/ximalaya.js",
             "discover":{"categories":[{"id":"male","name":"男生听"},{"id":"rank","name":"热播榜"}]},
             "login":{"url":"https://www.ximalaya.com/","cookieDomains":[".ximalaya.com"],
                      "required":false,"description":"登录后可收听已购付费集"},
             "x-rumi":{"version":1,
               "home":{"sections":[
                 {"id":"gender","title":"小说","style":"grid","limit":12,"more":true,
                  "tabs":[{"title":"男生听","categoryId":"male"},
                          {"title":"女生听","categoryId":"female"}]},
                 {"id":"rank","title":"排行榜","style":"rank","categoryId":"rank","limit":10,
                  "more":{"categoryId":"rank","title":"热播榜"}},
                 {"id":"ad","title":"横幅","style":"banner","categoryId":"male"}]},
               "sort":{"default":"plays","categories":{"latest":"newest"}},
               "login":{"persist":true,"applyTo":["source","audio"]},
               "settings":[
                 {"key":"apiKey","title":"订阅密钥","type":"password","secret":true},
                 {"key":"quality","title":"音质","type":"select","default":"high",
                  "options":[{"value":"high","title":"高"},{"value":"low","title":"省流量"}]},
                 {"key":"showPaid","title":"显示付费书","type":"switch","default":true}]}}
        """.trimIndent()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            listOf(
                "yuanqi-plugin.json" to manifest,
                "modules/ximalaya.json" to module,
                "modules/ximalaya.js" to "function discover(ctx){return []}",
            ).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun parseExtensions() {
        val parsed = YqpParser.parse(pilotPackage())
        val module = parsed.plugins.single().modules.single().module
        val ext = module.extensions!!
        assertEquals(1, ext.version)
        assertEquals(3, ext.sections.size)
        val gender = ext.sections[0]
        assertEquals("grid", gender.style)
        assertEquals(12, gender.limit)
        assertEquals(listOf("male", "female"), gender.tabs.map { it.categoryId })
        assertTrue(gender.moreFollowsTab)
        val rank = ext.sections[1]
        assertEquals("rank", rank.style)
        assertEquals("rank", rank.moreCategoryId)
        assertEquals("热播榜", rank.moreTitle)
        assertEquals("按播放量", ext.sortLabel("male"))
        assertEquals("按最新", ext.sortLabel("latest"))
        assertTrue(ext.loginPersist)
        assertEquals(listOf("source", "audio"), ext.loginApplyTo)
        assertEquals(3, ext.settings.size)
        assertTrue(ext.settings[0].secret)
        assertEquals("high", ext.settings[1].defaultValue)
        assertEquals("true", ext.settings[2].defaultValue)
        val login = module.login!!
        assertEquals("https://www.ximalaya.com/", login.url)
        assertEquals(listOf(".ximalaya.com"), login.cookieDomains)
        assertNull(login.checkUrl)
    }

    @Test
    fun officialPackageWithoutExtensions() {
        val manifest = """
            {"format":"yuanqi.plugin/v1","id":"official","name":"官方源",
             "version":"1.0.0","modules":["modules/a.json"]}
        """.trimIndent()
        val module = """
            {"format":"yuanqi.module/v1","id":"a","name":"官方源","runtime":"javascript",
             "script":"modules/a.js","discover":{"categories":[{"id":"hot","name":"热门"}]}}
        """.trimIndent()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            listOf(
                "yuanqi-plugin.json" to manifest,
                "modules/a.json" to module,
                "modules/a.js" to "function discover(ctx){return []}",
            ).forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        val parsed = YqpParser.parse(out.toByteArray())
        val m = parsed.plugins.single().modules.single().module
        assertNull(m.extensions)
        assertNull(m.login)
        assertEquals(1, m.categories.size)
    }

    @Test
    fun mapBookStructuredX() {
        val book = SourceMapping.mapBook(
            "k", "喜马拉雅", null,
            JSONObject(
                """{"title":"三体","url":"123","urlAsIs":true,"description":"简介",
                    "playsCount":1,"rating":"1.0","chapterCount":1,
                    "x":{"plays":750000000,"rating":9.6,"chapterCount":313,
                         "status":"finished","paid":"paid"}}""",
            ),
        )
        assertEquals(750000000L, book.playsCount)
        assertEquals("9.6", book.rating)
        assertEquals(313, book.chapterCount)
        assertEquals("已完结", book.updated)
        assertTrue(book.finished)
        assertEquals("paid", book.paidState)
    }

    @Test
    fun mapBookMirrorFallback() {
        val book = SourceMapping.mapBook(
            "k", "旧源", null,
            JSONObject(
                """{"title":"旧书","url":"1","playsCount":3200000,"rating":"8.1",
                    "chapterCount":86,"status":"连载中"}""",
            ),
        )
        assertEquals(3200000L, book.playsCount)
        assertEquals("8.1", book.rating)
        assertEquals(86, book.chapterCount)
        assertEquals("", book.paidState)
    }

    @Test
    fun mapDetailsChapterPaid() {
        val original = Book(
            id = "k|123", title = "三体", author = "", narrator = "",
            sourceName = "喜马拉雅", category = "", chapterCount = 0,
            coverColor = 0, intro = "", plays = "", rating = "", updated = "",
            sourceKey = "k", bookUrl = "123", urlAsIs = true,
        )
        val detail = SourceMapping.mapDetails(
            "k", "喜马拉雅", null, original,
            """{"title":"三体","x":{"paid":"vip"},"chapters":[
                {"title":"第1集","url":"1:1","duration":"10:00",
                 "x":{"paid":false,"vip":false,"durationSec":600}},
                {"title":"第2集（付费）","url":"1:2",
                 "x":{"paid":true,"vip":true,"durationSec":754}},
                {"title":"第3集（付费）","url":"1:3","duration":"12:34"}]}""",
        )
        assertEquals("vip", detail.book.paidState)
        assertFalse(detail.chapters[0].paid)
        assertEquals("free", detail.chapters[0].paidState) // x.paid=false 是明确声明免费
        assertEquals(600, detail.chapters[0].durationSec)
        assertTrue(detail.chapters[1].paid)
        assertTrue(detail.chapters[1].vip)
        assertEquals("vip", detail.chapters[1].paidState)
        assertEquals(754, detail.chapters[1].durationSec)
        // 旧源无 x：标题后缀回退识别付费
        assertTrue(detail.chapters[2].paid)
        assertEquals("paid", detail.chapters[2].paidState)
        assertEquals(754, detail.chapters[2].durationSec)
    }
}
