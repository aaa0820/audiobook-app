package io.github.aaa0820.audiobook.source

import io.github.aaa0820.audiobook.data.PaidCallCounter
import okhttp3.Cookie
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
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
 *  - Cookie 按源隔离持久化（见 data/ScopedCookieJar）：只注入请求源
 *    自己 jar 的 Cookie，yqp 源限声明域名（baseUrl/login/
 *    allowedHttpHosts），MusicFree 每插件独立 jar；插件访客 Cookie
 *    与登录 Cookie 合并、同名登录优先
 *  - 返回 status / headers / body / finalUrl，脚本侧再 .json() 解析
 *  - 付费计数：sharedClient 网络拦截器在每一跳发出前判断 host，
 *    到 api.vsaa.cn 的真实请求按归属源 key 记一次（口径见
 *    data/PaidCallCounter）；计数靠该拦截器，注入自有 client
 *    时不经过它、不会计数（生产路径只用 sharedClient）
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
    /**
     * 归属源 key（付费计数用）：调用方有 InstalledSource 时传
     * source.key；为空时在 request() 里读 PaidCallCounter 的
     * 线程上下文兜底，都没有则付费请求不计数（不误记到别的源）。
     */
    private val sourceKey: String = "",
    /**
     * MusicFree 插件无声明域名：true 时用每插件独立 jar（只回放该
     * 插件自己收到过的 Cookie，不限域名）；yqp 源 false，只注入
     * 声明域名内的自有 Cookie。
     */
    private val unrestrictedCookieJar: Boolean = false,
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

        val initialUrl = urlBuilder.build()
        // 归属源 key 在发出请求的线程上解析（显式参数优先、线程
        // 上下文兜底），随 tag 走每一跳：拦截器只认 tag，不读它
        // 所在线程的上下文，归属不随线程切换漂移
        val paidSourceKey = PaidCallCounter.resolveSourceKey(sourceKey)
        val cookieDomains = if (unrestrictedCookieJar) {
            null
        } else {
            cookieDomainsForModule(module)
        }
        val reqBuilder = Request.Builder().url(initialUrl)
            // 初始 scheme/host/归属源随请求走（含重定向每一跳），网络
            // 拦截器据此拦 https->http 降级、跨域重定向剥
            // Cookie/Authorization，并按每一跳 host 做付费计数
            .tag(
                InitialTarget::class.java,
                InitialTarget(
                    initialUrl.isHttps, initialUrl.host, paidSourceKey,
                    cookieDomains = cookieDomains,
                ),
            )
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

        // 登记到本次入口的取消注册表（调用方在执行线程上设置，见
        // withCallRegistry）：入口超时/用户离开时看门狗 call.cancel()
        // 打断同步 execute()，单线程 JS 队列不再被卡死请求占满预算。
        // 注册表已取消（超时发生在两次请求之间）时新请求直接取消，
        // 不许脚本在预算外又发一轮请求把队列继续占住。
        val call = client.newCall(reqBuilder.build())
        val registry = currentCallRegistry.get()
        registry?.register(call)
        try {
            call.execute().use { resp ->
                return SyncHttpResponse(
                    status = resp.code,
                    headers = resp.headers.toMultimap()
                        .mapValues { it.value.joinToString(", ") },
                    body = readBodyBounded(resp.body),
                    finalUrl = resp.request.url.toString(),
                )
            }
        } finally {
            registry?.unregister(call)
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
        val host = url.toHttpUrlOrNull()?.host
            ?: throw IllegalArgumentException("源请求地址无效：$url")
        // 源脚本不许打内网/本机（SSRF）：字面内网 IP、localhost、.local
        // 直接拦；域名解析到内网的由 sharedClient 的 DNS 过滤兜底
        if (isBlockedHostLiteral(host)) {
            throw IllegalArgumentException("该源不允许连接内网地址：$host")
        }
        if (url.startsWith("https://")) return
        if (host !in module.allowedHttpHosts) {
            throw IllegalArgumentException("该源未允许明文连接：$host")
        }
    }

    /** 响应体上限读：超限抛中文错，不全量读入撑爆内存（旧 body.string() 无上限） */
    private fun readBodyBounded(body: okhttp3.ResponseBody?): String {
        if (body == null) return ""
        val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        val out = java.io.ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > MAX_BODY_BYTES) {
                    throw IllegalStateException("源站返回数据过大，已停止加载")
                }
            }
        }
        return String(out.toByteArray(), charset)
    }

    companion object {
        /**
         * 当前入口的 HTTP 取消注册表（ThreadLocal，同 PaidCallCounter
         * 归属上下文口径）：引擎在 JS/声明式执行线程上设置，脚本内
         * 同步请求自动登记；没设置的直调路径（如界面侧一次性请求）
         * 只靠 sharedClient 的 callTimeout 兜底。
         */
        private val currentCallRegistry = ThreadLocal<ActiveCallRegistry?>()

        /** 在执行线程上绑定注册表跑 [block]，结束恢复原值（可嵌套） */
        fun <T> withCallRegistry(registry: ActiveCallRegistry, block: () -> T): T {
            val previous = currentCallRegistry.get()
            currentCallRegistry.set(registry)
            try {
                return block()
            } finally {
                if (previous == null) {
                    currentCallRegistry.remove()
                } else {
                    currentCallRegistry.set(previous)
                }
            }
        }

        /**
         * suspend 版（MusicFree 轮询要挂起）：只许在单线程 dispatcher
         * 上用，挂起期间同线程插队的任务各自绑定/恢复自己的注册表，
         * 与 PaidCallCounter.withSourceSuspend 同口径。
         */
        suspend fun <T> withCallRegistrySuspend(
            registry: ActiveCallRegistry,
            block: suspend () -> T,
        ): T {
            val previous = currentCallRegistry.get()
            currentCallRegistry.set(registry)
            try {
                return block()
            } finally {
                if (previous == null) {
                    currentCallRegistry.remove()
                } else {
                    currentCallRegistry.set(previous)
                }
            }
        }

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
            .writeTimeout(15, TimeUnit.SECONDS)
            // 单请求总上限：readTimeout 只管两次读之间，慢滴水响应
            // （每 14 秒吐一点）能把同步 execute 拖到入口预算耗尽；
            // callTimeout 从发起到读完 body 全程计时，45 秒足够
            // 正常大目录页，超限抛 InterruptedIOException 走中文超时
            .callTimeout(45, TimeUnit.SECONDS)
            // DNS 过滤：域名解析到内网/回环/链路本地一律不连（防 DNS
            // 重绑定打局域网）。198.18/15 假 IP（代理 fake-ip）与
            // 100.64/10 不拦，免得误伤代理用户
            .dns(guardedDns())
            .addNetworkInterceptor { chain ->
                var request = chain.request()
                val initial = request.tag(InitialTarget::class.java)
                if (initial != null) {
                    // https 首跳不许被重定向降级到明文（登录 Cookie 会明文外发）
                    if (initial.https && !request.url.isHttps) {
                        throw IOException("站点跳到明文连接，已拦截")
                    }
                    // 跨域重定向剥脚本/模块自带 Cookie 与 Authorization：
                    // OkHttp 只剥 Authorization 的跨 host 情况，Cookie 头
                    // 会原样带到新域；同域（含子域）保留不误伤
                    if (registrableDomainApprox(request.url.host) !=
                        registrableDomainApprox(initial.host)
                    ) {
                        request = request.newBuilder()
                            .removeHeader("Cookie")
                            .removeHeader("Authorization")
                            .build()
                    }
                }
                val loginCookie = io.github.aaa0820.audiobook.data.SourceData
                    .cookiesFor(
                        initial?.sourceKey ?: "",
                        request.url,
                        // null 是 MusicFree 独立 jar 标记，不能 elvis 成空列表
                        if (initial == null) emptyList() else initial.cookieDomains,
                    )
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
                // 付费计数：网络拦截器每一跳（含重定向/重试）都会进来，
                // 连接已建立、请求即将写出时按这一跳的 host 记一次——
                // 跳到 CDN 不计、api 跳 api 再计、外部地址跳进 api 也计；
                // 上面的降级拦截已抛错的跳走不到这里（没发出不计），
                // DNS/连接/TLS 失败在进拦截器前就断了（没到服务器不计），
                // proceed 之后读超时/5xx 已计（可能已扣分）。无 tag
                // （不经 SyncHttpBridge 的请求）无归属，不计。口径详见
                // data/PaidCallCounter。
                if (initial != null) {
                    PaidCallCounter.recordIfPaid(request.url.host, initial.sourceKey)
                }
                val response = chain.proceed(effective)
                val setCookies = Cookie.parseAll(request.url, response.headers)
                if (setCookies.isNotEmpty() && initial != null) {
                    // 只回存进请求源自己的 jar（yqp 限声明域名），
                    // 任意站点 Set-Cookie 不再污染全局/别的源
                    io.github.aaa0820.audiobook.data.SourceData.saveResponseCookies(
                        initial.sourceKey,
                        initial.cookieDomains,
                        setCookies,
                    )
                }
                response
            }
            .build()
    }
}

