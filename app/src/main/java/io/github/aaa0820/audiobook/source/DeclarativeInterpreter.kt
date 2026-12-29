package io.github.aaa0820.audiobook.source

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.PaidCallCounter
import org.json.JSONArray
import org.json.JSONObject

/**
 * 声明式 JSON 模块解释器（官方 5/11：哔哩哔哩/番茄畅听/念音网/有听网/听书网）。
 *
 * 形态（2026-12-24 实测官方包）：
 *  - search/details = {request, json|html}；discover = {categories[{id,name,request}], json|html}
 *  - audio = {steps?[{...request, extract{json|meta|html}}], url, headers, rewrite?[{from,to}]}
 *  - request = {url, method, query, headers, form, jsonBody}，字符串里可写模板变量
 *    ${keyword} ${page} ${categoryId} ${bookUrl} ${chapterUrl} ${baseUrl}
 *    ${vars.x} ${urlencode(keyword)}
 *  - json 映射：items 点路径（含数字下标）+ 字段路径 + urlAsIs 布尔；
 *    details 的 chapters{items,title,titleFallback,url,urlAsIs,duration,order}
 *  - html 映射：items 选择器 + 字段选择器字符串或
 *    {selector,attribute,absoluteUrl,stripPrefix,regex}（选择器引擎见 HtmlEngine）
 *
 * 本对象方法都是同步阻塞（走 SyncHttpBridge），调用方放专用线程 + 超时。
 * 映射/模板/提取等纯函数单独暴露给单测。
 */
object DeclarativeInterpreter {

    /* ---------------- 入口（阻塞，调用方管线程与超时） ---------------- */

    fun search(source: InstalledSource, keyword: String, page: Int): List<Book> {
        val module = moduleJson(source)
        val section = module.optJSONObject("search")
            ?: throw IllegalStateException("源「${source.name}」不支持搜索")
        val request = section.optJSONObject("request")
            ?: throw IllegalStateException("源「${source.name}」搜索配置不完整")
        val vars = baseVars(source, keyword = keyword, page = page)
        val response = executeRequest(source, request, vars)
        return mapSectionBooks(source, section, response)
    }

    fun discover(source: InstalledSource, categoryId: String, page: Int): List<Book> {
        val module = moduleJson(source)
        val section = module.optJSONObject("discover")
            ?: throw IllegalStateException("源「${source.name}」不支持发现")
        val categories = section.optJSONArray("categories") ?: JSONArray()
        var category: JSONObject? = null
        for (i in 0 until categories.length()) {
            val candidate = categories.optJSONObject(i) ?: continue
            if (candidate.optString("id") == categoryId) {
                category = candidate
                break
            }
        }
        val found = category
            ?: throw IllegalStateException("源「${source.name}」没有分类「$categoryId」")
        val request = found.optJSONObject("request")
            ?: throw IllegalStateException("源「${source.name}」分类「$categoryId」配置不完整")
        val vars = baseVars(source, page = page, categoryId = categoryId)
        val response = executeRequest(source, request, vars)
        // 映射优先分类自带，其次 discover 段共用
        val mappingSection = if (found.has("json") || found.has("html")) found else section
        return mapSectionBooks(source, mappingSection, response)
    }

    fun details(
        source: InstalledSource, book: Book,
        onPartial: ((BookDetail) -> Unit)? = null,
    ): BookDetail {
        val module = moduleJson(source)
        val section = module.optJSONObject("details")
            ?: throw IllegalStateException("源「${source.name}」不支持详情")
        val request = section.optJSONObject("request")
            ?: throw IllegalStateException("源「${source.name}」详情配置不完整")
        val vars = baseVars(source, bookUrl = book.bookUrl)
        val response = executeRequest(source, request, vars)
        val resolveBase = response.finalUrl.ifEmpty { source.module.baseUrl }
        section.optJSONObject("json")?.let { mapping ->
            return mapJsonDetail(source.key, source.name, resolveBase, book, mapping, response.body, onPartial)
        }
        section.optJSONObject("html")?.let { mapping ->
            return mapHtmlDetail(source.key, source.name, resolveBase, book, mapping, response.body, onPartial)
        }
        throw IllegalStateException("源「${source.name}」详情数据格式不对")
    }

