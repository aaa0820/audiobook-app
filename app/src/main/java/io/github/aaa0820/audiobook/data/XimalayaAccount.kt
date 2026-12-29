package io.github.aaa0820.audiobook.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * 喜马拉雅账号（2026-12-28 用户要求，照 XMPro「我的」页）：
 * 官方 passport 页短信验证码登录，宿主不接触手机号/验证码/密码，
 * 只提取登录 Cookie。登录态只存本机独立 DataStore，
 * 不进备份（Backup.kt 不含此文件）、不上传、不写日志。
 * 资料/订阅/收藏走喜马公开接口行为（Cookie 鉴权，无签名）。
 * 不做听时领取。
 */
data class XimalayaAccount(
    /** 登录 Cookie 原串（只存本地，禁止打印/导出） */
    val cookie: String = "",
    val uid: Long = 0,
    val nickname: String = "",
    val avatarUrl: String = "",
    val followingCount: Int = 0,
    val fansCount: Int = 0,
    val subscriptionCount: Int = 0,
    /** 收藏单集数：接口无总数，登录后拉收藏列表算出（拉满页时为下限） */
    val favoriteCount: Int = 0,
    val updatedAt: Long = 0,
) {
    val loggedIn: Boolean get() = cookie.isNotBlank() && uid > 0
}

/** 订阅专辑一行 */
data class XimalayaSubscription(
    val albumId: Long,
    val title: String,
    val intro: String = "",
    val narrator: String = "",
    val coverUrl: String = "",
    val latestTrackTitle: String = "",
    val unreadNum: Int = 0,
    val lastUpdateAt: Long = 0,
)

/** 收藏单集一行（收藏对象是声音不是专辑） */
data class XimalayaFavorite(
    val trackId: Long,
    val albumId: Long,
    val title: String,
    val albumTitle: String = "",
    val narrator: String = "",
    val coverUrl: String = "",
    val durationSec: Int = 0,
    val paid: Boolean = false,
)

/** 从 Cookie 串里取 uid：`1&_token={uid}&{token}` 形态；取不到返回 0 */
fun ximalayaUidFromCookie(cookie: String): Long {
    val token = cookie.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("1&_token=") }
        ?.substringAfter('=') ?: return 0
    val decoded = runCatching {
        java.net.URLDecoder.decode(token, "UTF-8")
    }.getOrDefault(token)
    return decoded.substringBefore('&').toLongOrNull() ?: 0
}

/** 相对封面路径补域名；已是 http(s) 原样返回 */
fun ximalayaCoverUrl(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    return when {
        // xmcdn 头像/封面常返 http 直链，统一升 https 防图片加载被拦
        s.startsWith("http://") -> "https://" + s.removePrefix("http://")
        s.startsWith("https://") -> s
        s.startsWith("//") -> "https:$s"
        else -> "https://imagev2.xmcdn.com/${s.trimStart('/')}"
    }
}

/** 在 JSON 树里按 key 名广度搜索第一个非空字符串（资料接口字段位置不固定） */
internal fun findStringByKeys(root: Any?, keys: List<String>): String {
    val queue = ArrayDeque<Any?>()
    queue.add(root)
    var guard = 0
    while (queue.isNotEmpty() && guard++ < 4000) {
        when (val node = queue.removeFirst()) {
            is JSONObject -> {
                for (k in keys) {
                    val v = node.opt(k)
                    if (v is String && v.isNotBlank()) return v
                    if (v is Number && v.toLong() != 0L) return v.toString()
                }
                val it = node.keys()
                while (it.hasNext()) queue.add(node.opt(it.next()))
            }
            is JSONArray -> for (i in 0 until node.length()) queue.add(node.opt(i))
        }
    }
    return ""
}

/** 解析 getCurrentUserInfo：昵称/头像/uid（uid 优先 Cookie 里的） */
fun parseXimalayaProfile(json: String, fallbackUid: Long): XimalayaAccount? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val ret = root.optInt("ret", -1)
    if (ret != 200 && ret != 0) return null
    val nickname = findStringByKeys(root, listOf("nickname", "userName", "nickName", "name"))
    val avatar = ximalayaCoverUrl(
        findStringByKeys(
            root,
            listOf(
                "largeLogo", "middleLogo", "logoPic", "avatar", "avatarUrl",
                "smallLogo", "largeHeader", "middleHeader", "smallHeader",
                "headPic", "header", "avatarPath", "cover", "coverPath",
            ),
        ),
    )
    val uid = findStringByKeys(root, listOf("uid", "userId")).toLongOrNull()
        ?.takeIf { it > 0 } ?: fallbackUid
    if (uid <= 0 && nickname.isEmpty()) return null
    return XimalayaAccount(uid = uid, nickname = nickname, avatarUrl = avatar)
}

/**
 * 解析 revision/user?includeProfile=1 的本人头像：只看 data 直属与
 * userInfo/profile 子对象，不进 pubInfoList 等专辑列表——那里的
 * coverPath 是专辑封面，拿来当头像就是串图。
 */
