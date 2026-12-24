package io.github.aaa0820.audiobook.source

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 源脚本的同步 HTTP 桥（ctx.http.get/post/request 的宿主实现）。
 *
 * 元气 JS 模块是同步模型：脚本里直接拿返回值。宿主在专用单线程执行器里跑脚本，
 * 这里用 OkHttp 同步 execute() 阻塞等待，UI 线程不碰网络。
 *
 * 规则（与元气格式对齐）：
 *  - HTTPS 始终允许；明文 HTTP 只允许模块 allowedHttpHosts 白名单域名
 *  - 模块 headers 作为默认请求头，单次请求 headers 覆盖同名项
 *  - Cookie 按域保存在内存 CookieJar（网页登录后回填，第二阶段接持久化）
 *  - 返回 status / headers / body / finalUrl，脚本侧再 .json() 解析
 */
data class SyncHttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
    val finalUrl: String,
)

class SyncHttpBridge(
    private val module: YqpModule,
    private val client: OkHttpClient = sharedClient,
) {
    fun get(url: String, query: Map<String, String> = emptyMap(), headers: Map<String, String> = emptyMap()): SyncHttpResponse =
        request("GET", url, query, null, null, headers)

    fun post(url: String, body: String?, contentType: String?, headers: Map<String, String> = emptyMap()): SyncHttpResponse =
        request("POST", url, emptyMap(), body, contentType, headers)

    fun request(
        method: String,
        url: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): SyncHttpResponse {
        checkNotMainThread()
        val resolved = resolveUrl(url)
        checkAllowed(resolved)
        val httpUrl = resolved.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("源请求地址无效：$resolved")
        val urlBuilder = httpUrl.newBuilder()
        query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val reqBuilder = Request.Builder().url(urlBuilder.build())
        module.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post(
                (body ?: "").toRequestBody((contentType ?: "application/x-www-form-urlencoded").toMediaType()),
            )
            else -> reqBuilder.method(
                method.uppercase(),
                body?.toRequestBody((contentType ?: "text/plain").toMediaType()),
            )
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            return SyncHttpResponse(
                status = resp.code,
                headers = resp.headers.toMultimap().mapValues { it.value.joinToString(", ") },
                body = resp.body?.string() ?: "",
                finalUrl = resp.request.url.toString(),
            )
        }
    }

    /** 相对地址按模块 baseUrl 补全；绝对地址原样 */
    private fun resolveUrl(url: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        if (url.startsWith("//")) return "https:$url"
        val base = module.baseUrl ?: throw IllegalArgumentException("源请求相对地址但模块没配 baseUrl：$url")
        return base.toHttpUrlOrNull()?.resolve(url)?.toString()
            ?: throw IllegalArgumentException("源请求地址拼不出来：$base + $url")
    }

    private fun checkAllowed(url: String) {
        if (url.startsWith("https://")) return
        val host = url.toHttpUrlOrNull()?.host ?: throw IllegalArgumentException("源请求地址无效：$url")
        if (host !in module.allowedHttpHosts) {
            throw IllegalArgumentException("明文 HTTP 不在源白名单内：$host（模块 allowedHttpHosts 未包含）")
        }
    }

    companion object {
        /**
         * 防回归守卫：同步网络绝不能跑主线程（真机曾因 QuickJS evaluate
         * 未切线程抛 NetworkOnMainThreadException）。JVM 单测里 Looper 是
         * stub，取不到就跳过，不误伤测试。
         */
        fun checkNotMainThread() {
            val isMain = runCatching {
                val main = android.os.Looper.getMainLooper()
                main != null && android.os.Looper.myLooper() == main
            }.getOrDefault(false)
            check(!isMain) { "源同步网络不能在主线程执行，调用方须切到 IO 线程" }
        }

        /** 全源共享一个 client：连接池复用，Cookie 按域隔离存储 */
        private val cookieStore = mutableMapOf<String, MutableList<Cookie>>()
        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    synchronized(cookieStore) {
                        val list = cookieStore.getOrPut(url.host) { mutableListOf() }
                        cookies.forEach { c ->
                            list.removeAll { it.name == c.name }
                            list.add(c)
                        }
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    synchronized(cookieStore) {
                        cookieStore[url.host]?.filter { it.expiresAt > System.currentTimeMillis() }
                            ?: emptyList()
                    }
            })
            .build()
    }
}

