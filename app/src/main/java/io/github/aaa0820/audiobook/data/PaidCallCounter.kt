package io.github.aaa0820.audiobook.data

/**
 * 付费调用计数（HTTP 层真实请求数）：源脚本每真正发出一个到
 * api.vsaa.cn 的 HTTP 请求，就按归属源 key 记一次。
 *
 * 为什么下沉到 HTTP 层：旧口径在 VM 入口按「入口调用次数」计
 * （countPaidCall），一次入口内部发几个付费请求全算 1 次，后台
 * 连播取址又绕过 VM 入口少记，两头都对不上真实扣分。HTTP 层是
 * 所有源（yqp JS / 声明式 / MusicFree axios）共用的唯一出口
 * （source/SyncHttpBridge 的 sharedClient 网络拦截器），在那里数
 * 才与服务器实际收到的 API 调用数一致。省积分的过滤/缓存策略
 * 仍在 PointsSaver，这里只负责「数清楚」，不拦截、不改行为。
 *
 * 计数口径（与 SyncHttpBridge 网络拦截器的记录点配套）：
 *  - 按每一跳计：拦截器在每一跳真正发出前判断该跳 host。
 *    重定向到 CDN/其他域不计；api 跳 api（换路径/鉴权跳转）是
 *    服务器收到的第二次真实请求，再计一次；非 vsaa 地址重定向
 *    进 api.vsaa.cn 同样计（付费请求确实发出了，旧的只看初始
 *    地址口径会漏掉）。OkHttp 的连接重试/鉴权重试同理，每次
 *    真正上网的尝试各计一次。
 *  - 发出前记：记录点在 chain.proceed 之前、连接已建立之后。
 *    读超时、5xx、脚本拿到响应后报错都已计（请求已到服务器，
 *    可能已扣分）；DNS/连接/TLS 失败发生在记录点之前、请求没
 *    到服务器，不计；被本地守卫拦下的请求（内网/明文白名单/
 *    https 降级重定向）没发出，也不计。
 *  - 不看手动付费标记：手动标「免费」只影响省积分策略，不改变
 *    服务器照样扣分的事实；这里如实上报每一次真实付费请求，
 *    是否展示/过滤由 listener（VM）决定。
 *  - 无归属不计：拿不到源 key 时 record("") 直接丢弃，宁可少记
 *    也不记到别的源头上（见下方归属解析）。
 *
 * 归属源 key 的解析顺序（SyncHttpBridge.request 里完成）：
 *  1. 显式参数：SourceHttp.executeOptions(..., sourceKey) /
 *     SyncHttpBridge(..., sourceKey)，QuickJs/声明式调用处传
 *     source.key；
 *  2. 线程上下文兜底：withSource(key) { ... } 设置的 ThreadLocal，
 *     给拿不到显式参数的路径用（如 MusicFree 的 http 宿主目前只
 *     传 module，须在其 JS 线程上补 withSource 才能归属）；
 *  3. 都没有则为空串，不计。
 *
 * 线程注意：withSource 必须设在真正执行 HTTP 的那条线程上
 * （JS 单线程 dispatcher 的 withContext 块内）。在 suspend 调用方
 * 线程上设置不会随协程切线程传播，设了也读不到。
 */
object PaidCallCounter {

    /**
     * 计数回调：VM 注册，把 key 累加到今日计数并落盘。
     * 在请求线程上、请求发出前同步调用：实现必须快、线程安全
     * （QuickJS/MusicFree 各一条 JS 线程 + 登录校验等 IO 线程都
     * 可能进来），不要在里面做网络/磁盘阻塞。回调抛错会被吞掉：
     * 计数失败不能拖死正在播放的请求。
     */
    @Volatile
    var listener: ((String) -> Unit)? = null

    /** 当前线程的归属源上下文（withSource 设置，嵌套自动恢复外层） */
    private val currentSource = ThreadLocal<String?>()

    /**
     * 在当前线程上把归属源设为 [sourceKey] 执行 [block]，结束后
     * 恢复进入前的值（异常也恢复）。传空串表示明确无归属，会遮蔽
     * 外层上下文——如 MusicFree probe（尚无已安装源）不应记到
     * 任何源头上。
     */
    fun <T> withSource(sourceKey: String, block: () -> T): T {
        val previous = currentSource.get()
        currentSource.set(sourceKey)
        try {
            return block()
        } finally {
            if (previous == null) currentSource.remove() else currentSource.set(previous)
        }
    }

    /** suspend 版 withSource：块内可调挂起函数（如 QuickJS evaluate），
     *  仍在当前线程设 ThreadLocal，JS 单线程 dispatcher 上安全 */
    suspend fun <T> withSourceSuspend(sourceKey: String, block: suspend () -> T): T {
        val previous = currentSource.get()
        currentSource.set(sourceKey)
        try {
            return block()
        } finally {
            if (previous == null) currentSource.remove() else currentSource.set(previous)
        }
    }

    /** 当前线程上下文里的归属源 key，没有则为空串 */
    fun currentSourceKey(): String = currentSource.get().orEmpty()

    /**
     * 归属解析：显式参数优先，空则读线程上下文兜底，都没有为空串。
     * 在发出请求的线程上调用（SyncHttpBridge.request），解析结果
     * 随请求 tag 走重定向每一跳，不依赖拦截器所在线程的上下文。
     */
    fun resolveSourceKey(explicit: String): String =
        explicit.ifEmpty { currentSourceKey() }

    /** 记一次付费请求；key 为空（无归属）不触发 listener */
    fun record(sourceKey: String) {
        if (sourceKey.isEmpty()) return
        // 计数是旁路观测：listener 抛错不能让请求发不出去
        runCatching { listener?.invoke(sourceKey) }
    }

    /** 该跳 host 是付费接口才记（网络拦截器每一跳调用） */
    fun recordIfPaid(host: String, sourceKey: String) {
        if (isPaidApiHost(host)) record(sourceKey)
    }

    /**
     * host 是否为 vsaa 付费接口。仓内付费域名只有 api.vsaa.cn
     * 一处（PointsSaver.detectPaidPlugin 同口径，www.vsaa.cn 官网
     * 明确不算），故只认 api.vsaa.cn 本身及其子域
     * （*.api.vsaa.cn，同一 API 网关下分流域名仍是付费接口）；
     * vsaa.cn、www.vsaa.cn、evilapi.vsaa.cn、api.vsaa.cn.evil.com
     * 都不算。入参是纯 host（OkHttp HttpUrl.host 形态，无 scheme/
     * 路径），大小写、尾随点、端口号做归一化后判定。
     */
    fun isPaidApiHost(host: String): Boolean {
        val h = host.trim().lowercase().substringBefore(':').removeSuffix(".")
        return h == "api.vsaa.cn" || h.endsWith(".api.vsaa.cn")
    }
}
