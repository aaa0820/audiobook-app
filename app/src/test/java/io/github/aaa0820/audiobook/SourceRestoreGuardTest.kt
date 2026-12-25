package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.SourceSetting
import io.github.aaa0820.audiobook.source.assignSourcesThenRecover
import io.github.aaa0820.audiobook.source.normalizePluginName
import io.github.aaa0820.audiobook.source.preservedUserVariableValues
import io.github.aaa0820.audiobook.source.restoreEachSafely
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * v1.0.78 真机启动闪退防再犯：
 * normalizePluginName 用了桌面 JVM 的 Unicode 字符类内联标志，
 * Android ICU 正则不支持、编译即抛，桌面单测却全绿；
 * 且找回用户变量在源列表赋值之前无兜底，异常杀进程+源列表为空。
 */
class SourceRestoreGuardTest {

    /** 静态守卫：全仓主源码禁止 Android 不支持的正则标志/写法 */
    @Test
    fun noAndroidUnsupportedRegexFlags() {
        val root = File("src/main/java")
        assertTrue("找不到主源码目录: ${root.absolutePath}", root.isDirectory)
        // 内联标志组里出现 U（Unicode 字符类）或 d（Unix 行）即 Android 编译抛错；
        // (?: (?= (?! (?<= (?<! 等 ICU 支持的写法不在此列
        val badInlineFlag = Regex("""\(\?[a-zA-Z-]*[Ud][a-zA-Z-]*[:)]""")
        val banned = listOf(
            "UNICODE_CHARACTER_CLASS",
            "RegexOption.CANON_EQ",
            "Pattern.CANON_EQ",
        )
        val offenders = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                val code = line.substringBefore("//")
                if (badInlineFlag.containsMatchIn(code) ||
                    banned.any { code.contains(it) }
                ) {
                    offenders += "${file.path}:${index + 1}: ${line.trim()}"
                }
            }
        }
        if (offenders.isNotEmpty()) {
            fail("Android 不支持的正则写法（真机编译即崩）:\n" + offenders.joinToString("\n"))
        }
    }

    @Test
    fun normalizePluginNameStripsPrefixes() {
        assertEquals("懒人听书", normalizePluginName("卍-懒人听书"))
        assertEquals("懒人听书", normalizePluginName("卐 懒人听书"))
        assertEquals("懒人听书", normalizePluginName("★【懒人听书"))
        assertEquals("番茄听书", normalizePluginName("  卍卐--番茄·听书  "))
        assertEquals("懒人听书", normalizePluginName("  懒人 听书 "))
        assertEquals("musicfree", normalizePluginName("Music-Free"))
        assertEquals(normalizePluginName("懒人听书"), normalizePluginName("卍-懒人听书"))
        assertEquals("", normalizePluginName("卍-·| "))
    }

    /**
     * 升级路径：已装带用户变量的 MusicFree 插件且 key 未填，
     * 启动恢复时找回逻辑即使抛错，源列表也已先赋值、不崩；
     * 找回正常时旧 key 按同名（卍前缀归一）迁回。
     */
    @Test
    fun upgradeRestoreWithUnfilledVariableDoesNotCrash() {
        data class FakeEntity(val key: String, val name: String, val broken: Boolean = false)

        val entities = listOf(
            FakeEntity("musicfree/卍-懒人听书", "卍-懒人听书"),
            FakeEntity("musicfree/坏源", "坏源", broken = true),
            FakeEntity("yqp/甲", "甲"),
        )
        // 单源恢复失败只退占位，全部源都在
        val restored = restoreEachSafely(
            entities,
            restore = { e ->
                if (e.broken) throw IllegalArgumentException("模拟单源恢复异常")
                e.name
            },
            placeholder = { e -> "占位:${e.name}" },
        )
        assertEquals(listOf("卍-懒人听书", "占位:坏源", "甲"), restored)

        // 找回抛错（v1.0.78 原样）：赋值已先发生，异常被吞，不杀进程
        val assigned = mutableListOf<String>()
        val order = mutableListOf<String>()
        assignSourcesThenRecover(
            restored,
            assign = { list -> order += "assign"; assigned += list },
            recover = { order += "recover"; throw IllegalArgumentException("模拟找回异常") },
        )
        assertEquals(listOf("assign", "recover"), order)
        assertEquals(restored, assigned)

        // 找回正常：key 未填的插件从同名旧行（无卍前缀）迁回旧值
        val declared = listOf(
            SourceSetting(key = "key", title = "API Key", type = "text", secret = true),
        )
        assertEquals(
            normalizePluginName("懒人听书"),
            normalizePluginName("卍-懒人听书"),
        )
        val migrated = preservedUserVariableValues(
            oldDeclared = declared,
            oldStored = mapOf("key" to "filled"),
            newDeclared = declared,
            newStored = emptyMap(),
        )
        assertEquals(mapOf("key" to "filled"), migrated)
    }

    /** 接线守卫：赋值在找回之前、sourcesLoaded 门控首页空状态 */
    @Test
    fun restoreWiringAssignsBeforeRecoverAndGatesEmptyState() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("restoreEachSafely(entities, ::restoreSource, ::placeholderSource)"))
        assertTrue(vm.contains("assignSourcesThenRecover("))
        assertTrue(vm.contains("var sourcesLoaded by mutableStateOf(false)"))
        val assignAt = vm.indexOf("sourcesLoaded = true")
        val recoverAt = vm.indexOf("recoverLostUserVariables(restored)")
        assertTrue("sourcesLoaded 赋值应在找回之前", assignAt in 0 until recoverAt)

        val home = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/HomeShelf.kt",
        ).readText()
        val loadingAt = home.indexOf("if (!vm.sourcesLoaded)")
        val emptyAt = home.indexOf("\"还没添加源\"")
        assertTrue("首页应先判 sourcesLoaded 再显空状态", loadingAt in 0 until emptyAt)
        assertTrue(home.contains("正在恢复已安装的源…"))
    }
}
