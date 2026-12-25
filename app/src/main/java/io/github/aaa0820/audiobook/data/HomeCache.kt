package io.github.aaa0820.audiobook.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 首页缓存（2026-12-25 用户「每次都要加载」）：
 * 上次 discover 的分区/分类书目落盘，冷启动先显缓存、后台刷新替换，
 * 不再每次打开都白等源取书。新鲜期内（10 分钟）直接用缓存不取书；
 * 过期也先显缓存再后台刷，刷新失败保留缓存不报错盖屏。
 * 只存书目展示字段，不含密钥，不进备份。
 */
data class HomeCacheData(
    val stamp: String,
    val savedAtMs: Long,
    val categoryId: String?,
    val books: List<Book>,
    val sections: Map<String, List<Book>>,
) {
    fun isFresh(nowMs: Long): Boolean =
        nowMs - savedAtMs in 0 until FRESH_MS

    companion object {
        const val FRESH_MS = 10 * 60 * 1000L
    }
}

object HomeCacheCodec {
    fun encode(data: HomeCacheData): String {
        val root = JSONObject()
        root.put("stamp", data.stamp)
        root.put("savedAt", data.savedAtMs)
        root.put("categoryId", data.categoryId ?: JSONObject.NULL)
        root.put("books", JSONArray().apply { data.books.take(60).forEach { put(it.toJson()) } })
        root.put("sections", JSONObject().apply {
            data.sections.forEach { (id, books) ->
                put(id, JSONArray().apply { books.take(30).forEach { put(it.toJson()) } })
            }
        })
        return root.toString()
    }

    fun decode(raw: String?): HomeCacheData? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val sections = mutableMapOf<String, List<Book>>()
            root.optJSONObject("sections")?.let { obj ->
                obj.keys().forEach { id -> sections[id] = obj.optJSONArray(id).toBooks() }
            }
            HomeCacheData(
                stamp = root.optString("stamp"),
                savedAtMs = root.optLong("savedAt"),
                categoryId = root.optString("categoryId").ifBlank { null },
                books = root.optJSONArray("books").toBooks(),
                sections = sections,
            ).takeIf { it.stamp.isNotBlank() && (it.books.isNotEmpty() || it.sections.values.any { b -> b.isNotEmpty() }) }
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

    private fun JSONArray?.toBooks(): List<Book> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            val o = optJSONObject(i) ?: return@mapNotNull null
            Book(
                id = o.optString("id"), title = o.optString("title"),
                author = o.optString("author"), narrator = o.optString("narrator"),
                sourceName = o.optString("sourceName"), category = o.optString("category"),
                chapterCount = o.optInt("chapterCount"), coverColor = o.optLong("coverColor"),
                coverUrl = o.optString("coverUrl").ifBlank { null },
                intro = o.optString("intro"), plays = o.optString("plays"),
                playsCount = o.optLong("playsCount"), rating = o.optString("rating"),
                updated = o.optString("updated"),
                tags = o.optJSONArray("tags")?.let { a ->
                    (0 until a.length()).map { a.optString(it) }
                } ?: emptyList(),
                sourceKey = o.optString("sourceKey"), bookUrl = o.optString("bookUrl"),
                urlAsIs = o.optBoolean("urlAsIs"), paidState = o.optString("paidState"),
            ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
        }
    }
}
