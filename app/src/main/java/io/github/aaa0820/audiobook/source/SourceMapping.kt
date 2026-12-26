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
    private const val DEFAULT_COVER_COLOR = 0xFFC79A4B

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

    /** "mm:ss.mmm" / "hh:mm:ss,mmm" / 纯秒 -> 秒（字幕时间） */
    fun parseTimeSec(text: String): Double {
        val t = text.trim().replace(',', '.')
        if (t.isEmpty()) return 0.0
        t.toDoubleOrNull()?.let { return it }
        val parts = t.split(':')
        if (parts.size !in 2..3) return 0.0
        var total = 0.0
        for (part in parts) {
            val num = part.trim().toDoubleOrNull() ?: return 0.0
            total = total * 60 + num
        }
        return total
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
            if (book.bookUrl.isEmpty() && book.title == "未命名") continue
            if (book.bookUrl.isNotEmpty() && !seenUrls.add(book.bookUrl)) continue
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
        val desc = o.optString("chapterOrder") == "desc" ||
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
     * 组装详情：字段为空时回填搜索书目原值；章节按 url 去重、上限 20000、重排 index，
     * 顺序保持源顺序（倒序只标记 chapterOrderDesc，展示由 UI 决定）。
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
        val deduped = mutableListOf<Chapter>()
        for (chapter in chapters) {
            if (deduped.size >= MAX_CHAPTERS) break
            if (chapter.url.isNotEmpty() && !seen.add(chapter.url)) continue
            deduped += chapter.copy(
                index = deduped.size,
                title = chapter.title.ifEmpty { "第${deduped.size + 1}集" },
            )
        }
        val resolvedCover = cover.ifEmpty { null }?.let { resolveUrl(it, baseUrl) }
            ?: original.coverUrl
        val effectiveSourceKey = original.sourceKey.ifEmpty { sourceKey }
        val book = original.copy(
            id = if (effectiveSourceKey.isNotEmpty() || original.bookUrl.isNotEmpty()) {
                "$effectiveSourceKey|${original.bookUrl}"
            } else {
                original.id
            },
            title = cleanBookTitle(title.ifEmpty { original.title }),
            author = author.ifEmpty { original.author },
            narrator = narrator.ifEmpty { original.narrator },
            sourceName = sourceName.ifEmpty { original.sourceName },
            // 部分目录不覆盖已知总集数（详情头先显源报的总数，不随补全跳动）
            chapterCount = if (complete) deduped.size
            else maxOf(deduped.size, original.chapterCount),
            coverUrl = resolvedCover,
            intro = cleanBookIntro(description.ifEmpty { original.intro }),
            sourceKey = effectiveSourceKey,
            paidState = paidState.ifEmpty { original.paidState },
        )
        return BookDetail(
            book = book, chapters = deduped,
            chapterOrderDesc = chapterOrderDesc, complete = complete,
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

    /* ---------------- 字幕 ---------------- */

    /**
     * subtitles 返回形态兼容：
     *  - 数组 [{start,end,text}]（startSec/endSec/begin/from、endSec/to、content/line 别名，
     *    时间可为数字秒或 "mm:ss.mmm" 字符串；条目也可为 [start,end,text] 数组）
     *  - {items|subtitles|lines|data:[...]}
     *  - 纯文本：SRT/VTT 时间轴、LRC [mm:ss.xx]行、"mm:ss 文本" 行；
     *    无时间戳整篇按段返回 startSec=-1（文稿 Plain 档）
     */
    fun parseSubtitles(raw: String): List<SubtitleLine> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return emptyList()
        // 纯文本整篇不走 JSONTokener：它会把无引号文本截到第一段（文稿 Plain 档丢段）
        val value = if (trimmed.startsWith("[") || trimmed.startsWith("{") ||
            trimmed.startsWith("\"")
        ) {
            parseJsonValue(trimmed)
        } else {
            null
        }
        val lines = when (value) {
            is JSONArray -> subtitleLinesFromArray(value)
            is JSONObject -> {
                val arr = listOf("items", "subtitles", "lines", "data")
                    .firstNotNullOfOrNull { key -> value.optJSONArray(key) }
                if (arr != null) {
                    subtitleLinesFromArray(arr)
                } else {
                    val text = firstString(value, "text", "content", "srt", "vtt", "lrc")
                    if (text.isNotEmpty()) parseSubtitleText(text) else emptyList()
                }
            }
            is String -> parseSubtitleText(value)
            else -> parseSubtitleText(trimmed)
        }
        return lines
            .filter { it.text.isNotBlank() }
            .sortedBy { it.startSec }
    }

    private fun subtitleLinesFromArray(arr: JSONArray): List<SubtitleLine> {
        val out = mutableListOf<SubtitleLine>()
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is JSONObject -> {
                    // 无时间字段 = 纯文本段落（文稿 Plain 档，startSec=-1 哨兵），
                    // 不再落 0 秒冒充时间轴（旧行为会被可信检查整批丢弃）
                    val hasTime = listOf("start", "startSec", "begin", "from", "time")
                        .any { item.has(it) }
                    val start = if (hasTime) {
                        subtitleTime(item, "start", "startSec", "begin", "from", "time")
                    } else {
                        -1.0
                    }
                    var end = subtitleTime(item, "end", "endSec", "to", "stop")
                    if (start >= 0 && end <= start) end = start + 3.0
                    if (start < 0) end = -1.0
                    out += SubtitleLine(
                        startSec = start,
                        endSec = end,
                        text = cleanText(firstString(item, "text", "content", "line", "subtitle")),
                    )
                }
                is JSONArray -> {
                    if (item.length() >= 2) {
                        val start = subtitleTimeValue(item.opt(0))
                        val hasEnd = item.length() >= 3
                        var end = if (hasEnd) subtitleTimeValue(item.opt(1)) else start + 3.0
                        if (end <= start) end = start + 3.0
                        out += SubtitleLine(
                            startSec = start,
                            endSec = end,
                            text = cleanText(valueToString(item.opt(if (hasEnd) 2 else 1))),
                        )
                    }
                }
            }
        }
        return out
    }

    private fun subtitleTime(o: JSONObject, vararg keys: String): Double {
        for (key in keys) {
            if (o.has(key)) return subtitleTimeValue(o.opt(key))
        }
        return 0.0
    }

    private fun subtitleTimeValue(value: Any?): Double = when (value) {
        is Number -> value.toDouble()
        is String -> parseTimeSec(value)
        else -> 0.0
    }

    private fun parseSubtitleText(text: String): List<SubtitleLine> {
        val rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val out = mutableListOf<SubtitleLine>()
        // 无时间戳纯文本行先收集：整篇没有时间轴时按段返回（文稿 Plain 档），
        // 有时间轴时忽略（SRT 序号/杂行不混进字幕）
        val plain = mutableListOf<String>()
        var i = 0
        while (i < rawLines.size) {
            val line = rawLines[i].trim()
            i++
            if (line.isEmpty() || line == "WEBVTT" || line.all { it.isDigit() }) continue
            val timing = TIMING_LINE.find(line)
            if (timing != null) {
                // SRT/VTT：时间轴行 + 后续文本行（到空行止）
                val start = parseTimeSec(timing.groupValues[1])
                val end = parseTimeSec(timing.groupValues[2])
                val textParts = mutableListOf<String>()
                while (i < rawLines.size && rawLines[i].isNotBlank()) {
                    textParts += cleanText(rawLines[i].trim())
                    i++
                }
                out += SubtitleLine(start, if (end > start) end else start + 3.0, textParts.joinToString(" "))
                continue
            }
            val lrc = LRC_LINE.find(line)
            if (lrc != null) {
                val start = parseTimeSec(lrc.groupValues[1])
                out += SubtitleLine(start, start + 3.0, cleanText(lrc.groupValues[2]))
                continue
            }
            val plainTime = PLAIN_TIME_LINE.find(line)
            if (plainTime != null) {
                val start = parseTimeSec(plainTime.groupValues[1])
                out += SubtitleLine(start, start + 3.0, cleanText(plainTime.groupValues[2]))
            } else {
                plain += line
            }
        }
        if (out.isEmpty() && plain.isNotEmpty()) {
            return io.github.aaa0820.audiobook.data.TranscriptLogic
                .splitParagraphs(plain.joinToString("\n"))
                .map { SubtitleLine(-1.0, -1.0, cleanText(it)) }
                .filter { it.text.isNotBlank() }
        }
        // LRC/纯文本没有结束时间：用下一行开始时间收口（上限 +10 秒）
        val sorted = out.sortedBy { it.startSec }
        return sorted.mapIndexed { index, line ->
            val next = sorted.getOrNull(index + 1)
            if (next != null && line.endSec == line.startSec + 3.0) {
                line.copy(endSec = minOf(next.startSec, line.startSec + 10.0)
                    .coerceAtLeast(line.startSec + 0.5))
            } else {
                line
            }
        }
    }

    private val TIMING_LINE =
        Regex("""(\d{1,2}:\d{2}(?::\d{2})?[.,]\d{1,3}|\d{1,2}:\d{2}(?::\d{2})?)\s*-->\s*(\d{1,2}:\d{2}(?::\d{2})?[.,]\d{1,3}|\d{1,2}:\d{2}(?::\d{2})?)""")
    private val LRC_LINE = Regex("""^\[(\d{1,3}:\d{2}(?:[.,]\d{1,3})?)\]\s*(.*)$""")
    private val PLAIN_TIME_LINE = Regex("""^(\d{1,3}:\d{2}(?::\d{2})?(?:[.,]\d{1,3})?)\s+(.+)$""")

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
