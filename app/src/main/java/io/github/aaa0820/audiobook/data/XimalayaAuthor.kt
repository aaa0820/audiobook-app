package io.github.aaa0820.audiobook.data

import org.json.JSONObject

/**
 * 喜马拉雅作者（主播）页（2026-12-28 用户参考图「点作者」）：
 * revision/user 公开接口（无需登录）给关注/粉丝/专辑计数与专辑列表，
 * 专辑反查作者 uid 走 mobile/others/ca/album/track 的 album.uid。
 * 接口不给作者头像/个人简介：头像用首张专辑封面兜底（参考图亦同），
 * 简介没有真数据就不显示，不拿专辑简介冒充。
 */
data class XimalayaAuthor(
    val uid: Long,
    val nickname: String = "",
    val avatarUrl: String = "",
    val followingCount: Int = 0,
    val fansCount: Int = 0,
    val albumCount: Int = 0,
    val albums: List<XimalayaAlbum> = emptyList(),
)

/** 解析 revision/user；ret 非 200/0 或无 data 返回 null（区分失败与空） */
fun parseXimalayaAuthor(json: String, uid: Long): XimalayaAuthor? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val ret = root.optInt("ret", -1)
    if (ret != 200 && ret != 0) return null
    val data = root.optJSONObject("data") ?: return null
    val pub = data.optJSONObject("pubPageInfo")
    val list = pub?.optJSONArray("pubInfoList")
    val albums = mutableListOf<XimalayaAlbum>()
    var nickname = ""
    if (list != null) {
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val albumId = o.optLong("id", 0)
            if (albumId <= 0) continue
            if (nickname.isEmpty()) nickname = o.optString("anchorNickName")
            albums += XimalayaAlbum(
                albumId = albumId,
                title = cleanBookTitle(o.optString("title")),
                narrator = o.optString("anchorNickName"),
                coverUrl = ximalayaCoverUrl(o.optString("coverPath")),
                intro = o.optString("subTitle").ifEmpty { o.optString("description") },
                playsCount = o.optLong("playCount", 0).coerceAtLeast(0),
                chapterCount = o.optInt("trackCount", 0).coerceAtLeast(0),
                paidState = when {
                    o.optInt("vipType", 0) != 0 -> "vip"
                    o.optBoolean("isPaid", false) -> "paid"
                    else -> "free"
                },
                finished = o.optBoolean("isFinished", false),
                anchorId = o.optLong("anchorUid", uid),
            )
        }
    }
    return XimalayaAuthor(
        uid = data.optLong("uid", uid).takeIf { it > 0 } ?: uid,
        nickname = nickname,
        avatarUrl = albums.firstOrNull()?.coverUrl ?: "",
        followingCount = data.optJSONObject("followingPageInfo")?.optInt("totalCount", 0) ?: 0,
        fansCount = data.optJSONObject("fansPageInfo")?.optInt("totalCount", 0) ?: 0,
        albumCount = pub?.optInt("totalCount", albums.size) ?: albums.size,
        albums = albums.distinctBy { it.albumId },
    )
}

/** 解析 mobile/others/ca/album/track 的 album.uid/nickname（详情点演播反查作者） */
fun parseXimalayaAlbumAnchor(json: String): Pair<Long, String>? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val album = root.optJSONObject("album") ?: return null
    val uid = album.optLong("uid", 0)
    if (uid <= 0) return null
    return uid to album.optString("nickname")
}

/** 计数文案：1158521 -> 115.9万；123456789 -> 1.2亿；不足一万原样 */
fun fmtXimalayaCount(count: Int): String = when {
    count >= 100_000_000 -> "%.1f".format(count / 100_000_000.0).removeSuffix(".0") + "亿"
    count >= 10_000 -> "%.1f".format(count / 10_000.0).removeSuffix(".0") + "万"
    else -> count.toString()
}
