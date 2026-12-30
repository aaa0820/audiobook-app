package io.github.aaa0820.audiobook.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import io.github.aaa0820.audiobook.source.JsPriority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.TreeSet
import java.util.concurrent.Executors

/**
 * 预缓冲缓存（用户 2026-12-24 定：听一集时自动缓冲后面几集）。
 *
 * 策略：
 * - 播放当前集时后台预取后面 N 集（设置可调 关/1/3/5，默认 3）：
 *   先 resolveAudio 拿直链+请求头，再用 Media3 DownloadManager 把音频
 *   预下载进 SimpleCache，下一集播放走 CacheDataSource 秒开不断流。
 * - 直链可能过期：预取到的地址带时间戳缓存，临播时超过 10 分钟
 *   重新 resolveAudio 校验刷新（见 [PrefetchManager.freshAudio]）；
 *   已下载进缓存的音频按 customCacheKey=bookId:chapterIndex 命中，
 *   不依赖直链是否过期。
 * - 流量保护：仅 Wi-Fi 预缓冲默认开；流量下只预取地址不下音频，
 *   不偷跑流量（设置里可关，关了流量下也下载）。
 * - 缓存上限设置可调（200MB/500MB/1GB/2GB，默认 500MB），
 *   MutableLruEvictor 按最近使用 LRU 自动清理最旧的，调小立即修剪；
 *   换书/跳集取消无关预取（removeDownload），已完成的留在缓存里待 LRU。
 * - 请求头（Referer 等防盗链）按 URL 注册表经 OkHttp 拦截器注入，
 *   预下载与播放共用同一上游工厂，口径一致。
 */
/**
 * 可调上限的 LRU 淘汰器：Media3 自带 LeastRecentlyUsedCacheEvictor
 * 上限构造时写死、改设置没法生效，故按同口径自实现——
 * 按 CacheSpan.lastTouchTimestamp 从旧到新淘汰，写入前腾够空间；
 * [setMaxBytes] 调小上限时立即把超出部分清掉。
 */
class MutableLruEvictor(maxBytes: Long) : CacheEvictor {
    @Volatile
    var maxBytes: Long = maxBytes
        private set

    private val spans = TreeSet<CacheSpan> { a, b ->
        var d = a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp)
        if (d == 0) d = a.key.compareTo(b.key)
        if (d == 0) d = a.position.compareTo(b.position)
        if (d == 0) d = a.length.compareTo(b.length)
        d
    }
    private var currentSize = 0L
    private var cache: Cache? = null

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    @Synchronized
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        this.cache = cache
        if (spans.add(span) && span.length > 0) currentSize += span.length
    }

    @Synchronized
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (spans.remove(span) && span.length > 0) currentSize -= span.length
    }

    @Synchronized
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        spans.remove(oldSpan)
        spans.add(newSpan)
    }

    @Synchronized
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        this.cache = cache
        evict(cache, if (length > 0) length else 0L)
    }

    /**
     * 改上限；调小时按 LRU 清掉超出部分，不等下次写入。
     * 修剪是文件删除，调用方多在主线程（设置收集/改设置），
     * 故上限立即生效、删除动作丢后台串行执行，不顿主线程。
     */
    fun setMaxBytes(bytes: Long) {
        synchronized(this) { maxBytes = bytes }
        val c = synchronized(this) { cache } ?: return
        trimExecutor.execute { synchronized(this) { evict(c, 0L) } }
    }

    private fun evict(cache: Cache, requiredSpace: Long) {
        // removeSpan 会回调 onSpanRemoved 更新 currentSize/spans；
        // 被锁定的 span（正在播）删不掉时跳过它继续淘汰后面的，
        // 原先一遇锁定就停，缓存可长期超上限
        for (span in spans.toList()) {
            if (currentSize + requiredSpace <= maxBytes) break
            runCatching { cache.removeSpan(span) }
        }
    }

    private companion object {
        val trimExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "cache-trim").apply { isDaemon = true }
        }
    }
}

object PrefetchCache {
    /** 默认缓存上限 500MB（设置可调 200MB/500MB/1GB/2GB） */
    const val DEFAULT_MAX_CACHE_BYTES = 500L * 1024 * 1024

    private var cache: SimpleCache? = null
    private var evictor: MutableLruEvictor? = null

    @Volatile
    var maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES
        private set

    /**
     * 请求头注册表限容：逐集注册只增不减，长会话无上限累积。
     * 与落盘地址表同上限 300，LRU 淘汰最旧。
     */
    const val MAX_HEADER_ENTRIES = 300

    private val headerRegistry = HeaderRegistry(MAX_HEADER_ENTRIES)

    fun registerHeaders(url: String, headers: Map<String, String>) {
        headerRegistry.register(url, headers)
    }

    private fun cacheDir(context: Context) = File(context.cacheDir, "prefetch-cache")

    @Synchronized
    fun getCache(context: Context): SimpleCache =
        cache ?: SimpleCache(
            cacheDir(context),
            MutableLruEvictor(maxCacheBytes).also { evictor = it },
            StandaloneDatabaseProvider(context),
        ).also { cache = it }

    /** 设置改缓存上限：未建缓存先记下，建时生效；已建的立即按新上限 LRU 修剪 */
    @Synchronized
    fun setMaxCacheBytes(bytes: Long) {
        maxCacheBytes = bytes
        evictor?.setMaxBytes(bytes)
    }

