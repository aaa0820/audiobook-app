package io.github.aaa0820.audiobook.data

import org.json.JSONObject

/**
 * 内置喜马拉雅首页发现（2026-12-28 用户定：首页喜马发现、其他源保留切换，
 * 源只播放）。分类/排序/标签与官网 category/v2/albums 实测一致：
 * sort=0 综合推荐、sort=3 播放量、sort=2 最新；题材走 metadataValues 标签；
 * 频道走官网分类 id（儿童6/财经8/历史9/相声评书12/英语5）。
 * 登录后带 Cookie 请求同一接口（订阅更新另走订阅接口真数据），
 * 不冒充个性化推荐：综合推荐就叫热门推荐。
 */
data class XimalayaCategory(
    val id: String,
    val name: String,
    val categoryId: Int = 3,
    val sort: Int = 3,
    val tag: String = "",
)

val XIMALAYA_HOME_CATEGORIES: List<XimalayaCategory> = listOf(
    XimalayaCategory("recommend", "热门推荐", sort = 0),
    XimalayaCategory("rank", "排行榜"),
    XimalayaCategory("male", "男频", tag = "男频"),
    XimalayaCategory("female", "女频", tag = "女频"),
    XimalayaCategory("dushi", "都市", tag = "都市"),
    XimalayaCategory("xuanhuan", "玄幻", tag = "玄幻"),
    XimalayaCategory("xuanyi", "悬疑", tag = "悬疑"),
    XimalayaCategory("yanqing", "言情", tag = "言情"),
    XimalayaCategory("wuxia", "武侠", tag = "武侠"),
    XimalayaCategory("lishi", "历史小说", tag = "历史"),
    XimalayaCategory("kehuan", "科幻", tag = "科幻"),
    XimalayaCategory("free", "免费", tag = "免费"),
    XimalayaCategory("latest", "新品榜", sort = 2),
    XimalayaCategory("ertong", "儿童", categoryId = 6),
    XimalayaCategory("xiangsheng", "相声评书", categoryId = 12),
    XimalayaCategory("history", "历史", categoryId = 9),
    XimalayaCategory("caijing", "财经", categoryId = 8),
    XimalayaCategory("yingyu", "英语", categoryId = 5),
)

/** 内置发现专辑一行 */
data class XimalayaAlbum(
    val albumId: Long,
    val title: String,
    val narrator: String = "",
    val coverUrl: String = "",
    val intro: String = "",
    val playsCount: Long = 0,
    val chapterCount: Int = 0,
    /** free/paid/vip，空=接口未声明 */
    val paidState: String = "",
    val finished: Boolean = false,
    /** 主播 uid（anchorId），详情点演播进作者页 */
    val anchorId: Long = 0,
)

/** 解析 category/v2/albums 一页；ret 非 200/0 或无数据返回 null（区分失败与空） */
fun parseXimalayaDiscover(json: String): List<XimalayaAlbum>? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val ret = root.optInt("ret", -1)
    if (ret != 200 && ret != 0) return null
    val arr = root.optJSONObject("data")?.optJSONArray("albums") ?: return null
    val rows = mutableListOf<XimalayaAlbum>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val albumId = o.optLong("albumId", 0)
        if (albumId <= 0) continue
        rows += XimalayaAlbum(
            albumId = albumId,
            title = cleanBookTitle(o.optString("albumTitle")),
            narrator = o.optString("albumUserNickName"),
            coverUrl = ximalayaCoverUrl(o.optString("albumCoverPath")),
            intro = o.optString("intro"),
            playsCount = o.optLong("albumPlayCount", 0),
            chapterCount = o.optInt("albumTrackCount", 0),
            paidState = when {
                o.optInt("vipType", 0) != 0 -> "vip"
                o.optBoolean("isPaid", false) -> "paid"
                else -> "free"
            },
            finished = o.optInt("isFinished", 0) == 2,
            anchorId = o.optLong("anchorId", 0),
        )
    }
    return rows.distinctBy { it.albumId }
}

/** 内置发现行转书目卡片；点开走已装喜马源详情/播放（源只播放） */
fun XimalayaAlbum.toBook(sourceKey: String, sourceName: String): Book = Book(
    id = "$sourceKey|$albumId",
    title = title,
    author = "",
    narrator = narrator,
    sourceName = sourceName,
    category = "",
    chapterCount = chapterCount,
    coverColor = 0xFF8A8A8A,
    coverUrl = coverUrl.ifEmpty { null },
    intro = intro,
    plays = "",
    playsCount = playsCount,
    rating = "",
    updated = if (finished) "已完结" else "",
    sourceKey = sourceKey,
    bookUrl = albumId.toString(),
    urlAsIs = true,
    paidState = paidState,
    narratorUid = anchorId,
)