/**
 * 一次源入口执行期间的在途 HTTP 注册表：入口超时/协程取消时
 * [cancelAll] 打断同步 execute()。原先只有 withTimeoutOrNull 包
 * 单线程 dispatcher——协程取消打不断阻塞中的 socket 读，超时
 * 返回也要等子协程真结束，卡死请求能把 JS 队列占满整个预算
 * （details 180 秒），后面点集取址全排队干等。
 */
class ActiveCallRegistry {
    private val calls = ConcurrentHashMap.newKeySet<Call>()

    @Volatile
    var cancelled: Boolean = false
        private set

    internal fun register(call: Call) {
        calls.add(call)
        // 取消已发生（超时落在两次请求之间）：新请求立即取消，
        // execute() 会直接抛 Canceled，不再占队列
        if (cancelled) call.cancel()
    }

    internal fun unregister(call: Call) {
        calls.remove(call)
    }

    fun cancelAll() {
        cancelled = true
        calls.forEach { runCatching { it.cancel() } }
    }

    val activeCount: Int get() = calls.size
}

/**
 * 带 HTTP 取消的入口超时：[block] 在单线程 dispatcher 上同步阻塞
 * 跑脚本时，普通 withTimeoutOrNull 取消不了阻塞中的 execute() 且
 * 要等它结束才返回。看门狗协程到点先 cancelAll 打断 socket，
 * block 抛错退出后 withTimeoutOrNull 才按超时返回 null；外部
 * 取消（用户离开页面）经 invokeOnCancellation 同样打断在途请求。
 */
