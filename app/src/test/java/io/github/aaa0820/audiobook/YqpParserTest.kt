package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.YqpParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** .yqp 导入解析自测：现场造 zip，覆盖单插件包、多插件包、坏包报错 */
class YqpParserTest {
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

    private fun manifest(id: String, name: String) =
        """{"format":"yuanqi.plugin/v1","id":"$id","name":"$name","version":"1.0.0","modules":["modules/m.json"]}"""

    private val jsModule =
        """{"format":"yuanqi.module/v1","id":"m","name":"测试源","runtime":"javascript","script":"modules/m.js","discover":{"categories":[{"id":"hot","name":"热门"}]}}"""

    private val jsonModule =
        """{"format":"yuanqi.module/v1","id":"m","name":"声明式源","search":{"url":"https://example.com/s"},"details":{"url":"https://example.com/b"},"audio":{"url":"https://example.com/a"}}"""

    @Test
    fun singlePluginPack() {
        val parsed = YqpParser.parse(
            zipOf(
                mapOf(
                    "yuanqi-plugin.json" to manifest("com.test.a", "源A"),
                    "modules/m.json" to jsModule,
                    "modules/m.js" to "function search(ctx){return []}",
                ),
            ),
        )
        assertEquals(1, parsed.plugins.size)
        assertEquals("com.test.a", parsed.plugins[0].manifest.id)
        assertEquals("modules/m.js", parsed.plugins[0].modules[0].scriptPath)
        assertEquals("热门", parsed.plugins[0].modules[0].module.categories[0].name)
    }

    @Test
    fun multiPluginPack() {
        val parsed = YqpParser.parse(
            zipOf(
                mapOf(
                    "a/yuanqi-plugin.json" to manifest("com.test.a", "源A"),
                    "a/modules/m.json" to jsModule,
                    "a/modules/m.js" to "function search(ctx){return []}",
                    "b/yuanqi-plugin.json" to manifest("com.test.b", "源B"),
                    "b/modules/m.json" to jsonModule,
                ),
            ),
        )
        assertEquals(2, parsed.plugins.size)
        val installed = YqpParser.toInstalledSources(parsed, "sources/test.yqp")
        assertEquals(2, installed.size)
        assertEquals("com.test.a/m", installed[0].key)
        assertTrue(installed[0].isJavascript)
        assertTrue(!installed[1].isJavascript)
    }

    @Test
    fun badPacksThrow() {
        val cases = listOf(
            zipOf(mapOf("x.txt" to "hi")), // 缺清单
            zipOf( // 脚本缺失
                mapOf(
                    "yuanqi-plugin.json" to manifest("com.test.c", "源C"),
                    "modules/m.json" to jsModule,
                ),
            ),
            "not a zip at all........".toByteArray(), // 非 zip
        )
        cases.forEach { data ->
            try {
                YqpParser.parse(data)
                fail("坏包应报错")
            } catch (expected: Exception) {
                // 预期
            }
        }
    }

    @Test
    fun idTrimAndSeparatorRejected() {
        // id 首尾空白 trim 后可用
        val parsed = YqpParser.parse(
            zipOf(
                mapOf(
                    "yuanqi-plugin.json" to manifest(" com.test.a ", "源A"),
                    "modules/m.json" to jsModule.replace("\"id\":\"m\"", "\"id\":\" m \""),
                    "modules/m.js" to "function search(ctx){return []}",
                ),
            ),
        )
        assertEquals("com.test.a", parsed.plugins[0].manifest.id)
        assertEquals("m", parsed.plugins[0].modules[0].module.id)
        assertEquals(
            "com.test.a/m",
            YqpParser.toInstalledSources(parsed, "x.yqp")[0].key,
        )
        // id 带路径/键分隔符或 .. 拒绝（会串 source key 与存储键）
        listOf("a/b", "a|b", "a\\b", "..", "a..b").forEach { badId ->
            try {
                YqpParser.parse(
                    zipOf(
                        mapOf(
                            "yuanqi-plugin.json" to manifest(badId, "源A"),
                            "modules/m.json" to jsModule,
                            "modules/m.js" to "x",
                        ),
                    ),
                )
                fail("坏插件 id 应拒绝：$badId")
            } catch (expected: IllegalArgumentException) {
                // 预期
            }
        }
        // 模块路径 .. 穿越拒绝
        try {
            YqpParser.parse(
                zipOf(
                    mapOf(
                        "yuanqi-plugin.json" to
                            """{"format":"yuanqi.plugin/v1","id":"com.test.a","name":"源A","version":"1","modules":["../evil.json"]}""",
                        "evil.json" to jsModule,
                        "modules/m.js" to "x",
                    ),
                ),
            )
            fail("../ 模块路径应拒绝")
        } catch (expected: IllegalArgumentException) {
            // 预期
        }
    }

    @Test
    fun duplicateModuleAndPluginIdRejected() {
        val manifestTwoModules =
            """{"format":"yuanqi.plugin/v1","id":"com.test.a","name":"源A","version":"1","modules":["modules/m1.json","modules/m2.json"]}"""
        try {
            YqpParser.parse(
                zipOf(
                    mapOf(
                        "yuanqi-plugin.json" to manifestTwoModules,
                        "modules/m1.json" to jsModule,
                        "modules/m2.json" to jsonModule, // 同 id "m"
                        "modules/m.js" to "x",
                    ),
                ),
            )
            fail("重复模块 id 应拒绝")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("重复模块"))
        }
        try {
            YqpParser.parse(
                zipOf(
                    mapOf(
                        "a/yuanqi-plugin.json" to manifest("com.test.a", "源A"),
                        "a/modules/m.json" to jsModule,
                        "a/modules/m.js" to "x",
                        "b/yuanqi-plugin.json" to manifest("com.test.a", "源B"),
                        "b/modules/m.json" to jsonModule,
                    ),
                ),
            )
            fail("重复插件 id 应拒绝")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("重复插件"))
        }
    }

    @Test
    fun autoPaidPerModuleNotWholePack() {
        // 合包里一个模块调 vsaa、另一个免费：只标付费那个，
        // 不按整包字节把免费模块连带误标
        val parsed = YqpParser.parse(
            zipOf(
                mapOf(
                    "a/yuanqi-plugin.json" to manifest("com.test.paid", "付费源"),
                    "a/modules/m.json" to jsModule,
                    "a/modules/m.js" to "get('https://api.vsaa.cn/api/book')",
                    "b/yuanqi-plugin.json" to manifest("com.test.free", "免费源"),
                    "b/modules/m.json" to jsonModule,
                ),
            ),
        )
        val installed = YqpParser.toInstalledSources(parsed, "pack.yqp")
        val byKey = installed.associateBy { it.key }
        assertTrue(byKey.getValue("com.test.paid/m").autoPaid)
        assertTrue(byKey.getValue("com.test.paid/m").paid)
        assertFalse(byKey.getValue("com.test.free/m").autoPaid)
        assertFalse(byKey.getValue("com.test.free/m").paid)
    }
}