fun parseXimalayaUserAvatar(json: String): String {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
    val data = root.optJSONObject("data") ?: root
    val scopes = listOfNotNull(
        data,
        data.optJSONObject("userInfo"),
        data.optJSONObject("profile"),
        data.optJSONObject("user"),
    )
    val keys = listOf(
        "largeLogo", "middleLogo", "logoPic", "avatar", "avatarUrl",
        "smallLogo", "largeHeader", "middleHeader", "smallHeader",
        "headPic", "header", "avatarPath", "cover", "coverPath",
    )
    for (scope in scopes) {
        for (k in keys) {
            val v = scope.optString(k)
            if (v.isNotBlank()) return ximalayaCoverUrl(v)
        }
    }
    return ""
}

/** 解析 revision/user 四计数（收藏数该接口没有，保留旧值由调用方合并） */
fun parseXimalayaCounts(json: String): IntArray? {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val data = root.optJSONObject("data") ?: return null
    fun total(key: String) = data.optJSONObject(key)?.optInt("totalCount", 0) ?: 0
    return intArrayOf(
        total("followingPageInfo"),
        total("fansPageInfo"),
        total("subscriptionPageInfo"),
    )
}

/** 解析订阅列表一页：(行, hasMore) */
fun parseXimalayaSubscriptions(json: String): Pair<List<XimalayaSubscription>, Boolean> {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList<XimalayaSubscription>() to false
    val data = root.optJSONObject("data") ?: return emptyList<XimalayaSubscription>() to false
    val arr = data.optJSONArray("albumResults") ?: JSONArray()
    val rows = mutableListOf<XimalayaSubscription>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val albumId = o.optLong("albumId", 0)
        if (albumId <= 0) continue
        rows += XimalayaSubscription(
            albumId = albumId,
            title = o.optString("albumTitle").ifEmpty { o.optString("title") },
            intro = o.optString("albumIntro"),
            narrator = o.optString("nickname"),
            coverUrl = ximalayaCoverUrl(
                listOf("coverLarge", "coverMiddle", "coverSmall", "albumCover")
                    .firstNotNullOfOrNull { o.optString(it).takeIf { s -> s.isNotBlank() } } ?: "",
            ),
            latestTrackTitle = o.optString("trackTitle"),
            unreadNum = o.optInt("unreadNum", 0).coerceAtLeast(0),
            lastUpdateAt = o.optLong("lastUpdateAt", 0),
        )
    }
    return rows.distinctBy { it.albumId } to data.optBoolean("hasMore", false)
}

/** 解析收藏列表一页：(行, maxPageId)，只留声音行 resourceType=1 */
fun parseXimalayaFavorites(json: String): Pair<List<XimalayaFavorite>, Int> {
    val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList<XimalayaFavorite>() to 0
    val data = root.optJSONObject("data") ?: return emptyList<XimalayaFavorite>() to 0
    val arr = data.optJSONArray("dataList") ?: JSONArray()
    val rows = mutableListOf<XimalayaFavorite>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (o.has("resourceType") && o.optInt("resourceType", 1) != 1) continue
        val albumId = o.optLong("albumId", 0)
        val trackId = o.optLong("trackId", 0).takeIf { it > 0 } ?: o.optLong("id", 0)
        if (albumId <= 0 || trackId <= 0) continue
        rows += XimalayaFavorite(
            trackId = trackId,
            albumId = albumId,
            title = o.optString("title"),
            albumTitle = o.optString("albumTitle"),
            narrator = o.optString("nickname"),
            coverUrl = ximalayaCoverUrl(
                listOf("coverLarge", "coverMiddle", "coverSmall", "cover")
                    .firstNotNullOfOrNull { o.optString(it).takeIf { s -> s.isNotBlank() } } ?: "",
            ),
            durationSec = o.optInt("duration", 0).coerceAtLeast(0),
            paid = o.optBoolean("isPaid", false) || o.optBoolean("paid", false),
        )
    }
    return rows.distinctBy { it.trackId } to data.optInt("maxPageId", 0)
}

/** 订阅行转书目：走已装的喜马源详情/播放（bookUrl=albumId，与自写喜马源一致） */
fun XimalayaSubscription.toBook(sourceKey: String, sourceName: String): Book = Book(
    id = "$sourceKey|$albumId",
    title = title,
    author = "",
    narrator = narrator,
    sourceName = sourceName,
    category = "",
    chapterCount = 0,
    coverColor = 0xFF8A8A8A,
    coverUrl = coverUrl.ifEmpty { null },
    intro = intro,
    plays = "",
    rating = "",
    updated = "",
    sourceKey = sourceKey,
    bookUrl = albumId.toString(),
    urlAsIs = true,
)

private val Context.ximalayaStore by preferencesDataStore(name = "ximalaya_account")

/** Cookie 落盘编码：空串原样；加密成功加 enc: 前缀，失败返回空串不落明文 */
internal fun encodeStoredCookie(cookie: String): String {
    if (cookie.isEmpty()) return ""
    return SecretBox.encrypt(cookie)?.let { "enc:$it" } ?: ""
}

