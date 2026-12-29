package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.PluginFileKind
import io.github.aaa0820.audiobook.source.SourceSetting
import io.github.aaa0820.audiobook.source.decodeUserVariables
import io.github.aaa0820.audiobook.source.encodeUserVariables
import io.github.aaa0820.audiobook.source.hostOfUrl
import io.github.aaa0820.audiobook.source.isDefaultDisabledPlugin
import io.github.aaa0820.audiobook.source.isMissingUserVariableError
import io.github.aaa0820.audiobook.source.normalizePluginName
import io.github.aaa0820.audiobook.source.preservedUserVariableValues
import io.github.aaa0820.audiobook.source.parseSubscriptionJson
import io.github.aaa0820.audiobook.source.safeMusicFreeFileName
import io.github.aaa0820.audiobook.source.sniffPluginFile
import io.github.aaa0820.audiobook.source.subscriptionIdOf
import io.github.aaa0820.audiobook.source.yqpCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** MusicFree 导入纯逻辑：订阅解析 / 默认禁用 / 文件名 / 嗅探 / 设置项存取 */
class MusicFreeImportTest {

    @Test
    fun parseSubscription() {
        val plugins = parseSubscriptionJson(
            """
            {"plugins":[
              {"name":"番茄听书","url":"https://example.com/a.js","version":"2.0.2"},
              {"name":"旧版插件","url":"https://example.com/b.js","currentVersion":"1.0"},
              {"name":"没链接","version":"1.0"},
              {"url":"https://example.com/c.js"}
            ]}
            """.trimIndent(),
        )
        assertEquals(3, plugins.size)
        assertEquals("番茄听书", plugins[0].name)
        assertEquals("https://example.com/a.js", plugins[0].url)
        assertEquals("2.0.2", plugins[0].version)
        assertEquals("1.0", plugins[1].version)
        assertEquals("未命名插件", plugins[2].name)
        assertNull(plugins[2].version)
    }

    @Test
    fun parseSubscriptionTopLevelArray() {
        val plugins = parseSubscriptionJson(
            """[{"name":"甲","url":"https://example.com/a.js"}]""",
        )
        assertEquals(1, plugins.size)
        assertEquals("甲", plugins[0].name)
    }

    @Test
    fun parseSubscriptionRejectsBadInput() {
        listOf(
            "",
            "not json",
            """{"foo":[]}""",
            """{"plugins":[]}""",
            """{"plugins":[{"name":"没链接"}]}""",
        ).forEach { bad ->
            try {
                parseSubscriptionJson(bad)
                fail("应抛错：$bad")
            } catch (e: IllegalArgumentException) {
                // 中文提示，不透传英文解析错误
                assertTrue(e.message.orEmpty().any { it.code in 0x4E00..0x9FFF })
            }
        }
    }

    @Test
    fun defaultDisabledKeywords() {
        assertTrue(isDefaultDisabledPlugin("央视听书", "央视听书"))
        assertTrue(isDefaultDisabledPlugin("百家讲坛", "百家讲坛"))
        assertTrue(isDefaultDisabledPlugin("新闻联播", "新闻联播"))
        assertTrue(isDefaultDisabledPlugin("CCTV 听书", "cctv"))
        assertTrue(isDefaultDisabledPlugin("某插件", "央视新闻"))
        assertFalse(isDefaultDisabledPlugin("番茄听书", "番茄听书"))
        assertFalse(isDefaultDisabledPlugin("喜马拉雅", "喜马拉雅"))
        assertFalse(isDefaultDisabledPlugin("懒人听书", "懒人听书"))
    }

    @Test
    fun safeFileName() {
        // 中文 platform 原样保留
        assertEquals("番茄听书", safeMusicFreeFileName("番茄听书"))
        assertEquals("MyPlugin", safeMusicFreeFileName("MyPlugin"))
        // 路径分隔符等危险字符换掉，且加哈希防撞名
        val slash = safeMusicFreeFileName("a/b")
        assertFalse(slash.contains('/'))
        assertNotEquals(slash, safeMusicFreeFileName("a_b"))
        assertFalse(safeMusicFreeFileName("..\\evil").contains('\\'))
        assertFalse(safeMusicFreeFileName("../../etc").contains('/'))
        // 空/纯符号有兜底名
        assertTrue(safeMusicFreeFileName("").isNotEmpty())
        assertTrue(safeMusicFreeFileName("...").isNotEmpty())
        // 过长截断（60 + 哈希后缀）
        assertTrue(safeMusicFreeFileName("长".repeat(100)).length <= 69)
        // 确定性：同一 platform 每次同名（覆盖更新落同一文件）
        assertEquals(safeMusicFreeFileName("a/b"), safeMusicFreeFileName("a/b"))
    }

    @Test
    fun sniffFileKind() {
        val zipHead = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        assertEquals(PluginFileKind.Yqp, sniffPluginFile("a.yqp", zipHead))
        // 内容是 zip 时扩展名写错也按 yqp
        assertEquals(PluginFileKind.Yqp, sniffPluginFile("a.bin", zipHead))
        assertEquals(
            PluginFileKind.MusicFreeJs,
            sniffPluginFile("plugin.js", "module.exports = {}".toByteArray()),
        )
        assertEquals(
            PluginFileKind.SubscriptionJson,
            sniffPluginFile("sub.json", """{"plugins":[]}""".toByteArray()),
        )
        // 无扩展名靠内容嗅探
        assertEquals(
            PluginFileKind.SubscriptionJson,
            sniffPluginFile(null, """{"plugins":[{"url":"x"}]}""".toByteArray()),
        )
        assertEquals(
            PluginFileKind.MusicFreeJs,
            sniffPluginFile("download", "exports.platform = 'x'".toByteArray()),
        )
        assertEquals(
            PluginFileKind.Unknown,
            sniffPluginFile("a.txt", "hello".toByteArray()),
        )
    }

