package io.github.aaa0820.audiobook.source

import okhttp3.Cookie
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
 *  - Cookie 按域持久化；插件访客 Cookie 与登录 Cookie 合并、同名登录优先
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
        val base = module.baseUrl ?: throw IllegalArgumentException("源请求地址不完整：$url")
        return base.toHttpUrlOrNull()?.resolve(url)?.toString()
            ?: throw IllegalArgumentException("源请求地址拼不出来：$url")
    }

    private fun checkAllowed(url: String) {
        if (url.startsWith("https://")) return
        val host = url.toHttpUrlOrNull()?.host ?: throw IllegalArgumentException("源请求地址无效：$url")
        if (host !in module.allowedHttpHosts) {
            throw IllegalArgumentException("该源未允许明文连接：$host")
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

        /**
         * 全源共享一个 client：连接池复用，Cookie 按域持久化（SourceData
         * 加密落盘，网页登录回填的 Cookie 重启后仍在，源请求自动带）。
         * 不用 OkHttp CookieJar：它会整头替换插件自带的访客 Cookie；
         * 元气约定是合并两组、同名登录新值优先。用网络拦截器在每一跳
         * （含重定向）合并，并把响应 Set-Cookie 回存 SourceData。
         */
        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val loginCookie = io.github.aaa0820.audiobook.data.SourceData
                    .cookiesFor(request.url)
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString("; ") { "${it.name}=${it.value}" }
                val merged = io.github.aaa0820.audiobook.data.mergeCookieHeaders(
                    request.header("Cookie"), loginCookie,
                )
                val effective = if (merged == null || merged == request.header("Cookie")) {
                    request
                } else {
                    request.newBuilder().header("Cookie", merged).build()
                }
                val response = chain.proceed(effective)
                val setCookies = Cookie.parseAll(request.url, response.headers)
                if (setCookies.isNotEmpty()) {
                    io.github.aaa0820.audiobook.data.SourceData.saveCookies(setCookies)
                }
                response
            }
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
        if (url.isEmpty()) throw IllegalStateException("源请求缺地址")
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
            // IOException 原文是英文技术信息，按类型映射中文，不透传
            throw IllegalStateException(SourceErrorText.networkMessage(hostOf(url), e), e)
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
