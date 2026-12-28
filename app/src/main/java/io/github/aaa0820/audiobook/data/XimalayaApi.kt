package io.github.aaa0820.audiobook.data

import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 喜马拉雅账号接口（Cookie 鉴权、无签名；端点为公开接口行为）。
 * 登录本身走官方 passport 页（短信验证码），这里只用登录后的 Cookie
 * 拉资料/计数/订阅/收藏与订阅写操作。不做听时领取、不碰付费播放票据。
 * Cookie 只发给 ximalaya.com 域名，绝不打印日志。
 */
object XimalayaApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun get(cookie: String, url: String): String? {
        val req = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Cookie", cookie)
            .header("Referer", "https://www.ximalaya.com/")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun postForm(cookie: String, url: String, form: Map<String, String>): String? {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url(url).post(body)
            .header("Accept", "application/json")
            .header("Cookie", cookie)
            .header("Referer", "https://www.ximalaya.com/")
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun retOk(json: String?, vararg ok: Int): Boolean {
        if (json == null) return false
        val ret = runCatching { JSONObject(json).optInt("ret", -1) }.getOrNull() ?: return false
        return ret in ok
    }

    /** 本人资料：昵称/头像/uid，登录态失效返回 null */
    fun fetchProfile(cookie: String, fallbackUid: Long): XimalayaAccount? {
        val json = get(cookie, "https://www.ximalaya.com/revision/my/getCurrentUserInfo")
            ?: return null
        return parseXimalayaProfile(json, fallbackUid)
    }

    /** 关注/粉丝/订阅计数 */
    fun fetchCounts(cookie: String, uid: Long): IntArray? {
        if (uid <= 0) return null
        val json = get(cookie, "https://www.ximalaya.com/revision/user?uid=$uid") ?: return null
        return parseXimalayaCounts(json)
    }

    /** 订阅列表一页（每页 30） */
    fun fetchSubscriptions(
        cookie: String,
        pageId: Int,
    ): Pair<List<XimalayaSubscription>, Boolean>? {
        val ts = System.currentTimeMillis()
        val json = get(
            cookie,
            "https://mobile.ximalaya.com/fsubscribe-web/subscribe/comprehensive/rank/$ts" +
                "?pageId=$pageId&sign=2&size=30",
        ) ?: return null
        if (!retOk(json, 0, 200)) return null
        return parseXimalayaSubscriptions(json)
    }

    /** 收藏单集一页（每页 30）：(行, maxPageId) */
    fun fetchFavorites(cookie: String, pageId: Int): Pair<List<XimalayaFavorite>, Int>? {
        val json = get(
            cookie,
            "https://mobile.ximalaya.com/lite-mobile/like/v1/user-likes" +
                "?pageId=$pageId&pageSize=30",
        ) ?: return null
        if (!retOk(json, 0, 200)) return null
        return parseXimalayaFavorites(json)
    }

    /** 订阅专辑（Web 端点；副作用自动关注主播与官方行为一致，不悄悄取关） */
    fun subscribe(cookie: String, albumId: Long): Boolean = retOk(
        postForm(
            cookie,
            "https://www.ximalaya.com/revision/subscription/setSubscriptionAlbum",
            mapOf("albumId" to albumId.toString()),
        ),
        200, 0,
    )

    /** 取消订阅专辑 */
    fun unsubscribe(cookie: String, albumId: Long): Boolean = retOk(
        postForm(
            cookie,
            "https://www.ximalaya.com/revision/subscription/cancelSubscriptionAlbum",
            mapOf("albumId" to albumId.toString()),
        ),
        200, 0,
    )

    /** 取消收藏单集 */
    fun unfavorite(cookie: String, trackId: Long, albumId: Long): Boolean = retOk(
        postForm(
            cookie,
            "https://mobile.ximalaya.com/lite-mobile/like/v1/dislike",
            mapOf(
                "resourceId" to trackId.toString(),
                "albumId" to albumId.toString(),
                "resourceType" to "1",
            ),
        ),
        0, 200,
    )
}