suspend fun <T> withTimeoutCancellingCalls(
    registry: ActiveCallRegistry,
    timeoutMs: Long,
    block: suspend () -> T,
): T? = coroutineScope {
    val startedAtMs = System.currentTimeMillis()
    val deferred = async { block() }
    deferred.invokeOnCompletion { cause ->
        if (cause is kotlinx.coroutines.CancellationException) registry.cancelAll()
    }
    val watchdog = launch {
        delay(timeoutMs)
        registry.cancelAll()
    }
    try {
        withTimeoutOrNull(timeoutMs) { deferred.await() }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (t: Throwable) {
        // 竞态：看门狗取消 HTTP 后 block 抛 Canceled，可能抢在
        // withTimeoutOrNull 到期前冒出来；已到预算就按超时返回
        // null（调用方统一报超时），预算内真错误原样抛
        if (registry.cancelled &&
            System.currentTimeMillis() - startedAtMs >= timeoutMs - 50
        ) {
            null
        } else {
            throw t
        }
    } finally {
        watchdog.cancel()
        deferred.cancel()
    }
}

/** 源请求响应体上限：大目录 JSON/HTML 页远小于此，超限视为异常站 */
private const val MAX_BODY_BYTES = 32 * 1024 * 1024

/**
 * 首跳目标（随请求 tag 走重定向每一跳）：https/host 供降级与跨域
 * 剥头判定，sourceKey 是归属源（付费计数用，空串=无归属不计）。
 */
internal data class InitialTarget(
    val https: Boolean,
    val host: String,
    val sourceKey: String = "",
    /**
     * Cookie 声明域名（yqp：baseUrl/login/allowedHttpHosts 的 host）；
     * null=MusicFree 每插件独立 jar 不限域名；空列表=无声明不注入。
     * sourceKey 同时是 Cookie 作用域（空=无归属，不注入不回存）。
     */
    val cookieDomains: List<String>? = emptyList(),
)

/**
 * yqp 源的 Cookie 声明域名：baseUrl、login url/alternateUrl/checkUrl、
 * login.cookieDomains、allowedHttpHosts 的 host 去重。源脚本请求
 * 声明外域名不带任何 jar Cookie（防借任意源调已登录接口）。
 */
internal fun cookieDomainsForModule(module: YqpModule): List<String> {
    val hosts = mutableListOf<String>()
    fun addUrl(url: String?) {
        val host = url?.trim()?.takeIf { it.isNotEmpty() }
            ?.toHttpUrlOrNull()?.host
        if (host != null && host !in hosts) hosts += host
    }
    addUrl(module.baseUrl)
    module.login?.let { login ->
        addUrl(login.url)
        addUrl(login.alternateUrl)
        addUrl(login.checkUrl)
        login.cookieDomains.forEach { domain ->
            val clean = domain.trim().lowercase().removePrefix(".")
            if (clean.isNotEmpty() && clean !in hosts) hosts += clean
        }
    }
    module.allowedHttpHosts.forEach { host ->
        val clean = host.trim().lowercase().removePrefix(".")
        if (clean.isNotEmpty() && clean !in hosts) hosts += clean
    }
    return hosts
}

/**
 * 内网阻断 DNS：域名解析到内网/回环/链路本地一律不连（防 DNS
 * 重绑定打局域网，IP 字面量同样过此过滤）。198.18/15 假 IP
 * （代理 fake-ip）与 100.64/10 不拦，免误伤代理用户。
 * 源请求与插件/订阅下载共用。
 */
internal fun guardedDns(): Dns = object : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        val allowed = addresses.filterNot { isBlockedAddress(it) }
        if (allowed.isEmpty()) {
            throw UnknownHostException("不允许连接内网地址：$hostname")
        }
        return allowed
    }
}

