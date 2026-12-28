package io.github.aaa0820.audiobook.source

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * .yqp 插件包导入解析（真代码，第一阶段交付并有单元测试）。
 *
 * .yqp 本质是 zip，两种布局都支持：
 *  1. 单插件包：根目录直接有 yuanqi-plugin.json + modules/
 *  2. 多插件包：每个子目录是一个插件（官方包即此布局，一包 11 源）
 *
 * 只读文本条目（json/js）做校验，脚本只查存在与大小上限，不在这里执行——
 * 执行在第二阶段的 QuickJS 沙箱里（见 SourceEngine）。
 */
object YqpParser {
    private const val MAX_SCRIPT_BYTES = 512L * 1024 // 元气格式上限：脚本最大 512KB
    private const val MAX_ENTRIES = 512
    private const val MAX_PLUGINS = 32
    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024

    // 解压总量上限：防 zip 炸弹（小包解出数 GB 撑爆内存）。合法包脚本
    // 单个 ≤512KB、文本 ≤2MB，64MB 对多源合包仍很宽裕。
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    fun parse(bytes: ByteArray): ParsedYqp {
        val texts = LinkedHashMap<String, String>()
        val sizes = LinkedHashMap<String, Long>()
        var entryCount = 0
        var totalBytes = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entryCount++
                    if (entryCount > MAX_ENTRIES) throw IllegalArgumentException("插件包条目过多，疑似异常包")
                    val isText = entry.name.endsWith(".json") || entry.name.endsWith(".js")
                    // 文本条目最多留 MAX_TEXT_BYTES 进内存；非文本只计数丢弃，
                    // 单条目再大也不全量读入（旧实现 readBytes 无上限）
                    val (data, size) = readEntryBounded(
                        zip,
                        storeLimit = if (isText) MAX_TEXT_BYTES else 0,
                        budgetLeft = MAX_TOTAL_BYTES - totalBytes,
                    )
                    totalBytes += size
                    sizes[entry.name] = size
                    if (isText && data != null && size <= MAX_TEXT_BYTES) {
                        texts[entry.name] = data.toString(Charsets.UTF_8)
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (entryCount == 0) throw IllegalArgumentException("不是有效的 .yqp（zip）文件")

        val manifestPaths = texts.keys.filter {
            it == "yuanqi-plugin.json" || it.endsWith("/yuanqi-plugin.json")
        }
        if (manifestPaths.isEmpty()) throw IllegalArgumentException("包里没有 yuanqi-plugin.json，不是元气插件包")
        if (manifestPaths.size > MAX_PLUGINS) throw IllegalArgumentException("多插件包最多 32 个插件")

        val plugins = manifestPaths.map { manifestPath ->
            val root = manifestPath.removeSuffix("yuanqi-plugin.json")
            val manifest = parseManifest(texts.getValue(manifestPath), manifestPath)
            val modules = manifest.modules.map { moduleRel ->
                val modulePath = root + moduleRel.removePrefix("./")
                val moduleText = texts[modulePath]
                    ?: throw IllegalArgumentException("清单引用的模块不存在：$modulePath")
                val module = parseModule(moduleText, modulePath)
                var scriptPath: String? = null
                var scriptSize: Long? = null
                if (module.isJavascript) {
                    val script = module.script
                        ?: throw IllegalArgumentException("$modulePath 是 JS 模块但缺 script")
                    // script 路径两种写法：相对插件根（modules/x.js）或相对模块目录（x.js）
                    val moduleDir = modulePath.substringBeforeLast('/', "")
                        .let { if (it.isEmpty()) "" else "$it/" }
                    val candidates = listOf(root + script.removePrefix("./"), moduleDir + script)
                    scriptPath = candidates.firstOrNull { sizes.containsKey(it) }
                        ?: throw IllegalArgumentException("JS 模块脚本不存在：$script")
                    scriptSize = sizes[scriptPath]
                    if ((scriptSize ?: 0) > MAX_SCRIPT_BYTES) {
                        throw IllegalArgumentException("脚本超过 512KB 上限：$scriptPath")
                    }
                }
                ParsedModule(modulePath, module, scriptPath, scriptSize)
            }
            ParsedPlugin(root, manifest, modules)
        }
        return ParsedYqp(plugins, entryCount)
    }

    /**
     * 流式读一个 zip 条目：最多保留 [storeLimit] 字节，超出部分只计数；
     * 条目解压量超过剩余预算 [budgetLeft] 立即抛错（zip 炸弹拦截，
     * 不等全量解压完）。返回 (保留字节或 null, 条目实际大小)。
     */
    private fun readEntryBounded(
        zip: ZipInputStream,
        storeLimit: Int,
        budgetLeft: Long,
    ): Pair<ByteArray?, Long> {
        val buffer = ByteArray(16 * 1024)
        val kept = if (storeLimit > 0) java.io.ByteArrayOutputStream() else null
        var size = 0L
        while (true) {
            val read = zip.read(buffer)
            if (read < 0) break
            size += read
            if (size > budgetLeft) {
                throw IllegalArgumentException("插件包解压后过大，疑似异常包")
            }
            if (kept != null && kept.size() < storeLimit) {
                kept.write(buffer, 0, minOf(read, storeLimit - kept.size()))
            }
        }
        return (if (size <= storeLimit) kept?.toByteArray() else null) to size
    }

    fun toInstalledSources(parsed: ParsedYqp, packagePath: String): List<InstalledSource> =
        parsed.plugins.flatMap { plugin ->
            plugin.modules.map { parsedModule ->
                InstalledSource(
                    key = "${plugin.manifest.id}/${parsedModule.module.id}",
                    pluginId = plugin.manifest.id,
                    moduleId = parsedModule.module.id,
                    name = parsedModule.module.name,
                    version = plugin.manifest.version,
                    author = plugin.manifest.author,
                    isJavascript = parsedModule.module.isJavascript,
                    enabled = plugin.manifest.enabledByDefault,
                    packagePath = packagePath,
                    scriptPath = parsedModule.scriptPath,
                    manifest = plugin.manifest,
                    module = parsedModule.module,
                )
            }
        }

    private fun parseManifest(text: String, path: String): YqpManifest {
        val o = JSONObject(text)
        if (o.optString("format") != "yuanqi.plugin/v1") {
            throw IllegalArgumentException("$path format 不是 yuanqi.plugin/v1")
        }
        val id = o.optString("id")
        val name = o.optString("name")
        val version = o.optString("version")
        if (id.isEmpty() || name.isEmpty() || version.isEmpty()) {
            throw IllegalArgumentException("$path 缺 id/name/version")
        }
        val modulesArr = o.optJSONArray("modules")
        if (modulesArr == null || modulesArr.length() == 0) {
            throw IllegalArgumentException("$path modules 至少要有一个")
        }
        val meta = manifestMeta(o)
        return YqpManifest(
            id = id,
            name = name,
            version = version,
            versionCode = if (o.has("versionCode")) o.optInt("versionCode") else null,
            author = o.optString("author").ifEmpty { null },
            description = o.optString("description").ifEmpty { null },
            homepage = o.optString("homepage").ifEmpty { null },
            testKeyword = o.optString("testKeyword").ifEmpty { null },
            enabledByDefault = o.optBoolean("enabledByDefault", true),
            updateManifestUrl = o.optString("updateManifestUrl").ifEmpty { null },
            modules = (0 until modulesArr.length()).map { modulesArr.optString(it) },
            rawJson = text,
            type = meta.type,
            downloadAllowed = meta.downloadAllowed,
            prefetchAllowed = meta.prefetchAllowed,
        )
    }

    /** 清单 type + capabilities（元气约定：download/prefetch 未配置默认 true，互相独立） */
    data class ManifestMeta(
        val type: String = "book",
        val downloadAllowed: Boolean = true,
        val prefetchAllowed: Boolean = true,
    )

    fun manifestMeta(o: JSONObject): ManifestMeta {
        val caps = o.optJSONObject("capabilities")
        return ManifestMeta(
            type = if (o.optString("type").trim().equals("radio", ignoreCase = true)) {
                "radio"
            } else {
                "book"
            },
            downloadAllowed = caps?.optBoolean("download", true) ?: true,
            prefetchAllowed = caps?.optBoolean("prefetch", true) ?: true,
        )
    }

    /** 占位源恢复用：从落盘的清单原文里找回 type/capabilities，包文件丢了也不丢约束 */
    fun manifestMetaFromJson(rawJson: String): ManifestMeta = runCatching {
        manifestMeta(JSONObject(rawJson))
    }.getOrDefault(ManifestMeta())

    private fun parseModule(text: String, path: String): YqpModule {
        val o = JSONObject(text)
        if (o.optString("format") != "yuanqi.module/v1") {
            throw IllegalArgumentException("$path format 不是 yuanqi.module/v1")
        }
        val id = o.optString("id")
        val name = o.optString("name")
        if (id.isEmpty() || name.isEmpty()) throw IllegalArgumentException("$path 缺 id/name")
        val isJs = o.optString("runtime") == "javascript"
        if (isJs && o.optString("script").isEmpty()) {
            throw IllegalArgumentException("$path 是 JS 模块但缺 script")
        }
        if (!isJs && (!o.has("search") || !o.has("details") || !o.has("audio"))) {
            throw IllegalArgumentException("$path 声明式模块缺 search/details/audio")
        }
        val headers = mutableMapOf<String, String>()
        o.optJSONObject("headers")?.let { h ->
            h.keys().forEach { k -> headers[k] = h.optString(k) }
        }
        val categories = mutableListOf<DiscoverCategory>()
        o.optJSONObject("discover")?.optJSONArray("categories")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                categories += DiscoverCategory(c.optString("id"), c.optString("name"))
            }
        }
        val allowedHosts = mutableListOf<String>()
        o.optJSONArray("allowedHttpHosts")?.let { arr ->
            for (i in 0 until arr.length()) allowedHosts += arr.optString(i)
        }
        return YqpModule(
            id = id,
            name = name,
            baseUrl = o.optString("baseUrl").ifEmpty { null },
            headers = headers,
            isJavascript = isJs,
            script = o.optString("script").ifEmpty { null },
            scriptTimeoutMs = o.optInt("scriptTimeoutMs", 3000).coerceIn(500, 10_000),
            categories = categories,
            loginUrl = o.optJSONObject("login")?.optString("url")?.ifEmpty { null },
            allowedHttpHosts = allowedHosts,
            rawJson = text,
            login = parseLogin(o),
            extensions = parseExtensions(o),
        )
    }

    private fun parseLogin(o: JSONObject): LoginDecl? {
        val login = o.optJSONObject("login") ?: return null
        val url = login.optString("url").ifEmpty { return null }
        val domains = mutableListOf<String>()
        login.optJSONArray("cookieDomains")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).ifEmpty { null }?.let { domains += it }
        }
        return LoginDecl(
            url = url,
            alternateUrl = login.optString("alternateUrl").ifEmpty { null },
            cookieDomains = domains,
            checkUrl = login.optString("checkUrl").ifEmpty { null },
            checkJsonPath = login.optString("checkJsonPath").ifEmpty { null },
            checkJsonValue = login.optString("checkJsonValue").ifEmpty { null },
            nicknameJsonPath = login.optString("nicknameJsonPath").ifEmpty { null },
            required = login.optBoolean("required", false),
            description = login.optString("description").ifEmpty { null },
        )
    }

    /** x-rumi 扩展解析：未知字段忽略，version 高于支持时取能识别的子集 */
    private fun parseExtensions(o: JSONObject): RumiExtensions? {
        val x = o.optJSONObject("x-rumi") ?: return null
        val sections = mutableListOf<HomeSection>()
        x.optJSONObject("home")?.optJSONArray("sections")?.let { arr ->
            for (i in 0 until arr.length()) {
                val sec = arr.optJSONObject(i) ?: continue
                val id = sec.optString("id")
                val title = sec.optString("title")
                if (id.isEmpty() || title.isEmpty()) continue
                val style = sec.optString("style", "grid")
                val tabs = mutableListOf<SectionTab>()
                sec.optJSONArray("tabs")?.let { tabArr ->
                    for (j in 0 until tabArr.length()) {
                        val t = tabArr.optJSONObject(j) ?: continue
                        val cid = t.optString("categoryId")
                        if (cid.isNotEmpty()) {
                            tabs += SectionTab(t.optString("title").ifEmpty { cid }, cid)
                        }
                    }
                }
                val defaultLimit = when (style) { "list" -> 5; "rank", "carousel" -> 10; else -> 9 }
                var moreCategoryId: String? = null
                var moreTitle: String? = null
                var moreFollowsTab = false
                when (val more = sec.opt("more")) {
                    is Boolean -> if (more) {
                        moreFollowsTab = tabs.isNotEmpty()
                        moreCategoryId = sec.optString("categoryId").ifEmpty { null }
                    }
                    is JSONObject -> {
                        moreCategoryId = more.optString("categoryId").ifEmpty { null }
                        moreTitle = more.optString("title").ifEmpty { null }
                    }
                }
                sections += HomeSection(
                    id = id,
                    title = title,
                    style = style,
                    categoryId = sec.optString("categoryId").ifEmpty { null },
                    tabs = tabs,
                    limit = sec.optInt("limit", defaultLimit).coerceIn(1, 60),
                    moreCategoryId = moreCategoryId,
                    moreTitle = moreTitle,
                    moreFollowsTab = moreFollowsTab,
                )
            }
        }
        val sort = x.optJSONObject("sort")
        val sortCategories = mutableMapOf<String, String>()
        sort?.optJSONObject("categories")?.let { cats ->
            cats.keys().forEach { k -> sortCategories[k] = cats.optString(k) }
        }
        val loginX = x.optJSONObject("login")
        val applyTo = mutableListOf<String>()
        loginX?.optJSONArray("applyTo")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).ifEmpty { null }?.let { applyTo += it }
        }
        val settings = mutableListOf<SourceSetting>()
        x.optJSONArray("settings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val key = item.optString("key")
                if (key.isEmpty()) continue
                val options = mutableListOf<Pair<String, String>>()
                item.optJSONArray("options")?.let { optArr ->
                    for (j in 0 until optArr.length()) {
                        val opt = optArr.optJSONObject(j) ?: continue
                        val value = opt.optString("value")
                        if (value.isNotEmpty()) {
                            options += value to opt.optString("title").ifEmpty { value }
                        }
                    }
                }
                settings += SourceSetting(
                    key = key,
                    title = item.optString("title").ifEmpty { key },
                    type = item.optString("type", "text"),
                    options = options,
                    defaultValue = if (item.has("default")) {
                        item.opt("default")?.takeIf { it != JSONObject.NULL }?.toString()
                    } else {
                        null
                    },
                    secret = item.optBoolean("secret", false),
                    placeholder = item.optString("placeholder").ifEmpty { null },
                    description = item.optString("description").ifEmpty { null },
                )
            }
        }
        return RumiExtensions(
            version = x.optInt("version", 1),
            sections = sections,
            sortDefault = sort?.optString("default")?.ifEmpty { null },
            sortCategories = sortCategories,
            loginPersist = loginX?.optBoolean("persist", true) ?: true,
            loginApplyTo = applyTo.ifEmpty { listOf("source") },
            settings = settings,
        )
    }
}
