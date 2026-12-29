package io.github.aaa0820.audiobook.source

import io.github.aaa0820.audiobook.data.PointsSaver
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
                    validateEntryPath(entry.name)
                    // 重复条目名后行静默覆盖前行（清单/脚本被换掉也看不出来），拒绝
                    if (sizes.containsKey(entry.name)) {
                        throw IllegalArgumentException("插件包有重复条目：${entry.name}")
                    }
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
                val modulePath = root + validateRelativePath(moduleRel, manifestPath)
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
                    val cleanScript = validateRelativePath(script, modulePath)
                    val candidates = listOf(root + cleanScript, moduleDir + cleanScript)
                    scriptPath = candidates.firstOrNull { sizes.containsKey(it) }
                        ?: throw IllegalArgumentException("JS 模块脚本不存在：$script")
                    scriptSize = sizes[scriptPath]
                    if ((scriptSize ?: 0) > MAX_SCRIPT_BYTES) {
                        throw IllegalArgumentException("脚本超过 512KB 上限：$scriptPath")
                    }
                }
                // 付费按模块自身内容判定：JS 看脚本原文，声明式看模块 JSON
                // （baseUrl/allowedHttpHosts 里带 vsaa 域名同样算调用）
                val autoPaid = PointsSaver.detectPaidPlugin(
                    if (module.isJavascript) {
                        scriptPath?.let { texts[it] } ?: module.rawJson
                    } else {
                        module.rawJson
                    },
                )
                ParsedModule(modulePath, module, scriptPath, autoPaid)
            }
            // 重复模块 id 会撞 source key（pluginId/moduleId）互相覆盖，拒绝整包
            val dupModule = modules.groupBy { it.module.id }
                .entries.firstOrNull { it.value.size > 1 }
            if (dupModule != null) {
                throw IllegalArgumentException(
                    "插件 ${manifest.id} 有重复模块 id：${dupModule.key}",
                )
            }
            ParsedPlugin(root, manifest, modules)
        }
        val dupPlugin = plugins.groupBy { it.manifest.id }
            .entries.firstOrNull { it.value.size > 1 }
        if (dupPlugin != null) {
            throw IllegalArgumentException("多插件包有重复插件 id：${dupPlugin.key}")
        }
        return ParsedYqp(plugins)
    }

    /**
     * id 校验（插件/模块）：trim 后非空，拒绝路径/键分隔符与控制字符、
     * "."/".." 段。id 会拼进 source key（pluginId/moduleId）与
     * SourceData 的 set|sourceKey|key 键，带分隔符会串键/串目录。
     */
    private fun validateId(raw: String, path: String, what: String): String {
        val id = raw.trim()
        if (id.isEmpty() || id == "." || id == ".." || id.contains("..") ||
            id.any { it == '/' || it == '\\' || it == '|' || it.isISOControl() }
        ) {
            throw IllegalArgumentException("$path $what 不合法：$raw")
        }
        return id
    }

    /** 包内相对路径校验：拒绝绝对路径、反斜杠、.. 穿越段；去掉前导 ./ */
    private fun validateRelativePath(raw: String, ownerPath: String): String {
        val path = raw.trim().removePrefix("./")
        if (path.isEmpty() || path.startsWith("/") || path.contains('\\') ||
            path.split('/').any { it == ".." || it.isEmpty() }
        ) {
            throw IllegalArgumentException("$ownerPath 引用了不合法路径：$raw")
        }
        return path
    }

    /** zip 条目路径校验：拒绝绝对路径与 .. 穿越段（条目只进内存表也不放行） */
    private fun validateEntryPath(name: String) {
        if (name.startsWith("/") || name.contains('\\') ||
            name.split('/').any { it == ".." }
        ) {
            throw IllegalArgumentException("插件包条目路径不合法：$name")
        }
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
                    paid = parsedModule.autoPaid,
                    autoPaid = parsedModule.autoPaid,
                )
            }
        }

    private fun parseManifest(text: String, path: String): YqpManifest {
        val o = JSONObject(text)
        if (o.optString("format") != "yuanqi.plugin/v1") {
            throw IllegalArgumentException("$path format 不是 yuanqi.plugin/v1")
        }
        val id = validateId(o.optString("id"), path, "插件 id")
        val name = o.optString("name").trim()
        val version = o.optString("version").trim()
        if (name.isEmpty() || version.isEmpty()) {
            throw IllegalArgumentException("$path 缺 id/name/version")
        }
        val modulesArr = o.optJSONArray("modules")
        if (modulesArr == null || modulesArr.length() == 0) {
            throw IllegalArgumentException("$path modules 至少要有一个")
        }
        // 同一模块路径重复列出只装一次（重复 id 的不同文件在 parse 处拒绝）
        val modulePaths = (0 until modulesArr.length())
            .map { modulesArr.optString(it).trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (modulePaths.isEmpty()) {
            throw IllegalArgumentException("$path modules 至少要有一个")
        }
        val meta = manifestMeta(o)
        return YqpManifest(
            id = id,
            name = name,
            version = version,
            author = o.optString("author").ifEmpty { null },
            description = o.optString("description").ifEmpty { null },
            enabledByDefault = o.optBoolean("enabledByDefault", true),
            updateManifestUrl = o.optString("updateManifestUrl").ifEmpty { null },
            modules = modulePaths,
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
        val id = validateId(o.optString("id"), path, "模块 id")
        val name = o.optString("name").trim()
        if (name.isEmpty()) throw IllegalArgumentException("$path 缺 id/name")
        val isJs = o.optString("runtime").trim() == "javascript"
        if (isJs && o.optString("script").trim().isEmpty()) {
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
                val cid = c.optString("id").trim()
                if (cid.isEmpty() || categories.any { it.id == cid }) continue
                categories += DiscoverCategory(cid, c.optString("name").trim())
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
            script = o.optString("script").trim().ifEmpty { null },
            categories = categories,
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
            description = login.optString("description").ifEmpty { null },
        )
    }

    /** x-rumi 扩展解析：只取 login.applyTo/settings，未知字段（含 home/sort）忽略 */
    private fun parseExtensions(o: JSONObject): RumiExtensions? {
        val x = o.optJSONObject("x-rumi") ?: return null
        val loginX = x.optJSONObject("login")
        val applyTo = mutableListOf<String>()
        loginX?.optJSONArray("applyTo")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).ifEmpty { null }?.let { applyTo += it }
        }
        val settings = mutableListOf<SourceSetting>()
        x.optJSONArray("settings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val key = item.optString("key").trim()
                if (key.isEmpty() || settings.any { it.key == key }) continue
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
            loginApplyTo = applyTo.ifEmpty { listOf("source") },
            settings = settings,
        )
    }
}