    /** 当前缓存真实占用字节（设置页显示/清理后归零按此读） */
    @Synchronized
    fun usageBytes(context: Context): Long {
        cache?.let { return it.cacheSpace }
        val dir = cacheDir(context)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * 清空预缓冲缓存：逐 key removeResource 真删。
     * 调用方先取消 DownloadManager 下载（见 PrefetchManager.clearCache），
     * 免得清完又被未完成下载写回来。
     */
    @Synchronized
    fun clear(context: Context, keepKey: String? = null) {
        val c = cache
        if (c != null) {
            // 正在播的集不删：播放器正读它的缓存 span，删了出错停播
            c.keys.toList().filter { it != keepKey }
                .forEach { key -> runCatching { c.removeResource(key) } }
        } else if (keepKey == null) {
            cacheDir(context).deleteRecursively()
        }
    }

    /**
     * 上游共享 OkHttp 客户端：播放与预下载共用同一连接池。
     * 原先每次 upstreamFactory() 新建 client，预下载刚建好的 TLS 连接
     * 播放用不上、点集还要重新握手（同 CDN 多 1-2 个 RTT）。
     */
    private val sharedUpstreamClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // 老 CDN 对 HTTP/2 支持差会直接断流，音频流走 HTTP/1.1 足够稳
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val headers = headerRegistry.lookup(request.url.toString())
                // 登录 Cookie：applyTo 含 audio 的源，音频请求对匹配域名带 Cookie
                val cookie = io.github.aaa0820.audiobook.data.SourceData
                    .audioCookieHeader(request.url.host).takeIf { request.url.isHttps }
                if (headers.isNullOrEmpty() && cookie == null) {
                    chain.proceed(request)
                } else {
                    val builder = request.newBuilder()
                    headers?.forEach { (k, v) -> builder.header(k, v) }
                    // 元气约定：插件 Cookie 与登录 Cookie 合并、同名登录新值优先
                    val mergedCookie = io.github.aaa0820.audiobook.data
                        .mergeCookieHeaders(
                            headers?.entries
                                ?.firstOrNull { it.key.equals("Cookie", ignoreCase = true) }
                                ?.value ?: request.header("Cookie"),
                            cookie,
                        )
                    if (mergedCookie != null) {
                        builder.header("Cookie", mergedCookie)
                    }
                    chain.proceed(builder.build())
                }
            }
            .build()
    }

    /** 上游 OkHttp 工厂：拦截器按 URL 注入源给的请求头 */
    fun upstreamFactory(): DataSource.Factory {
        return OkHttpDataSource.Factory(sharedUpstreamClient)
            .setUserAgent(
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "Chrome/131.0.0.0 Mobile Safari/537.36",
            )
    }

    /** 播放数据源：先读预缓冲缓存，未命中走网络；缓存出错忽略缓存不卡播放 */
    fun cacheDataSourceFactory(context: Context): DataSource.Factory =
        CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(upstreamFactory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /**
     * 缓存 key 按音质分开：标准档沿用旧 key（已有缓存/下载不丢），
     * 高清/无损优先加后缀，切换音质不命中旧档音频缓存。
     */
    fun cacheKey(
        bookId: String,
        chapterIndex: Int,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): String = if (quality == io.github.aaa0820.audiobook.data.AudioQuality.Standard) {
        "$bookId:$chapterIndex"
    } else {
        "$bookId:$chapterIndex@${quality.name.lowercase()}"
    }

    /**
     * 该集音频是否已完整进 SimpleCache：内容长度已知且 spans 覆盖
     * [0, contentLength) 才算。只缓冲一部分不算——剩余部分还要走
     * 上游，地址过期照样播不了，不能拿旧地址硬播。
     */
    fun isFullyCached(context: Context, key: String): Boolean = runCatching {
        val cache = getCache(context)
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        length > 0 && cache.isCached(key, 0L, length)
    }.getOrDefault(false)

    /** 内容长度是否已知：已知却没全覆盖 = 缓存被 LRU 淘汰过一部分，不能假装全缓冲 */
    fun hasKnownContentLength(context: Context, key: String): Boolean = runCatching {
        ContentMetadata.getContentLength(getCache(context).getContentMetadata(key)) > 0
    }.getOrDefault(false)

    /** 该集内容总字节（未知为 -1）：部分缓冲覆盖估算用 */
    fun contentLength(context: Context, key: String): Long = runCatching {
        ContentMetadata.getContentLength(getCache(context).getContentMetadata(key))
    }.getOrDefault(-1L)

    /** 该集已缓存区间 [start, end) 列表：播放中攒的 50 秒前缓冲也在这里 */
    fun cachedSpans(context: Context, key: String): List<Pair<Long, Long>> = runCatching {
        getCache(context).getCachedSpans(key)
            .filter { it.length > 0 }
            .map { it.position to (it.position + it.length) }
    }.getOrDefault(emptyList())
}

/**
 * 部分缓冲免取址门槛：落点后至少已缓存这么多字节才敢先播后补。
 * 原 256KB 对低码率源太高：32kbps 播放器攒满 50 秒缓冲也只有约
 * 200KB，播过的集地址一过期就被判「没缓存」重新走源取址干等几秒
 * （2026-12-28 用户「缓存过的也要加载几秒」）。64KB 约 8-16 秒音频，
 * 远超起播门槛 0.35 秒，旧地址真过期播到区间尾有自愈重试兜底。
 */
const val PARTIAL_CACHE_MIN_AHEAD_BYTES = 64L * 1024

/**
 * 部分缓冲是否覆盖起播落点：按时长比例估算落点字节（有声书多为恒定码率，
 * 估算够用），落点所在缓存区间往后至少还有
 * [PARTIAL_CACHE_MIN_AHEAD_BYTES]（或已到集尾）才算覆盖。
 * 时长/总长未知时只认 0 秒落点且开头区间够长。
 * 纯函数，单测直接验（2026-12-27「缓冲过了每次点进去还要缓冲」）。
 */
