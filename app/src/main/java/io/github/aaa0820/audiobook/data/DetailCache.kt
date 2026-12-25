package io.github.aaa0820.audiobook.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 详情目录落盘缓存（2026-12-25 用户「进入详情页加载目录很慢」）：
 * 原先章节只缓存在内存，进程重启/隔天再进同一本书要重新走源
 * details（大目录源要多页抓章，实测 6–94 秒）。落盘后同书再进
 * 先显缓存目录（读盘+解析 1501 集约几十毫秒），免费源过期后台
 * 静默刷新替换，付费源不自动刷新扣分、手动重试才拉新。
 * 只存书目+章节展示字段，不含密钥，不进备份；最多留 40 本。
 */
data class DetailCacheData(
    val book: Book,
    val chapters: List<Chapter>,
    val chapterOrderDesc: Boolean,
    val savedAtMs: Long,
    /** 只存完整目录：部分加载的正序前缀不落盘冒充完整（2026-12-25） */
    val complete: Boolean = true,
) {
    fun isFresh(nowMs: Long): Boolean = nowMs - savedAtMs in 0 until FRESH_MS

    companion object {
        /** 10 分钟内直接用缓存不刷新；过期先显缓存、后台刷新（免费源） */
        const val FRESH_MS = 10 * 60 * 1000L
    }
}

object DetailCacheCodec {
    fun encode(data: DetailCacheData): String {
        val root = JSONObject()
        root.put("v", 1)
        root.put("bookId", data.book.id)
        root.put("sourceKey", data.book.sourceKey)
        root.put("savedAt", data.savedAtMs)
        root.put("desc", data.chapterOrderDesc)
        root.put("complete", if (data.complete) 1 else 0)
        root.put("book", data.book.toJson())
        // 章节用紧凑数组存：[title,durationSec,url,urlAsIs,publishedAt,paid,vip,paidState]
        // 1501 集约 200KB，解析快、占盘小；index 按顺序重编
        root.put("chapters", JSONArray().apply {
            data.chapters.forEach { ch ->
                put(
                    JSONArray().apply {
                        put(ch.title); put(ch.durationSec); put(ch.url)
                        put(if (ch.urlAsIs) 1 else 0); put(ch.publishedAt)
                        put(if (ch.paid) 1 else 0); put(if (ch.vip) 1 else 0)
                        put(ch.paidState)
                    },
                )
            }
        })
        return root.toString()
    }

    fun decode(raw: String?): DetailCacheData? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val book = root.optJSONObject("book")?.toBook() ?: return null
            if (book.id.isBlank() || book.id != root.optString("bookId")) return null
            // 部分目录不认（旧缓存无 complete 字段按完整处理）
            if (root.has("complete") && root.optInt("complete") == 0) return null
            val arr = root.optJSONArray("chapters") ?: return null
            if (arr.length() == 0 || arr.length() > 20_000) return null
            val chapters = ArrayList<Chapter>(arr.length())
            for (i in 0 until arr.length()) {
                val c = arr.optJSONArray(i) ?: return null
                chapters += Chapter(
                    index = i,
                    title = c.optString(0).ifEmpty { "第${i + 1}集" },
                    durationSec = c.optInt(1),
                    url = c.optString(2),
                    urlAsIs = c.optInt(3) != 0,
                    publishedAt = c.optString(4),
                    paid = c.optInt(5) != 0,
                    vip = c.optInt(6) != 0,
                    paidState = c.optString(7),
                )
            }
            DetailCacheData(
                book = book,
                chapters = chapters,
                chapterOrderDesc = root.optBoolean("desc"),
                savedAtMs = root.optLong("savedAt"),
            )
        }.getOrNull()
    }

    private fun Book.toJson() = JSONObject().apply {
        put("id", id); put("title", title); put("author", author)
        put("narrator", narrator); put("sourceName", sourceName)
        put("category", category); put("chapterCount", chapterCount)
        put("coverColor", coverColor); put("coverUrl", coverUrl ?: JSONObject.NULL)
        put("intro", intro); put("plays", plays); put("playsCount", playsCount)
        put("rating", rating); put("updated", updated)
        put("tags", JSONArray(tags)); put("sourceKey", sourceKey)
        put("bookUrl", bookUrl); put("urlAsIs", urlAsIs); put("paidState", paidState)
    }

    private fun JSONObject.toBook(): Book? {
        val book = Book(
            id = optString("id"), title = optString("title"),
            author = optString("author"), narrator = optString("narrator"),
            sourceName = optString("sourceName"), category = optString("category"),
            chapterCount = optInt("chapterCount"), coverColor = optLong("coverColor"),
            coverUrl = optString("coverUrl").ifBlank { null },
            intro = optString("intro"), plays = optString("plays"),
            playsCount = optLong("playsCount"), rating = optString("rating"),
            updated = optString("updated"),
            tags = optJSONArray("tags")?.let { a ->
                (0 until a.length()).map { a.optString(it) }
            } ?: emptyList(),
            sourceKey = optString("sourceKey"), bookUrl = optString("bookUrl"),
            urlAsIs = optBoolean("urlAsIs"), paidState = optString("paidState"),
        )
        return book.takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
    }
}

/** 目录缓存文件存取（调用方放 IO 线程；全部 runCatching，缓存坏了当没缓存） */
class DetailDiskCache(private val dir: File) {

    private fun fileFor(bookId: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(bookId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$hash.json")
    }

    fun load(bookId: String): DetailCacheData? = runCatching {
        val file = fileFor(bookId)
        if (!file.isFile) return null
        DetailCacheCodec.decode(file.readText(Charsets.UTF_8))
            ?.takeIf { it.book.id == bookId }
    }.getOrNull()

    fun save(data: DetailCacheData) {
        runCatching {
            if (data.chapters.isEmpty() || !data.complete) return
            dir.mkdirs()
            val target = fileFor(data.book.id)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(DetailCacheCodec.encode(data), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            prune()
        }
    }

    fun remove(bookId: String) {
        runCatching { fileFor(bookId).delete() }
    }

    /** 源删除/更新时清掉该源全部目录缓存（章节标识可能已变） */
    fun removeBySource(sourceKey: String) {
        if (sourceKey.isEmpty()) return
        runCatching {
            dir.listFiles()?.forEach { file ->
                if (!file.name.endsWith(".json")) return@forEach
                val key = runCatching {
                    JSONObject(file.readText(Charsets.UTF_8)).optString("sourceKey")
                }.getOrNull()
                if (key == sourceKey) file.delete()
            }
        }
    }

    /** 最多留 40 本，按修改时间删最旧的 */
    private fun prune() {
        val files = dir.listFiles()
            ?.filter { it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_ENTRIES).forEach { it.delete() }
    }

    private companion object {
        const val MAX_ENTRIES = 40
    }
}
