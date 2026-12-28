package io.github.aaa0820.audiobook.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 订阅更新时间线（2026-12-28 用户参考图「单独加个订源」）：
 * 订阅专辑的最新集按发布时间分组（今天/昨天/更早），点集直接播放。
 * 数据走 mobile/others/ca/album/track 最后一页（公开接口行为），
 * 集号下标由 totalCount 与页内位置算出，播放走已装喜马源取址。
 */
data class XimalayaUpdateEpisode(
    val albumId: Long,
    val trackId: Long,
    val albumTitle: String,
    val narrator: String = "",
    val coverUrl: String = "",
    val intro: String = "",
    val episodeTitle: String,
    /** 专辑内集下标（0 起）；-1=接口没给集号，点开进详情 */
    val chapterIndex: Int = -1,
    val durationSec: Int = 0,
    /** 发布时间毫秒；0=接口没给，用订阅的 lastUpdateAt 兜底 */
    val publishedAt: Long = 0,
)

/** 时间戳归一：秒/毫秒都认，异常值归 0 */
fun normalizeEpochMs(raw: Long): Long = when {
    raw > 1_000_000_000_000L -> raw
    raw > 1_000_000_000L -> raw * 1000
    else -> 0L
}

/**
 * 解析 album/track 一页为更新集行。[startIndex] 是本页首集的专辑内下标，
 * 由调用方按 totalCount/页号算好传入；集名剥书名前缀与宣传尾巴同源口径。
 */
fun parseXimalayaAlbumTracks(
    json: String,
    sub: XimalayaSubscription,
    startIndex: Int,
): List<XimalayaUpdateEpisode> {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
    val list = root.optJSONObject("tracks")?.optJSONArray("list") ?: return emptyList()
    val rows = mutableListOf<XimalayaUpdateEpisode>()
    for (i in 0 until list.length()) {
        val o = list.optJSONObject(i) ?: continue
        val trackId = o.optLong("trackId", 0)
        if (trackId <= 0) continue
        val rawTitle = o.optString("title")
        if (rawTitle.isBlank()) continue
        val published = listOf("createdAt", "updatedAt", "createTime", "publishTime")
            .firstNotNullOfOrNull { key ->
                normalizeEpochMs(o.optLong(key, 0)).takeIf { it > 0 }
            } ?: normalizeEpochMs(sub.lastUpdateAt)
        rows += XimalayaUpdateEpisode(
            albumId = sub.albumId,
            trackId = trackId,
            albumTitle = sub.title,
            narrator = sub.narrator,
            coverUrl = sub.coverUrl,
            intro = sub.intro,
            episodeTitle = cleanEpisodeTitle(rawTitle, sub.title),
            chapterIndex = if (startIndex >= 0) startIndex + i else -1,
            durationSec = o.optInt("duration", 0),
            publishedAt = published,
        )
    }
    return rows.distinctBy { it.trackId }
}

/** 解析 album/track 的总集数（先拉 size=1 探总数，再拉最后一页） */
fun parseXimalayaTrackTotal(json: String): Int {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return 0
    val tracks = root.optJSONObject("tracks") ?: return 0
    return tracks.optInt("totalCount", 0).takeIf { it > 0 }
        ?: tracks.optInt("maxPageId", 0)
}

/** 集名净化：剥书名前缀与括号宣传尾巴（与自写喜马源 cleanChapter 同口径） */
fun cleanEpisodeTitle(raw: String, albumTitle: String): String {
    var t = raw.replace(Regex("<[^>]+>"), "").trim()
    val book = cleanBookTitle(albumTitle)
    if (book.isNotEmpty() && t.startsWith(book)) {
        t = t.removePrefix(book).replace(Regex("^[\\s\\-—:：|丨｜·]+"), "")
    }
    t = t.replace(
        Regex("[（(【\\[][^）)】\\]]*(咨询|抖音|搜索|关注|微信|公众号|主播V|了解更多)[^）)】\\]]*[）)】\\]]"),
        "",
    )
    return t.replace(Regex("\\s+"), " ").trim().ifEmpty { raw.trim() }
}

/** 时间线分组标签：今天/昨天/yyyy-MM-dd */
fun updateDayLabel(publishedAt: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (publishedAt <= 0) return "更早"
    val day = Instant.ofEpochMilli(publishedAt).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    return when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> day.toString()
    }
}

/** 按天分组（组内已按发布时间降序传入，组序保持首次出现顺序） */
fun groupXimalayaUpdates(
    episodes: List<XimalayaUpdateEpisode>,
    nowMs: Long,
): List<Pair<String, List<XimalayaUpdateEpisode>>> =
    episodes.groupBy { updateDayLabel(it.publishedAt, nowMs) }.entries.map { it.key to it.value }

/** 顶部筛选：书名/演播/集名任一命中（空查询全留） */
fun filterXimalayaUpdates(
    episodes: List<XimalayaUpdateEpisode>,
    query: String,
): List<XimalayaUpdateEpisode> {
    val q = query.trim()
    if (q.isEmpty()) return episodes
    return episodes.filter {
        it.albumTitle.contains(q, ignoreCase = true) ||
            it.narrator.contains(q, ignoreCase = true) ||
            it.episodeTitle.contains(q, ignoreCase = true)
    }
}

/** 今天零点毫秒（时间线窗口计算用） */
fun startOfDayMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        .atStartOfDay(zone).toInstant().toEpochMilli()