internal fun partialCacheCoversStart(
    contentLength: Long,
    durationSec: Int,
    startSec: Int,
    spans: List<Pair<Long, Long>>,
): Boolean {
    if (spans.isEmpty()) return false
    val startByte = when {
        startSec <= 0 -> 0L
        contentLength > 0 && durationSec > 0 ->
            (contentLength * startSec / durationSec).coerceIn(0L, contentLength)
        else -> return false
    }
    val span = spans.firstOrNull { startByte >= it.first && startByte < it.second }
        ?: return false
    val ahead = span.second - startByte
    val remaining = if (contentLength > 0) contentLength - startByte else Long.MAX_VALUE
    return ahead >= minOf(PARTIAL_CACHE_MIN_AHEAD_BYTES, remaining)
}

enum class PrefetchStatus {
    /** 只预取了地址（流量保护，未下音频） */
    AddressOnly,

    /** 排队/下载中 */
    Downloading,

    /** 已缓冲完，下一集秒开 */
    Cached,
    Failed,
}

data class PrefetchState(
    val status: PrefetchStatus,
    /** 0..100，DownloadManager 报的百分比；未知为 -1 */
    val percent: Float = -1f,
)

/** 预取到的直链（带时间戳，临播校验过期） */
data class ResolvedAudio(
    val audio: ChapterAudio,
    val resolvedAtMs: Long,
)

class PrefetchManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scheduleJob: Job? = null
    /** 最近一次调度的仅 Wi-Fi 设置：网络变化回调据此暂停/恢复预下载 */
    @Volatile private var wifiOnlyPrefetch = false
    @Volatile private var networkCallbackRegistered = false
    // 地址表进程内共享：界面与服务各有一个 PrefetchManager 实例，
    // 原先各存一份、落盘文件后写覆盖先写，服务兜底连播时读到的是
    // 自己那份旧快照（界面刚预解析的下一集地址看不见，兜底白等重试）
    private val resolved: ConcurrentHashMap<String, ResolvedAudio>
        get() = sharedResolved
    /**
     * 已解析地址落盘（filesDir/resolved-audio.json，上限 300 条）：
     * 原先只在内存，进程被杀/重启后地址全丢——音频明明在 SimpleCache 里，
     * 点集还要先等源 JS 重新取址才 prepare，这就是「缓冲过了还要缓冲」
     * 的另一半根因。落盘后重启可凭旧地址+缓存区间直接起播，
     * TTL 过期口径不变（peekResolved 仍按时间戳判过期），
     * 旧地址只在全/部分缓冲命中时作上游续拉用，失效有重试兜底。
     */
    private val resolvedFile = File(context.filesDir, "resolved-audio.json")
    private var resolvedLoaded: Boolean
        get() = sharedResolvedLoaded
        set(value) { sharedResolvedLoaded = value }

    private fun ensureResolvedLoaded() {
        if (resolvedLoaded) return
        // 锁共享表而非实例：两个 Manager 并发首读时后到者等读完，
        // 不许看到 loaded=true 却读到半空表
        synchronized(sharedResolved) {
        if (resolvedLoaded) return
        resolvedLoaded = true
        runCatching {
            if (!resolvedFile.isFile) return
            val arr = JSONArray(resolvedFile.readText())
            val nowMs = System.currentTimeMillis()
            val cutoff = nowMs - RESOLVED_DISK_MAX_AGE_MS
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val at = o.optLong("at")
                // 未来时间戳（时钟回拨/文件损坏）直接失效：
                // 原先 age 为负恒小于 TTL，地址永不过期
                if (at < cutoff || at > nowMs) continue
                val headers = mutableMapOf<String, String>()
                o.optJSONObject("headers")?.let { h ->
                    h.keys().forEach { k -> headers[k] = h.optString(k) }
                }
                val key = o.optString("key")
                val url = o.optString("url")
                if (key.isEmpty() || url.isEmpty()) continue
                resolved.putIfAbsent(
                    key,
                    ResolvedAudio(
                        ChapterAudio(
                            chapterIndex = o.optInt("idx"),
                            url = url,
                            headers = headers,
                            durationSec = o.optInt("dur"),
                            actualQuality = o.optString("q", "源默认"),
                        ),
                        at,
                    ),
                )
                PrefetchCache.registerHeaders(url, headers)
            }
        }
        }
    }

    private fun persistResolved() {
        // 串行落盘 + 执行时取快照 + 合并排队：原先每次 put 都 launch
        // 并发 writeText 同一文件，互相截断成坏 JSON、旧快照覆盖新地址；
        // clearCache 删文件后排队中的旧写还会把地址表复活
        if (!persistQueued.compareAndSet(false, true)) return
        persistExecutor.execute {
            persistQueued.set(false)
            val snapshot = resolved.entries
                .sortedByDescending { it.value.resolvedAtMs }
                .take(RESOLVED_DISK_MAX_ENTRIES)
            runCatching {
                val arr = JSONArray()
                snapshot.forEach { (key, r) ->
                    arr.put(
                        JSONObject()
                            .put("key", key)
                            .put("idx", r.audio.chapterIndex)
                            .put("url", r.audio.url)
                            .put("dur", r.audio.durationSec)
                            .put("q", r.audio.actualQuality)
                            .put("at", r.resolvedAtMs)
                            .put(
                                "headers",
                                JSONObject().also { h ->
                                    r.audio.headers.forEach { (k, v) -> h.put(k, v) }
                                },
                            ),
                    )
                }
                // 原子写：先写临时文件再改名，进程被杀不留半截 JSON
                val tmp = File(resolvedFile.parentFile, resolvedFile.name + ".tmp")
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(resolvedFile)) {
                    resolvedFile.writeText(arr.toString())
                    tmp.delete()
                }
            }
        }
    }

    /** 登记地址统一入口：内存+落盘+请求头注册，三处不漏 */
    private fun putResolved(key: String, audio: ChapterAudio) {
        ensureResolvedLoaded()
        resolved[key] = ResolvedAudio(audio, System.currentTimeMillis())
        // 内存表与落盘同上限：原先内存无上限，长会话逐集累积不释放
        if (resolved.size > RESOLVED_DISK_MAX_ENTRIES) {
            resolved.entries.sortedBy { it.value.resolvedAtMs }
                .take(resolved.size - RESOLVED_DISK_MAX_ENTRIES)
                .forEach { resolved.remove(it.key) }
        }
        PrefetchCache.registerHeaders(audio.url, audio.headers)
        persistResolved()
    }
    private val activeKeys = ConcurrentHashMap.newKeySet<String>()
    /**
     * 用户手动下载的 key：与预缓冲同一 DownloadManager/缓存，
     * 但不被预取调度取消。进程内共享（界面/服务两个 Manager
     * 同一份），重启后由 currentDownloadStates/warmUp 从
     * DownloadManager 索引恢复登记。
     */
    private val manualKeys: MutableSet<String>
        get() = sharedManualKeys

    /** 状态回调（UI 层镜像到 Compose state）：key=bookId:chapterIndex */
    var onStateChanged: ((String, PrefetchState?) -> Unit)? = null

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * 状态回调统一切主线程：下载监听/预取协程在后台线程触发，
     * UI 侧回调里改 Compose state 与普通集合（manualDownloadKeys），
     * 后台直改与主线程读写竞态。
     */
    private fun emitState(key: String, state: PrefetchState?) {
        val cb = onStateChanged ?: return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            cb(key, state)
        } else {
            mainHandler.post { cb(key, state) }
        }
    }

    private val downloadManager: DownloadManager by lazy {
        DownloadManager(
            context,
            StandaloneDatabaseProvider(context),
            PrefetchCache.getCache(context),
            PrefetchCache.upstreamFactory(),
            Executors.newFixedThreadPool(1),
        ).apply {
            // 只并行下 1 集：2 路预下载全速抢带宽，当前集起播/缓冲被拖慢
            maxParallelDownloads = 1
            addListener(object : DownloadManager.Listener {
                override fun onDownloadChanged(
                    downloadManager: DownloadManager,
                    download: Download,
                    finalException: Exception?,
                ) {
                    val key = download.request.id
                    val state = when (download.state) {
                        Download.STATE_COMPLETED ->
                            PrefetchState(PrefetchStatus.Cached, 100f)
                        Download.STATE_FAILED ->
                            PrefetchState(PrefetchStatus.Failed)
                        Download.STATE_REMOVING -> null
                        else -> PrefetchState(
                            PrefetchStatus.Downloading,
                            download.percentDownloaded,
                        )
                    }
                    // 下载完成/失败即摘 activeKeys：留着的话切集 schedule 会把
                    // 刚预缓冲好的那集当无关预取 removeDownload 删掉重下
                    if (download.state == Download.STATE_COMPLETED ||
                        download.state == Download.STATE_FAILED
                    ) activeKeys.remove(key)
                    emitState(key, state)
                }

                override fun onDownloadRemoved(
                    downloadManager: DownloadManager,
                    download: Download,
                ) {
                    emitState(download.request.id, null)
                }
            })
            resumeDownloads()
        }
    }

    private fun isWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * 网络变化监听（仅 Wi-Fi 预缓冲开时注册一次）：原先 wifi 只在
     * 入队时采样一次，下载中途切 4G（出门/路由器掉线）预下载照样
     * 用流量下完几集。切走 Wi-Fi 时给预取任务 setStopReason 暂停
     * （手动下载不在 activeKeys、不受影响），Wi-Fi 回来清 stopReason
     * 自动续下；已下部分留在缓存里不重下。
     */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(
            network: android.net.Network,
            caps: NetworkCapabilities,
        ) {
            applyWifiGate()
        }

        override fun onLost(network: android.net.Network) {
            applyWifiGate()
        }
    }

    private fun ensureNetworkCallback() {
        if (networkCallbackRegistered) return
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(networkCallback)
            networkCallbackRegistered = true
        }
    }

    private fun applyWifiGate() {
        if (!wifiOnlyPrefetch || activeKeys.isEmpty()) return
        val wifi = isWifi()
        activeKeys.forEach { key ->
            runCatching {
                downloadManager.setStopReason(
                    key,
                    if (wifi) Download.STOP_REASON_NONE else STOP_REASON_WIFI_LOST,
                )
            }
        }
        DiagLog.log("prefetch wifiGate wifi=$wifi keys=${activeKeys.size}")
    }

    /**
     * 预取 [fromChapter] 后面 [count] 集。换书/跳集时再次调用即取消
     * 不在新范围内的未完成预取；count=0 表示关预缓冲（全取消）。
     * [provider] 是源 resolveAudio（第二阶段注入），未注入时不做事。
     */
    fun schedule(
        bookId: String,
        fromChapter: Int,
        count: Int,
        lastChapterIndex: Int,
        wifiOnly: Boolean,
        provider: (suspend (String, Int) -> ChapterAudio?)?,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ) {
        scheduleJob?.cancel()
        wifiOnlyPrefetch = wifiOnly
        if (wifiOnly) {
            ensureNetworkCallback()
        } else if (activeKeys.isNotEmpty()) {
            // 关掉仅 Wi-Fi：之前被 Wi-Fi 门暂停的预取立即恢复
            // （activeKeys 空时不碰 downloadManager，免无谓初始化）
            activeKeys.forEach { key ->
                runCatching { downloadManager.setStopReason(key, Download.STOP_REASON_NONE) }
            }
        }
        val wanted = (1..count)
            .map { fromChapter + it }
            .filter { it <= lastChapterIndex }
            .map { PrefetchCache.cacheKey(bookId, it, quality) }
            .toSet()
        // 取消无关预取（换书/跳集/关预缓冲），已完成的留缓存待 LRU：
        // removeDownload 会删已下数据，已完成的一律不删（只摘登记），
        // 否则切到刚预缓冲好的那集反而把它的缓存删掉白白重下流量
        activeKeys.filter { it !in wanted }.forEach { key ->
            val completed = runCatching {
                downloadManager.downloadIndex.getDownload(key)?.state ==
                    Download.STATE_COMPLETED
            }.getOrDefault(false)
            if (!completed) {
                runCatching { downloadManager.removeDownload(key) }
                emitState(key, null)
            }
            activeKeys.remove(key)
        }
        if (count <= 0 || provider == null || wanted.isEmpty()) return
        scheduleJob = scope.launch {
            // 让当前集先起播攒缓冲：预取的取址（源 JS 单线程串行）与下载
            // 都不跟点集抢前几秒；一集几分钟，晚 3 秒预取无影响
            kotlinx.coroutines.delay(PREFETCH_START_DELAY_MS)
            // 预取一集：地址拿到（或已全缓冲）返回 true，取址失败 false。
            // 失败必须留诊断日志：原先静默 continue，2026-12-30 日志里
            // 428 集预取没备好毫无痕迹，集尾才发现、连播干等取址+换源
            suspend fun prefetchOne(index: Int): Boolean {
                // 点集取消调度后不再预取下一集（原先 runCatching 吞
                // CancellationException，取消后还会逐集取址/加下载）
                currentCoroutineContext().ensureActive()
                val key = PrefetchCache.cacheKey(bookId, index, quality)
                // 已完整缓冲/地址未过期：不重复走源取址（JS 单线程，
                // 重复取址会堵住用户点集的取址排队）
                if (cachedAudio(bookId, index, quality) != null) {
                    emitState(key, PrefetchState(PrefetchStatus.Cached, 100f))
                    return true
                }
                // 预取取址明确低优先级（只此一处）：排队中的预取不堵
                // 点集 High 取址，注入方不用再包装一层
                var resolveError: String? = null
                val audio = peekResolved(bookId, index, ADDRESS_TTL_MS, quality)
                    ?: try {
                        withContext(JsPriority.Low) { provider(bookId, index) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        resolveError = t.message
                        null
                    }
                if (audio == null) {
                    DiagLog.log(
                        "prefetch resolve fail idx=$index err=${resolveError ?: "null"}",
                    )
                    return false
                }
                currentCoroutineContext().ensureActive()
                putResolved(key, audio)
                // 已手动下载/下载中：不重复 addDownload 冲掉其状态
                if (key in manualKeys) return true
                // 每集入队前重查网络：取址要几秒~几十秒，采样一次的
                // wifi 结论到入队时可能已切 4G（中途切换另有回调暂停）
                if (wifiOnly && !isWifi()) {
                    // 流量保护：只预取地址，不下音频
                    emitState(key, PrefetchState(PrefetchStatus.AddressOnly))
                    return true
                }
                activeKeys.add(key)
                emitState(key, PrefetchState(PrefetchStatus.Downloading, 0f))
                runCatching {
                    downloadManager.addDownload(
                        DownloadRequest.Builder(key, Uri.parse(audio.url))
                            .setCustomCacheKey(key)
                            .setData(DOWNLOAD_DATA_PREFETCH)
                            .build(),
                    )
                }.onFailure {
                    emitState(key, PrefetchState(PrefetchStatus.Failed))
                }
                return true
            }
            var nextReady = true
            for (index in (fromChapter + 1)..minOf(fromChapter + count, lastChapterIndex)) {
                val ok = prefetchOne(index)
                if (index == fromChapter + 1) nextReady = ok
            }
            // 下一集取址失败在本集播完前退避重试（只重试紧邻下一集，
            // 不逐集重试堵 JS 队列）：原先失败就放弃、集尾推进时才
            // 重新取址，源站卡死一次连播就干等满 HTTP 超时再换源。
            // 调度被点集/切集取消时 delay 随之取消，不复活
            if (!nextReady && fromChapter + 1 <= lastChapterIndex) {
                for ((round, retryDelayMs) in
                    NEXT_EPISODE_RETRY_DELAYS_MS.withIndex()) {
                    kotlinx.coroutines.delay(retryDelayMs)
                    currentCoroutineContext().ensureActive()
                    DiagLog.log(
                        "prefetch resolve retry idx=${fromChapter + 1} " +
                            "round=${round + 1}",
                    )
                    if (prefetchOne(fromChapter + 1)) break
                }
            }
        }
    }

    /**
     * 启动预热（IO 线程调用）：落盘地址表读入、DownloadManager 与
     * SimpleCache 初始化都提前做，第一次点缓存集不付这笔初始化等待。
     */
    fun warmUp() {
        ensureResolvedLoaded()
        runCatching {
            restoreDownloadRegistration(downloadManager.currentDownloads)
        }
        runCatching { PrefetchCache.getCache(context) }
    }

    /**
     * 从 DownloadManager 索引恢复下载登记（重启后 manualKeys
     * 原先为空：手动下载会被预取调度当无关任务取消/重复添加，
     * 已完成手动缓存会被 invalidateResolved 当预缓冲删掉）。
     * 按 DownloadRequest.data 区分手动/预取；旧版本无标记的
     * 按手动保护（宁可不取消，不误删用户下载）。失败/移除中
     * 不登记，允许预取重试。
     */
    private fun restoreDownloadRegistration(downloads: List<Download>) {
        for (download in downloads) {
            if (download.state == Download.STATE_FAILED ||
                download.state == Download.STATE_REMOVING
            ) continue
            val key = download.request.id
            if (isManualDownloadData(download.request.data)) {
                manualKeys.add(key)
                activeKeys.remove(key)
            } else if (download.state != Download.STATE_COMPLETED) {
                activeKeys.add(key)
            }
        }
    }

    /** 用户点集取址前取消排队中的预取调度，给当前集取址让 JS 队列 */
    fun cancelSchedule() {
        scheduleJob?.cancel()
        scheduleJob = null
    }

    /** 缓存真实占用（字节） */
    fun cacheUsageBytes(): Long = PrefetchCache.usageBytes(context)

    /**
     * 清理缓存：先取消全部预下载并清状态，再真删缓存文件，
     * 返回清理后占用（应为 0）。已缓冲标识随状态回调一并清掉。
     */
    fun clearCache(keepKey: String? = null): Long {
        scheduleJob?.cancel()
        runCatching {
            downloadManager.currentDownloads.map { it.request.id }
                .filter { it != keepKey }
                .forEach { id -> runCatching { downloadManager.removeDownload(id) } }
        }
        (activeKeys + manualKeys).filter { it != keepKey }
            .forEach { key -> emitState(key, null) }
        activeKeys.removeAll { it != keepKey }
        manualKeys.removeAll { it != keepKey }
        ensureResolvedLoaded()
        // 正在播的集地址保留，清缓存不清到停播
        resolved.keys.removeAll { it != keepKey }
        persistResolved()
        PrefetchCache.clear(context, keepKey)
        return PrefetchCache.usageBytes(context)
    }

    /**
     * 手动下载一集（详情目录/播放器「下载本集」）：与预缓冲同一
     * DownloadManager + SimpleCache、同一 customCacheKey，下载完播放秒开；
     * 状态经 onStateChanged 回调（Downloading 百分比 / Cached / Failed）。
     * 调用方先 resolveAudio 拿直链+请求头（见 AppViewModel.toggleDownload）。
     */
    fun downloadChapter(
        bookId: String,
        chapterIndex: Int,
        audio: ChapterAudio,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ) {
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        putResolved(key, audio)
        manualKeys.add(key)
        // 已是预取任务时转手动管理，免得换书/跳集调度把它取消掉
        activeKeys.remove(key)
        emitState(key, PrefetchState(PrefetchStatus.Downloading, 0f))
        runCatching {
            downloadManager.addDownload(
                DownloadRequest.Builder(key, Uri.parse(audio.url))
                    .setCustomCacheKey(key)
                    .setData(DOWNLOAD_DATA_MANUAL)
                    .build(),
            )
        }.onFailure {
            manualKeys.remove(key)
            emitState(key, PrefetchState(PrefetchStatus.Failed))
        }
    }

    /** 删除手动下载（连缓存内容一起删，DownloadManager 负责清理） */
    fun removeDownload(
        bookId: String,
        chapterIndex: Int,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ) {
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        manualKeys.remove(key)
        activeKeys.remove(key)
        runCatching { downloadManager.removeDownload(key) }
        emitState(key, null)
    }

    /**
     * 启动时恢复下载状态：读 DownloadManager 索引里已有任务
     * （含上次进程留下的已完成/未完成），key -> 状态。
     * 未完成任务 DownloadManager.resumeDownloads 会自动续下。
     */
    fun currentDownloadStates(): Map<String, PrefetchState> = runCatching {
        val downloads = downloadManager.currentDownloads
        restoreDownloadRegistration(downloads)
        downloads.associate { download ->
            val state = when (download.state) {
                Download.STATE_COMPLETED -> PrefetchState(PrefetchStatus.Cached, 100f)
                Download.STATE_FAILED -> PrefetchState(PrefetchStatus.Failed)
                else -> PrefetchState(PrefetchStatus.Downloading, download.percentDownloaded)
            }
            download.request.id to state
        }
    }.getOrDefault(emptyMap())

    /**
     * 临播取地址：预取地址未过期（10 分钟内）直接用，过期或没有
     * 重新 resolveAudio 校验刷新。已缓冲进缓存的集播放时按
     * customCacheKey 命中缓存，地址过期也不影响秒开。
     */
    /**
     * 播放失败回滚：失效这一集的地址缓存，下次播放重新 resolveAudio 取址；
     * 预缓冲可能把坏响应（防盗链错误页等）写进 SimpleCache，播放先读缓存
     * 会一直 Source error，一并清掉该集缓存 span（手动下载已完成的不动）。
     */
    fun invalidateResolved(
        bookId: String,
        chapterIndex: Int,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
        keepAudioCache: Boolean = false,
    ) {
        ensureResolvedLoaded()
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        resolved.remove(key)
        persistResolved()
        val manualCompleted = key in manualKeys && runCatching {
            downloadManager.currentDownloads.any {
                it.request.id == key && it.state == Download.STATE_COMPLETED
            }
        }.getOrDefault(false)
        // keepAudioCache：旧地址过期播到缓存区间尾出错时只失效地址、
        // 保留已缓冲音频，重新取址后按同 key 命中缓存续播不重缓冲
        if (!manualCompleted && !keepAudioCache) {
            activeKeys.remove(key)
            runCatching { downloadManager.removeDownload(key) }
            runCatching { PrefetchCache.getCache(context).removeResource(key) }
            emitState(key, null)
        }
    }

    /**
     * 源导入/更新后失效该源全部地址缓存：bookId 形如 "$sourceKey|$bookUrl"，
     * resolved key 为 "$bookId:$chapterIndex"，按 "$sourceKey|" 前缀清。
     * 不清的话更新源后 10 分钟内仍拿旧源解析的坏地址播。
     */
    fun invalidateResolvedForSource(sourceKey: String) {
        ensureResolvedLoaded()
        resolvedKeysForSource(resolved.keys, sourceKey).forEach { resolved.remove(it) }
        persistResolved()
    }

    /** 查已解析地址缓存（未过期才返回）；手动下载等直调路径复用，省付费调用 */
    fun peekResolved(
        bookId: String,
        chapterIndex: Int,
        ttlMs: Long,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): ChapterAudio? {
        ensureResolvedLoaded()
        val cached = resolved[PrefetchCache.cacheKey(bookId, chapterIndex, quality)]
            ?: return null
        return cached.audio.takeIf {
            resolvedAddressFresh(
                cached.resolvedAtMs, System.currentTimeMillis(), ttlMs,
            )
        }
    }

    /** 登记已解析地址进缓存（直调 resolveAudio 后回填，后续播放/下载复用） */
    fun storeResolved(
        bookId: String,
        chapterIndex: Int,
        audio: ChapterAudio,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ) {
        putResolved(PrefetchCache.cacheKey(bookId, chapterIndex, quality), audio)
    }

    /**
     * 已完整缓冲的集直接给可播地址，跳过 resolveAudio：
     * 原先地址超过 TTL（免费源 10 分钟）或重启后内存地址缓存为空，
     * 明明音频全在 SimpleCache 里，还要先等源重新取址才 prepare，
     * 这就是「缓冲过的再点还要转圈」的主因。地址只作 MediaItem 的
     * uri 占位，CacheDataSource 按 customCacheKey 命中全缓存不走上游，
     * 过期地址也无妨；优先用内存里旧地址，其次 DownloadManager 索引里
     * 已完成任务的原始 uri（重启后仍在），都没有才用占位 uri。
     * 未完整缓冲返回 null，照旧 freshAudio 取址。
     */
    fun cachedAudio(
        bookId: String,
        chapterIndex: Int,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): ChapterAudio? {
        ensureResolvedLoaded()
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        val completed = runCatching {
            downloadManager.currentDownloads.firstOrNull {
                it.request.id == key && it.state == Download.STATE_COMPLETED
            }
        }.getOrNull()
        val fullyCached = PrefetchCache.isFullyCached(context, key)
        // 已完成任务只在内容长度未知时作全缓冲证据；长度已知却没全覆盖
        // 说明缓存被淘汰过，必须重新取址走上游补齐
        if (!fullyCached &&
            !(completed != null && !PrefetchCache.hasKnownContentLength(context, key))
        ) {
            return null
        }
        val stale = resolved[key]?.audio
        return ChapterAudio(
            chapterIndex = chapterIndex,
            url = stale?.url ?: completed?.request?.uri?.toString()
                ?: "https://cache.invalid/$key",
            headers = stale?.headers ?: emptyMap(),
            durationSec = stale?.durationSec ?: 0,
            actualQuality = stale?.actualQuality ?: "缓存",
        )
    }

    /**
     * 部分缓冲免取址：当前集只播过一段（播放器只往前攒约 50 秒，
     * 没预下载就不是全缓冲），原先 cachedAudio 只认全缓冲，
     * 地址一过期（10 分钟）/重启就重新走源取址干等。
     * 落点已被缓存区间覆盖且有旧地址（内存/落盘/下载索引）时
     * 直接用旧地址起播：落点读缓存秒出声，播出区间后上游续拉；
     * 旧地址真过期会在区间尾报错，UI 侧重试一次重新取址、
     * 保留缓存区间续播（见 AppViewModel 错误重试）。
     */
    fun partiallyCachedAudio(
        bookId: String,
        chapterIndex: Int,
        startSec: Int,
        durationSec: Int,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): ChapterAudio? {
        ensureResolvedLoaded()
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        val stale = resolved[key]?.audio
        val downloadUri = runCatching {
            downloadManager.currentDownloads.firstOrNull { it.request.id == key }
                ?.request?.uri?.toString()
        }.getOrNull()
        if (stale == null && downloadUri == null) return null
        val covers = partialCacheCoversStart(
            contentLength = PrefetchCache.contentLength(context, key),
            durationSec = durationSec.takeIf { it > 0 } ?: (stale?.durationSec ?: 0),
            startSec = startSec,
            spans = PrefetchCache.cachedSpans(context, key),
        )
        if (!covers) return null
        return stale ?: ChapterAudio(
            chapterIndex = chapterIndex,
            url = downloadUri!!,
            durationSec = durationSec,
            actualQuality = "缓存",
        )
    }

    suspend fun freshAudio(
        bookId: String,
        chapterIndex: Int,
        provider: (suspend (String, Int) -> ChapterAudio?)?,
        ttlMs: Long = ADDRESS_TTL_MS,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): ChapterAudio? {
        ensureResolvedLoaded()
        val key = PrefetchCache.cacheKey(bookId, chapterIndex, quality)
        val cached = resolved[key]
        if (cached != null && resolvedAddressFresh(
                cached.resolvedAtMs, System.currentTimeMillis(), ttlMs,
            )
        ) {
            return cached.audio
        }
        // 取址失败留日志并区分有没有过期旧地址兜底：原先异常被吞成
        // null、上层只报「拿不到播放地址」，分不清源站卡死还是真失效
        var providerError: String? = null
        val audio = provider?.let {
            try {
                it(bookId, chapterIndex)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                providerError = t.message
                null
            }
        } ?: run {
            DiagLog.log(
                "freshAudio fail idx=$chapterIndex " +
                    "err=${providerError ?: "null"} stale=${cached != null}",
            )
            return cached?.audio
        }
        putResolved(key, audio)
        return audio
    }

    companion object {
        private val sharedResolved = ConcurrentHashMap<String, ResolvedAudio>()
        private val sharedManualKeys = ConcurrentHashMap.newKeySet<String>()

        /** DownloadRequest.data 标记：重启恢复时区分手动/预取 */
        val DOWNLOAD_DATA_MANUAL: ByteArray =
            "manual".toByteArray(Charsets.UTF_8)
        val DOWNLOAD_DATA_PREFETCH: ByteArray =
            "prefetch".toByteArray(Charsets.UTF_8)
        @Volatile private var sharedResolvedLoaded = false
        private val persistQueued = java.util.concurrent.atomic.AtomicBoolean(false)
        private val persistExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "resolved-persist").apply { isDaemon = true }
        }

        /** 直链有效期假设 10 分钟，临播超过则刷新校验 */
        const val ADDRESS_TTL_MS = 10 * 60 * 1000L

        /** 仅 Wi-Fi 预缓冲被网络变化暂停的 stopReason（应用自定义） */
        const val STOP_REASON_WIFI_LOST = 1001

        /** 预取启动延迟：当前集先起播，预取不抢取址队列与带宽 */
        const val PREFETCH_START_DELAY_MS = 3_000L

        /** 下一集预取取址失败的退避重试间隔（在本集时长内补备地址） */
        val NEXT_EPISODE_RETRY_DELAYS_MS = listOf(60_000L, 180_000L)

        /** 落盘地址上限条数（约 100 本书×3 集，文件几十 KB） */
        const val RESOLVED_DISK_MAX_ENTRIES = 300

        /** 落盘地址最长保留 30 天：只作缓冲命中时的上游续拉地址 */
        const val RESOLVED_DISK_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}