    @Test
    fun yqpCapabilityLabels() {
        assertEquals(
            listOf("发现", "搜索", "详情", "播放"),
            yqpCapabilities(hasCategories = true),
        )
        assertEquals(
            listOf("搜索", "详情", "播放"),
            yqpCapabilities(hasCategories = false),
        )
    }

    @Test
    fun hostOnlyAndSubscriptionId() {
        // 只显示域名，不带路径/参数
        assertEquals(
            "example.com",
            hostOfUrl("https://example.com/path/sub.json?x=1"),
        )
        assertEquals("未知域名", hostOfUrl("不是链接"))
        // id 是哈希：确定性、不同链接不同 id、不含链接原文
        val url = "https://example.com/sub.json?x=1"
        assertEquals(subscriptionIdOf(url), subscriptionIdOf(url))
        assertNotEquals(subscriptionIdOf(url), subscriptionIdOf("$url&y=2"))
        assertFalse(subscriptionIdOf(url).contains("example"))
    }

    @Test
    fun userVariablesRoundTrip() {
        val settings = listOf(
            SourceSetting(
                key = "token", title = "令牌", type = "password",
                secret = true, placeholder = "粘贴令牌",
            ),
            SourceSetting(
                key = "quality", title = "音质", type = "select",
                options = listOf("high" to "高", "low" to "省流量"),
                defaultValue = "high",
            ),
            SourceSetting(key = "note", title = "备注", type = "text"),
        )
        val restored = decodeUserVariables(encodeUserVariables(settings))
        assertEquals(settings, restored)
        assertEquals(emptyList<SourceSetting>(), decodeUserVariables("[]"))
        assertEquals(emptyList<SourceSetting>(), decodeUserVariables("坏数据"))
        assertEquals(emptyList<SourceSetting>(), decodeUserVariables(""))
    }

    @Test
    fun pluginUpdatePreservesUserVariables() {
        val old = listOf(SourceSetting(key = "key", title = "API Key", type = "text", secret = true))
        val new = listOf(SourceSetting(key = "key", title = "API Key", type = "text", secret = true))
        // 同 platform 更新：已填值保留（补写到新声明下）
        assertEquals(
            mapOf("key" to "filled"),
            preservedUserVariableValues(old, mapOf("key" to "filled"), new, emptyMap()),
        )
        // 密钥变量改名：禁止仅凭通用标题/唯一密钥启发式迁移（跨插件
        // 找回时旧值可能来自同名异插件，搬错等于把密钥交出去），
        // 同 key 之外不迁，用户重填一次
        val renamed = listOf(SourceSetting(key = "apiKey", title = "API Key", type = "text", secret = true))
        assertEquals(
            emptyMap<String, String>(),
            preservedUserVariableValues(old, mapOf("key" to "filled"), renamed, emptyMap()),
        )
        // 非密钥变量改名仍可按同标题迁移
        val oldNote = listOf(SourceSetting(key = "note", title = "备注", type = "text"))
        val newNote = listOf(SourceSetting(key = "remark", title = "备注", type = "text"))
        assertEquals(
            mapOf("remark" to "hi"),
            preservedUserVariableValues(oldNote, mapOf("note" to "hi"), newNote, emptyMap()),
        )
        // 旧声明是密钥、新声明伪装成普通变量同标题：也不往外搬
        val disguised = listOf(SourceSetting(key = "remark", title = "API Key", type = "text"))
        assertEquals(
            emptyMap<String, String>(),
            preservedUserVariableValues(old, mapOf("key" to "filled"), disguised, emptyMap()),
        )
        // 旧版内置默认值（昨天不用输）、新版去掉默认：迁移旧默认值
        val oldDefault = listOf(
            SourceSetting(key = "key", title = "API Key", type = "text", secret = true, defaultValue = "builtin"),
        )
        assertEquals(
            mapOf("key" to "builtin"),
            preservedUserVariableValues(oldDefault, emptyMap(), new, emptyMap()),
        )
        // 已填的新值永不被旧值覆盖
        assertEquals(
            emptyMap<String, String>(),
            preservedUserVariableValues(old, mapOf("key" to "old"), new, mapOf("key" to "new")),
        )
        // platform 改名同名兜底归一
        assertEquals(normalizePluginName("懒人听书"), normalizePluginName("卍-懒人听书"))
        assertTrue(isMissingUserVariableError("请在插件设置-用户变量中填写 API Key (key)"))
        assertFalse(isMissingUserVariableError("网络不通"))
    }

    @Test
    fun pluginUpdateWiringPreservesVariables() {
        val vm = java.io.File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("preservedUserVariableValues("))
        assertTrue(vm.contains("recoverLostUserVariables(restored)"))
        assertTrue(vm.contains("normalizePluginName(entity.name)"))
    }
}
