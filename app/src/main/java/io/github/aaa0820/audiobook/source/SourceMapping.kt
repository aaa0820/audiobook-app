package io.github.aaa0820.audiobook.source

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.cleanBookIntro
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.cleanChapterTitle
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import kotlin.math.roundToInt

/**
 * 源返回结果 -> App 模型的共享映射（JS 引擎与声明式解释器共用，纯逻辑可单测）。
 * 形态来自 2026-12-24 审计：search/discover 返回 [{title,url,urlAsIs,author,
 * narrator,cover,description}] 或 {items:[...]}；details 返回 {title,...,chapterOrder,
 * chapters:[{title,url,urlAsIs,duration}]}；resolveAudio 返回字符串或 {url,headers,urlAsIs}。
 */
object SourceMapping {

    const val MAX_CHAPTERS = 20_000
    const val DEFAULT_COVER_COLOR = 0xFF8A8A8A

    /* ---------------- 通用小工具 ---------------- */

    /** 相对地址按 baseUrl 补全；// 补 https；绝对地址原样 */
    fun resolveUrl(url: String, baseUrl: String?): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("//")) return "https:$trimmed"
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) ||
            trimmed.startsWith("data:", true)
        ) {
            return trimmed
        }
        val base = baseUrl?.trim().orEmpty()
        if (base.isEmpty()) return trimmed
        val schemeEnd = base.indexOf("://")
        if (schemeEnd < 0) return trimmed
        val scheme = base.substring(0, schemeEnd)
        val afterScheme = base.substring(schemeEnd + 3)
        val pathStart = afterScheme.indexOf('/')
        val authority = if (pathStart < 0) afterScheme else afterScheme.substring(0, pathStart)
        val basePath = if (pathStart < 0) "/" else afterScheme.substring(pathStart)
            .substringBefore('?').substringBefore('#')
        val origin = "$scheme://$authority"
        return when {
            trimmed.startsWith("/") -> origin + normalizePath(trimmed)
            trimmed.startsWith("?") || trimmed.startsWith("#") ->
                origin + basePath + trimmed
            else -> {
                val dir = basePath.substringBeforeLast('/', "") + "/"
                origin + normalizePath(dir + trimmed)
            }
        }
    }

    private fun normalizePath(pathWithQuery: String): String {
        val queryIndex = pathWithQuery.indexOfFirst { it == '?' || it == '#' }
        val path = if (queryIndex < 0) pathWithQuery else pathWithQuery.substring(0, queryIndex)
        val suffix = if (queryIndex < 0) "" else pathWithQuery.substring(queryIndex)
        val segments = mutableListOf<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.size - 1)
                else -> segments += segment
            }
        }
        val trailingSlash = path.endsWith("/") && segments.isNotEmpty()
        return "/" + segments.joinToString("/") + (if (trailingSlash) "/" else "") + suffix
    }

    /** 去 HTML 标签 + 实体解码 + 空白折叠（哔哩标题带 <em> 高亮标签之类） */
    fun cleanText(text: String): String =
        HtmlEngine.decodeEntities(text.replace(TAG_REGEX, " "))
            .replace(WHITESPACE_REGEX, " ").trim()

    private val TAG_REGEX = Regex("<[^>]+>")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /** JSON 值转字符串：数字 id 不要带 .0，null/缺失为空串 */
    fun valueToString(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is String -> value
        is Boolean -> value.toString()
        is Int, is Long, is Short, is Byte -> value.toString()
        is Number -> {
            val d = value.toDouble()
            when {
                d.isNaN() || d.isInfinite() -> ""
                d % 1.0 == 0.0 && kotlin.math.abs(d) < 1e15 -> d.toLong().toString()
                else -> BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
            }
        }
        is JSONObject, is JSONArray -> value.toString()
        else -> value.toString()
    }

    /** 点路径取值，段可以是数字下标（如 data.dash.audio.0.baseUrl）；取不到返回 null */
    fun jsonPath(root: Any?, path: String): Any? {
        if (path.isBlank()) return root
        var current: Any? = root
        for (segment in path.split('.')) {
            if (segment.isEmpty()) continue
            current = when (val node = current) {
                is JSONObject -> if (node.has(segment)) node.opt(segment) else return null
                is JSONArray -> {
                    val index = segment.toIntOrNull() ?: return null
                    if (index in 0 until node.length()) node.opt(index) else return null
                }
                else -> return null
            }
            if (current == JSONObject.NULL) return null
        }
        return current
    }

    /**
     * 时长解析：数字（秒）/ "123" / "123.5" / "12:34" / "1:02:03" /
     * "1小时2分3秒" / "12分34秒" -> 秒，解析不了返回 0。
     */
    fun parseDurationSec(value: Any?): Int {
        return when (value) {
            null, JSONObject.NULL -> 0
            is Number -> value.toDouble().roundToInt().coerceAtLeast(0)
            is String -> parseDurationText(value)
            else -> parseDurationText(valueToString(value))
        }
    }

    private fun parseDurationText(text: String): Int {
        val t = text.trim()
        if (t.isEmpty()) return 0
        t.toDoubleOrNull()?.let { return it.roundToInt().coerceAtLeast(0) }
        if (t.contains(':')) {
            val parts = t.split(':')
            if (parts.size in 2..3) {
                var total = 0.0
                for (part in parts) {
                    val num = part.trim().toDoubleOrNull() ?: return 0
                    total = total * 60 + num
                }
                return total.roundToInt().coerceAtLeast(0)
            }
            return 0
        }
        // 中文/英文单位：1小时2分钟3秒、12分34秒、1h2m3s
        var total = 0
        var matched = false
        Regex("""(\d+)\s*(?:小时|h)""").find(t)?.let {
            total += it.groupValues[1].toInt() * 3600
            matched = true
        }
        Regex("""(\d+)\s*(?:分钟|分|m(?!s))""").find(t)?.let {
            total += it.groupValues[1].toInt() * 60
            matched = true
        }
        Regex("""(\d+)\s*(?:秒|s)""").find(t)?.let {
            total += it.groupValues[1].toInt()
            matched = true
        }
        return if (matched) total else 0
    }

    /* ---------------- 书目 ---------------- */

    fun mapBook(sourceKey: String, sourceName: String, baseUrl: String?, o: JSONObject): Book {
        val bookUrl = firstString(o, "url", "bookUrl", "id")
        val cover = firstString(o, "cover", "coverUrl", "pic", "image", "thumb")
        val tags = mutableListOf<String>()
        o.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val tag = cleanText(valueToString(arr.opt(i)))
                if (tag.isNotEmpty()) tags += tag
            }
        }
        val x = o.optJSONObject("x")
        return Book(
            id = "$sourceKey|$bookUrl",
            title = cleanBookTitle(cleanText(firstString(o, "title", "name"))).ifEmpty { "未命名" },
            author = cleanText(firstString(o, "author")),
            narrator = cleanText(firstString(o, "narrator", "announcer", "anchor")),
            sourceName = sourceName,
            category = cleanText(firstString(o, "category")),
            chapterCount = parseCount(x?.opt("chapterCount") ?: o.opt("chapterCount")),
            coverColor = DEFAULT_COVER_COLOR,
            coverUrl = cover.ifEmpty { null }?.let { resolveUrl(it, baseUrl) },
            intro = cleanBookIntro(cleanText(firstString(o, "description", "intro", "abstract", "desc"))),
            plays = firstString(o, "plays", "playCount"),
            playsCount = parseCountLong(x?.opt("plays") ?: o.opt("playsCount")),
            rating = x?.let { valueToString(it.opt("rating")) }?.ifEmpty { null }
                ?: firstString(o, "rating", "score"),
            updated = when (x?.optString("status")) {
                "finished" -> "已完结"
                "serial" -> "连载中"
                else -> firstString(o, "updated", "status")
            },
            tags = tags,
            sourceKey = sourceKey,
            bookUrl = bookUrl,
            urlAsIs = optBooleanFlexible(o, "urlAsIs"),
            paidState = x?.optString("paid")?.takeIf { it in PAID_STATES } ?: "",
        )
    }

    private val PAID_STATES = setOf("free", "paid", "vip", "vipFree")

    /** search/discover 返回 JSON 字符串 -> 书目列表（数组或 {items/books/list/data:[...]}） */
    fun mapBookList(sourceKey: String, sourceName: String, baseUrl: String?, json: String): List<Book> {
        val arr = extractArray(json) ?: return emptyList()
        val books = mutableListOf<Book>()
        val seenUrls = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val book = mapBook(sourceKey, sourceName, baseUrl, obj)
            // 空 bookUrl 的书点开无处可去、id 还全撞 "$sourceKey|"，
            // 有标题也丢弃，不留死条目占搜索/发现位
            if (book.bookUrl.isEmpty()) continue
            if (!seenUrls.add(book.bookUrl)) continue
            books += book
        }
        return books
    }

    fun extractArray(json: String): JSONArray? {
        val value = parseJsonValue(json) ?: return null
        return when (value) {
            is JSONArray -> value
            is JSONObject -> listOf("items", "books", "list", "data", "results")
                .firstNotNullOfOrNull { key -> value.optJSONArray(key) }
            else -> null
        }
    }

    /**
     * 解析源返回的 JSON 字符串；脚本若返回的是「JSON 字符串里套 JSON」也解一层。
     * 解析失败返回 null。
     */
    fun parseJsonValue(json: String): Any? {
        val trimmed = json.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        val value = try {
            JSONTokener(trimmed).nextValue()
        } catch (e: Exception) {
            return null
        }
        if (value is String) {
            val inner = value.trim()
            if (inner.startsWith("[") || inner.startsWith("{")) {
                return try {
                    JSONTokener(inner).nextValue()
                } catch (e: Exception) {
                    value
                }
            }
        }
        return if (value == JSONObject.NULL) null else value
    }

    /* ---------------- 详情 ---------------- */

    fun mapDetails(
        sourceKey: String, sourceName: String, baseUrl: String?, original: Book, json: String,
        onPartial: ((BookDetail) -> Unit)? = null,
    ): BookDetail {
        val o = parseJsonValue(json) as? JSONObject
            ?: throw IllegalStateException("源详情返回格式不对（不是对象）")
        val chaptersArr = o.optJSONArray("chapters") ?: o.optJSONArray("episodes") ?: JSONArray()
        // 元气约定：JS 用 chapterOrder，运行时兼容 order；大小写不敏感
        val desc = o.optString("chapterOrder").trim().equals("desc", ignoreCase = true) ||
            o.optString("order").trim().equals("desc", ignoreCase = true) ||
            optBooleanFlexible(o, "chapterOrderDesc")
        val chapters = mutableListOf<Chapter>()
        for (i in 0 until chaptersArr.length()) {
            val c = chaptersArr.optJSONObject(i) ?: continue
            val cx = c.optJSONObject("x")
            val rawTitle = cleanText(firstString(c, "title", "name"))
            chapters += Chapter(
                index = i,
                title = cleanChapterTitle(rawTitle),
                durationSec = parseDurationSec(
                    cx?.opt("durationSec") ?: c.opt("duration")
                        ?: c.opt("durationSec") ?: c.opt("length"),
                ),
                url = firstString(c, "url", "chapterUrl", "id"),
                urlAsIs = optBooleanFlexible(c, "urlAsIs"),
                publishedAt = cx?.optString("publishedAt")?.ifEmpty { null }
                    ?: firstString(c, "publishedAt", "date", "pubDate", "updateTime"),
                paid = cx?.let { optBooleanFlexible(it, "paid") }
                    ?: rawTitle.contains("（付费）"),
                vip = cx?.let { optBooleanFlexible(it, "vip") } ?: false,
                // x.paid=false 是源明确声明免费；没写 x.paid 则未声明，不编造免费徽章
                paidState = when {
                    cx != null && optBooleanFlexible(cx, "vip") -> "vip"
                    cx != null && cx.has("paid") ->
                        if (optBooleanFlexible(cx, "paid")) "paid" else "free"
                    rawTitle.contains("（付费）") -> "paid"
                    else -> ""
                },
            )
            // 全量已到手但映射未完：正序源先把首批 60 集发出去渲染，
            // 剩余继续映射；倒序前缀 index 对不上正序位置，不发部分
            if (onPartial != null && !desc &&
                chapters.size == DetailPartial.FIRST_BATCH &&
                chaptersArr.length() > DetailPartial.FIRST_BATCH
            ) {
                onPartial(
                    buildDetail(
                        sourceKey = sourceKey,
                        sourceName = sourceName,
                        baseUrl = baseUrl,
                        original = original,
                        title = cleanBookTitle(cleanText(firstString(o, "title", "name"))),
                        author = cleanText(firstString(o, "author")),
                        narrator = cleanText(firstString(o, "narrator", "announcer", "anchor")),
                        cover = firstString(o, "cover", "coverUrl", "pic", "image"),
                        description = cleanBookIntro(
                            cleanText(firstString(o, "description", "intro", "abstract", "desc")),
                        ),
                        chapters = chapters.toList(),
                        chapterOrderDesc = false,
                        paidState = o.optJSONObject("x")?.optString("paid")
                            ?.takeIf { it in PAID_STATES } ?: "",
                        complete = false,
                    ),
                )
            }
        }
        return buildDetail(
            sourceKey = sourceKey,
            sourceName = sourceName,
            baseUrl = baseUrl,
            original = original,
            title = cleanBookTitle(cleanText(firstString(o, "title", "name"))),
            author = cleanText(firstString(o, "author")),
            narrator = cleanText(firstString(o, "narrator", "announcer", "anchor")),
            cover = firstString(o, "cover", "coverUrl", "pic", "image"),
            description = cleanBookIntro(cleanText(firstString(o, "description", "intro", "abstract", "desc"))),
            chapters = chapters,
            chapterOrderDesc = desc,
            paidState = o.optJSONObject("x")?.optString("paid")
                ?.takeIf { it in PAID_STATES } ?: "",
        )
    }

    /**
     * 组装详情（章节规范化的唯一入口，JS/声明式/MusicFree 全走这里）：
     * 按元气约定先按章节地址去重（重复只留第一次出现）、上限 20000，
     * 声明 desc 时整体反转，最后重新生成 0 起连续 index 并按正序位置补
     * 空标题。产出的 chapters 永远是早集→新集，详情/播放列表/自动下一集/
     * 预缓存/下载/历史共用同一顺序；[chapterOrderDesc] 只保留源声明，
     * 供详情页决定初始正/倒序展示，切换展示不改数据顺序。
     */
    fun buildDetail(
        sourceKey: String,
        sourceName: String,
        baseUrl: String?,
        original: Book,
        title: String,
        author: String,
        narrator: String,
        cover: String,
        description: String,
        chapters: List<Chapter>,
        chapterOrderDesc: Boolean,
        paidState: String = "",
        complete: Boolean = true,
    ): BookDetail {
        val seen = mutableSetOf<String>()
        val dedupedRaw = mutableListOf<Chapter>()
        var truncated = false
        for (chapter in chapters) {
            // MusicFree 章节 url 是整段 item JSON（透传取址不能改），
            // 去重按稳定章节身份，易变字段不同的同集只留一集
            val dedupKey = if (chapter.urlAsIs &&
                chapter.url.trimStart().startsWith("{")
            ) {
                MusicFreeEngine.stableChapterKey(chapter.url) ?: chapter.url
            } else {
                chapter.url
            }
            if (chapter.url.isNotEmpty() && !seen.add(dedupKey)) continue
            if (dedupedRaw.size >= MAX_CHAPTERS) {
                // 超上限被截断：标不完整（不进详情缓存、总集数不按截断值
                // 显示），不静默当全量目录。继续扫完只为确认确有被截的
                // 非重复章节；全是重复行时不算截断
                truncated = true
                continue
            }
            dedupedRaw += chapter
        }
        val effectiveComplete = complete && !truncated
        // 去重后再整体反转（desc=新→早，翻成早→新），最后重编 index/补标题：
        // 空标题的「第N集」必须按正序位置生成，倒序源不能把集号编反
        val ordered = if (chapterOrderDesc) dedupedRaw.asReversed() else dedupedRaw
        val deduped = ordered.mapIndexed { i, chapter ->
            chapter.copy(
                index = i,
                title = chapter.title.ifEmpty { "第${i + 1}集" },
            )
        }
        val resolvedCover = cover.ifEmpty { null }?.let { resolveUrl(it, baseUrl) }
            ?: original.coverUrl
        val effectiveSourceKey = original.sourceKey.ifEmpty { sourceKey }
        // MusicFree 书 id 是稳定身份（见 MusicFreeEngine.stableBookId），
        // 不能按 "$sourceKey|$bookUrl" 重建——bookUrl 是整段 item JSON，
        // 重建会把稳定 id 打回易变的旧式 id；旧书架书打开详情也在此迁移
        val musicFreeStableId = if (original.urlAsIs &&
            original.bookUrl.trimStart().startsWith("{")
        ) {
            MusicFreeEngine.stableBookIdForBookUrl(effectiveSourceKey, original.bookUrl)
        } else {
            null
        }
        val book = original.copy(
            id = musicFreeStableId ?: if (
                effectiveSourceKey.isNotEmpty() || original.bookUrl.isNotEmpty()
            ) {
                "$effectiveSourceKey|${original.bookUrl}"
            } else {
                original.id
            },
            title = cleanBookTitle(title.ifEmpty { original.title }),
            author = author.ifEmpty { original.author },
            narrator = narrator.ifEmpty { original.narrator },
            sourceName = sourceName.ifEmpty { original.sourceName },
            // 部分目录不覆盖已知总集数（详情头先显源报的总数，不随补全跳动）
            chapterCount = if (effectiveComplete) deduped.size
            else maxOf(deduped.size, original.chapterCount),
            coverUrl = resolvedCover,
            intro = cleanBookIntro(description.ifEmpty { original.intro }),
            sourceKey = effectiveSourceKey,
            paidState = paidState.ifEmpty { original.paidState },
        )
        return BookDetail(
            book = book, chapters = deduped,
            chapterOrderDesc = chapterOrderDesc, complete = effectiveComplete,
        )
    }

    /* ---------------- 音频 ---------------- */

    /** resolveAudio 返回：地址字符串，或 {url,headers,urlAsIs}；相对地址按 baseUrl 补全 */
    fun mapAudio(baseUrl: String?, json: String): AudioSource {
        val value = parseJsonValue(json)
        return when (value) {
            is String -> {
                val url = value.trim()
                if (url.isEmpty()) throw IllegalStateException("源没有返回播放地址")
                AudioSource(resolveUrl(url, baseUrl))
            }
            is JSONObject -> {
                val rawUrl = firstString(value, "url", "audioUrl", "src", "playUrl").trim()
                if (rawUrl.isEmpty()) throw IllegalStateException("源没有返回播放地址")
                val urlAsIs = optBooleanFlexible(value, "urlAsIs")
                val headers = mutableMapOf<String, String>()
                value.optJSONObject("headers")?.let { h ->
                    h.keys().forEach { k -> headers[k] = valueToString(h.opt(k)) }
                }
                AudioSource(
                    url = if (urlAsIs) rawUrl else resolveUrl(rawUrl, baseUrl),
                    headers = headers,
                    // yqp 源可回传 quality/actualQuality 标实际档，没回传如实源默认
                    actualQuality = firstString(value, "actualQuality", "quality")
                        .trim().ifEmpty { "源默认" },
                )
            }
            else -> {
                // 不是 JSON 就当纯地址字符串（脚本直接 return url 时 JSON.stringify 会带引号，
                // 上面 String 分支已处理；这里兜底未加引号的裸地址）
                val url = json.trim().trim('"')
                if (url.isEmpty() || url == "null") throw IllegalStateException("源没有返回播放地址")
                AudioSource(resolveUrl(url, baseUrl))
            }
        }
    }

    /* ---------------- 内部 ---------------- */

    fun firstString(o: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (o.has(key)) {
                val value = valueToString(o.opt(key)).trim()
                if (value.isNotEmpty()) return value
            }
        }
        return ""
    }

    fun optBooleanFlexible(o: JSONObject, key: String): Boolean = when (val v = o.opt(key)) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> v.equals("true", true) || v == "1"
        else -> false
    }

    private fun parseCount(value: Any?): Int = parseCountLong(value)
        .coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    private fun parseCountLong(value: Any?): Long = when (value) {
        is Number -> value.toLong()
        // "286" / "286集" 都认，取首个数字串
        is String -> Regex("\\d+").find(value)?.value?.toLongOrNull() ?: 0L
        else -> 0L
    }
}