/** resolved key 中属于某源的那些（bookId="$sourceKey|$bookUrl"，key="$bookId:$chapterIndex"） */
internal fun resolvedKeysForSource(keys: Collection<String>, sourceKey: String): List<String> =
    keys.filter { it.startsWith("$sourceKey|") }

/**
 * 请求头注册表 key：OkHttp 规范化后的 URL 字符串，与请求时
 * request.url.toString() 同形态。源地址含未编码中文/空格/已编码混排时
 * 都归一到同一 key，防盗链头（Referer 等）才不会因编码形态未命中。
 */
internal fun canonicalHeaderKey(url: String): String =
    url.trim().toHttpUrlOrNull()?.toString() ?: url.trim()


/**
 * 请求头注册表：精确 URL 优先，host+path 兜底（签名查询串变化
 * 仍带防盗链头）。注册表键不含 sourceKey——同 CDN 同 path 不同
 * 源给不同头（Referer/Cookie 不同）时，后注册的会覆盖兜底表，
 * 先播的那源续拉就串上别源的头吃 403。故同一 host+path 出现
 * 两份不同头时标记歧义、停用该 path 的兜底（精确 URL 仍命中，
 * 签名变化的新地址注册时自带头精确命中，不受影响）；同源同头
 * 重复注册不误判。纯逻辑可单测。
 */