/**
 * 统一请求 options 执行（JS ctx.request/ctx.http.* 与声明式 request 共用）。
 * options = {url, method, query, headers, jsonBody, body, form, contentType}：
 *  - jsonBody 对象序列化 + Content-Type: application/json（字符串原样作 body）
 *  - form 对象转 application/x-www-form-urlencoded
 *  - body 字符串原样、对象序列化为 JSON
 * HTTP 非 2xx 不抛（调用方/脚本自己判断）；连接失败抛中文 IllegalStateException。
 */
object SourceHttp {

    fun executeOptions(module: YqpModule, options: JSONObject): SyncHttpResponse {
        val url = options.optString("url").trim()
        if (url.isEmpty()) throw IllegalStateException("源请求缺 url")
        val method = options.optString("method").ifEmpty { "GET" }.uppercase()

        val query = mutableMapOf<String, String>()
        options.optJSONObject("query")?.let { queryObj ->
            queryObj.keys().forEach { key ->
                val value = queryObj.opt(key)
                if (value != null && value != JSONObject.NULL) {
                    query[key] = SourceMapping.valueToString(value)
                }
            }
        }
        val headers = mutableMapOf<String, String>()
        options.optJSONObject("headers")?.let { headerObj ->
            headerObj.keys().forEach { key ->
                val value = headerObj.opt(key)
                if (value != null && value != JSONObject.NULL) {
                    headers[key] = SourceMapping.valueToString(value)
                }
            }
        }

        var body: String? = null
        var contentType: String? = options.optString("contentType").ifEmpty { null }
        when {
            options.has("jsonBody") && options.opt("jsonBody") != JSONObject.NULL -> {
                val jsonBody = options.opt("jsonBody")
                body = if (jsonBody is String) jsonBody else jsonBody.toString()
                if (contentType == null) contentType = "application/json"
            }
            options.optJSONObject("form") != null -> {
                body = formEncode(options.optJSONObject("form")!!)
                if (contentType == null) contentType = "application/x-www-form-urlencoded"
            }
            options.has("body") && options.opt("body") != JSONObject.NULL -> {
                val rawBody = options.opt("body")
                body = if (rawBody is String) rawBody else rawBody.toString()
            }
        }
        if (contentType == null && body != null) {
            // headers 里写了 Content-Type 时以它为准（OkHttp 会用 body 的 mediaType 覆盖头）
            contentType = headers.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
        }

        return try {
            SyncHttpBridge(module).request(method, url, query, body, contentType, headers)
        } catch (e: IOException) {
            throw IllegalStateException(
                "网络请求失败：${hostOf(url)}（${e.message ?: e.javaClass.simpleName}）",
                e,
            )
        } catch (e: IllegalArgumentException) {
            // 白名单/地址无效等，桥里已是中文，统一成 IllegalStateException 给 UI
            throw IllegalStateException(e.message ?: "源请求地址无效：$url", e)
        }
    }

    fun formEncode(form: JSONObject): String {
        val parts = mutableListOf<String>()
        form.keys().forEach { key ->
            val value = form.opt(key)
            if (value != null && value != JSONObject.NULL) {
                parts += URLEncoder.encode(key, "UTF-8") + "=" +
                    URLEncoder.encode(SourceMapping.valueToString(value), "UTF-8")
            }
        }
        return parts.joinToString("&")
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore('?')
            .ifEmpty { url }
}