    fun resolveAudio(
        source: InstalledSource,
        book: Book,
        chapter: Chapter,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): AudioSource {
        val module = moduleJson(source)
        val audio = module.optJSONObject("audio")
            ?: throw IllegalStateException("源「${source.name}」不支持播放")
        val vars = baseVars(source, bookUrl = book.bookUrl, chapterUrl = chapter.url)
        // 声明式模板可用 ${quality}（standard/high/lossless）拼音质参数；
        // 没用此变量的源照旧单档，实际音质如实标源默认
        vars["quality"] = quality.name.lowercase()
        val steps = audio.optJSONArray("steps")
        if (steps != null) {
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: continue
                val response = executeRequest(source, step, vars)
                step.optJSONObject("extract")?.let { extract ->
                    extractVars(response.body, extract, vars, response.finalUrl)
                }
            }
        }
        val urlTemplate = audio.optString("url")
        if (urlTemplate.isEmpty()) {
            throw IllegalStateException("源「${source.name}」播放配置不完整")
        }
        var url = renderTemplate(urlTemplate, vars).trim()
        if (url.isEmpty()) throw IllegalStateException("源没有返回播放地址")
        url = applyRewrite(url, audio)
        val headers = mutableMapOf<String, String>()
        audio.optJSONObject("headers")?.let { headerObj ->
            headerObj.keys().forEach { key ->
                val value = renderTemplate(SourceMapping.valueToString(headerObj.opt(key)), vars)
                if (value.isNotEmpty()) headers[key] = value
            }
        }
        return AudioSource(
            url = SourceMapping.resolveUrl(url, source.module.baseUrl),
            headers = headers,
        )
    }

    /* ---------------- 请求执行 ---------------- */

    private fun moduleJson(source: InstalledSource): JSONObject = try {
        JSONObject(source.module.rawJson)
    } catch (e: Exception) {
        throw IllegalStateException("源「${source.name}」配置损坏，重新导入试试", e)
    }

    private fun baseVars(
        source: InstalledSource,
        keyword: String = "",
        page: Int = 1,
        categoryId: String = "",
        bookUrl: String = "",
        chapterUrl: String = "",
    ): MutableMap<String, String> = mutableMapOf(
        "keyword" to keyword,
        "page" to page.toString(),
        "categoryId" to categoryId,
        "bookUrl" to bookUrl,
        "chapterUrl" to chapterUrl,
        "baseUrl" to (source.module.baseUrl ?: ""),
    ).apply {
        // x-rumi 设置项模板变量：${settings.<key>}
        io.github.aaa0820.audiobook.data.SourceData.settingsFor(source)
            .forEach { (key, value) -> put("settings.$key", value.toString()) }
    }

    private fun executeRequest(
        source: InstalledSource,
        request: JSONObject,
        vars: Map<String, String>,
    ): SyncHttpResponse {
        val rendered = renderJsonValue(request, vars) as JSONObject
        // 付费计数归属：显式传 source.key，同时在执行线程上设
        // withSource 上下文兜底（本方法同步阻塞、跑在调用方线程上，
        // 上下文与请求同线程才读得到）；多步 steps 每步各走这里，
        // 每步的付费请求各自计数
        val response = PaidCallCounter.withSource(source.key) {
            SourceHttp.executeOptions(source.module, rendered, sourceKey = source.key)
        }
        if (response.status >= 400) {
            throw IllegalStateException(
                "源「${source.name}」请求失败：HTTP ${response.status}（${hostOf(response.finalUrl)}）",
            )
        }
        return response
    }

    private fun mapSectionBooks(
        source: InstalledSource,
        section: JSONObject,
        response: SyncHttpResponse,
    ): List<Book> {
        val resolveBase = response.finalUrl.ifEmpty { source.module.baseUrl }
        section.optJSONObject("json")?.let { mapping ->
            return mapJsonBooks(source.key, source.name, resolveBase, mapping, response.body)
        }
        section.optJSONObject("html")?.let { mapping ->
            return mapHtmlBooks(source.key, source.name, resolveBase, mapping, response.body)
        }
        throw IllegalStateException("源「${source.name}」数据格式不对")
    }

    /* ---------------- 模板 ---------------- */

    private val TEMPLATE = Regex("""\$\{([^{}]+)\}""")

    /**
     * 模板变量渲染：${keyword} / ${vars.x} / ${urlencode(keyword)}（urlencode 变量形态）。
     * vars 里既可存 "vars.aid" 也可存 "aid"，两种都认；未知变量渲染为空串。
     */
    fun renderTemplate(template: String, vars: Map<String, String>): String {
        if (!template.contains("\${")) return template
        return TEMPLATE.replace(template) { match ->
            val expr = match.groupValues[1].trim()
            val urlEncode = URLENCODE_EXPR.matchEntire(expr)
            if (urlEncode != null) {
                percentEncode(lookupVar(urlEncode.groupValues[1].trim(), vars))
            } else {
                lookupVar(expr, vars)
            }
        }
    }

    private val URLENCODE_EXPR = Regex("""(?:urlencode|encodeURIComponent)\(([^)]+)\)""")

    private fun lookupVar(name: String, vars: Map<String, String>): String =
        vars[name]
            ?: if (name.startsWith("vars.")) vars[name.removePrefix("vars.")] ?: "" else ""

    /** encodeURIComponent 口径的百分号编码（空格 %20，不是表单的 +） */
    fun percentEncode(text: String): String {
        val sb = StringBuilder()
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            val c = (byte.toInt() and 0xFF).toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' ||
                c == '-' || c == '_' || c == '.' || c == '~'
            ) {
                sb.append(c)
            } else {
                sb.append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
        }
        return sb.toString()
    }

    /** 递归渲染 JSON 里的所有字符串（request 的 url/query/headers/form/jsonBody） */
    fun renderJsonValue(value: Any?, vars: Map<String, String>): Any? = when (value) {
        is String -> renderTemplate(value, vars)
        is JSONObject -> {
            val out = JSONObject()
            value.keys().forEach { key -> out.put(key, renderJsonValue(value.opt(key), vars)) }
            out
        }
        is JSONArray -> {
            val out = JSONArray()
            for (i in 0 until value.length()) out.put(renderJsonValue(value.opt(i), vars))
            out
        }
        else -> value
    }

    /* ---------------- JSON 映射 ---------------- */

    fun mapJsonBooks(
        sourceKey: String,
        sourceName: String,
        baseUrl: String?,
        mapping: JSONObject,
        body: String,
    ): List<Book> {
        val root = SourceMapping.parseJsonValue(body) ?: return emptyList()
        val items = SourceMapping.jsonPath(root, mapping.optString("items")) as? JSONArray
            ?: return emptyList()
        val books = mutableListOf<Book>()
        val seenUrls = mutableSetOf<String>()
        for (i in 0 until items.length()) {
            val item = items.opt(i) ?: continue
            val synthetic = JSONObject()
            for (field in BOOK_FIELDS) {
                val path = mapping.optString(field)
                if (path.isNotEmpty()) {
                    synthetic.put(field, SourceMapping.jsonPath(item, path) ?: "")
                }
            }
            val urlPath = mapping.optString("url")
            if (urlPath.isNotEmpty()) {
                synthetic.put("url", SourceMapping.valueToString(SourceMapping.jsonPath(item, urlPath)))
            }
            synthetic.put("urlAsIs", mapping.optBoolean("urlAsIs", false))
            val book = SourceMapping.mapBook(sourceKey, sourceName, baseUrl, synthetic)
            // 空 bookUrl 丢弃（同 SourceMapping.mapBookList 口径）
            if (book.bookUrl.isEmpty()) continue
            if (!seenUrls.add(book.bookUrl)) continue
            books += book
        }
        return books
    }

    /** 单请求全量映射中途发首批：书目字段先用卡片原值，完整映射到后整表替换 */
    private fun emitFirstBatch(
        sourceKey: String, sourceName: String, baseUrl: String?, original: Book,
        chapters: List<Chapter>, total: Int, descOrder: Boolean,
        onPartial: ((BookDetail) -> Unit)?,
    ) {
        if (onPartial == null || descOrder) return
        if (chapters.size != DetailPartial.FIRST_BATCH) return
        if (total <= DetailPartial.FIRST_BATCH) return
        onPartial(
            SourceMapping.buildDetail(
                sourceKey = sourceKey, sourceName = sourceName, baseUrl = baseUrl,
                original = original, title = original.title, author = original.author,
                narrator = original.narrator, cover = original.coverUrl ?: "",
                description = original.intro, chapters = chapters.toList(),
                chapterOrderDesc = false, complete = false,
            ),
        )
    }

    fun mapJsonDetail(
        sourceKey: String,
        sourceName: String,
        baseUrl: String?,
        original: Book,
        mapping: JSONObject,
        body: String,
        onPartial: ((BookDetail) -> Unit)? = null,
    ): BookDetail {
        val root = SourceMapping.parseJsonValue(body)
            ?: throw IllegalStateException("源详情返回格式不对")
        fun rootField(field: String): String {
            val path = mapping.optString(field)
            if (path.isEmpty()) return ""
            return SourceMapping.cleanText(
                SourceMapping.valueToString(SourceMapping.jsonPath(root, path)),
            )
        }
        val chaptersMapping = mapping.optJSONObject("chapters") ?: JSONObject()
        val items = SourceMapping.jsonPath(root, chaptersMapping.optString("items")) as? JSONArray
        val chapters = mutableListOf<Chapter>()
        if (items != null) {
            val titlePath = chaptersMapping.optString("title")
            val titleFallbackPath = chaptersMapping.optString("titleFallback")
            val urlPath = chaptersMapping.optString("url")
            val durationPath = chaptersMapping.optString("duration")
            for (i in 0 until items.length()) {
                val item = items.opt(i) ?: continue
                var title = if (titlePath.isEmpty()) "" else SourceMapping.cleanText(
                    SourceMapping.valueToString(SourceMapping.jsonPath(item, titlePath)),
                )
                if (title.isEmpty() && titleFallbackPath.isNotEmpty()) {
                    // titleFallback 是根路径（如 data.title），根上取不到再按条目路径试
                    title = SourceMapping.cleanText(
                        SourceMapping.valueToString(
                            SourceMapping.jsonPath(root, titleFallbackPath)
                                ?: SourceMapping.jsonPath(item, titleFallbackPath),
                        ),
                    )
                }
                chapters += Chapter(
                    index = i,
                    title = io.github.aaa0820.audiobook.data.cleanChapterTitle(title),
                    durationSec = if (durationPath.isEmpty()) 0 else SourceMapping.parseDurationSec(
                        SourceMapping.jsonPath(item, durationPath),
                    ),
                    url = if (urlPath.isEmpty()) "" else SourceMapping.valueToString(
                        SourceMapping.jsonPath(item, urlPath),
                    ).trim(),
                    urlAsIs = chaptersMapping.optBoolean("urlAsIs", false),
                )
                emitFirstBatch(
                    sourceKey, sourceName, baseUrl, original, chapters,
                    items.length(), chaptersMapping.optString("order").trim().equals("desc", ignoreCase = true), onPartial,
                )
            }
        }
        return SourceMapping.buildDetail(
            sourceKey = sourceKey,
            sourceName = sourceName,
            baseUrl = baseUrl,
            original = original,
            title = io.github.aaa0820.audiobook.data.cleanBookTitle(rootField("title")),
            author = rootField("author"),
            narrator = rootField("narrator"),
            cover = mapping.optString("cover").let { path ->
                if (path.isEmpty()) "" else SourceMapping.valueToString(
                    SourceMapping.jsonPath(root, path),
                ).trim()
            },
            description = rootField("description"),
            chapters = chapters,
            chapterOrderDesc = chaptersMapping.optString("order").trim().equals("desc", ignoreCase = true),
        )
    }

    /* ---------------- HTML 映射 ---------------- */

    fun mapHtmlBooks(
        sourceKey: String,
        sourceName: String,
        baseUrl: String?,
        mapping: JSONObject,
        body: String,
    ): List<Book> {
        val root = HtmlEngine.parse(body)
        val itemsSelector = mapping.optString("items")
        if (itemsSelector.isEmpty()) return emptyList()
        val books = mutableListOf<Book>()
        val seenUrls = mutableSetOf<String>()
        for (scope in HtmlEngine.select(root, itemsSelector)) {
            val synthetic = JSONObject()
            for (field in BOOK_FIELDS) {
                if (mapping.has(field)) {
                    synthetic.put(field, fieldValueHtml(scope, mapping.opt(field), baseUrl))
                }
            }
            if (mapping.has("url")) {
                synthetic.put("url", fieldValueHtml(scope, mapping.opt("url"), baseUrl))
            }
            synthetic.put("urlAsIs", mapping.optBoolean("urlAsIs", false))
            val book = SourceMapping.mapBook(sourceKey, sourceName, baseUrl, synthetic)
            // 空 bookUrl 丢弃（同 SourceMapping.mapBookList 口径）
            if (book.bookUrl.isEmpty()) continue
            if (!seenUrls.add(book.bookUrl)) continue
            books += book
        }
        return books
    }

    fun mapHtmlDetail(
        sourceKey: String,
        sourceName: String,
        baseUrl: String?,
        original: Book,
        mapping: JSONObject,
        body: String,
        onPartial: ((BookDetail) -> Unit)? = null,
    ): BookDetail {
        val root = HtmlEngine.parse(body)
        fun rootField(field: String): String =
            if (mapping.has(field)) {
                SourceMapping.cleanText(fieldValueHtml(root, mapping.opt(field), baseUrl))
            } else {
                ""
            }
        val chaptersMapping = mapping.optJSONObject("chapters") ?: JSONObject()
        val itemsSelector = chaptersMapping.optString("items")
        val chapters = mutableListOf<Chapter>()
        if (itemsSelector.isNotEmpty()) {
            val scopes = HtmlEngine.select(root, itemsSelector)
            scopes.forEachIndexed { i, scope ->
                val durationSpec = chaptersMapping.opt("duration")
                chapters += Chapter(
                    index = i,
                    title = io.github.aaa0820.audiobook.data.cleanChapterTitle(
                        SourceMapping.cleanText(
                            fieldValueHtml(scope, chaptersMapping.opt("title") ?: "self", baseUrl),
                        ),
                    ),
                    durationSec = if (durationSpec == null) 0 else SourceMapping.parseDurationSec(
                        fieldValueHtml(scope, durationSpec, baseUrl),
                    ),
                    url = fieldValueHtml(scope, chaptersMapping.opt("url") ?: "self", baseUrl).trim(),
                    urlAsIs = chaptersMapping.optBoolean("urlAsIs", false),
                )
                emitFirstBatch(
                    sourceKey, sourceName, baseUrl, original, chapters,
                    scopes.size, chaptersMapping.optString("order").trim().equals("desc", ignoreCase = true), onPartial,
                )
            }
        }
        return SourceMapping.buildDetail(
            sourceKey = sourceKey,
            sourceName = sourceName,
            baseUrl = baseUrl,
            original = original,
            title = io.github.aaa0820.audiobook.data.cleanBookTitle(rootField("title")),
            author = rootField("author"),
            narrator = rootField("narrator"),
            cover = if (mapping.has("cover")) {
                fieldValueHtml(root, mapping.opt("cover"), baseUrl).trim()
            } else {
                ""
            },
            description = rootField("description"),
            chapters = chapters,
            chapterOrderDesc = chaptersMapping.optString("order").trim().equals("desc", ignoreCase = true),
        )
    }

    /**
     * HTML 字段规格取值：字符串选择器（或 self）取文本；
     * 对象 {selector, attribute, absoluteUrl, stripPrefix, stripSuffix, regex}，
     * attribute="html" 取内部 HTML，regex 取第 1 捕获组（无组取整段匹配）。
     */
    fun fieldValueHtml(scope: HtmlEngine.Element, spec: Any?, baseUrl: String?): String {
        return when (spec) {
            null, JSONObject.NULL -> ""
            is String -> {
                val el = HtmlEngine.selectFirst(scope, spec) ?: return ""
                el.text()
            }
            is JSONObject -> {
                val selector = spec.optString("selector").ifEmpty { "self" }
                val el = HtmlEngine.selectFirst(scope, selector) ?: return ""
                var value = HtmlEngine.elementValue(el, spec.optString("attribute").ifEmpty { null })
                val regex = spec.optString("regex")
                if (regex.isNotEmpty()) {
                    val match = try {
                        Regex(regex).find(value)
                    } catch (e: Exception) {
                        null
                    }
                    value = when {
                        match == null -> ""
                        match.groupValues.size > 1 -> match.groupValues[1]
                        else -> match.value
                    }
                }
                value = value.trim()
                val stripPrefix = spec.optString("stripPrefix")
                if (stripPrefix.isNotEmpty() && value.startsWith(stripPrefix)) {
                    value = value.removePrefix(stripPrefix).trim()
                }
                val stripSuffix = spec.optString("stripSuffix")
                if (stripSuffix.isNotEmpty() && value.endsWith(stripSuffix)) {
                    value = value.removeSuffix(stripSuffix).trim()
                }
                if (spec.optBoolean("absoluteUrl", false) && value.isNotEmpty()) {
                    value = SourceMapping.resolveUrl(value, baseUrl)
                }
                value
            }
            else -> SourceMapping.valueToString(spec)
        }
    }

    /* ---------------- audio steps 提取 / rewrite ---------------- */

    /**
     * step extract 存 vars（键统一 "vars.<名>"）：
     *  - json: {变量: 点路径}
     *  - meta: {变量: meta 名}（name/property 都认）
     *  - html: {变量: 字段规格}
     *  - regex: {变量: 正则}（对响应体取第 1 捕获组，兼容扩展）
     */
    fun extractVars(
        body: String,
        extract: JSONObject,
        vars: MutableMap<String, String>,
        pageUrl: String? = null,
    ) {
        extract.optJSONObject("json")?.let { jsonExtract ->
            val root = SourceMapping.parseJsonValue(body)
            jsonExtract.keys().forEach { name ->
                val path = jsonExtract.optString(name)
                vars["vars.$name"] = SourceMapping.valueToString(
                    SourceMapping.jsonPath(root, path),
                ).trim()
            }
        }
        extract.optJSONObject("meta")?.let { metaExtract ->
            val root = HtmlEngine.parse(body)
            metaExtract.keys().forEach { name ->
                vars["vars.$name"] = HtmlEngine.metaContent(root, metaExtract.optString(name)).trim()
            }
        }
        extract.optJSONObject("html")?.let { htmlExtract ->
            val root = HtmlEngine.parse(body)
            htmlExtract.keys().forEach { name ->
                vars["vars.$name"] = fieldValueHtml(root, htmlExtract.opt(name), pageUrl).trim()
            }
        }
        extract.optJSONObject("regex")?.let { regexExtract ->
            regexExtract.keys().forEach { name ->
                val pattern = regexExtract.optString(name)
                val match = try {
                    Regex(pattern).find(body)
                } catch (e: Exception) {
                    null
                }
                vars["vars.$name"] = when {
                    match == null -> ""
                    match.groupValues.size > 1 -> match.groupValues[1]
                    else -> match.value
                }.trim()
            }
        }
    }

    /** audio.rewrite 前缀替换：[{from,to}]，命中前缀才换 */
    fun applyRewrite(url: String, audio: JSONObject): String {
        var result = url
        val rewrites = audio.optJSONArray("rewrite") ?: return result
        for (i in 0 until rewrites.length()) {
            val rewrite = rewrites.optJSONObject(i) ?: continue
            val from = rewrite.optString("from")
            val to = rewrite.optString("to")
            if (from.isNotEmpty() && result.startsWith(from)) {
                result = to + result.removePrefix(from)
            }
        }
        return result
    }

    private val BOOK_FIELDS = listOf(
        "title", "author", "narrator", "cover", "description",
        "category", "plays", "playsCount", "rating", "updated", "chapterCount",
    )
}