internal class HeaderRegistry(maxEntries: Int) {
    private val byUrl = BoundedMap<String, Map<String, String>>(maxEntries)
    private val byHostPath = BoundedMap<String, Map<String, String>>(maxEntries)
    private val ambiguousHostPaths = BoundedMap<String, Unit>(maxEntries)

    @Synchronized
    fun register(url: String, headers: Map<String, String>) {
        if (headers.isEmpty()) return
        // 按 OkHttp 规范化形态存：源给的地址常含未编码中文/空格，
        // 请求时 request.url 已百分号编码，原文精确匹配会未命中（有听网教训）
        byUrl.put(canonicalHeaderKey(url), headers)
        val hostPath = headerHostPathKey(url) ?: return
        if (ambiguousHostPaths.get(hostPath) != null) return
        val existing = byHostPath.get(hostPath)
        when {
            existing == null -> byHostPath.put(hostPath, headers)
            existing != headers -> {
                byHostPath.remove(hostPath)
                ambiguousHostPaths.put(hostPath, Unit)
            }
        }
    }

    @Synchronized
    fun lookup(url: String): Map<String, String>? {
        byUrl.get(canonicalHeaderKey(url))?.let { return it }
        val hostPath = headerHostPathKey(url) ?: return null
        if (ambiguousHostPaths.get(hostPath) != null) return null
        return byHostPath.get(hostPath)
    }
}