/** 字面内网 host：localhost/.local/内网 IP 字面量（不触发 DNS） */
internal fun isBlockedHostLiteral(host: String): Boolean {
    val h = host.trim().lowercase().removeSurrounding("[", "]")
    if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local")) return true
    val isIpLiteral = h.contains(':') ||
        h.split('.').let { parts ->
            parts.size == 4 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) }
        }
    if (!isIpLiteral) return false
    return runCatching { isBlockedAddress(InetAddress.getByName(h)) }
        .getOrDefault(true)
}

/**
 * 内网/本机地址判定：回环、链路本地、站点本地（10/172.16/192.168）、
 * 组播、0/8、IPv6 唯一本地 fc00::/7。不拦 198.18/15（代理 fake-ip）
 * 与 100.64/10（运营商 CGNAT），免得误伤代理/移动网络用户。
 */
internal fun isBlockedAddress(address: InetAddress): Boolean {
    if (address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress ||
        address.isAnyLocalAddress
    ) {
        return true
    }
    val bytes = address.address
    if (bytes.size == 4 && bytes[0].toInt() == 0) return true
    // IPv6 唯一本地 fc00::/7（isSiteLocalAddress 只认已废弃的 fec0::/10）
    if (bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC) return true
    return false
}

/**
 * 可注册域近似（末两段）：跨域重定向剥 Cookie 用。co.cn 等多段后缀
 * 会把同后缀不同站算同域（少剥），不误剥正常子域跳转优先。
 * IP 字面量原样返回（不同 IP 即跨域）。
 */
internal fun registrableDomainApprox(host: String): String {
    val h = host.lowercase()
    if (h.contains(':') || h.split('.').all { it.isNotEmpty() && it.all(Char::isDigit) }) {
        return h
    }
    val parts = h.split('.').filter { it.isNotEmpty() }
    return if (parts.size <= 2) h else parts.takeLast(2).joinToString(".")
}

/**
 * 统一请求 options 执行（JS ctx.request/ctx.http.* 与声明式 request 共用）。
 * options = {url, method, query, headers, jsonBody, body, form, contentType}：
 *  - jsonBody 对象序列化 + Content-Type: application/json（字符串原样作 body）
 *  - form 对象转 application/x-www-form-urlencoded
 *  - body 字符串原样、对象序列化为 JSON
 * HTTP 非 2xx 不抛（调用方/脚本自己判断）；连接失败抛中文 IllegalStateException。
 *
 * sourceKey 是归属源 key（付费计数用）：有 InstalledSource 的调用处
 * 传 source.key；不传时靠 PaidCallCounter.withSource 的线程上下文
 * 兜底（须设在执行 HTTP 的线程上），都没有则付费请求不计数。
 */
object SourceHttp {

    fun executeOptions(
        module: YqpModule,
        options: JSONObject,
        sourceKey: String = "",
        unrestrictedCookieJar: Boolean = false,
    ): SyncHttpResponse {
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
            SyncHttpBridge(
                module,
                sourceKey = sourceKey,
                unrestrictedCookieJar = unrestrictedCookieJar,
            )
                .request(method, url, query, body, contentType, headers)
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

}

/** 错误文案里的域名：剥 scheme/路径/查询，剥空回退原串 */
internal fun hostOf(url: String): String =
    url.substringAfter("://", url).substringBefore('/').substringBefore('?')
        .ifEmpty { url }
