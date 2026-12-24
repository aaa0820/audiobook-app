package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.YqpParser
import org.junit.Assert.assertEquals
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
}