/**
 * 有界 LRU 表（请求头注册表限容）：access-order LinkedHashMap，
 * 超上限淘汰最久未用；读写同步，OkHttp 拦截器线程与注册
 * 线程并发安全。纯逻辑可单测。
 */
internal class BoundedMap<K, V>(private val maxEntries: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<K, V>?,
        ): Boolean = size > maxEntries
    }

    @Synchronized
    fun put(key: K, value: V) {
        map[key] = value
    }

    @Synchronized
    fun get(key: K): V? = map[key]

    @Synchronized
    fun remove(key: K) {
        map.remove(key)
    }

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun keys(): Set<K> = map.keys.toSet()
}

/**
 * 请求头兜底 key：host+path（不含查询串）。签名参数变化仍
 * 命中同一资源的头；同 CDN 域名下别的路径/别的源不串头。
 */
internal fun headerHostPathKey(url: String): String? =
    url.trim().toHttpUrlOrNull()?.let { "${it.host}${it.encodedPath}" }

/**
 * 已解析地址是否新鲜：未来时间戳（时钟回拨/落盘损坏）失效，
 * 原先 age 为负恒小于 TTL，坏地址永不过期一直拿来播。
 */
internal fun resolvedAddressFresh(
    resolvedAtMs: Long,
    nowMs: Long,
    ttlMs: Long,
): Boolean {
    val ageMs = nowMs - resolvedAtMs
    return ageMs in 0 until ttlMs
}

/**
 * 下载任务是否手动下载：data 标记为 prefetch 的是预缓冲，
 * manual 或旧版本无标记（null/空）按手动保护，不误删。
 */
internal fun isManualDownloadData(data: ByteArray?): Boolean =
    data?.toString(Charsets.UTF_8) != "prefetch"