/** Cookie 落盘解码：enc: 解密（失败空串）；无前缀按旧版明文兼容读 */
internal fun decodeStoredCookie(stored: String): String =
    if (stored.startsWith("enc:")) {
        SecretBox.decrypt(stored.removePrefix("enc:")) ?: ""
    } else {
        stored
    }

/**
 * 登录态本地存储：独立文件，不进备份、不导出。
 * Cookie 用 SecretBox（Android Keystore AES-GCM）加密落盘，与源
 * Cookie/订阅同口径；旧版明文存量兼容读，下次 save 自动转密文。
 * 加密失败不落明文（宁可重启后重登）。
 */
class XimalayaAccountStore(private val context: Context) {
    private object Keys {
        val cookie = stringPreferencesKey("cookie")
        val uid = longPreferencesKey("uid")
        val nickname = stringPreferencesKey("nickname")
        val avatar = stringPreferencesKey("avatar")
        val following = intPreferencesKey("following")
        val fans = intPreferencesKey("fans")
        val subscriptions = intPreferencesKey("subscriptions")
        val favorites = intPreferencesKey("favorites")
        val updatedAt = longPreferencesKey("updated_at")
    }

    val account: Flow<XimalayaAccount> = context.ximalayaStore.data.map { p ->
        XimalayaAccount(
            cookie = decodeStoredCookie(p[Keys.cookie] ?: ""),
            uid = p[Keys.uid] ?: 0,
            nickname = p[Keys.nickname] ?: "",
            avatarUrl = p[Keys.avatar] ?: "",
            followingCount = p[Keys.following] ?: 0,
            fansCount = p[Keys.fans] ?: 0,
            subscriptionCount = p[Keys.subscriptions] ?: 0,
            favoriteCount = p[Keys.favorites] ?: 0,
            updatedAt = p[Keys.updatedAt] ?: 0,
        )
    }

    suspend fun save(account: XimalayaAccount) {
        val encoded = encodeStoredCookie(account.cookie)
        if (account.cookie.isNotEmpty() && encoded.isEmpty()) {
            // 加密失败不落明文、也不静默：记日志（不带 Cookie 内容），
            // 重启后需重登是预期结果而非数据丢失
            runCatching { Log.w("XimalayaAccount", "cookie encrypt failed, not persisted") }
        }
        context.ximalayaStore.edit { p ->
            p[Keys.cookie] = encoded
            p[Keys.uid] = account.uid
            p[Keys.nickname] = account.nickname
            p[Keys.avatar] = account.avatarUrl
            p[Keys.following] = account.followingCount
            p[Keys.fans] = account.fansCount
            p[Keys.subscriptions] = account.subscriptionCount
            p[Keys.favorites] = account.favoriteCount
            p[Keys.updatedAt] = account.updatedAt
        }
    }

    suspend fun clear() {
        context.ximalayaStore.edit { it.clear() }
    }
}

/**
 * 合并订阅页：新拉到的行覆盖同专辑旧行（未听数/最新集/更新时间刷新），
 * 已加载的后续页保留在后；旧实现只 addAll 新 id，存量行永远是旧数据。
 * 两侧都按 albumId 去重（分页重叠/接口重复行/存量已重复时不叠加）：
 * 位置取首次出现，值取最后一次出现（fresh 整体优先于 existing）；
 * albumId<=0 的坏行丢弃。
 */
fun mergeXimalayaSubscriptions(
    existing: List<XimalayaSubscription>,
    fresh: List<XimalayaSubscription>,
): List<XimalayaSubscription> {
    val byId = LinkedHashMap<Long, XimalayaSubscription>()
    for (row in existing) {
        if (row.albumId > 0) byId[row.albumId] = row
    }
    for (row in fresh) {
        if (row.albumId > 0) byId[row.albumId] = row
    }
    return byId.values.toList()
}

/**
 * 合并收藏页：按 trackId 去重（同 mergeXimalayaSubscriptions 口径），
 * fresh 覆盖同集旧行；trackId/albumId<=0 的坏行丢弃。
 */
fun mergeXimalayaFavorites(
    existing: List<XimalayaFavorite>,
    fresh: List<XimalayaFavorite>,
): List<XimalayaFavorite> {
    val byId = LinkedHashMap<Long, XimalayaFavorite>()
    for (row in existing) {
        if (row.trackId > 0 && row.albumId > 0) byId[row.trackId] = row
    }
    for (row in fresh) {
        if (row.trackId > 0 && row.albumId > 0) byId[row.trackId] = row
    }
    return byId.values.toList()
}

/** bookUrl 解析喜马专辑 id：纯数字 / /album/123 / 带参数链接都认，解析不出 null */
fun ximalayaAlbumIdFromUrl(bookUrl: String): Long? {
    val t = bookUrl.trim()
    t.toLongOrNull()?.takeIf { it > 0 }?.let { return it }
    Regex("""/album/(\d+)""").find(t)?.groupValues?.get(1)?.toLongOrNull()
        ?.takeIf { it > 0 }?.let { return it }
    return null
}
