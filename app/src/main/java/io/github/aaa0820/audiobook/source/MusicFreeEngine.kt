package io.github.aaa0820.audiobook.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.SourceData
import io.github.aaa0820.audiobook.data.cleanBookIntro
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.cleanChapterTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * MusicFree 插件运行时（方案见 MUSICFREE-COMPAT-PLAN.md）。
 *
 * 插件是 async/Promise 模型 + require('axios')，与元气源的同步模型不同，
 * 这里单独一套 QuickJS 垫片：
 *  - prelude 注入 module/exports/require/env/console/process/URL 最小集，
 *    axios 同步实现转 __hostCall http（复用 SourceHttp.executeOptions，
 *    明文 http 按请求 host 放行——MusicFree 插件无白名单概念，
 *    插件由用户自己添加，与 MusicFree 本体行为一致；但内网地址
 *    仍由 SyncHttpBridge 的 DNS 过滤拦截，probe 导入探测禁联网）
 *  - require 库：axios 必备（get/post/request/create/defaults/interceptors/
 *    CancelToken 最小集）；crypto-js 子集（MD5/SHA/AES/DES/3DES/Hmac/PBKDF2，
 *    enc Utf8/Hex/Base64/Latin1，宿主 javax.crypto 实现）；cheerio load 子集
 *    复用 HtmlEngine（宿主持有解析树，JS 侧拿节点描述符）；dayjs/qs/he/
 *    big-integer/path/util/events/crypto(Node) 最小垫；缺失的库抛中文错不静默
 *  - Promise 泵：axios 同步拿到数据后返回已 resolve 的 Promise，插件 async
 *    函数体在微任务里跑。dokar quickjs-kt 1.1.4 的 evaluate 是 suspend 且
 *    支持 asyncFunction/顶层 await（README Async 节），即 evaluate 内部会
 *    执行 pending jobs；入口结果挂全局 __mfState，Kotlin 侧轮询 evaluate
 *    "__mfPoll()"（顺带推进 setTimeout 队列）直到 done/error。
 *    若微任务没被推进（宿主调用数不变、无定时器），约 0.8 秒判定卡死报中文错，
 *    不干等满超时。真机验证点见交付报告（本机无 SDK 未跑 QuickJS）。
 *  - 脚本存 source.packagePath 指向的 .js 文件（非 zip，scriptPath 为 null），
 *    上限 1MB；内存 64MB、栈 256KB、超时 details 180s 其余 90s（probe 30s）
 *  - 插件常驻（2026-12-26 起播优化，照 MusicFree 本体插件常驻 Hermes）：
 *    按 source.key+脚本哈希缓存 QuickJs 实例（LRU 上限 3），首次 evaluate
 *    prelude+插件+driver 定义，后续只 evaluate 小段入口调用（注入 args、
 *    重置 __mfState/__mfTimers/__mfHostCalls、更新 env.userVariables，
 *    __hostCall 读可变 session 引用每调用切换）。插件全局状态跨调用保留
 *    与本体一致。probe（source=null）不常驻、一次性实例用完关。
 *    失败分级：插件已 settled 报错保留实例（状态可信）；超时/取消/卡死/
 *    native 异常/状态异常淘汰重建，下次调用自愈；复用时入口自检发现
 *    全局被插件改坏（__mfResidentStale）当场淘汰重建重试一次（入口未跑、
 *    无宿主调用，付费源也不多扣）。
 *  - 音质档记忆：记住某源某档位上次成功 quality，下次提前到 qualities
 *    首位（兜底顺序保留），少串行试档=少网络请求（付费源少试档少扣分）；
 *    记忆命中 10 次后失效重探原顺序，避免某集只有低档把后续集锁死低档。
 *
 * 数据透传：Book.bookUrl / Chapter.url 存原始 item JSON 字符串、urlAsIs=true，
 * details/resolveAudio 时解析 JSON 传回插件（插件取址要 id 之外的
 * trackId/book_id 等字段）；bookUrl 里加 "_mfType" 标记 album/playlist/music。
 * 书架/历史落盘 bookUrl 即 JSON，天然透传。Book.id 不再用整段 JSON
 * （易变字段一变书架/历史就分裂），改稳定身份（见 stableBookId）；
 * 旧式 id 的存量书靠 legacyIdMatches/stableIdForStoredBook 认领迁移。
 *
 * 错误中文映射复用 SourceErrorText。
 */
object MusicFreeEngine {

    data class Meta(
        val platform: String,
        val version: String,
        val author: String?,
        val description: String?,
        val srcUrl: String?,
        val capabilities: List<String>,
        val userVariables: List<SourceSetting>,
        val supportedSearchType: List<String>,
        val defaultSearchType: String?,
    )

    // 单线程优先级队列：详情/点集取址插队，后台预取垫底（见 JsPriority）
    private val dispatcher = PriorityDispatcher("musicfree-js")
    private val scriptCache = ConcurrentHashMap<String, String>()

    // 常驻插件实例 LRU：只在 dispatcher 单线程内访问（runPlugin 的
    // withContext(dispatcher) 块），天然串行，无需加锁；淘汰的实例
    // 也在该线程 close。key = source.key + 脚本内容哈希，脚本更新自动换新。
    private val residentCache = ResidentCache<Resident>(MAX_RESIDENT)

    // 音质档记忆：key = source.key + 用户档位，值 = 上次成功 quality
    private val qualityMemory = QualityMemory()

    /** 编译探测元信息+能力标签；失败抛中文 IllegalStateException */
    suspend fun probe(script: String): Meta {
        val clean = script.removePrefix("\uFEFF")
        if (clean.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) {
            throw IllegalStateException("插件脚本超过 1MB 上限，无法导入")
        }
        val result = runPlugin(
            source = null,
            sourceName = "MusicFree 插件",
            script = clean,
            userVariables = emptyMap(),
            args = JSONObject().put("op", "probe"),
            entry = "probe",
            budgetMs = PROBE_BUDGET_MS,
        )
        return parseMeta(result)
    }

    suspend fun search(source: InstalledSource, keyword: String, page: Int): List<Book> {
        val result = runPlugin(
            source = source,
            sourceName = source.name,
            script = loadScriptAsync(source),
            userVariables = SourceData.settingsFor(source),
            args = JSONObject()
                .put("op", "search")
                .put("keyword", keyword)
                .put("page", page.coerceAtLeast(1)),
            entry = "search",
            budgetMs = DEFAULT_BUDGET_MS,
        )
        val mfType = when (result.optString("searchType")) {
            "album", "playlist" -> result.optString("searchType")
            else -> "music"
        }
        return mapItemBooks(source, result.optJSONArray("data"), mfType)
    }

    /**
     * discover：categoryId 空或 "recommend" 都是推荐/榜单第一组
     * （存储路给 module.categories 填占位分类「推荐」）。
     * 驱动里 getRecommendPlaylistTags -> getRecommendPlaylistsByTag 歌单转 Book；
     * 无推荐则 getTopLists -> getTopListDetail 单曲转单章 Book；都没有空列表。
     */
    suspend fun discover(source: InstalledSource, categoryId: String, page: Int): List<Book> {
        val result = runPlugin(
            source = source,
            sourceName = source.name,
            script = loadScriptAsync(source),
            userVariables = SourceData.settingsFor(source),
            args = JSONObject()
                .put("op", "discover")
                .put("page", page.coerceAtLeast(1)),
            entry = "discover",
            budgetMs = DEFAULT_BUDGET_MS,
        )
        val mfType = if (result.optString("kind") == "music") "music" else "playlist"
        return mapItemBooks(source, result.optJSONArray("data"), mfType)
    }

    /**
     * 详情目录。MusicFree 专辑/歌单接口本就带 page+isEnd 分页：
     * allowPaging（免费源）时首块拉够约 100 集先 onPartial 显示，
     * 续块每块约 500 集低优先级补全（点播取址可插队到块间）；
     * 付费源 allowPaging=false，一次调用内部拉全（请求次数与旧版一致），
     * 收到后映射首批 60 集先发、剩余继续映射。
     */
    suspend fun details(
        source: InstalledSource,
        book: Book,
        onPartial: ((BookDetail) -> Unit)? = null,
        allowPaging: Boolean = false,
    ): BookDetail {
        val item = parseItemJson(book.bookUrl, source)
        val mfType = item.stringOrEmpty("_mfType").ifEmpty { "album" }
        if (mfType == "music") {
            // 单曲转单章 Book：该 item 就是唯一章节，不必再跑插件
            val mapped = mapItemBook(source.key, source.name, item, "music")
            return SourceMapping.buildDetail(
                sourceKey = source.key,
                sourceName = source.name,
                baseUrl = null,
                original = book,
                title = mapped.title,
                author = mapped.author,
                narrator = mapped.narrator,
                cover = mapped.coverUrl ?: "",
                description = mapped.intro,
                chapters = listOf(mapChapter(item, 0)),
                chapterOrderDesc = false,
                paidState = mapped.paidState,
            )
        }
        val script = loadScriptAsync(source)
        val userVariables = SourceData.settingsFor(source)
        val chapters = mutableListOf<Chapter>()
        var mapped: Book? = null
        fun build(list: List<Chapter>, complete: Boolean): BookDetail {
            val m = mapped ?: book
            return SourceMapping.buildDetail(
                sourceKey = source.key,
                sourceName = source.name,
                baseUrl = null,
                original = book,
                title = m.title,
                author = m.author,
                narrator = m.narrator,
                cover = m.coverUrl ?: "",
                description = m.intro,
                chapters = list,
                chapterOrderDesc = false,
                paidState = m.paidState,
                complete = complete,
            )
        }
        // 分块循环：不分页时一块拉全（maxItems=0）；分页首块 100、续块 500 低优先
        var startPage = 1
        var prevSignature = ""
        var firstChunk = true
        var truncatedAtCap = false
        while (true) {
            val maxItems = when {
                !allowPaging || onPartial == null -> 0
                firstChunk -> DetailPartial.FIRST_PAGE_TARGET
                else -> DetailPartial.CHUNK
            }
            val args = JSONObject()
                .put("op", "details")
                .put("mfType", mfType)
                .put("item", item)
                .put("startPage", startPage)
                .put("maxItems", maxItems)
                .put("prevSignature", prevSignature)
            val result = if (firstChunk) {
                runPlugin(source, source.name, script, userVariables, args, "details", DETAILS_BUDGET_MS)
            } else {
                // 续块垫底：用户点集取址/进别的详情先跑，不堵在补全后面
                withContext(JsPriority.Low) {
                    runPlugin(source, source.name, script, userVariables, args, "details", DETAILS_BUDGET_MS)
                }
            }
            if (mapped == null) {
                val metaItem = result.optJSONObject("meta") ?: item
                mapped = mapItemBook(source.key, source.name, metaItem, mfType)
            }
            val musicList = result.optJSONArray("musicList") ?: JSONArray()
            for (i in 0 until musicList.length()) {
                val chapterItem = musicList.optJSONObject(i) ?: continue
                chapters += mapChapter(chapterItem, chapters.size)
                // 一次全量（付费/不分页）：映射首批 60 集先发渲染，剩余继续映射
                if (maxItems == 0 && onPartial != null &&
                    chapters.size == DetailPartial.FIRST_BATCH &&
                    musicList.length() > DetailPartial.FIRST_BATCH
                ) {
                    onPartial(build(chapters.toList(), complete = false))
                }
            }
            val isEnd = result.optBoolean("isEnd", true)
            prevSignature = result.optString("lastSignature")
            startPage = result.optInt("nextPage", startPage + 1)
            firstChunk = false
            if (chapters.size >= SourceMapping.MAX_CHAPTERS && !isEnd &&
                musicList.length() > 0
            ) {
                // 撞章节上限且源说还没完：标不完整，不静默当全量缓存
                truncatedAtCap = true
            }
            if (isEnd || musicList.length() == 0 || chapters.size >= SourceMapping.MAX_CHAPTERS) break
            if (chapters.isNotEmpty()) {
                onPartial?.invoke(build(chapters.toList(), complete = false))
            }
        }
        if (chapters.isEmpty()) {
            throw IllegalStateException("源「${source.name}」详情失败：插件没有返回章节")
        }
        return build(chapters, complete = !truncatedAtCap)
    }

    suspend fun resolveAudio(
        source: InstalledSource,
        book: Book,
        chapter: Chapter,
        quality: io.github.aaa0820.audiobook.data.AudioQuality =
            io.github.aaa0820.audiobook.data.AudioQuality.Standard,
    ): AudioSource {
        val item = parseItemJson(chapter.url, source)
        // 音质记忆：上次成功档提前，免得每集从头串行试档多跑网络请求；
        // 按用户档位分键（标准档的记忆不污染无损优先的顺序）
        val memoryKey = source.key + "|" + quality.name
        val qualities = qualityMemory.orderFor(memoryKey, quality.musicFreeOrder)
        val result = runPlugin(
            source = source,
            sourceName = source.name,
            script = loadScriptAsync(source),
            userVariables = SourceData.settingsFor(source),
            args = JSONObject()
                .put("op", "resolveAudio")
                .put("item", item)
                .put("qualities", org.json.JSONArray(qualities)),
            entry = "resolveAudio",
            // 取址 30s 封顶与 yqp 同口径：源站卡死早点失败换源，
            // 不等满 90s 预算连播干等（音质记忆命中后通常单请求）
            budgetMs = RESOLVE_BUDGET_MS,
        )
        val url = result.stringOrEmpty("url").trim()
        if (url.isEmpty()) {
            throw IllegalStateException("源「${source.name}」播放失败：插件没有返回播放地址")
        }
        val successQuality = result.stringOrEmpty("quality")
        if (successQuality.isNotEmpty()) {
            qualityMemory.record(memoryKey, quality.musicFreeOrder, successQuality)
        }
        val headers = mutableMapOf<String, String>()
        result.optJSONObject("headers")?.let { headerObj ->
            headerObj.keys().forEach { key ->
                val value = headerObj.opt(key)
                if (value != null && value != JSONObject.NULL) {
                    headers[key] = SourceMapping.valueToString(value)
                }
            }
        }
        val userAgent = result.stringOrEmpty("userAgent").trim()
        if (userAgent.isNotEmpty() &&
            headers.keys.none { it.equals("User-Agent", ignoreCase = true) }
        ) {
            headers["User-Agent"] = userAgent
        }
        return AudioSource(
            url = SourceMapping.resolveUrl(url, null),
            headers = headers,
            actualQuality = when (result.stringOrEmpty("quality")) {
                "low" -> "流畅"
                "standard" -> "标准"
                "high" -> "高清"
                "super" -> "无损"
                else -> "源默认"
            },
        )
    }

    /* ---------------- 脚本加载 ---------------- */

    /** 读插件文件（最大 1MB）不在调用线程做：详情/搜索入口常在主线程调用 */
    private suspend fun loadScriptAsync(source: InstalledSource): String =
        withContext(Dispatchers.IO) { loadScript(source) }

    private fun loadScript(source: InstalledSource): String {
        val file = File(source.packagePath)
        if (!file.isFile) {
            throw IllegalStateException("源「${source.name}」插件文件不存在，重新导入试试")
        }
        val cacheKey = "${source.packagePath}|${file.lastModified()}|${file.length()}"
        scriptCache[cacheKey]?.let { return it }
        // 先查文件大小再读，不把异常大文件全量读入内存
        if (file.length() > MAX_SCRIPT_BYTES) {
            throw IllegalStateException("源「${source.name}」插件脚本超过 1MB 上限")
        }
        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            throw IllegalStateException("源「${source.name}」插件读取失败，重新导入试试", e)
        }
        if (bytes.size > MAX_SCRIPT_BYTES) {
            throw IllegalStateException("源「${source.name}」插件脚本超过 1MB 上限")
        }
        val script = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        if (scriptCache.size > 16) scriptCache.clear()
        scriptCache[cacheKey] = script
        return script
    }

    private fun parseItemJson(json: String, source: InstalledSource): JSONObject {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{")) {
            throw IllegalStateException(
                "源「${source.name}」书目数据损坏（不是插件原始数据），重新搜索试试",
            )
        }
        return try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            throw IllegalStateException(
                "源「${source.name}」书目数据损坏，重新搜索试试",
                e,
            )
        }
    }

    /* ---------------- QuickJS 执行 + Promise 轮询泵 ---------------- */

    private suspend fun runPlugin(
        source: InstalledSource?,
        sourceName: String,
        script: String,
        userVariables: Map<String, Any>,
        args: JSONObject,
        entry: String,
        budgetMs: Long,
    ): JSONObject {
        val env = JSONObject()
            .put(
                "userVariables",
                JSONObject().apply {
                    userVariables.forEach { (key, value) -> put(key, value) }
                },
            )
            .put("appVersion", "1.0.0")
            .put("os", "android")
            .put("lang", "zh-CN")
            .put(
                "capabilities",
                JSONObject()
                    .put("axios", true)
                    .put("cheerio", true)
                    .put("cryptoJs", true)
                    .put("getAlbumInfo", true)
                    .put("getPlaylistInfo", true)
                    .put("getRecommendPlaylists", true)
                    .put("getTopLists", true),
            )
        // 常驻键：probe（source=null）不常驻；脚本内容进哈希，更新插件自动换实例
        val cacheKey = source?.let { it.key + "|" + scriptHash(script) }
        val userVariablesJson = JSONObject().apply {
            userVariables.forEach { (key, value) -> put(key, value) }
        }.toString()
        val invokeCode = buildInvokeCode(args.toString(), userVariablesJson)
        // probe（导入探测、尚未启用）禁网络 host 函数：插件顶层代码
        // 在导入时不许联网（防未启用就打内网/外发请求），只读元信息
        val session = HostSession(source, allowNetwork = entry != "probe")
        // 超时/取消打断在途同步 HTTP（见 ActiveCallRegistry），
        // 不让卡死请求占满 musicfree 单线程队列整个预算
        val registry = ActiveCallRegistry()
        val resultJson = withTimeoutCancellingCalls(registry, budgetMs) {
            withContext(dispatcher) {
                SyncHttpBridge.withCallRegistrySuspend(registry) {
                    runOnInstance(
                        cacheKey, env, script, invokeCode, session,
                        sourceName, entry, budgetMs,
                    )
                }
            }
        } ?: throw IllegalStateException(timeoutMessage(sourceName, entry, budgetMs))
        val trimmed = resultJson.trim()
        if (trimmed.isEmpty() || trimmed == "null") return JSONObject()
        return try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            throw IllegalStateException(
                "源「$sourceName」${SourceErrorText.entryLabel(entry)}失败：插件返回格式不对",
                e,
            )
        }
    }

    /**
     * 在常驻实例上跑一次入口（必须在 dispatcher 单线程内调用）：
     * 命中缓存只 evaluate 入口小段；未命中先建实例 evaluate 定义段
     * （prelude+插件+driver）再入口。keepResident 只在结果已 settled
     * （成功或插件报错）时为 true；超时/取消/卡死/native 异常/状态异常
     * 一律淘汰 close，下次调用重建自愈。probe（cacheKey=null）用完即关。
     */
    private suspend fun runOnInstance(
        cacheKey: String?,
        env: JSONObject,
        script: String,
        invokeCode: String,
        session: HostSession,
        sourceName: String,
        entry: String,
        budgetMs: Long,
    ): String {
        var resident = cacheKey?.let { residentCache.get(it) }
        val reused = resident != null
        if (resident == null) {
            resident = createResident(env, script, session, sourceName, entry, budgetMs)
            if (cacheKey != null) installResident(cacheKey, resident)
        }
        var keepResident = false
        try {
            resident.session = session
            resident.quickJs.evaluationTimeoutMillis = budgetMs
            try {
                // 入口调用：驱动把 Promise 结果挂 __mfState 后同步返回；
                // evaluate 内部执行 pending jobs，微任务在这一步或轮询时推进
                resident.quickJs.evaluate<Any?>(invokeCode, "musicfree-invoke.js")
            } catch (t: Throwable) {
                if (!reused || cacheKey == null || !isStaleResidentError(t)) throw t
                // 复用实例的全局被插件改坏（入口自检没过）：入口还没跑、
                // 无宿主调用，淘汰重建重试一次，付费源也不多扣分
                residentCache.remove(cacheKey, resident)
                if (resident.session === session) resident.session = null
                closeResident(resident)
                resident = createResident(env, script, session, sourceName, entry, budgetMs)
                installResident(cacheKey, resident)
                resident.session = session
                resident.quickJs.evaluationTimeoutMillis = budgetMs
                resident.quickJs.evaluate<Any?>(invokeCode, "musicfree-invoke.js")
            }
            val result = pollResult(resident.quickJs, sourceName, entry, budgetMs)
            keepResident = true
            return result
        } catch (e: SettledPluginException) {
            // 插件已 settled 报错：实例状态可信，保留常驻免下次重编
            keepResident = true
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (t: Throwable) {
            throw mapRunError(sourceName, entry, budgetMs, t)
        } finally {
            if (resident.session === session) resident.session = null
            if (cacheKey == null || !keepResident) {
                if (cacheKey != null) residentCache.remove(cacheKey, resident)
                closeResident(resident)
            }
        }
    }

    /** 建新实例并 evaluate 定义段；失败关掉不进缓存（顶层报错不常驻坏实例） */
    private suspend fun createResident(
        env: JSONObject,
        script: String,
        session: HostSession,
        sourceName: String,
        entry: String,
        budgetMs: Long,
    ): Resident {
        val quickJs = QuickJs.create(dispatcher)
        val resident = Resident(quickJs)
        try {
            quickJs.memoryLimit = 64L * 1024 * 1024
            quickJs.maxStackSize = 256L * 1024
            quickJs.evaluationTimeoutMillis = budgetMs
            // __hostCall 闭包读可变 session 引用：常驻实例每调用切换宿主会话
            // （source/settings/cheerio 文档都是每调用的，见 HostSession）
            quickJs.function<String>("__hostCall") { callArgs ->
                val active = resident.session
                    ?: throw IllegalStateException("插件调用时机不对")
                active.call(
                    callArgs.getOrNull(0) as? String ?: "",
                    callArgs.getOrNull(1) as? String ?: "{}",
                )
            }
            // 插件顶层代码可能就发请求（本体常驻也只跑一次），定义段先挂 session
            resident.session = session
            // 字面替换（同 QuickJsSourceEngine：注意拼接的 + 不能进注释）
            val definition = PRELUDE.replace(ENV_PLACEHOLDER, env.toString()) +
                "\n;\n" + script + "\n;\n" + DRIVER
            quickJs.evaluate<Any?>(definition, "musicfree-plugin.js")
            return resident
        } catch (e: CancellationException) {
            closeResident(resident)
            throw e
        } catch (e: IllegalStateException) {
            closeResident(resident)
            throw e
        } catch (t: Throwable) {
            closeResident(resident)
            throw mapRunError(sourceName, entry, budgetMs, t)
        }
    }

    /** 入缓存并 close 被 LRU 淘汰的实例（同在 dispatcher 线程） */
    private fun installResident(cacheKey: String, resident: Resident) {
        residentCache.put(cacheKey, resident).forEach { closeResident(it) }
    }

    private fun closeResident(resident: Resident) {
        resident.session = null
        try {
            resident.quickJs.close()
        } catch (ignored: Throwable) {
            // 关闭失败不掩盖原始结果/错误
        }
    }

    private fun isStaleResidentError(t: Throwable): Boolean =
        t.message?.contains(STALE_RESIDENT_MARKER) == true

    /** 常驻实例：QuickJs + 每调用可切换的宿主会话引用 */
    private class Resident(val quickJs: QuickJs) {
        @Volatile var session: HostSession? = null
    }

    /** 插件已 settled 的报错（区别于超时/卡死/native 异常，实例可保留） */
    private class SettledPluginException(message: String) : IllegalStateException(message)

    /**
     * 常驻实例 LRU（泛型便于单测）：get 刷新顺序，put 返回被淘汰者
     * 由调用方 close。非线程安全——只在 dispatcher 单线程内使用。
     */
    internal class ResidentCache<T>(private val maxSize: Int) {
        private val map = LinkedHashMap<String, T>(16, 0.75f, true)

        fun get(key: String): T? = map[key]

        fun put(key: String, value: T): List<T> {
            val evicted = mutableListOf<T>()
            val replaced = map.put(key, value)
            if (replaced != null && replaced !== value) evicted += replaced
            while (map.size > maxSize) {
                val eldest = map.entries.first()
                map.remove(eldest.key)
                evicted += eldest.value
            }
            return evicted
        }

        /** 只在缓存里还是这个实例时移除（防误删后来装入的新实例） */
        fun remove(key: String, value: T): Boolean =
            if (map[key] === value) {
                map.remove(key)
                true
            } else {
                false
            }

        val size: Int get() = map.size
    }

    /** 脚本内容哈希（常驻键的一部分）：脚本一更新旧实例自动失效 */
    internal fun scriptHash(script: String): String = sha256Hex(script)

    /**
     * 入口调用小段：自检全局没被插件改坏 -> 注入 args/更新
     * env.userVariables（改字段不换 env 对象，插件捕获的引用也生效）->
     * 重置 __mfState/__mfTimers/__mfHostCalls -> __mfInvoke()。
     * 赋值后回读校验：全局被 freeze 时赋值静默失败，回读对不上抛
     * __mfResidentStale，Kotlin 侧淘汰重建重试（入口未跑、无宿主调用）。
     */
    internal fun buildInvokeCode(argsJson: String, userVariablesJson: String): String =
        """
        (function () {
          if (typeof __mfInvoke !== "function" || typeof __mfPoll !== "function" ||
              typeof env !== "object" || !env) {
            throw new Error("$STALE_RESIDENT_MARKER");
          }
          var nextArgs = $argsJson;
          var nextVars = $userVariablesJson;
          __mfArgs = nextArgs;
          env.userVariables = nextVars;
          __mfTimers = [];
          __mfHostCalls = 0;
          __mfState = { state: "pending", value: null, error: null };
          if (__mfArgs !== nextArgs || env.userVariables !== nextVars ||
              !__mfState || __mfState.state !== "pending") {
            throw new Error("$STALE_RESIDENT_MARKER");
          }
          return __mfInvoke();
        })()
        """.trimIndent()

    /** 记住的成功档提前，其余保持原兜底顺序；记住档不在顺序里则原样 */
    internal fun qualityOrderWithMemory(
        order: List<String>,
        remembered: String?,
    ): List<String> =
        if (remembered == null || remembered !in order ||
            order.firstOrNull() == remembered
        ) {
            order
        } else {
            listOf(remembered) + order.filter { it != remembered }
        }

    /**
     * 音质档记忆：成功档非首选时记住并提前；命中 maxHits 次后失效，
     * 下一次按原顺序重探（防某集只有低档把后续集锁死在低档）；
     * 首选档成功直接清记忆。付费源同样适用：少试档只会减少调用。
     */
    internal class QualityMemory(
        private val maxHits: Int = MusicFreeEngine.QUALITY_MEMORY_HITS,
    ) {
        private class Entry(val quality: String, var hitsLeft: Int)

        private val map = ConcurrentHashMap<String, Entry>()

        @Synchronized
        fun orderFor(key: String, order: List<String>): List<String> =
            MusicFreeEngine.qualityOrderWithMemory(order, map[key]?.quality)

        @Synchronized
        fun record(key: String, order: List<String>, success: String) {
            if (success !in order) return
            val current = map[key]
            when {
                success == order.firstOrNull() -> map.remove(key)
                current != null && current.quality == success -> {
                    current.hitsLeft--
                    if (current.hitsLeft <= 0) map.remove(key)
                }
                else -> map[key] = Entry(success, maxHits)
            }
        }
    }

    /** 轮询 __mfState：每次 evaluate 推进微任务并跑一轮定时器队列 */
    private suspend fun pollResult(
        quickJs: QuickJs,
        sourceName: String,
        entry: String,
        budgetMs: Long,
    ): String {
        val deadlineNanos = System.nanoTime() + budgetMs * 1_000_000L
        var lastHostCalls = -1
        var noProgressPolls = 0
        while (true) {
            val remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (remainingMs <= 0) {
                throw IllegalStateException(timeoutMessage(sourceName, entry, budgetMs))
            }
            quickJs.evaluationTimeoutMillis = remainingMs.coerceAtLeast(1_000L)
            val pollRaw = quickJs.evaluate<Any?>("__mfPoll()", "musicfree-poll.js")
            val poll = try {
                JSONObject(pollRaw as? String ?: pollRaw.toString())
            } catch (e: Exception) {
                throw IllegalStateException(
                    "源「$sourceName」${SourceErrorText.entryLabel(entry)}失败：插件状态异常",
                    e,
                )
            }
            when (poll.optString("state")) {
                "done" -> return poll.optString("value").ifEmpty { "{}" }
                // 已 settled 的插件报错：常驻实例保留（见 runOnInstance 分级）
                "error" -> throw SettledPluginException(
                    errorMessage(sourceName, entry, poll.optString("error")),
                )
                else -> {
                    val hostCalls = poll.optInt("hostCalls")
                    val timers = poll.optInt("timers")
                    if (hostCalls != lastHostCalls || timers > 0) {
                        lastHostCalls = hostCalls
                        noProgressPolls = 0
                    } else {
                        noProgressPolls++
                    }
                    if (noProgressPolls > MAX_NO_PROGRESS_POLLS) {
                        // 宿主调用全同步、定时器队列空，Promise 还没 settled
                        // 就是在等永远不会来的东西（或微任务没被推进），早报错
                        throw IllegalStateException(
                            errorMessage(
                                sourceName,
                                entry,
                                "插件没有返回结果（可能在等不支持的异步操作）",
                            ),
                        )
                    }
                    // 有未到期定时器时睡到到期（封顶 100ms 复查），
                    // 不忙轮询空转烧 CPU；到期/无定时器保持原节奏
                    val nextTimerInMs = poll.optLong("nextTimerInMs", -1L)
                    when {
                        timers == 0 -> delay(10L)
                        nextTimerInMs > 0 -> delay(minOf(nextTimerInMs, 100L))
                    }
                }
            }
        }
    }

    private fun timeoutMessage(sourceName: String, entry: String, budgetMs: Long): String =
        if (entry == "probe") {
            "插件加载超时（${budgetMs / 1000}秒），稍后再试"
        } else {
            SourceErrorText.timeoutMessage(sourceName, entry, budgetMs)
        }

    private fun errorMessage(sourceName: String, entry: String, raw: String): String {
        if (entry != "probe") {
            return SourceErrorText.scriptErrorMessage(sourceName, entry, raw)
        }
        val firstLine = raw.trim()
            .removePrefix("Error:").removePrefix("error:").trim()
            .lineSequence().firstOrNull()?.trim().orEmpty()
        return if (firstLine.any { it in '一'..'鿿' }) {
            "插件加载失败：${firstLine.take(160)}"
        } else {
            "插件加载失败，脚本出错或不是 MusicFree 插件"
        }
    }

    private fun mapRunError(
        sourceName: String,
        entry: String,
        budgetMs: Long,
        e: Throwable,
    ): Exception {
        val raw = (e.message ?: e.javaClass.simpleName).trim()
        if (raw.contains("interrupt", ignoreCase = true) ||
            raw.contains("timeout", ignoreCase = true)
        ) {
            return IllegalStateException(timeoutMessage(sourceName, entry, budgetMs), e)
        }
        return IllegalStateException(errorMessage(sourceName, entry, raw), e)
    }

    /* ---------------- 宿主函数（http / crypto / cheerio / random） ---------------- */

    private class HostSession(
        private val source: InstalledSource?,
        private val allowNetwork: Boolean = true,
    ) {
        private var nextDocId = 1
        private val cheerioDocs = mutableMapOf<Int, CheerioDoc>()

        fun call(name: String, json: String): String {
            val payload = try {
                JSONObject(json.ifEmpty { "{}" })
            } catch (e: Exception) {
                JSONObject()
            }
            return try {
                when (name) {
                    "http" -> http(payload)
                    "crypto" -> MusicFreeEngine.cryptoOp(payload).toString()
                    "cheerio" -> cheerioOp(payload).toString()
                    "random" -> JSONObject()
                        .put("value", MusicFreeEngine.randomHex(payload.optInt("bytes", 8).coerceIn(1, 1024)))
                        .toString()
                    "log" -> "{}"
                    else -> throw IllegalStateException("插件调用了不支持的功能")
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message?.trim().orEmpty()
                throw IllegalStateException(
                    if (msg.any { it in '一'..'鿿' }) msg.take(200)
                    else "插件请求处理失败，换个插件或稍后再试",
                    e,
                )
            }
        }

        private fun http(config: JSONObject): String {
            if (!allowNetwork) {
                throw IllegalStateException(
                    "插件导入探测阶段不允许联网，启用后才会发请求",
                )
            }
            val options = MusicFreeEngine.axiosToHttpOptions(config)
            val url = options.optString("url")
            val host = MusicFreeEngine.hostOf(url)
            val baseModule = source?.module ?: MusicFreeEngine.PROBE_MODULE
            // MusicFree 插件无白名单概念：明文 http 按请求 host 放行
            val module = baseModule.copy(
                allowedHttpHosts = if (host.isEmpty()) emptyList() else listOf(host),
            )
            // 归属源 key 传下去：付费计数 HTTP 层按真实 vsaa 请求计（见 PaidCallCounter）
            // 每插件独立 Cookie jar（只回放该插件自己收到过的 Cookie，
            // 拿不到别的源/喜马账号的登录 Cookie）
            val response = SourceHttp.executeOptions(
                module, options, source?.key ?: "",
                unrestrictedCookieJar = true,
            )
            return JSONObject()
                .put("status", response.status)
                .put("headers", JSONObject(response.headers))
                .put("body", response.body)
                .put("finalUrl", response.finalUrl)
                .toString()
        }

        private fun cheerioOp(payload: JSONObject): JSONObject {
            val op = payload.optString("op")
            if (op == "load") {
                val html = payload.optString("html")
                val docId = nextDocId++
                val doc = CheerioDoc(docId, HtmlEngine.parse(html), html)
                cheerioDocs[docId] = doc
                return JSONObject()
                    .put("docId", docId)
                    .put("html", html)
                    .put("root", doc.descriptor(doc.root))
            }
            val doc = cheerioDocs[payload.optInt("docId")]
                ?: throw IllegalStateException("cheerio 文档已失效")
            val selector = if (payload.isNull("selector")) {
                null
            } else {
                payload.optString("selector").ifEmpty { null }
            }
            val nodeIds = mutableListOf<Int>()
            payload.optJSONArray("nodeIds")?.let { arr ->
                for (i in 0 until arr.length()) nodeIds += arr.optInt(i)
            }
            val elements = nodeIds.mapNotNull { doc.byId[it] }
            val result: Any = when (op) {
                "select" -> doc.descriptors(
                    doc.select(
                        selector ?: "",
                        if (payload.optBoolean("context")) elements else null,
                    ),
                )
                "children" -> doc.descriptors(
                    elements.flatMap { it.elementChildren() }
                        .filterBySelector(doc, selector),
                )
                "parent" -> doc.descriptors(
                    elements.mapNotNull { it.parent }
                        .distinctIdentity()
                        .filterBySelector(doc, selector),
                )
                "parents" -> doc.descriptors(
                    elements.flatMap { ancestorsOf(it) }
                        .distinctIdentity()
                        .filterBySelector(doc, selector),
                )
                "closest" -> doc.descriptors(
                    elements.mapNotNull { el ->
                        (listOf(el) + ancestorsOf(el))
                            .firstOrNull { doc.matches(it, selector ?: "") }
                    }.distinctIdentity(),
                )
                "next" -> doc.descriptors(
                    elements.mapNotNull { siblingAt(it, 1) }
                        .distinctIdentity()
                        .filterBySelector(doc, selector),
                )
                "prev" -> doc.descriptors(
                    elements.mapNotNull { siblingAt(it, -1) }
                        .distinctIdentity()
                        .filterBySelector(doc, selector),
                )
                "siblings" -> doc.descriptors(
                    elements.flatMap { el ->
                        el.parent?.elementChildren()?.filter { it !== el } ?: emptyList()
                    }.distinctIdentity().filterBySelector(doc, selector),
                )
                "matches" -> JSONArray().apply {
                    elements.forEach { put(doc.matches(it, selector ?: "")) }
                }
                else -> throw IllegalStateException("cheerio 不支持的操作：$op")
            }
            return JSONObject().put("value", result)
        }

        private fun List<HtmlEngine.Element>.filterBySelector(
            doc: CheerioDoc,
            selector: String?,
        ): List<HtmlEngine.Element> =
            if (selector.isNullOrBlank()) {
                this
            } else {
                filter { doc.matches(it, selector) }
            }

        private fun List<HtmlEngine.Element>.distinctIdentity(): List<HtmlEngine.Element> {
            val seen = IdentityHashMap<HtmlEngine.Element, Boolean>()
            return filter { seen.put(it, true) == null }
        }

        private fun ancestorsOf(el: HtmlEngine.Element): List<HtmlEngine.Element> {
            val out = mutableListOf<HtmlEngine.Element>()
            var current = el.parent
            while (current != null && current.tag != "#document") {
                out += current
                current = current.parent
            }
            return out
        }

        private fun siblingAt(el: HtmlEngine.Element, offset: Int): HtmlEngine.Element? {
            val siblings = el.parent?.elementChildren() ?: return null
            val index = siblings.indexOf(el)
            return if (index < 0) null else siblings.getOrNull(index + offset)
        }
    }

    /** cheerio 文档：宿主持解析树并给节点编号，JS 侧只拿描述符 */
    private class CheerioDoc(
        val docId: Int,
        val root: HtmlEngine.Element,
        val html: String,
    ) {
        val byId = mutableMapOf<Int, HtmlEngine.Element>()
        private val ids = IdentityHashMap<HtmlEngine.Element, Int>()

        init {
            var next = 0
            ids[root] = next
            byId[next] = root
            next++
            for (el in root.descendants()) {
                ids[el] = next
                byId[next] = el
                next++
            }
        }

        fun descriptor(el: HtmlEngine.Element): JSONObject {
            val attrs = JSONObject()
            el.attrs.forEach { (key, value) -> attrs.put(key, value) }
            return JSONObject()
                .put("nodeId", ids[el] ?: -1)
                .put("docId", docId)
                .put("tag", el.tag)
                .put("tagName", el.tag)
                .put("name", el.tag)
                .put("type", "tag")
                .put("attrs", attrs)
                .put("attribs", JSONObject(attrs.toString()))
                .put("text", el.text())
                .put("html", el.innerHtml())
                .put("outerHtml", el.outerHtml())
        }

        fun descriptors(elements: List<HtmlEngine.Element>): JSONArray =
            JSONArray().apply { elements.forEach { put(descriptor(it)) } }

        /** 逗号分组选择器（HtmlEngine 只认单组，这里拆开并集、按文档序） */
        fun select(selector: String, contexts: List<HtmlEngine.Element>?): List<HtmlEngine.Element> {
            val groups = MusicFreeEngine.splitSelectorGroups(selector)
            if (groups.isEmpty()) return emptyList()
            val scopes = contexts ?: listOf(root)
            val found = IdentityHashMap<HtmlEngine.Element, Boolean>()
            val out = mutableListOf<HtmlEngine.Element>()
            for (group in groups) {
                for (scope in scopes) {
                    for (el in HtmlEngine.select(scope, group)) {
                        if (found.put(el, true) == null) out += el
                    }
                }
            }
            return out.sortedBy { ids[it] ?: Int.MAX_VALUE }
        }

        fun matches(el: HtmlEngine.Element, selector: String): Boolean =
            select(selector, null).any { it === el }
    }

    /* ---------------- 纯逻辑（单测覆盖） ---------------- */

    /** org.json optString 对 JSON null 返回 "null" 字符串，这里统一按空串处理 */
    private fun JSONObject.stringOrEmpty(key: String): String =
        if (isNull(key)) "" else optString(key)

    internal fun parseMeta(result: JSONObject): Meta {
        val platform = result.stringOrEmpty("platform").trim()
        if (platform.isEmpty()) {
            throw IllegalStateException("插件没声明 platform，无法导入")
        }
        val methods = mutableListOf<String>()
        result.optJSONArray("methods")?.let { arr ->
            for (i in 0 until arr.length()) methods += arr.optString(i)
        }
        val supported = mutableListOf<String>()
        result.optJSONArray("supportedSearchType")?.let { arr ->
            for (i in 0 until arr.length()) {
                val type = arr.optString(i).trim().lowercase()
                if (type.isNotEmpty() && type !in supported) supported += type
            }
        }
        return Meta(
            platform = platform,
            version = result.stringOrEmpty("version").trim().ifEmpty { "未知版本" },
            author = result.stringOrEmpty("author").trim().ifEmpty { null },
            description = result.stringOrEmpty("description").trim().ifEmpty { null },
            srcUrl = result.stringOrEmpty("srcUrl").trim().ifEmpty { null },
            capabilities = capabilitiesFromMethods(methods),
            userVariables = userVariablesToSettings(result.optJSONArray("userVariables")),
            supportedSearchType = supported,
            defaultSearchType = result.stringOrEmpty("defaultSearchType")
                .trim().lowercase().ifEmpty { null },
        )
    }

    /** 导出方法 -> 能力标签（旧名归一：getMusicSheetInfo 算歌单） */
    internal fun capabilitiesFromMethods(methods: Collection<String>): List<String> {
        val set = methods.toSet()
        return buildList {
            if ("search" in set) add("搜索")
            if ("getMediaSource" in set) add("播放")
            if ("getRecommendPlaylistTags" in set ||
                "getRecommendPlaylistsByTag" in set
            ) {
                add("推荐")
            }
            if ("getAlbumInfo" in set) add("专辑")
            if ("getPlaylistInfo" in set || "getMusicSheetInfo" in set) add("歌单")
            if ("getTopLists" in set || "getTopListDetail" in set) add("榜单")
        }
    }

    /** userVariables[{key,name,hint}] -> SourceSetting(type=text，hint 作 placeholder) */
    internal fun userVariablesToSettings(arr: JSONArray?): List<SourceSetting> {
        if (arr == null) return emptyList()
        val out = mutableListOf<SourceSetting>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val key = item.stringOrEmpty("key").trim()
            if (key.isEmpty() || out.any { it.key == key }) continue
            val name = item.stringOrEmpty("name").trim().ifEmpty { key }
            val hint = item.stringOrEmpty("hint").trim().ifEmpty { null }
            val secretHint = (key + name + (hint ?: "")).lowercase()
            out += SourceSetting(
                key = key,
                title = name,
                type = "text",
                defaultValue = item.stringOrEmpty("defaultValue").ifEmpty {
                    item.stringOrEmpty("default")
                }.ifEmpty { null },
                secret = listOf("password", "token", "secret", "cookie", "密钥", "密码", "令牌")
                    .any { secretHint.contains(it) },
                placeholder = hint,
            )
        }
        return out
    }

    private fun mapItemBooks(
        source: InstalledSource,
        data: JSONArray?,
        mfType: String,
    ): List<Book> {
        if (data == null) return emptyList()
        val books = mutableListOf<Book>()
        val seen = mutableSetOf<String>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val book = mapItemBook(source.key, source.name, item, mfType)
            // 按稳定 id 去重：同书易变字段不同（播放量/封面）只留一条
            if (!seen.add(book.id)) continue
            books += book
        }
        return books
    }

    /**
     * 原始 item -> Book。bookUrl 存完整 item JSON（加 _mfType 标记），
     * urlAsIs=true，详情/播放原样透传；id 是稳定身份（stableBookId），
     * 不含易变字段，同书播放量/封面/更新时间变了 id 不变。
     */
    internal fun mapItemBook(
        sourceKey: String,
        sourceName: String,
        item: JSONObject,
        mfType: String,
    ): Book {
        val stored = JSONObject(item.toString()).put("_mfType", mfType)
        val bookUrl = stored.toString()
        val cover = firstItemString(
            item, "artwork", "cover", "coverImg", "coverUrl",
            "thumb_url", "thumb", "pic", "image", "img",
        )
        val chapterCount = when (mfType) {
            "music" -> 1
            else -> {
                val declared = parseItemCount(
                    item, "worksNum", "chapter_count", "chapterCount",
                    "tracks", "trackCount", "episodeCount", "total",
                )
                if (declared > 0) {
                    declared
                } else {
                    item.optJSONArray("musicList")?.length() ?: 0
                }
            }
        }
        val playsRaw = item.opt("playCount") ?: item.opt("plays") ?: item.opt("play_count")
        val tags = mutableListOf<String>()
        item.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val tag = when (val value = arr.opt(i)) {
                    is JSONObject -> SourceMapping.cleanText(
                        SourceMapping.firstString(value, "name", "title"),
                    )
                    else -> SourceMapping.cleanText(SourceMapping.valueToString(value))
                }
                if (tag.isNotEmpty()) tags += tag
            }
        }
        return Book(
            id = stableBookId(sourceKey, item, mfType),
            title = cleanBookTitle(
                SourceMapping.cleanText(
                    firstItemString(item, "title", "name", "albumName", "playlistName"),
                ),
            ).ifEmpty { "未命名" },
            author = SourceMapping.cleanText(
                personName(item, "artist", "author", "artistName", "creator"),
            ),
            narrator = SourceMapping.cleanText(
                personName(item, "narrator", "announcer", "dubber", "anchor"),
            ),
            sourceName = sourceName,
            category = SourceMapping.cleanText(
                firstItemString(item, "genre", "category"),
            ),
            chapterCount = chapterCount,
            coverColor = SourceMapping.DEFAULT_COVER_COLOR,
            coverUrl = cover.ifEmpty { null }?.let { SourceMapping.resolveUrl(it, null) },
            intro = cleanBookIntro(
                SourceMapping.cleanText(
                    firstItemString(item, "description", "intro", "abstract", "desc"),
                ),
            ),
            plays = SourceMapping.valueToString(playsRaw),
            playsCount = parseItemCountValue(playsRaw).toLong(),
            rating = firstItemString(item, "rating", "score"),
            updated = firstItemString(item, "updated", "updateTime", "lastUpdate"),
            tags = tags,
            sourceKey = sourceKey,
            bookUrl = bookUrl,
            urlAsIs = true,
            paidState = paidStateOf(item),
        )
    }

    /** 原始 track item -> Chapter，url 存 item JSON 原样透传给 getMediaSource */
    internal fun mapChapter(item: JSONObject, index: Int): Chapter {
        val durationRaw = item.opt("duration") ?: item.opt("durationSec")
            ?: item.opt("length")
        val durationSec = if (durationRaw is Number && durationRaw.toDouble() > 86_400) {
            // 少数插件 duration 是毫秒；超过一天的秒数不现实，按毫秒折算
            (durationRaw.toDouble() / 1000).toInt()
        } else {
            SourceMapping.parseDurationSec(durationRaw)
        }
        return Chapter(
            index = index,
            title = cleanChapterTitle(
                SourceMapping.cleanText(firstItemString(item, "title", "name")),
            ).ifEmpty { "第${index + 1}集" },
            durationSec = durationSec,
            url = item.toString(),
            urlAsIs = true,
            paid = booleanField(item, "isPaid", "paid"),
            vip = booleanField(item, "vip", "isVip"),
            paidState = paidStateOf(item),
        )
    }

    /* ---------------- 书/章稳定身份（纯函数） ---------------- */

    /**
     * 书的稳定 id：`$sourceKey|mf:<mfType>:<身份>`（保留 sourceKey| 前缀，
     * 按源清缓存的前缀匹配不变）。身份优先取插件的稳定字段
     * （platform + id/albumId/bookId/playlistId/trackId 等，按 mfType
     * 选字段：专辑不拿 trackId、单曲不拿 albumId，免得拿错层级）；
     * 没有稳定字段时用规范化 JSON 哈希（剔易变字段、键排序，
     * 见 canonicalItemJson）。bookUrl 仍存完整 JSON 透传，不受影响。
     */
    internal fun stableBookId(sourceKey: String, item: JSONObject, mfType: String): String =
        "$sourceKey|mf:$mfType:${stableItemIdentity(item, bookIdentityFields(mfType))}"

    /**
     * 从存量 bookUrl（完整 item JSON，带 _mfType）算稳定 id；
     * 不是 MusicFree 书（非 JSON 对象/无 _mfType 标记）返回 null。
     * 详情组装（SourceMapping.buildDetail）与存量迁移都走这里。
     */
    internal fun stableBookIdForBookUrl(sourceKey: String, bookUrl: String): String? {
        if (sourceKey.isEmpty()) return null
        val item = parseItemObjectOrNull(bookUrl) ?: return null
        val mfType = item.stringOrEmpty("_mfType").trim()
        if (mfType.isEmpty()) return null
        return stableBookId(sourceKey, item, mfType)
    }

    /** 存量书（书架/历史落盘的 Book）应迁移到的稳定 id，非 MusicFree 书为 null */
    internal fun stableIdForStoredBook(book: Book): String? =
        stableBookIdForBookUrl(book.sourceKey, book.bookUrl)

    /**
     * 旧式 id 是否就是 [book] 这本书。旧 id = "$sourceKey|<旧 item JSON>"，
     * JSON 里易变字段可能已和现在不同：解析旧 JSON 算稳定 id 再比，
     * 同书认得出、不同书不误认。VM 匹配书架/历史存量时用。
     */
    internal fun legacyIdMatches(legacyId: String, book: Book): Boolean {
        if (legacyId.isEmpty()) return false
        if (legacyId == book.id) return true
        if (book.sourceKey.isEmpty()) return false
        if (legacyId == "${book.sourceKey}|${book.bookUrl}") return true
        val prefix = "${book.sourceKey}|"
        if (!legacyId.startsWith(prefix)) return false
        val legacyStable = stableBookIdForBookUrl(
            book.sourceKey,
            legacyId.removePrefix(prefix),
        ) ?: return false
        return legacyStable == book.id
    }

    /**
     * 章节稳定身份键（只作去重 key，不改 Chapter.url 透传）：
     * 章节 url 是整段 item JSON，buildDetail 按 url 去重时易变字段
     * 不同的同集去不掉，这里给规范化身份。非 JSON 返回 null，
     * 调用方回退原 url。只认集级字段，不拿 albumId/bookId
     * （全书同值，会把整本目录误去重成一集）。
     */
    internal fun stableChapterKey(chapterUrl: String): String? {
        val item = parseItemObjectOrNull(chapterUrl) ?: return null
        return "mfch:" + stableItemIdentity(item, CHAPTER_IDENTITY_FIELDS)
    }

    private fun parseItemObjectOrNull(json: String): JSONObject? {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{")) return null
        return try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            null
        }
    }

    /** 按 mfType 的稳定字段优先级（MusicFree 标准 item 是 platform+id，其余是插件常见别名） */
    private fun bookIdentityFields(mfType: String): List<String> = when (mfType) {
        "album" -> listOf(
            "id", "albumId", "album_id", "bookId", "book_id", "albumid", "bid",
        )
        "playlist" -> listOf(
            "id", "playlistId", "playlist_id", "musicSheetId", "sheetId",
            "listId", "bookId", "book_id",
        )
        "music" -> listOf(
            "id", "trackId", "track_id", "songId", "musicId", "mid",
            "songmid", "hash", "rid", "bookId", "book_id",
        )
        else -> listOf(
            "id", "albumId", "playlistId", "bookId", "book_id",
            "trackId", "track_id", "songId", "musicId",
        )
    }

    private val CHAPTER_IDENTITY_FIELDS = listOf(
        "id", "trackId", "track_id", "songId", "musicId", "mid",
        "songmid", "hash", "rid",
    )

    private fun stableItemIdentity(item: JSONObject, fields: List<String>): String {
        val platform = identityValue(item.opt("platform"))
        for (field in fields) {
            val value = identityValue(item.opt(field)) ?: continue
            // platform 进身份：聚合插件同 id 不同平台是两本书
            val platformPart = platform?.let { escapeIdentityPart(it) + ":" } ?: ""
            return "id:$platformPart${escapeIdentityPart(field)}:${escapeIdentityPart(value)}"
        }
        return "h:" + sha256Hex(canonicalItemJson(item)).take(32)
    }

    /** 稳定字段值：字符串/数字才认；空、0、-1、"null" 等占位值当没有（防全书撞 id） */
    private fun identityValue(value: Any?): String? {
        val text = when (value) {
            is String -> value.trim()
            is Number -> SourceMapping.valueToString(value).trim()
            else -> return null
        }
        return text.takeIf {
            it.isNotEmpty() && it != "0" && it != "-1" &&
                !it.equals("null", ignoreCase = true) &&
                !it.equals("undefined", ignoreCase = true)
        }
    }

    /** 身份段转义，保证拼接单射（值里带 | : % 不与分隔符混淆） */
    private fun escapeIdentityPart(text: String): String =
        text.replace("%", "%25").replace("|", "%7C").replace(":", "%3A")

    /**
     * 规范化 JSON（无稳定字段时的身份材料）：键排序、剔易变字段
     * （任意层级）与下划线内部字段（含 _mfType，类型已在 id 前缀里）、
     * 数字归一（1 与 1.0 同形）、字符串去首尾空白。
     */
    private fun canonicalItemJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = mutableListOf<String>()
            value.keys().forEach { key ->
                if (key !in VOLATILE_ITEM_KEYS && !key.startsWith("_")) keys += key
            }
            keys.sort()
            keys.joinToString(",", "{", "}") { key ->
                JSONObject.quote(key) + ":" + canonicalItemJson(value.opt(key))
            }
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { i ->
            canonicalItemJson(value.opt(i))
        }
        is String -> JSONObject.quote(value.trim())
        is Number -> SourceMapping.valueToString(value).ifEmpty { "null" }
        is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString().trim())
    }

    /** 易变字段：播放量/更新时间/封面/集数/评分/热度等，变化不该换书身份 */
    private val VOLATILE_ITEM_KEYS = setOf(
        "playCount", "plays", "play_count", "playNum", "listenCount",
        "updated", "updateTime", "lastUpdate", "lastUpdated", "updatedAt",
        "update_at", "artwork", "cover", "coverImg", "coverUrl", "thumb",
        "thumb_url", "pic", "image", "img", "chapterCount", "chapter_count",
        "worksNum", "trackCount", "episodeCount", "total", "tracks",
        "musicList", "rating", "score", "subscribeCount", "collectCount",
        "favoriteCount", "likeCount", "commentCount", "shareCount",
        "hot", "heat", "popularity", "rank",
    )

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /* ---------------- axios config -> SourceHttp options（纯函数） ---------------- */

    /**
     * axios config JSON -> SourceHttp.executeOptions 的 options：
     * baseURL 拼 url、params 序列化进 query（数组 key[]=、嵌套 key[sub]=，
     * 与 axios 默认 paramsSerializer 一致）、headers 展平
     * （defaults.headers.common / 方法组）、data 对象转 JSON body、
     * auth 转 Basic 头、GET/HEAD 丢 body。
     */
    internal fun axiosToHttpOptions(config: JSONObject): JSONObject {
        val rawUrl = config.stringOrEmpty("url").trim()
        if (rawUrl.isEmpty()) throw IllegalStateException("插件请求缺地址")
        val baseUrl = config.stringOrEmpty("baseURL").trim()
        var url = when {
            rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true) -> rawUrl
            rawUrl.startsWith("//") -> "https:$rawUrl"
            baseUrl.isNotEmpty() ->
                baseUrl.trimEnd('/') + "/" + rawUrl.trimStart('/')
            else -> rawUrl
        }
        config.optJSONObject("params")?.let { params ->
            val pairs = mutableListOf<String>()
            params.keys().forEach { key ->
                appendParam(pairs, key, params.opt(key))
            }
            if (pairs.isNotEmpty()) {
                url += (if (url.contains('?')) "&" else "?") + pairs.joinToString("&")
            }
        }
        val method = config.stringOrEmpty("method").ifEmpty { "GET" }.uppercase()

        val headers = JSONObject()
        config.optJSONObject("headers")?.let { headerObj ->
            // 先 common 组、再方法组、最后顶层标量头（后写覆盖）
            listOf("common", method.lowercase()).forEach { group ->
                headerObj.optJSONObject(group)?.let { groupObj ->
                    groupObj.keys().forEach { key ->
                        val value = groupObj.opt(key)
                        if (value != null && value != JSONObject.NULL &&
                            value !is JSONObject && value !is JSONArray
                        ) {
                            headers.put(key, SourceMapping.valueToString(value))
                        }
                    }
                }
            }
            headerObj.keys().forEach { key ->
                val value = headerObj.opt(key)
                if (value != null && value != JSONObject.NULL &&
                    value !is JSONObject && value !is JSONArray
                ) {
                    headers.put(key, SourceMapping.valueToString(value))
                }
            }
        }
        config.optJSONObject("auth")?.let { auth ->
            val username = auth.stringOrEmpty("username")
            val password = auth.stringOrEmpty("password")
            if (username.isNotEmpty() || password.isNotEmpty()) {
                headers.put(
                    "Authorization",
                    "Basic " + SourceCrypto.encodeBase64("$username:$password".toByteArray(Charsets.UTF_8)),
                )
            }
        }

        var body: String? = null
        var contentType = config.stringOrEmpty("contentType").ifEmpty { null }
        when (val data = config.opt("data")) {
            null, JSONObject.NULL -> Unit
            is String -> body = data
            is JSONObject -> {
                body = data.toString()
                if (contentType == null) contentType = "application/json"
            }
            is JSONArray -> {
                body = data.toString()
                if (contentType == null) contentType = "application/json"
            }
            is Number -> body = SourceMapping.valueToString(data)
            is Boolean -> body = SourceMapping.valueToString(data)
            else -> body = data.toString()
        }
        if (method == "GET" || method == "HEAD") body = null

        val options = JSONObject()
            .put("url", url)
            .put("method", method)
            .put("headers", headers)
        if (body != null) options.put("body", body)
        if (contentType != null) options.put("contentType", contentType)
        return options
    }

    private fun appendParam(pairs: MutableList<String>, key: String, value: Any?) {
        when (value) {
            null, JSONObject.NULL -> Unit
            is JSONObject -> value.keys().forEach { subKey ->
                appendParam(pairs, "$key[$subKey]", value.opt(subKey))
            }
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    appendParam(pairs, "$key[]", value.opt(i))
                }
            }
            else -> pairs += encodeQuery(key) + "=" +
                encodeQuery(SourceMapping.valueToString(value))
        }
    }

    private fun encodeQuery(text: String): String =
        URLEncoder.encode(text, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    /** 选择器逗号分组拆分（尊重 [] () 与引号内的逗号） */
    internal fun splitSelectorGroups(selector: String): List<String> {
        val groups = mutableListOf<String>()
        var bracket = 0
        var paren = 0
        var quote: Char? = null
        var start = 0
        for (i in selector.indices) {
            val c = selector[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '[' -> bracket++
                c == ']' -> bracket--
                c == '(' -> paren++
                c == ')' -> paren--
                c == ',' && bracket == 0 && paren == 0 -> {
                    groups += selector.substring(start, i).trim()
                    start = i + 1
                }
            }
        }
        groups += selector.substring(start).trim()
        return groups.filter { it.isNotEmpty() }
    }

    /* ---------------- item 字段小工具 ---------------- */

    private fun firstItemString(item: JSONObject, vararg keys: String): String =
        SourceMapping.firstString(item, *keys)

    /** artist/author 可能是字符串、{name} 对象或数组，统一拼成名字 */
    private fun personName(item: JSONObject, vararg keys: String): String {
        for (key in keys) {
            when (val value = item.opt(key)) {
                is String -> if (value.isNotBlank()) return value
                is JSONObject -> {
                    val name = SourceMapping.firstString(value, "name", "title")
                    if (name.isNotEmpty()) return name
                }
                is JSONArray -> {
                    val names = mutableListOf<String>()
                    for (i in 0 until value.length()) {
                        when (val entry = value.opt(i)) {
                            is String -> if (entry.isNotBlank()) names += entry
                            is JSONObject -> {
                                val name = SourceMapping.firstString(entry, "name", "title")
                                if (name.isNotEmpty()) names += name
                            }
                        }
                    }
                    if (names.isNotEmpty()) return names.joinToString("、")
                }
            }
        }
        return ""
    }

    private fun parseItemCount(item: JSONObject, vararg keys: String): Int {
        for (key in keys) {
            val count = parseItemCountValue(item.opt(key))
            if (count > 0) return count
        }
        return 0
    }

    private fun parseItemCountValue(value: Any?): Int = when (value) {
        is Number -> value.toInt().coerceAtLeast(0)
        is String -> Regex("\\d+").find(value)?.value?.toIntOrNull() ?: 0
        else -> 0
    }

    private fun booleanField(item: JSONObject, vararg keys: String): Boolean =
        keys.any { SourceMapping.optBooleanFlexible(item, it) }

    private fun paidStateOf(item: JSONObject): String = when {
        booleanField(item, "vip", "isVip") -> "vip"
        item.has("isPaid") ->
            if (SourceMapping.optBooleanFlexible(item, "isPaid")) "paid" else "free"
        item.has("paid") ->
            if (SourceMapping.optBooleanFlexible(item, "paid")) "paid" else "free"
        else -> ""
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host }.getOrNull()
            ?: url.substringAfter("://", "")
                .substringBefore('/').substringBefore('?').substringBefore(':')
                .trim()

    /* ---------------- crypto 宿主（crypto-js 子集后端） ---------------- */

    private fun cryptoOp(payload: JSONObject): JSONObject {
        return when (payload.optString("op")) {
            "digest" -> JSONObject().put(
                "value",
                bytesToHex(
                    digestBytes(
                        payload.optString("algo"),
                        hexToBytes(payload.optString("dataHex")),
                    ),
                ),
            )
            "hmac" -> JSONObject().put(
                "value",
                bytesToHex(
                    hmacBytes(
                        payload.optString("algo"),
                        hexToBytes(payload.optString("keyHex")),
                        hexToBytes(payload.optString("dataHex")),
                    ),
                ),
            )
            "cipher" -> JSONObject().put("value", bytesToHex(cipherBytes(payload)))
            "evpKdf" -> {
                val derived = evpBytesToKey(
                    password = hexToBytes(payload.optString("passwordHex")),
                    salt = hexToBytes(payload.optString("saltHex")),
                    keyBytes = payload.optInt("keyBytes", 32),
                    ivBytes = payload.optInt("ivBytes", 16),
                )
                JSONObject()
                    .put("keyHex", bytesToHex(derived.first))
                    .put("ivHex", bytesToHex(derived.second))
            }
            "pbkdf2" -> JSONObject().put(
                "value",
                bytesToHex(
                    pbkdf2Bytes(
                        algo = payload.optString("algo"),
                        password = hexToBytes(payload.optString("passwordHex")),
                        salt = hexToBytes(payload.optString("saltHex")),
                        iterations = payload.optInt("iterations", 1).coerceAtLeast(1),
                        keyBytes = payload.optInt("keyBytes", 16).coerceIn(1, 1024),
                    ),
                ),
            )
            else -> throw IllegalStateException("插件调用了不支持的加密操作")
        }
    }

    private fun digestBytes(algo: String, data: ByteArray): ByteArray = try {
        MessageDigest.getInstance(algo).digest(data)
    } catch (e: Exception) {
        throw IllegalStateException("插件用了不支持的哈希算法：$algo", e)
    }

    private fun hmacBytes(algo: String, key: ByteArray, data: ByteArray): ByteArray {
        val macAlgo = when (algo) {
            "MD5" -> "HmacMD5"
            "SHA-1" -> "HmacSHA1"
            "SHA-224" -> "HmacSHA224"
            "SHA-256" -> "HmacSHA256"
            "SHA-384" -> "HmacSHA384"
            "SHA-512" -> "HmacSHA512"
            else -> throw IllegalStateException("插件用了不支持的 Hmac 算法：$algo")
        }
        return try {
            Mac.getInstance(macAlgo).apply {
                init(SecretKeySpec(key, macAlgo))
            }.doFinal(data)
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("插件 Hmac 计算失败", e)
        }
    }

    private fun cipherBytes(payload: JSONObject): ByteArray {
        val algo = payload.optString("algo").ifEmpty { "AES" }
        val mode = payload.optString("mode").ifEmpty { "CBC" }.uppercase()
        val padding = payload.optString("padding").ifEmpty { "Pkcs7" }
        val encrypt = payload.optBoolean("encrypt", true)
        val key = hexToBytes(payload.optString("keyHex"))
        val iv = hexToBytes(payload.optString("ivHex"))
        var data = hexToBytes(payload.optString("dataHex"))
        val blockSize = if (algo == "AES") 16 else 8
        val jcePadding = when (padding) {
            "Pkcs7" -> "PKCS5Padding"
            "NoPadding", "ZeroPadding" -> "NoPadding"
            else -> throw IllegalStateException("插件用了不支持的填充方式：$padding")
        }
        if (padding == "ZeroPadding" && encrypt) {
            // CryptoJS ZeroPadding：补零到块长整数倍（整块时再补一整块）
            val padLength = blockSize - (data.size % blockSize)
            data = data + ByteArray(padLength)
        }
        val result = try {
            val cipher = Cipher.getInstance("$algo/$mode/$jcePadding")
            val keySpec = SecretKeySpec(key, algo)
            if (mode == "ECB") {
                cipher.init(
                    if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
                    keySpec,
                )
            } else {
                val ivBytes = if (iv.size == blockSize) iv else ByteArray(blockSize)
                cipher.init(
                    if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,
                    keySpec,
                    IvParameterSpec(ivBytes),
                )
            }
            cipher.doFinal(data)
        } catch (e: Exception) {
            throw IllegalStateException("插件加密参数不对（$algo/$mode），无法处理", e)
        }
        return if (padding == "ZeroPadding" && !encrypt) {
            var end = result.size
            while (end > 0 && result[end - 1].toInt() == 0) end--
            result.copyOf(end)
        } else {
            result
        }
    }

    /** OpenSSL EVP_BytesToKey（MD5、1 轮）：crypto-js 口令模式派生 key+iv */
    private fun evpBytesToKey(
        password: ByteArray,
        salt: ByteArray,
        keyBytes: Int,
        ivBytes: Int,
    ): Pair<ByteArray, ByteArray> {
        val out = mutableListOf<Byte>()
        var previous = ByteArray(0)
        while (out.size < keyBytes + ivBytes) {
            val digest = MessageDigest.getInstance("MD5")
            digest.update(previous)
            digest.update(password)
            digest.update(salt)
            previous = digest.digest()
            previous.forEach { out += it }
        }
        val all = ByteArray(out.size) { out[it] }
        return all.copyOfRange(0, keyBytes) to
            all.copyOfRange(keyBytes, keyBytes + ivBytes)
    }

    private fun pbkdf2Bytes(
        algo: String,
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyBytes: Int,
    ): ByteArray {
        val factoryAlgo = when (algo) {
            "SHA-1" -> "PBKDF2WithHmacSHA1"
            "SHA-256" -> "PBKDF2WithHmacSHA256"
            "SHA-512" -> "PBKDF2WithHmacSHA512"
            else -> throw IllegalStateException("插件 PBKDF2 用了不支持的哈希：$algo")
        }
        return try {
            val chars = CharArray(password.size) { (password[it].toInt() and 0xFF).toChar() }
            SecretKeyFactory.getInstance(factoryAlgo)
                .generateSecret(PBEKeySpec(chars, salt, iterations, keyBytes * 8))
                .encoded
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("插件 PBKDF2 计算失败", e)
        }
    }

    private fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        SecureRandom().nextBytes(buffer)
        return bytesToHex(buffer)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { !it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        val padded = if (clean.length % 2 == 1) "0$clean" else clean
        return ByteArray(padded.length / 2) { index ->
            padded.substring(index * 2, index * 2 + 2).toIntOrNull(16)?.toByte()
                ?: throw IllegalStateException("插件加密数据格式不对")
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /* ---------------- 常量与 JS 垫片 ---------------- */

    private const val MAX_SCRIPT_BYTES = 1024 * 1024
    private const val DEFAULT_BUDGET_MS = 90_000L
    private const val DETAILS_BUDGET_MS = 180_000L
    private const val RESOLVE_BUDGET_MS = 30_000L
    private const val PROBE_BUDGET_MS = 30_000L
    private const val MAX_NO_PROGRESS_POLLS = 80
    private const val ENV_PLACEHOLDER = "__MF_ENV_JSON__"
    /** 常驻实例上限：听友等大插件各占一份 QuickJS 堆，3 个封顶防内存涨 */
    private const val MAX_RESIDENT = 3
    /** 音质记忆命中次数上限，到了失效重探原顺序（防锁死低档） */
    private const val QUALITY_MEMORY_HITS = 10
    /** 入口自检失败标记：复用实例全局被改坏，淘汰重建重试 */
    private const val STALE_RESIDENT_MARKER = "__mfResidentStale"

    /** probe 时没有 InstalledSource，http 宿主用的占位 module */
    private val PROBE_MODULE = YqpModule(
        id = "musicfree",
        name = "MusicFree",
        baseUrl = null,
        headers = emptyMap(),
        isJavascript = true,
        script = null,
        categories = emptyList(),
        allowedHttpHosts = emptyList(),
        rawJson = "{}",
    )

    /**
     * JS prelude：module/exports/require/env/console/process/URL +
     * axios/crypto-js/cheerio/dayjs/qs/he/big-integer 垫片。
     * 注意不要在里面写 Kotlin 模板占位符形态的字符序列。
     */
    private val PRELUDE: String = """
// MusicFree 插件运行时 prelude：注入 module/exports/require/env/console/process/URL
// 与 axios/crypto-js/cheerio/dayjs/qs/he/big-integer 等垫片。
// 全部宿主能力转 __hostCall(name, json) 同步调用（http/crypto/cheerio/random/log）。
// 注意：本文件会嵌入 Kotlin 原始字符串，不要写反引号、美元加花括号、三连引号。
var __mfHost = __hostCall;
var __mfHostCalls = 0;
function __mfCall(name, payload) {
  __mfHostCalls++;
  var raw = __mfHost(name, JSON.stringify(payload || {}));
  return raw ? JSON.parse(raw) : null;
}
function __mfUnsupported(what) {
  throw new Error("插件用到了本运行时不支持的功能：" + what);
}

/* ---------------- 全局基础 ---------------- */
var global = globalThis;
var self = globalThis;
var window = globalThis;
var console = {
  log: function () {}, info: function () {}, warn: function () {},
  error: function () {}, debug: function () {}, trace: function () {}
};
var process = {
  platform: "android",
  version: "v18.0.0",
  env: {},
  argv: [],
  cwd: function () { return "/"; },
  nextTick: function (fn) {
    var args = Array.prototype.slice.call(arguments, 1);
    __mfTimers.push({ id: ++__mfTimerSeq, fn: fn, args: args, interval: false, runs: 0, periodMs: 0, dueAt: 0 });
  }
};
var __dirname = "";
var __filename = "plugin.js";

/* ---------------- 定时器队列（QuickJS 无事件循环，轮询时推进） ---------------- */
var __mfTimers = [];
var __mfTimerSeq = 0;
function __mfAddTimer(fn, ms, args, interval) {
  var id = ++__mfTimerSeq;
  if (typeof fn === "function") {
    // ms 必须生效：原先忽略延迟、每轮轮询立即执行，插件用
    // setTimeout 做退避/限速时会变成无延迟连打请求（付费源扣分）
    var delayMs = Number(ms);
    if (!(delayMs > 0)) delayMs = 0;
    if (delayMs > 600000) delayMs = 600000;
    __mfTimers.push({
      id: id, fn: fn, args: args, interval: !!interval, runs: 0,
      periodMs: delayMs, dueAt: Date.now() + delayMs
    });
  }
  return id;
}
function setTimeout(fn, ms) {
  return __mfAddTimer(fn, ms, Array.prototype.slice.call(arguments, 2), false);
}
function setInterval(fn, ms) {
  return __mfAddTimer(fn, ms, Array.prototype.slice.call(arguments, 2), true);
}
function setImmediate(fn) {
  return __mfAddTimer(fn, 0, Array.prototype.slice.call(arguments, 1), false);
}
function __mfClearTimer(id) {
  __mfTimers = __mfTimers.filter(function (t) { return t.id !== id; });
}
function clearTimeout(id) { __mfClearTimer(id); }
function clearInterval(id) { __mfClearTimer(id); }
function clearImmediate(id) { __mfClearTimer(id); }
function __mfRunTimers() {
  var now = Date.now();
  var queue = __mfTimers;
  __mfTimers = [];
  for (var i = 0; i < queue.length; i++) {
    var t = queue[i];
    if (t.dueAt > now) { __mfTimers.push(t); continue; }
    t.runs++;
    try { t.fn.apply(null, t.args); } catch (e) { /* 定时器回调出错不拖垮入口 */ }
    if (t.interval && t.runs < 1000) {
      // 按周期重排（落后太多直接从现在起算，不连环补跑）
      t.dueAt = Math.max(t.dueAt + t.periodMs, Date.now() + t.periodMs);
      __mfTimers.push(t);
    }
  }
}
function __mfNextTimerInMs() {
  if (!__mfTimers.length) return -1;
  var now = Date.now();
  var next = Infinity;
  for (var i = 0; i < __mfTimers.length; i++) {
    if (__mfTimers[i].dueAt < next) next = __mfTimers[i].dueAt;
  }
  return Math.max(0, next - now);
}

/* ---------------- 入口结果状态（Kotlin 轮询） ---------------- */
var __mfState = { state: "pending", value: null, error: null };
function __mfPoll() {
  __mfRunTimers();
  return JSON.stringify({
    state: __mfState.state,
    value: __mfState.value,
    error: __mfState.error,
    hostCalls: __mfHostCalls,
    timers: __mfTimers.length,
    nextTimerInMs: __mfNextTimerInMs()
  });
}

/* ---------------- env ---------------- */
var env = __MF_ENV_JSON__;
env.getUserVariables = function () { return env.userVariables || {}; };
globalThis.env = env;

/* ---------------- 编码小工具 ---------------- */
function __mfUtf8Bytes(str) {
  var bin = unescape(encodeURIComponent(String(str)));
  var out = [];
  for (var i = 0; i < bin.length; i++) out.push(bin.charCodeAt(i) & 0xff);
  return out;
}
function __mfBytesToUtf8(bytes) {
  var bin = "";
  for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i] & 0xff);
  try { return decodeURIComponent(escape(bin)); } catch (e) { return bin; }
}
function __mfBytesToHex(bytes) {
  var s = "";
  for (var i = 0; i < bytes.length; i++) {
    var h = (bytes[i] & 0xff).toString(16);
    s += h.length === 1 ? "0" + h : h;
  }
  return s;
}
function __mfHexToBytes(hex) {
  var clean = String(hex).replace(/\s+/g, "");
  if (clean.length % 2 === 1) clean = "0" + clean;
  var out = [];
  for (var i = 0; i < clean.length; i += 2) {
    out.push(parseInt(clean.substr(i, 2), 16) & 0xff);
  }
  return out;
}
var __mfB64Alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
function __mfBytesToBase64(bytes) {
  var out = "";
  for (var i = 0; i < bytes.length; i += 3) {
    var a = bytes[i], b = i + 1 < bytes.length ? bytes[i + 1] : 0;
    var c = i + 2 < bytes.length ? bytes[i + 2] : 0;
    out += __mfB64Alphabet.charAt(a >> 2);
    out += __mfB64Alphabet.charAt(((a & 3) << 4) | (b >> 4));
    out += i + 1 < bytes.length ? __mfB64Alphabet.charAt(((b & 15) << 2) | (c >> 6)) : "=";
    out += i + 2 < bytes.length ? __mfB64Alphabet.charAt(c & 63) : "=";
  }
  return out;
}
function __mfBase64ToBytes(text) {
  var clean = String(text).replace(/\s+/g, "").replace(/-/g, "+").replace(/_/g, "/");
  var out = [], buffer = 0, bits = 0;
  for (var i = 0; i < clean.length; i++) {
    var ch = clean.charAt(i);
    if (ch === "=") break;
    var v = __mfB64Alphabet.indexOf(ch);
    if (v < 0) continue;
    buffer = (buffer << 6) | v;
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      out.push((buffer >> bits) & 0xff);
    }
  }
  return out;
}
function btoa(str) {
  var bytes = [];
  var s = String(str);
  for (var i = 0; i < s.length; i++) bytes.push(s.charCodeAt(i) & 0xff);
  return __mfBytesToBase64(bytes);
}
function atob(str) {
  var bytes = __mfBase64ToBytes(str);
  var out = "";
  for (var i = 0; i < bytes.length; i++) out += String.fromCharCode(bytes[i]);
  return out;
}
function TextEncoder() {}
TextEncoder.prototype.encode = function (str) {
  return new Uint8Array(__mfUtf8Bytes(str == null ? "" : str));
};
function TextDecoder() {}
TextDecoder.prototype.decode = function (bytes) {
  if (!bytes) return "";
  var arr = [];
  var view = bytes instanceof ArrayBuffer ? new Uint8Array(bytes) : bytes;
  for (var i = 0; i < view.length; i++) arr.push(view[i] & 0xff);
  return __mfBytesToUtf8(arr);
};

/* ---------------- Buffer 最小集 ---------------- */
function __mfMakeBuffer(bytes) {
  var buf = { __mfBuffer: true, length: bytes.length };
  for (var i = 0; i < bytes.length; i++) buf[i] = bytes[i] & 0xff;
  buf.toString = function (enc) {
    var arr = [];
    for (var j = 0; j < buf.length; j++) arr.push(buf[j]);
    var e = String(enc || "utf8").toLowerCase();
    if (e === "hex") return __mfBytesToHex(arr);
    if (e === "base64") return __mfBytesToBase64(arr);
    if (e === "latin1" || e === "binary") {
      var s = "";
      for (var k = 0; k < arr.length; k++) s += String.fromCharCode(arr[k]);
      return s;
    }
    return __mfBytesToUtf8(arr);
  };
  buf.slice = function (start, end) {
    var arr = [];
    var from = start == null ? 0 : (start < 0 ? Math.max(0, buf.length + start) : start);
    var to = end == null ? buf.length : (end < 0 ? buf.length + end : Math.min(buf.length, end));
    for (var j = from; j < to; j++) arr.push(buf[j]);
    return __mfMakeBuffer(arr);
  };
  buf.toJSON = function () {
    var arr = [];
    for (var j = 0; j < buf.length; j++) arr.push(buf[j]);
    return { type: "Buffer", data: arr };
  };
  return buf;
}
var Buffer = {
  from: function (input, enc) {
    if (typeof input === "string") {
      var e = String(enc || "utf8").toLowerCase();
      if (e === "hex") return __mfMakeBuffer(__mfHexToBytes(input));
      if (e === "base64") return __mfMakeBuffer(__mfBase64ToBytes(input));
      if (e === "latin1" || e === "binary") {
        var arr = [];
        for (var i = 0; i < input.length; i++) arr.push(input.charCodeAt(i) & 0xff);
        return __mfMakeBuffer(arr);
      }
      return __mfMakeBuffer(__mfUtf8Bytes(input));
    }
    if (input && input.__mfBuffer) {
      var copy = [];
      for (var j = 0; j < input.length; j++) copy.push(input[j]);
      return __mfMakeBuffer(copy);
    }
    if (input && typeof input.length === "number") {
      var out = [];
      for (var k = 0; k < input.length; k++) out.push(input[k] & 0xff);
      return __mfMakeBuffer(out);
    }
    return __mfMakeBuffer([]);
  },
  alloc: function (size) {
    var arr = [];
    for (var i = 0; i < size; i++) arr.push(0);
    return __mfMakeBuffer(arr);
  },
  concat: function (list) {
    var out = [];
    (list || []).forEach(function (b) {
      for (var i = 0; i < b.length; i++) out.push(b[i] & 0xff);
    });
    return __mfMakeBuffer(out);
  },
  isBuffer: function (v) { return !!(v && v.__mfBuffer); },
  byteLength: function (str) { return __mfUtf8Bytes(str).length; }
};

/* ---------------- URL / URLSearchParams 最小集 ---------------- */
function URLSearchParams(init) {
  this._pairs = [];
  var self = this;
  if (typeof init === "string") {
    var s = init.replace(/^\?/, "");
    if (s) s.split("&").forEach(function (part) {
      var idx = part.indexOf("=");
      var k = idx < 0 ? part : part.substring(0, idx);
      var v = idx < 0 ? "" : part.substring(idx + 1);
      self._pairs.push([__mfQueryDecode(k), __mfQueryDecode(v)]);
    });
  } else if (init && typeof init === "object") {
    if (Array.isArray(init)) {
      init.forEach(function (p) { self._pairs.push([String(p[0]), String(p[1])]); });
    } else {
      Object.keys(init).forEach(function (k) { self._pairs.push([k, String(init[k])]); });
    }
  }
}
function __mfQueryDecode(s) {
  try { return decodeURIComponent(String(s).replace(/\+/g, " ")); }
  catch (e) { return String(s); }
}
URLSearchParams.prototype.get = function (k) {
  for (var i = 0; i < this._pairs.length; i++) {
    if (this._pairs[i][0] === k) return this._pairs[i][1];
  }
  return null;
};
URLSearchParams.prototype.getAll = function (k) {
  return this._pairs.filter(function (p) { return p[0] === k; })
    .map(function (p) { return p[1]; });
};
URLSearchParams.prototype.has = function (k) { return this.get(k) !== null; };
URLSearchParams.prototype.set = function (k, v) {
  this.delete(k);
  this._pairs.push([String(k), String(v)]);
};
URLSearchParams.prototype.append = function (k, v) {
  this._pairs.push([String(k), String(v)]);
};
URLSearchParams.prototype.delete = function (k) {
  this._pairs = this._pairs.filter(function (p) { return p[0] !== k; });
};
URLSearchParams.prototype.forEach = function (fn) {
  this._pairs.forEach(function (p) { fn(p[1], p[0]); });
};
URLSearchParams.prototype.entries = function () {
  var pairs = this._pairs.slice(), i = 0;
  return { next: function () {
    return i < pairs.length
      ? { value: pairs[i++], done: false }
      : { value: undefined, done: true };
  } };
};
URLSearchParams.prototype.keys = function () {
  var keys = this._pairs.map(function (p) { return p[0]; }), i = 0;
  return { next: function () {
    return i < keys.length
      ? { value: keys[i++], done: false }
      : { value: undefined, done: true };
  } };
};
URLSearchParams.prototype.values = function () {
  var vals = this._pairs.map(function (p) { return p[1]; }), i = 0;
  return { next: function () {
    return i < vals.length
      ? { value: vals[i++], done: false }
      : { value: undefined, done: true };
  } };
};
URLSearchParams.prototype.toString = function () {
  return this._pairs.map(function (p) {
    return encodeURIComponent(p[0]) + "=" + encodeURIComponent(p[1]);
  }).join("&");
};

function URL(url, base) {
  var href = String(url);
  if (base && !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(href)) {
    var b = new URL(String(base));
    if (href.indexOf("//") === 0) href = b.protocol + href;
    else if (href.charAt(0) === "/") href = b.origin + href;
    else if (href.charAt(0) === "?") href = b.origin + b.pathname + href;
    else {
      var dir = b.pathname.replace(/[^/]*${'$'}/, "");
      href = b.origin + dir + href;
    }
  }
  var m = /^([a-zA-Z][a-zA-Z0-9+.-]*:)?(\/\/([^/?#]*))?([^?#]*)(\?[^#]*)?(#.*)?${'$'}/.exec(href);
  if (!m) throw new Error("插件构造了无效的 URL：" + href);
  this.protocol = m[1] || "";
  var authority = m[3] || "";
  var atIdx = authority.lastIndexOf("@");
  this.username = "";
  this.password = "";
  if (atIdx >= 0) {
    var userinfo = authority.substring(0, atIdx);
    authority = authority.substring(atIdx + 1);
    var colon = userinfo.indexOf(":");
    this.username = colon < 0 ? userinfo : userinfo.substring(0, colon);
    this.password = colon < 0 ? "" : userinfo.substring(colon + 1);
  }
  this.host = authority;
  var portIdx = authority.lastIndexOf(":");
  if (portIdx > 0 && /^\d+${'$'}/.test(authority.substring(portIdx + 1))) {
    this.hostname = authority.substring(0, portIdx);
    this.port = authority.substring(portIdx + 1);
  } else {
    this.hostname = authority;
    this.port = "";
  }
  this.origin = this.protocol && this.host ? this.protocol + "//" + this.host : "null";
  this.pathname = m[4] || (this.host ? "/" : "");
  this.search = m[5] || "";
  this.hash = m[6] || "";
  this.searchParams = new URLSearchParams(this.search);
  var self = this;
  Object.defineProperty(this, "href", {
    get: function () {
      var qs = self.searchParams.toString();
      return self.protocol + (self.host ? "//" + self.host : "") + self.pathname +
        (qs ? "?" + qs : "") + self.hash;
    },
    set: function (v) {
      var u = new URL(String(v));
      self.protocol = u.protocol; self.host = u.host; self.hostname = u.hostname;
      self.port = u.port; self.origin = u.origin; self.pathname = u.pathname;
      self.search = u.search; self.hash = u.hash; self.searchParams = u.searchParams;
    }
  });
}
URL.prototype.toString = function () { return this.href; };
URL.prototype.toJSON = function () { return this.href; };

/* ---------------- FormData / Blob ---------------- */
function FormData() { this._fields = []; }
FormData.prototype.append = function (k, v) { this._fields.push([String(k), v]); };
FormData.prototype.set = function (k, v) { this.delete(k); this.append(k, v); };
FormData.prototype.get = function (k) {
  for (var i = 0; i < this._fields.length; i++) {
    if (this._fields[i][0] === k) return this._fields[i][1];
  }
  return null;
};
FormData.prototype.getAll = function (k) {
  return this._fields.filter(function (f) { return f[0] === k; })
    .map(function (f) { return f[1]; });
};
FormData.prototype.has = function (k) { return this.get(k) !== null; };
FormData.prototype.delete = function (k) {
  this._fields = this._fields.filter(function (f) { return f[0] !== k; });
};
function Blob() { __mfUnsupported("Blob"); }
function File() { __mfUnsupported("File"); }
function XMLHttpRequest() { __mfUnsupported("XMLHttpRequest，请用 axios"); }

/* ---------------- axios 垫片（同步宿主 http + 已 resolve 的 Promise） ---------------- */
function __mfMergeConfig(base, override) {
  var out = {};
  [base || {}, override || {}].forEach(function (src) {
    Object.keys(src).forEach(function (k) {
      if (k === "headers" && src.headers && typeof src.headers === "object") {
        var merged = {};
        var prev = out.headers || {};
        Object.keys(prev).forEach(function (hk) { merged[hk] = prev[hk]; });
        Object.keys(src.headers).forEach(function (hk) {
          var v = src.headers[hk];
          if (v && typeof v === "object" && merged[hk] && typeof merged[hk] === "object") {
            var sub = {};
            Object.keys(merged[hk]).forEach(function (sk) { sub[sk] = merged[hk][sk]; });
            Object.keys(v).forEach(function (sk) { sub[sk] = v[sk]; });
            merged[hk] = sub;
          } else {
            merged[hk] = v;
          }
        });
        out.headers = merged;
      } else if (src[k] !== undefined) {
        out[k] = src[k];
      }
    });
  });
  return out;
}
function __mfInterceptorManager() {
  return {
    handlers: [],
    use: function (fulfilled, rejected) {
      this.handlers.push({ fulfilled: fulfilled, rejected: rejected });
      return this.handlers.length - 1;
    },
    eject: function (id) {
      if (this.handlers[id]) this.handlers[id] = { fulfilled: null, rejected: null };
    }
  };
}
function __mfCancelToken(executor) {
  var token = this;
  this.reason = null;
  this.promise = new Promise(function (resolve) { token._resolve = resolve; });
  this.throwIfRequested = function () {
    if (token.reason) throw token.reason;
  };
  executor(function (message) {
    if (token.reason) return;
    var err = new Error(message || "canceled");
    err.__mfCancel = true;
    err.code = "ERR_CANCELED";
    token.reason = err;
    if (token._resolve) token._resolve(err);
  });
}
__mfCancelToken.source = function () {
  var cancel = null;
  var token = new __mfCancelToken(function (c) { cancel = c; });
  return { token: token, cancel: cancel };
};
function __mfAxiosParseData(body, cfg) {
  var type = cfg.responseType;
  if (type === "text" || type === "blob" || type === "document") return body;
  if (type === "arraybuffer") {
    var bytes = __mfUtf8Bytes(body);
    return new Uint8Array(bytes).buffer;
  }
  if (typeof body !== "string" || body === "") return body;
  var trimmed = body.trim();
  var looksJson = trimmed.charAt(0) === "{" || trimmed.charAt(0) === "[" ||
    type === "json";
  if (!looksJson) return body;
  try { return JSON.parse(body); } catch (e) { return body; }
}
function __mfAxiosDispatch(cfg) {
  if (cfg.cancelToken && cfg.cancelToken.throwIfRequested) {
    cfg.cancelToken.throwIfRequested();
  }
  if (cfg.signal && cfg.signal.aborted) {
    var cancelErr = new Error("canceled");
    cancelErr.__mfCancel = true;
    cancelErr.code = "ERR_CANCELED";
    throw cancelErr;
  }
  var data = cfg.data;
  var contentType = null;
  if (cfg.transformRequest) {
    var transforms = Array.isArray(cfg.transformRequest)
      ? cfg.transformRequest : [cfg.transformRequest];
    transforms.forEach(function (fn) {
      if (typeof fn === "function") data = fn(data, cfg.headers || {});
    });
  }
  if (data instanceof FormData) {
    var boundary = "----MusicFreeFormBoundary7MA4YWxkTrZu0gW";
    var parts = [];
    data._fields.forEach(function (field) {
      if (typeof field[1] !== "string" && typeof field[1] !== "number") {
        __mfUnsupported("FormData 文件字段");
      }
      parts.push("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" +
        field[0] + "\"\r\n\r\n" + String(field[1]) + "\r\n");
    });
    parts.push("--" + boundary + "--\r\n");
    data = parts.join("");
    contentType = "multipart/form-data; boundary=" + boundary;
  } else if (data instanceof URLSearchParams) {
    data = data.toString();
    contentType = "application/x-www-form-urlencoded;charset=utf-8";
  } else if (data && data.__mfBuffer) {
    data = data.toString("latin1");
    contentType = "application/octet-stream";
  } else if (data instanceof ArrayBuffer || (data && typeof data === "object" &&
      typeof data.byteLength === "number" && data.buffer instanceof ArrayBuffer)) {
    __mfUnsupported("二进制请求体");
  } else if (data instanceof Date) {
    data = data.toISOString();
  }
  var url = cfg.url;
  var params = cfg.params;
  if (params && typeof cfg.paramsSerializer === "function") {
    var qs = cfg.paramsSerializer(params);
    if (qs) url += (url.indexOf("?") >= 0 ? "&" : "?") + qs;
    params = null;
  } else if (params && typeof cfg.paramsSerializer === "object" &&
      typeof cfg.paramsSerializer.serialize === "function") {
    var qs2 = cfg.paramsSerializer.serialize(params);
    if (qs2) url += (url.indexOf("?") >= 0 ? "&" : "?") + qs2;
    params = null;
  }
  if (params && typeof params === "object") {
    var cleanParams = {};
    Object.keys(params).forEach(function (k) {
      var v = params[k];
      if (v instanceof Date) cleanParams[k] = v.toISOString();
      else if (v !== undefined && typeof v !== "function") cleanParams[k] = v;
    });
    params = cleanParams;
  }
  var resp = __mfCall("http", {
    url: url,
    baseURL: cfg.baseURL || null,
    method: cfg.method || "get",
    headers: cfg.headers || {},
    params: params || null,
    data: data === undefined ? null : data,
    contentType: contentType,
    auth: cfg.auth || null
  });
  var headers = {};
  Object.keys(resp.headers || {}).forEach(function (k) {
    headers[k] = resp.headers[k];
    headers[k.toLowerCase()] = resp.headers[k];
  });
  var responseData = __mfAxiosParseData(resp.body, cfg);
  if (cfg.transformResponse) {
    var respTransforms = Array.isArray(cfg.transformResponse)
      ? cfg.transformResponse : [cfg.transformResponse];
    respTransforms.forEach(function (fn) {
      if (typeof fn === "function") responseData = fn(responseData);
    });
  }
  var response = {
    data: responseData,
    status: resp.status,
    statusText: "",
    headers: headers,
    config: cfg,
    request: { responseURL: resp.finalUrl }
  };
  var validate = typeof cfg.validateStatus === "function"
    ? cfg.validateStatus
    : function (s) { return s >= 200 && s < 300; };
  if (!validate(resp.status)) {
    var err = new Error("Request failed with status code " + resp.status);
    err.response = response;
    err.config = cfg;
    err.request = response.request;
    err.isAxiosError = true;
    err.code = resp.status >= 500 ? "ERR_BAD_RESPONSE" : "ERR_BAD_REQUEST";
    throw err;
  }
  return response;
}
function __mfAxiosRequest(instance, configOrUrl, config) {
  var cfg = typeof configOrUrl === "string"
    ? __mfMergeConfig(config, { url: configOrUrl })
    : __mfMergeConfig(configOrUrl, config);
  cfg = __mfMergeConfig(instance.defaults, cfg);
  var promise = Promise.resolve(cfg);
  var reqHandlers = instance.interceptors.request.handlers.slice().reverse();
  reqHandlers.forEach(function (h) {
    if (!h.fulfilled && !h.rejected) return;
    promise = promise.then(
      h.fulfilled ? function (c) {
        var r = h.fulfilled(c || cfg);
        return r === undefined ? (c || cfg) : r;
      } : null,
      h.rejected || null
    );
  });
  promise = promise.then(function (c) { return __mfAxiosDispatch(c || cfg); });
  instance.interceptors.response.handlers.forEach(function (h) {
    if (!h.fulfilled && !h.rejected) return;
    promise = promise.then(h.fulfilled || null, h.rejected || null);
  });
  return promise;
}
function __mfAxiosCreate(defaults) {
  var instance = function (configOrUrl, config) {
    return __mfAxiosRequest(instance, configOrUrl, config);
  };
  instance.defaults = defaults || {};
  instance.interceptors = {
    request: __mfInterceptorManager(),
    response: __mfInterceptorManager()
  };
  ["get", "delete", "head", "options"].forEach(function (method) {
    instance[method] = function (url, config) {
      return __mfAxiosRequest(instance, __mfMergeConfig(config, { url: url, method: method }));
    };
  });
  ["post", "put", "patch"].forEach(function (method) {
    instance[method] = function (url, data, config) {
      return __mfAxiosRequest(instance,
        __mfMergeConfig(config, { url: url, method: method, data: data }));
    };
  });
  instance.request = function (config) { return __mfAxiosRequest(instance, config); };
  instance.getUri = function (config) {
    var cfg = __mfMergeConfig(instance.defaults, config || {});
    var url = cfg.url || "";
    if (cfg.baseURL && !/^https?:\/\//i.test(url)) {
      url = String(cfg.baseURL).replace(/\/${'$'}/, "") + "/" + String(url).replace(/^\//, "");
    }
    if (cfg.params && typeof cfg.params === "object") {
      var pairs = [];
      Object.keys(cfg.params).forEach(function (k) {
        if (cfg.params[k] != null) {
          pairs.push(encodeURIComponent(k) + "=" + encodeURIComponent(String(cfg.params[k])));
        }
      });
      if (pairs.length) url += (url.indexOf("?") >= 0 ? "&" : "?") + pairs.join("&");
    }
    return url;
  };
  instance.create = function (d) {
    return __mfAxiosCreate(__mfMergeConfig(instance.defaults, d || {}));
  };
  instance.CancelToken = __mfCancelToken;
  instance.isCancel = function (e) { return !!(e && e.__mfCancel); };
  instance.isAxiosError = function (e) { return !!(e && e.isAxiosError); };
  instance.all = function (promises) { return Promise.all(promises); };
  instance.spread = function (fn) {
    return function (arr) { return fn.apply(null, arr); };
  };
  instance.Axios = function () { __mfUnsupported("axios.Axios 构造"); };
  instance.AxiosError = Error;
  instance.default = instance;
  return instance;
}
var __mfAxios = __mfAxiosCreate({
  headers: { common: { Accept: "application/json, text/plain, */*" } }
});

/* fetch 垫片（个别插件不用 axios） */
function fetch(url, opts) {
  opts = opts || {};
  return Promise.resolve().then(function () {
    var data = opts.body;
    var contentType = null;
    if (data instanceof URLSearchParams) {
      data = data.toString();
      contentType = "application/x-www-form-urlencoded;charset=utf-8";
    }
    var resp = __mfCall("http", {
      url: String(url),
      baseURL: null,
      method: opts.method || "GET",
      headers: opts.headers || {},
      params: null,
      data: data === undefined ? null : data,
      contentType: contentType,
      auth: null
    });
    var lower = {};
    Object.keys(resp.headers || {}).forEach(function (k) {
      lower[k.toLowerCase()] = resp.headers[k];
    });
    return {
      ok: resp.status >= 200 && resp.status < 300,
      status: resp.status,
      statusText: "",
      url: resp.finalUrl,
      headers: {
        get: function (name) {
          var v = lower[String(name).toLowerCase()];
          return v === undefined ? null : v;
        },
        has: function (name) {
          return lower[String(name).toLowerCase()] !== undefined;
        }
      },
      text: function () { return Promise.resolve(resp.body); },
      json: function () { return Promise.resolve(JSON.parse(resp.body)); },
      arrayBuffer: function () { __mfUnsupported("fetch arrayBuffer"); }
    };
  });
}

/* ---------------- crypto-js 子集 ---------------- */
function __mfWordArray(bytes) {
  var wa = {
    __mfWa: true,
    _bytes: bytes.slice(),
    sigBytes: bytes.length
  };
  Object.defineProperty(wa, "words", {
    get: function () {
      var words = [];
      for (var i = 0; i < wa._bytes.length; i += 4) {
        var w = 0;
        for (var j = 0; j < 4; j++) {
          w = (w << 8) | (i + j < wa._bytes.length ? wa._bytes[i + j] : 0);
        }
        words.push(w | 0);
      }
      return words;
    }
  });
  wa.toString = function (enc) {
    var encoder = enc || __mfCryptoEnc.Hex;
    return encoder.stringify(wa);
  };
  wa.concat = function (other) {
    var otherBytes = __mfToBytes(other);
    wa._bytes = wa._bytes.concat(otherBytes);
    wa.sigBytes = wa._bytes.length;
    return wa;
  };
  wa.clone = function () { return __mfWordArray(wa._bytes); };
  return wa;
}
function __mfToBytes(value) {
  if (value == null) return [];
  if (value.__mfWa) return value._bytes.slice();
  if (typeof value === "string") return __mfUtf8Bytes(value);
  if (value.__mfBuffer) {
    var out = [];
    for (var i = 0; i < value.length; i++) out.push(value[i] & 0xff);
    return out;
  }
  if (Array.isArray(value)) {
    // CryptoJS words 数组形态
    var bytes = [];
    value.forEach(function (w) {
      bytes.push((w >> 24) & 0xff, (w >> 16) & 0xff, (w >> 8) & 0xff, w & 0xff);
    });
    return bytes;
  }
  if (typeof value.length === "number") {
    var arr = [];
    for (var j = 0; j < value.length; j++) arr.push(value[j] & 0xff);
    return arr;
  }
  return __mfUtf8Bytes(String(value));
}
var __mfCryptoEnc = {
  Hex: {
    parse: function (str) { return __mfWordArray(__mfHexToBytes(str)); },
    stringify: function (wa) { return __mfBytesToHex(__mfToBytes(wa)); }
  },
  Base64: {
    parse: function (str) { return __mfWordArray(__mfBase64ToBytes(str)); },
    stringify: function (wa) { return __mfBytesToBase64(__mfToBytes(wa)); }
  },
  Utf8: {
    parse: function (str) { return __mfWordArray(__mfUtf8Bytes(str)); },
    stringify: function (wa) { return __mfBytesToUtf8(__mfToBytes(wa)); }
  },
  Latin1: {
    parse: function (str) {
      var out = [];
      var s = String(str);
      for (var i = 0; i < s.length; i++) out.push(s.charCodeAt(i) & 0xff);
      return __mfWordArray(out);
    },
    stringify: function (wa) {
      var bytes = __mfToBytes(wa), out = "";
      for (var i = 0; i < bytes.length; i++) out += String.fromCharCode(bytes[i]);
      return out;
    }
  }
};
__mfCryptoEnc.Base64url = __mfCryptoEnc.Base64;
function __mfDigest(algo, message) {
  var result = __mfCall("crypto", {
    op: "digest", algo: algo, dataHex: __mfBytesToHex(__mfToBytes(message))
  });
  return __mfWordArray(__mfHexToBytes(result.value));
}
function __mfHmac(algo, message, key) {
  var result = __mfCall("crypto", {
    op: "hmac", algo: algo,
    dataHex: __mfBytesToHex(__mfToBytes(message)),
    keyHex: __mfBytesToHex(__mfToBytes(key))
  });
  return __mfWordArray(__mfHexToBytes(result.value));
}
function __mfCipherParams(ciphertextBytes, keyBytes, ivBytes, saltBytes) {
  var params = {
    ciphertext: __mfWordArray(ciphertextBytes),
    key: keyBytes ? __mfWordArray(keyBytes) : null,
    iv: ivBytes ? __mfWordArray(ivBytes) : null,
    salt: saltBytes ? __mfWordArray(saltBytes) : null
  };
  params.toString = function (format) {
    if (format && format.__mfFormat === "Hex") {
      return __mfBytesToHex(ciphertextBytes);
    }
    if (saltBytes) {
      var header = __mfUtf8Bytes("Salted__");
      return __mfBytesToBase64(header.concat(saltBytes).concat(ciphertextBytes));
    }
    return __mfBytesToBase64(ciphertextBytes);
  };
  return params;
}
function __mfCipher(algo, keySize, ivSize) {
  return {
    encrypt: function (message, key, cfg) {
      cfg = cfg || {};
      var dataBytes = __mfToBytes(message);
      var keyBytes, ivBytes = cfg.iv ? __mfToBytes(cfg.iv) : null, saltBytes = null;
      if (typeof key === "string") {
        saltBytes = cfg.salt ? __mfToBytes(cfg.salt)
          : __mfHexToBytes(__mfCall("random", { bytes: 8 }).value);
        var derived = __mfCall("crypto", {
          op: "evpKdf", passwordHex: __mfBytesToHex(__mfUtf8Bytes(key)),
          saltHex: __mfBytesToHex(saltBytes), keyBytes: keySize, ivBytes: ivSize
        });
        keyBytes = __mfHexToBytes(derived.keyHex);
        if (!ivBytes) ivBytes = __mfHexToBytes(derived.ivHex);
      } else {
        keyBytes = __mfToBytes(key);
      }
      var result = __mfCall("crypto", {
        op: "cipher", algo: algo, encrypt: true,
        mode: cfg.mode && cfg.mode.__mfMode ? cfg.mode.__mfMode : "CBC",
        padding: cfg.padding && cfg.padding.__mfPad ? cfg.padding.__mfPad : "Pkcs7",
        dataHex: __mfBytesToHex(dataBytes),
        keyHex: __mfBytesToHex(keyBytes),
        ivHex: ivBytes ? __mfBytesToHex(ivBytes) : ""
      });
      return __mfCipherParams(__mfHexToBytes(result.value), keyBytes, ivBytes, saltBytes);
    },
    decrypt: function (ciphertext, key, cfg) {
      cfg = cfg || {};
      var cipherBytes, saltBytes = null;
      if (ciphertext && ciphertext.ciphertext) {
        cipherBytes = __mfToBytes(ciphertext.ciphertext);
        saltBytes = ciphertext.salt ? __mfToBytes(ciphertext.salt) : null;
      } else if (typeof ciphertext === "string") {
        var raw = __mfBase64ToBytes(ciphertext);
        var header = __mfBytesToUtf8(raw.slice(0, 8));
        if (header === "Salted__") {
          saltBytes = raw.slice(8, 16);
          cipherBytes = raw.slice(16);
        } else {
          cipherBytes = raw;
        }
      } else {
        cipherBytes = __mfToBytes(ciphertext);
      }
      var keyBytes, ivBytes = cfg.iv ? __mfToBytes(cfg.iv) : null;
      if (typeof key === "string") {
        if (!saltBytes) saltBytes = cfg.salt ? __mfToBytes(cfg.salt) : [];
        var derived = __mfCall("crypto", {
          op: "evpKdf", passwordHex: __mfBytesToHex(__mfUtf8Bytes(key)),
          saltHex: __mfBytesToHex(saltBytes), keyBytes: keySize, ivBytes: ivSize
        });
        keyBytes = __mfHexToBytes(derived.keyHex);
        if (!ivBytes) ivBytes = __mfHexToBytes(derived.ivHex);
      } else {
        keyBytes = __mfToBytes(key);
      }
      var result = __mfCall("crypto", {
        op: "cipher", algo: algo, encrypt: false,
        mode: cfg.mode && cfg.mode.__mfMode ? cfg.mode.__mfMode : "CBC",
        padding: cfg.padding && cfg.padding.__mfPad ? cfg.padding.__mfPad : "Pkcs7",
        dataHex: __mfBytesToHex(cipherBytes),
        keyHex: __mfBytesToHex(keyBytes),
        ivHex: ivBytes ? __mfBytesToHex(ivBytes) : ""
      });
      return __mfWordArray(__mfHexToBytes(result.value));
    }
  };
}
var __mfCryptoJS = {
  enc: __mfCryptoEnc,
  mode: {
    ECB: { __mfMode: "ECB" }, CBC: { __mfMode: "CBC" },
    CFB: { __mfMode: "CFB" }, OFB: { __mfMode: "OFB" },
    CTR: { __mfMode: "CTR" }
  },
  pad: {
    Pkcs7: { __mfPad: "Pkcs7" }, NoPadding: { __mfPad: "NoPadding" },
    ZeroPadding: { __mfPad: "ZeroPadding" }
  },
  format: {
    OpenSSL: { __mfFormat: "OpenSSL" },
    Hex: { __mfFormat: "Hex" }
  },
  lib: {
    WordArray: {
      create: function (input, sigBytes) {
        var bytes = __mfToBytes(input);
        if (typeof sigBytes === "number") bytes = bytes.slice(0, sigBytes);
        return __mfWordArray(bytes);
      },
      random: function (nBytes) {
        return __mfWordArray(__mfHexToBytes(
          __mfCall("random", { bytes: nBytes }).value));
      }
    },
    CipherParams: {
      create: function (params) {
        return __mfCipherParams(
          __mfToBytes(params.ciphertext),
          params.key ? __mfToBytes(params.key) : null,
          params.iv ? __mfToBytes(params.iv) : null,
          params.salt ? __mfToBytes(params.salt) : null);
      }
    }
  },
  MD5: function (m) { return __mfDigest("MD5", m); },
  SHA1: function (m) { return __mfDigest("SHA-1", m); },
  SHA224: function (m) { return __mfDigest("SHA-224", m); },
  SHA256: function (m) { return __mfDigest("SHA-256", m); },
  SHA384: function (m) { return __mfDigest("SHA-384", m); },
  SHA512: function (m) { return __mfDigest("SHA-512", m); },
  HmacMD5: function (m, k) { return __mfHmac("MD5", m, k); },
  HmacSHA1: function (m, k) { return __mfHmac("SHA-1", m, k); },
  HmacSHA224: function (m, k) { return __mfHmac("SHA-224", m, k); },
  HmacSHA256: function (m, k) { return __mfHmac("SHA-256", m, k); },
  HmacSHA384: function (m, k) { return __mfHmac("SHA-384", m, k); },
  HmacSHA512: function (m, k) { return __mfHmac("SHA-512", m, k); },
  AES: __mfCipher("AES", 32, 16),
  DES: __mfCipher("DES", 8, 8),
  TripleDES: __mfCipher("DESede", 24, 8),
  PBKDF2: function (password, salt, cfg) {
    cfg = cfg || {};
    var hasherName = cfg.hasher && cfg.hasher.__mfAlgo ? cfg.hasher.__mfAlgo : "SHA-1";
    var result = __mfCall("crypto", {
      op: "pbkdf2", algo: hasherName,
      passwordHex: __mfBytesToHex(__mfToBytes(password)),
      saltHex: __mfBytesToHex(__mfToBytes(salt)),
      iterations: cfg.iterations || 1,
      keyBytes: (cfg.keySize || 4) * 4
    });
    return __mfWordArray(__mfHexToBytes(result.value));
  },
  algo: {}
};
["MD5", "SHA1", "SHA256", "SHA512", "HmacSHA256"].forEach(function (name) {
  __mfCryptoJS.algo[name] = {
    __mfAlgo: name === "SHA1" ? "SHA-1" : name === "SHA256" || name === "HmacSHA256"
      ? "SHA-256" : name === "SHA512" ? "SHA-512" : "MD5",
    create: function () { __mfUnsupported("crypto-js algo." + name + ".create 增量哈希"); }
  };
});

/* Node crypto 最小集 */
var __mfNodeCrypto = {
  createHash: function (algo) {
    var chunks = [];
    var hash = {
      update: function (data) { chunks.push(__mfToBytes(data)); return hash; },
      digest: function (enc) {
        var all = [];
        chunks.forEach(function (c) { all = all.concat(c); });
        var name = String(algo).toLowerCase().replace("-", "");
        var map = { md5: "MD5", sha1: "SHA-1", sha224: "SHA-224",
          sha256: "SHA-256", sha384: "SHA-384", sha512: "SHA-512" };
        if (!map[name]) __mfUnsupported("crypto.createHash(" + algo + ")");
        var result = __mfCall("crypto", {
          op: "digest", algo: map[name], dataHex: __mfBytesToHex(all)
        });
        var bytes = __mfHexToBytes(result.value);
        if (enc === "hex") return result.value;
        if (enc === "base64") return __mfBytesToBase64(bytes);
        return __mfMakeBuffer(bytes);
      }
    };
    return hash;
  },
  createHmac: function (algo, key) {
    var chunks = [];
    var hmac = {
      update: function (data) { chunks.push(__mfToBytes(data)); return hmac; },
      digest: function (enc) {
        var all = [];
        chunks.forEach(function (c) { all = all.concat(c); });
        var name = String(algo).toLowerCase().replace("-", "");
        var map = { md5: "MD5", sha1: "SHA-1", sha256: "SHA-256", sha512: "SHA-512" };
        if (!map[name]) __mfUnsupported("crypto.createHmac(" + algo + ")");
        var result = __mfCall("crypto", {
          op: "hmac", algo: map[name], dataHex: __mfBytesToHex(all),
          keyHex: __mfBytesToHex(__mfToBytes(key))
        });
        var bytes = __mfHexToBytes(result.value);
        if (enc === "hex") return result.value;
        if (enc === "base64") return __mfBytesToBase64(bytes);
        return __mfMakeBuffer(bytes);
      }
    };
    return hmac;
  },
  randomBytes: function (size, cb) {
    var buf = __mfMakeBuffer(__mfHexToBytes(
      __mfCall("random", { bytes: size }).value));
    if (typeof cb === "function") { cb(null, buf); return undefined; }
    return buf;
  },
  createCipheriv: function () { __mfUnsupported("crypto.createCipheriv"); },
  createDecipheriv: function () { __mfUnsupported("crypto.createDecipheriv"); }
};

/* ---------------- cheerio 子集（宿主 HtmlEngine 解析） ---------------- */
function __mfCheerioWrap(docId, descriptors) {
  var obj = { length: descriptors.length, _docId: docId, _els: descriptors };
  descriptors.forEach(function (d, i) { obj[i] = d; });
  function wrap(list) { return __mfCheerioWrap(docId, list); }
  function hostOp(op, extra) {
    var payload = { op: op, docId: docId,
      nodeIds: descriptors.map(function (d) { return d.nodeId; }) };
    Object.keys(extra || {}).forEach(function (k) { payload[k] = extra[k]; });
    return __mfCall("cheerio", payload).value;
  }
  obj.text = function () {
    return descriptors.map(function (d) { return d.text || ""; }).join("");
  };
  obj.html = function () {
    return descriptors.length ? (descriptors[0].html || "") : null;
  };
  obj.attr = function (name, value) {
    if (value !== undefined) __mfUnsupported("cheerio .attr() 赋值");
    if (!descriptors.length) return undefined;
    var attrs = descriptors[0].attrs || {};
    var v = attrs[String(name).toLowerCase()];
    return v === undefined ? attrs[name] : v;
  };
  obj.prop = obj.attr;
  obj.val = function () {
    var v = obj.attr("value");
    return v === undefined ? obj.text() : v;
  };
  obj.data = function (name) {
    if (!name) return {};
    return obj.attr("data-" + String(name).replace(/([A-Z])/g, "-${'$'}1").toLowerCase());
  };
  obj.hasClass = function (cls) {
    if (!descriptors.length) return false;
    var own = (descriptors[0].attrs["class"] || "").split(/\s+/);
    return own.indexOf(cls) >= 0;
  };
  obj.each = function (fn) {
    descriptors.forEach(function (d, i) { fn.call(d, i, d); });
    return obj;
  };
  obj.map = function (fn) {
    var results = descriptors.map(function (d, i) { return fn.call(d, i, d); });
    return {
      get: function () { return results; },
      toArray: function () { return results; },
      length: results.length
    };
  };
  obj.get = function (i) {
    if (i === undefined) return descriptors.slice();
    return descriptors[i < 0 ? descriptors.length + i : i];
  };
  obj.toArray = function () { return descriptors.slice(); };
  obj.eq = function (i) {
    var d = obj.get(i);
    return wrap(d ? [d] : []);
  };
  obj.first = function () { return obj.eq(0); };
  obj.last = function () { return obj.eq(-1); };
  obj.slice = function (start, end) { return wrap(descriptors.slice(start, end)); };
  obj.find = function (selector) {
    return wrap(hostOp("select", { selector: String(selector), context: true }));
  };
  obj.children = function (selector) {
    return wrap(hostOp("children", { selector: selector ? String(selector) : null }));
  };
  obj.parent = function (selector) {
    return wrap(hostOp("parent", { selector: selector ? String(selector) : null }));
  };
  obj.parents = function (selector) {
    return wrap(hostOp("parents", { selector: selector ? String(selector) : null }));
  };
  obj.closest = function (selector) {
    return wrap(hostOp("closest", { selector: String(selector) }));
  };
  obj.next = function (selector) {
    return wrap(hostOp("next", { selector: selector ? String(selector) : null }));
  };
  obj.prev = function (selector) {
    return wrap(hostOp("prev", { selector: selector ? String(selector) : null }));
  };
  obj.siblings = function (selector) {
    return wrap(hostOp("siblings", { selector: selector ? String(selector) : null }));
  };
  obj.is = function (selector) {
    if (typeof selector !== "string") return false;
    var matches = hostOp("matches", { selector: selector });
    return matches.some(function (m) { return m; });
  };
  obj.filter = function (selector) {
    if (typeof selector === "function") {
      return wrap(descriptors.filter(function (d, i) {
        return selector.call(d, i, d);
      }));
    }
    var matches = hostOp("matches", { selector: String(selector) });
    return wrap(descriptors.filter(function (d, i) { return matches[i]; }));
  };
  obj.not = function (selector) {
    if (typeof selector === "function") {
      return wrap(descriptors.filter(function (d, i) {
        return !selector.call(d, i, d);
      }));
    }
    var matches = hostOp("matches", { selector: String(selector) });
    return wrap(descriptors.filter(function (d, i) { return !matches[i]; }));
  };
  obj.has = function (selector) {
    return wrap(descriptors.filter(function (d) {
      var found = __mfCall("cheerio", {
        op: "select", docId: docId, nodeIds: [d.nodeId],
        selector: String(selector), context: true
      }).value;
      return found.length > 0;
    }));
  };
  obj.addClass = function () { return obj; };
  obj.removeClass = function () { return obj; };
  obj.toggleClass = function () { return obj; };
  ["append", "prepend", "before", "after", "remove", "empty", "clone",
   "css", "on", "off", "trigger", "replaceWith", "wrap", "unwrap"].forEach(function (name) {
    obj[name] = function () { __mfUnsupported("cheerio ." + name + "()"); };
  });
  return obj;
}
function __mfCheerioLoad(html) {
  var loaded = __mfCall("cheerio", { op: "load", html: String(html) });
  var docId = loaded.docId;
  var dollar = function (input, context) {
    if (typeof input === "string") {
      var trimmed = input.trim();
      if (trimmed.charAt(0) === "<") {
        var frag = __mfCheerioLoad(input);
        return frag("body").length ? frag("body").children() : frag.root().children();
      }
      if (context && context._els) {
        return __mfCheerioWrap(docId, __mfCall("cheerio", {
          op: "select", docId: docId,
          nodeIds: context._els.map(function (d) { return d.nodeId; }),
          selector: input, context: true
        }).value);
      }
      return __mfCheerioWrap(docId, __mfCall("cheerio", {
        op: "select", docId: docId, nodeIds: [], selector: input, context: false
      }).value);
    }
    if (input && input.nodeId !== undefined) {
      return __mfCheerioWrap(docId, [input]);
    }
    if (Array.isArray(input)) return __mfCheerioWrap(docId, input);
    if (input && input._els) return input;
    return __mfCheerioWrap(docId, []);
  };
  dollar.load = __mfCheerioLoad;
  dollar.html = function () { return loaded.html; };
  dollar.text = function () { return loaded.root ? loaded.root.text : ""; };
  dollar.root = function () {
    return __mfCheerioWrap(docId, loaded.root ? [loaded.root] : []);
  };
  dollar.default = dollar;
  return dollar;
}
var __mfCheerio = { load: __mfCheerioLoad, default: __mfCheerioLoad };

/* ---------------- dayjs 最小集 ---------------- */
function __mfDayjs(input) {
  var date;
  if (input == null) date = new Date();
  else if (input instanceof Date) date = new Date(input.getTime());
  else if (typeof input === "number") date = new Date(input);
  else if (input && input._date instanceof Date) date = new Date(input._date.getTime());
  else date = new Date(String(input).replace(/-/g, "/"));
  var obj = { _date: date };
  function pad(n, len) {
    var s = String(Math.abs(n));
    while (s.length < (len || 2)) s = "0" + s;
    return s;
  }
  obj.format = function (fmt) {
    if (!fmt) fmt = "YYYY-MM-DDTHH:mm:ss";
    var d = obj._date;
    var map = {
      YYYY: String(d.getFullYear()), YY: pad(d.getFullYear() % 100),
      MM: pad(d.getMonth() + 1), M: String(d.getMonth() + 1),
      DD: pad(d.getDate()), D: String(d.getDate()),
      HH: pad(d.getHours()), H: String(d.getHours()),
      hh: pad(d.getHours() % 12 || 12), h: String(d.getHours() % 12 || 12),
      mm: pad(d.getMinutes()), m: String(d.getMinutes()),
      ss: pad(d.getSeconds()), s: String(d.getSeconds()),
      SSS: pad(d.getMilliseconds(), 3),
      A: d.getHours() < 12 ? "AM" : "PM",
      a: d.getHours() < 12 ? "am" : "pm",
      d: String(d.getDay())
    };
    return fmt.replace(/YYYY|YY|MM|M|DD|D|HH|H|hh|h|mm|m|ss|s|SSS|A|a|d/g,
      function (token) { return map[token]; });
  };
  obj.unix = function () { return Math.floor(obj._date.getTime() / 1000); };
  obj.valueOf = function () { return obj._date.getTime(); };
  obj.toDate = function () { return new Date(obj._date.getTime()); };
  obj.toISOString = function () { return obj._date.toISOString(); };
  obj.toString = function () { return obj._date.toString(); };
  obj.isValid = function () { return !isNaN(obj._date.getTime()); };
  function shift(amount, unit, sign) {
    var d = new Date(obj._date.getTime());
    var u = String(unit || "millisecond").toLowerCase();
    var n = amount * sign;
    if (u === "year" || u === "years" || u === "y") d.setFullYear(d.getFullYear() + n);
    else if (u === "month" || u === "months" || u === "m") d.setMonth(d.getMonth() + n);
    else if (u === "week" || u === "weeks" || u === "w") d.setDate(d.getDate() + n * 7);
    else if (u === "day" || u === "days" || u === "d") d.setDate(d.getDate() + n);
    else if (u === "hour" || u === "hours" || u === "h") d.setHours(d.getHours() + n);
    else if (u === "minute" || u === "minutes") d.setMinutes(d.getMinutes() + n);
    else if (u === "second" || u === "seconds" || u === "s") d.setSeconds(d.getSeconds() + n);
    else d.setMilliseconds(d.getMilliseconds() + n);
    return __mfDayjs(d);
  }
  obj.add = function (amount, unit) { return shift(amount, unit, 1); };
  obj.subtract = function (amount, unit) { return shift(amount, unit, -1); };
  obj.isBefore = function (other) { return obj.valueOf() < __mfDayjs(other).valueOf(); };
  obj.isAfter = function (other) { return obj.valueOf() > __mfDayjs(other).valueOf(); };
  obj.isSame = function (other) { return obj.valueOf() === __mfDayjs(other).valueOf(); };
  obj.diff = function (other, unit) {
    var ms = obj.valueOf() - __mfDayjs(other).valueOf();
    var u = String(unit || "millisecond").toLowerCase();
    var divisors = { second: 1000, seconds: 1000, s: 1000, minute: 60000,
      minutes: 60000, hour: 3600000, hours: 3600000, h: 3600000,
      day: 86400000, days: 86400000, d: 86400000 };
    return divisors[u] ? Math.floor(ms / divisors[u]) : ms;
  };
  obj.startOf = function (unit) {
    var d = new Date(obj._date.getTime());
    var u = String(unit || "day").toLowerCase();
    if (u === "day" || u === "d") d.setHours(0, 0, 0, 0);
    else if (u === "month") { d.setDate(1); d.setHours(0, 0, 0, 0); }
    else if (u === "year") { d.setMonth(0, 1); d.setHours(0, 0, 0, 0); }
    else if (u === "hour") d.setMinutes(0, 0, 0);
    else if (u === "minute") d.setSeconds(0, 0);
    return __mfDayjs(d);
  };
  obj.endOf = function (unit) {
    var d = new Date(obj._date.getTime());
    var u = String(unit || "day").toLowerCase();
    if (u === "day" || u === "d") d.setHours(23, 59, 59, 999);
    return __mfDayjs(d);
  };
  obj.year = function () { return obj._date.getFullYear(); };
  obj.month = function () { return obj._date.getMonth(); };
  obj.date = function () { return obj._date.getDate(); };
  obj.day = function () { return obj._date.getDay(); };
  obj.hour = function () { return obj._date.getHours(); };
  obj.minute = function () { return obj._date.getMinutes(); };
  obj.second = function () { return obj._date.getSeconds(); };
  obj.millisecond = function () { return obj._date.getMilliseconds(); };
  obj.utc = function () { return obj; };
  obj.tz = function () { return obj; };
  obj.local = function () { return obj; };
  obj.clone = function () { return __mfDayjs(obj._date); };
  return obj;
}
__mfDayjs.unix = function (seconds) { return __mfDayjs(seconds * 1000); };
__mfDayjs.extend = function () { return __mfDayjs; };
__mfDayjs.isDayjs = function (v) { return !!(v && v._date instanceof Date); };
__mfDayjs.default = __mfDayjs;

/* ---------------- qs / querystring / he ---------------- */
function __mfQsStringify(obj, prefix, pairs) {
  if (obj == null) return;
  Object.keys(obj).forEach(function (k) {
    var v = obj[k];
    if (v === undefined) return;
    var key = prefix ? prefix + "[" + k + "]" : k;
    if (v !== null && typeof v === "object" && !(v instanceof Date)) {
      __mfQsStringify(v, key, pairs);
    } else {
      pairs.push(encodeURIComponent(key) + "=" +
        encodeURIComponent(v instanceof Date ? v.toISOString() : String(v == null ? "" : v)));
    }
  });
}
var __mfQs = {
  stringify: function (obj) {
    var pairs = [];
    __mfQsStringify(obj || {}, "", pairs);
    return pairs.join("&");
  },
  parse: function (str) {
    var out = {};
    var s = String(str || "").replace(/^\?/, "");
    if (!s) return out;
    s.split("&").forEach(function (part) {
      var idx = part.indexOf("=");
      var rawKey = idx < 0 ? part : part.substring(0, idx);
      var value = idx < 0 ? "" : __mfQueryDecode(part.substring(idx + 1));
      var key = __mfQueryDecode(rawKey);
      var segments = key.replace(/\]/g, "").split("[");
      var node = out;
      for (var i = 0; i < segments.length - 1; i++) {
        var seg = segments[i];
        var nextSeg = segments[i + 1];
        if (node[seg] == null) node[seg] = /^\d+${'$'}/.test(nextSeg) || nextSeg === "" ? [] : {};
        node = node[seg];
      }
      var last = segments[segments.length - 1];
      if (Array.isArray(node) && (last === "" || /^\d+${'$'}/.test(last))) {
        if (last === "") node.push(value);
        else node[parseInt(last, 10)] = value;
      } else if (node[last] !== undefined) {
        node[last] = Array.isArray(node[last]) ? node[last].concat(value) : [node[last], value];
      } else {
        node[last] = value;
      }
    });
    return out;
  }
};
__mfQs.default = __mfQs;
var __mfQuerystring = {
  stringify: function (obj) {
    return Object.keys(obj || {}).filter(function (k) { return obj[k] != null; })
      .map(function (k) {
        return encodeURIComponent(k) + "=" + encodeURIComponent(String(obj[k]));
      }).join("&");
  },
  parse: function (str) {
    var out = {};
    String(str || "").replace(/^\?/, "").split("&").forEach(function (part) {
      if (!part) return;
      var idx = part.indexOf("=");
      var k = __mfQueryDecode(idx < 0 ? part : part.substring(0, idx));
      var v = idx < 0 ? "" : __mfQueryDecode(part.substring(idx + 1));
      out[k] = out[k] === undefined ? v : [].concat(out[k], v);
    });
    return out;
  }
};
var __mfHe = {
  encode: function (str) {
    return String(str).replace(/&/g, "&amp;").replace(/</g, "&lt;")
      .replace(/>/g, "&gt;").replace(/"/g, "&quot;").replace(/'/g, "&#39;");
  },
  decode: function (str) {
    var named = { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'",
      nbsp: " ", hellip: "…", mdash: "—", ndash: "–", copy: "©", reg: "®" };
    return String(str).replace(/&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);/g,
      function (match, body) {
        if (body.charAt(0) === "#") {
          var code = body.charAt(1) === "x" || body.charAt(1) === "X"
            ? parseInt(body.substring(2), 16) : parseInt(body.substring(1), 10);
          return isNaN(code) ? match : String.fromCodePoint(code);
        }
        return named[body] !== undefined ? named[body] : match;
      });
  }
};
__mfHe.default = __mfHe;

/* ---------------- big-integer（BigInt 垫） ---------------- */
function __mfBigInt(value) {
  var n;
  if (value && value.__mfBigInt) n = value._n;
  else if (typeof value === "bigint") n = value;
  else if (typeof value === "number") n = BigInt(Math.trunc(value));
  else n = BigInt(String(value).trim());
  var obj = { __mfBigInt: true, _n: n };
  function wrap(v) { return __mfBigInt(v); }
  function other(v) { return v && v.__mfBigInt ? v._n : __mfBigInt(v)._n; }
  obj.add = function (v) { return wrap(n + other(v)); };
  obj.plus = obj.add;
  obj.subtract = function (v) { return wrap(n - other(v)); };
  obj.minus = obj.subtract;
  obj.multiply = function (v) { return wrap(n * other(v)); };
  obj.times = obj.multiply;
  obj.divide = function (v) { return wrap(n / other(v)); };
  obj.over = obj.divide;
  obj.mod = function (v) { return wrap(n % other(v)); };
  obj.remainder = obj.mod;
  obj.pow = function (v) { return wrap(n ** other(v)); };
  obj.abs = function () { return wrap(n < 0n ? -n : n); };
  obj.negate = function () { return wrap(-n); };
  obj.compare = function (v) {
    var o = other(v);
    return n < o ? -1 : n > o ? 1 : 0;
  };
  obj.compareTo = obj.compare;
  obj.equals = function (v) { return n === other(v); };
  obj.eq = obj.equals;
  obj.greater = function (v) { return n > other(v); };
  obj.gt = obj.greater;
  obj.lesser = function (v) { return n < other(v); };
  obj.lt = obj.lesser;
  obj.greaterOrEquals = function (v) { return n >= other(v); };
  obj.geq = obj.greaterOrEquals;
  obj.lesserOrEquals = function (v) { return n <= other(v); };
  obj.leq = obj.lesserOrEquals;
  obj.isZero = function () { return n === 0n; };
  obj.isPositive = function () { return n > 0n; };
  obj.isNegative = function () { return n < 0n; };
  obj.isEven = function () { return n % 2n === 0n; };
  obj.isOdd = function () { return n % 2n !== 0n; };
  obj.toString = function (radix) { return n.toString(radix || 10); };
  obj.toJSNumber = function () { return Number(n); };
  obj.valueOf = function () { return n.toString(); };
  return obj;
}
__mfBigInt.zero = __mfBigInt(0);
__mfBigInt.one = __mfBigInt(1);
__mfBigInt.default = __mfBigInt;

/* ---------------- path / util / events 最小集 ---------------- */
var __mfPath = {
  sep: "/",
  join: function () {
    var parts = Array.prototype.slice.call(arguments).filter(function (p) { return p; });
    return parts.join("/").replace(/\/{2,}/g, "/");
  },
  resolve: function () {
    var parts = Array.prototype.slice.call(arguments).filter(function (p) { return p; });
    var joined = parts.join("/");
    return joined.charAt(0) === "/" ? joined : "/" + joined;
  },
  basename: function (p, ext) {
    var base = String(p).split("/").pop() || "";
    if (ext && base.slice(-ext.length) === ext) base = base.slice(0, -ext.length);
    return base;
  },
  dirname: function (p) {
    var idx = String(p).lastIndexOf("/");
    return idx < 0 ? "." : String(p).substring(0, idx) || "/";
  },
  extname: function (p) {
    var base = String(p).split("/").pop() || "";
    var idx = base.lastIndexOf(".");
    return idx <= 0 ? "" : base.substring(idx);
  },
  parse: function (p) {
    return { root: "", dir: __mfPath.dirname(p), base: __mfPath.basename(p),
      ext: __mfPath.extname(p),
      name: __mfPath.basename(p, __mfPath.extname(p)) };
  }
};
__mfPath.posix = __mfPath;
var __mfUtil = {
  promisify: function (fn) {
    return function () {
      var args = Array.prototype.slice.call(arguments);
      return new Promise(function (resolve, reject) {
        args.push(function (err, value) { err ? reject(err) : resolve(value); });
        fn.apply(null, args);
      });
    };
  },
  format: function () {
    var args = Array.prototype.slice.call(arguments);
    var fmt = String(args.shift());
    var i = 0;
    return fmt.replace(/%[sdj%]/g, function (token) {
      if (token === "%%") return "%";
      var v = args[i++];
      if (token === "%j") return JSON.stringify(v);
      return String(v);
    });
  },
  inspect: function (v) {
    try { return JSON.stringify(v); } catch (e) { return String(v); }
  },
  types: {
    isDate: function (v) { return v instanceof Date; },
    isRegExp: function (v) { return v instanceof RegExp; }
  }
};
function __mfEventEmitter() { this._handlers = {}; }
__mfEventEmitter.prototype.on = function (event, fn) {
  (this._handlers[event] = this._handlers[event] || []).push(fn);
  return this;
};
__mfEventEmitter.prototype.addListener = __mfEventEmitter.prototype.on;
__mfEventEmitter.prototype.once = function (event, fn) {
  var self = this;
  var wrapped = function () {
    self.removeListener(event, wrapped);
    fn.apply(null, arguments);
  };
  return this.on(event, wrapped);
};
__mfEventEmitter.prototype.emit = function (event) {
  var args = Array.prototype.slice.call(arguments, 1);
  var list = (this._handlers[event] || []).slice();
  list.forEach(function (fn) { fn.apply(null, args); });
  return list.length > 0;
};
__mfEventEmitter.prototype.removeListener = function (event, fn) {
  if (this._handlers[event]) {
    this._handlers[event] = this._handlers[event].filter(function (f) { return f !== fn; });
  }
  return this;
};
__mfEventEmitter.prototype.off = __mfEventEmitter.prototype.removeListener;
__mfEventEmitter.prototype.removeAllListeners = function (event) {
  if (event) delete this._handlers[event];
  else this._handlers = {};
  return this;
};

/* ---------------- require ---------------- */
var module = { exports: {} };
var exports = module.exports;
var __mfModules = {
  "axios": __mfAxios,
  "crypto-js": __mfCryptoJS,
  "cheerio": __mfCheerio,
  "dayjs": __mfDayjs,
  "qs": __mfQs,
  "he": __mfHe,
  "big-integer": __mfBigInt,
  "crypto": __mfNodeCrypto,
  "buffer": { Buffer: Buffer },
  "url": { URL: URL, URLSearchParams: URLSearchParams },
  "querystring": __mfQuerystring,
  "path": __mfPath,
  "util": __mfUtil,
  "events": __mfEventEmitter,
  "timers": { setTimeout: setTimeout, setInterval: setInterval,
    clearTimeout: clearTimeout, clearInterval: clearInterval,
    setImmediate: setImmediate, clearImmediate: clearImmediate }
};
function require(name) {
  var key = String(name);
  if (Object.prototype.hasOwnProperty.call(__mfModules, key)) {
    return __mfModules[key];
  }
  throw new Error("插件需要不支持的库「" + key + "」，暂时无法运行");
}
var __musicfree_require = require;
"""

    /** JS 入口驱动：定义段拼在插件脚本之后，入口由 __mfInvoke() 触发 */
    private val DRIVER: String = """
// MusicFree 入口驱动：定义段与 prelude+插件同一次 evaluate，只定义不执行入口；
// 每次调用 Kotlin 侧注入 __mfArgs 后调 __mfInvoke()，结果挂 __mfState 供轮询。
// 注意：嵌入 Kotlin 原始字符串，不要写反引号、美元加花括号、三连引号。
var __mfArgs = {};
var __mfPlugin = (module && module.exports) || {};
if (__mfPlugin && __mfPlugin.default && typeof __mfPlugin.default === "object" &&
    !__mfPlugin.platform && __mfPlugin.default.platform) {
  __mfPlugin = __mfPlugin.default;
}
function __mfDataArray(result) {
  if (Array.isArray(result)) return result;
  if (!result || typeof result !== "object") return [];
  if (Array.isArray(result.data)) return result.data;
  if (Array.isArray(result.musicList)) return result.musicList;
  if (Array.isArray(result.list)) return result.list;
  if (Array.isArray(result.items)) return result.items;
  return [];
}
function __mfMethod(name) {
  return typeof __mfPlugin[name] === "function" ? __mfPlugin[name] : null;
}
async function __mfSearch() {
  var search = __mfMethod("search");
  if (!search) throw new Error("插件不支持搜索");
  var declared = Array.isArray(__mfPlugin.supportedSearchType)
    ? __mfPlugin.supportedSearchType.map(function (t) { return String(t).toLowerCase(); })
    : null;
  var priority = ["album", "music", "playlist"];
  var candidates;
  if (declared && declared.length) {
    candidates = priority.filter(function (t) { return declared.indexOf(t) >= 0; });
    if (!candidates.length) {
      candidates = [String(__mfPlugin.defaultSearchType || declared[0]).toLowerCase()];
    }
  } else {
    candidates = priority.slice();
  }
  var lastError = null;
  for (var i = 0; i < candidates.length; i++) {
    var type = candidates[i];
    try {
      var result = await search.call(__mfPlugin, __mfArgs.keyword, __mfArgs.page, type);
      var data = __mfDataArray(result);
      var isLast = i === candidates.length - 1;
      if (data.length || isLast || __mfArgs.page > 1) {
        return { searchType: type, isEnd: !!(result && result.isEnd), data: data };
      }
      lastError = null;
    } catch (e) {
      lastError = e;
    }
  }
  if (lastError) throw lastError;
  return { searchType: candidates[0], isEnd: true, data: [] };
}
async function __mfDiscover() {
  var page = __mfArgs.page || 1;
  var tagsFn = __mfMethod("getRecommendPlaylistTags");
  var byTagFn = __mfMethod("getRecommendPlaylistsByTag");
  if (tagsFn && byTagFn) {
    try {
      var tagsResult = await tagsFn.call(__mfPlugin);
      var tag = null;
      if (tagsResult && Array.isArray(tagsResult.pinned) && tagsResult.pinned.length) {
        tag = tagsResult.pinned[0];
      } else if (tagsResult && Array.isArray(tagsResult.data) && tagsResult.data.length) {
        var firstGroup = tagsResult.data[0];
        if (firstGroup && Array.isArray(firstGroup.data) && firstGroup.data.length) {
          tag = firstGroup.data[0];
        } else if (firstGroup && (firstGroup.id !== undefined || firstGroup.title)) {
          tag = firstGroup;
        }
      } else if (Array.isArray(tagsResult) && tagsResult.length) {
        var first = tagsResult[0];
        tag = first && Array.isArray(first.data) && first.data.length ? first.data[0] : first;
      }
      if (tag) {
        var playlists = await byTagFn.call(__mfPlugin, tag, page);
        var data = __mfDataArray(playlists);
        if (data.length || page > 1) {
          return { kind: "playlist", isEnd: !!(playlists && playlists.isEnd), data: data };
        }
      }
    } catch (e) {
      if (page > 1) throw e;
    }
  }
  if (page > 1) return { kind: "playlist", isEnd: true, data: [] };
  var topListsFn = __mfMethod("getTopLists");
  var topDetailFn = __mfMethod("getTopListDetail");
  if (topListsFn && topDetailFn) {
    var groups = await topListsFn.call(__mfPlugin);
    var chart = null;
    if (Array.isArray(groups) && groups.length) {
      var firstGroup2 = groups[0];
      if (firstGroup2 && Array.isArray(firstGroup2.data) && firstGroup2.data.length) {
        chart = firstGroup2.data[0];
      } else {
        chart = firstGroup2;
      }
    }
    if (chart) {
      var detail = await topDetailFn.call(__mfPlugin, chart);
      return { kind: "music", isEnd: true, data: __mfDataArray(detail) };
    }
  }
  return { kind: "playlist", isEnd: true, data: [] };
}
async function __mfCollectPages(fn, item, metaKeys, startPage, maxItems, prevSignature) {
  var musicList = [];
  var meta = null;
  var prevFirstSignature = prevSignature || null;
  var firstPage = startPage > 1 ? startPage : 1;
  for (var page = firstPage; page <= 200; page++) {
    var result = await fn.call(__mfPlugin, item, page);
    if (!result || typeof result !== "object") break;
    for (var i = 0; i < metaKeys.length; i++) {
      if (result[metaKeys[i]] && typeof result[metaKeys[i]] === "object") {
        meta = result[metaKeys[i]];
        break;
      }
    }
    var pageList = __mfDataArray(result);
    if (!pageList.length) break;
    var signature = null;
    try { signature = JSON.stringify(pageList[0]); } catch (e) { signature = null; }
    if ((page > 1 || prevSignature) && signature !== null && signature === prevFirstSignature) {
      return { meta: meta, musicList: musicList, isEnd: true, nextPage: page, lastSignature: prevFirstSignature };
    }
    prevFirstSignature = signature;
    musicList = musicList.concat(pageList);
    if (musicList.length >= 20000) {
      musicList = musicList.slice(0, 20000);
      return { meta: meta, musicList: musicList, isEnd: true, nextPage: page + 1, lastSignature: prevFirstSignature };
    }
    if (result.isEnd !== false) {
      return { meta: meta, musicList: musicList, isEnd: true, nextPage: page + 1, lastSignature: prevFirstSignature };
    }
    // 分块：拉够目标集数就先回宿主显示，下一块从 nextPage 续拉
    if (maxItems > 0 && musicList.length >= maxItems) {
      return { meta: meta, musicList: musicList, isEnd: false, nextPage: page + 1, lastSignature: prevFirstSignature };
    }
  }
  return { meta: meta, musicList: musicList, isEnd: true, nextPage: 201, lastSignature: prevFirstSignature };
}
async function __mfDetails() {
  var item = __mfArgs.item || {};
  var type = __mfArgs.mfType || "album";
  if (type === "playlist") {
    var playlistFn = __mfMethod("getPlaylistInfo") || __mfMethod("getMusicSheetInfo");
    if (playlistFn) {
      var playlistResult = await __mfCollectPages(
        playlistFn, item, ["playlistItem", "musicSheetItem", "albumItem"],
        __mfArgs.startPage || 1, __mfArgs.maxItems || 0, __mfArgs.prevSignature || "");
      return { meta: playlistResult.meta || item, musicList: playlistResult.musicList,
        isEnd: playlistResult.isEnd, nextPage: playlistResult.nextPage,
        lastSignature: playlistResult.lastSignature };
    }
    if (Array.isArray(item.musicList)) {
      return { meta: item, musicList: item.musicList };
    }
    throw new Error("插件不支持歌单详情");
  }
  var albumFn = __mfMethod("getAlbumInfo");
  if (albumFn) {
    var albumResult = await __mfCollectPages(albumFn, item, ["albumItem", "playlistItem"],
      __mfArgs.startPage || 1, __mfArgs.maxItems || 0, __mfArgs.prevSignature || "");
    return { meta: albumResult.meta || item, musicList: albumResult.musicList,
      isEnd: albumResult.isEnd, nextPage: albumResult.nextPage,
      lastSignature: albumResult.lastSignature };
  }
  if (Array.isArray(item.musicList)) {
    return { meta: item, musicList: item.musicList };
  }
  throw new Error("插件不支持专辑详情");
}
async function __mfResolveAudio() {
  var fn = __mfMethod("getMediaSource");
  if (!fn) throw new Error("插件不支持播放");
  var qualities = Array.isArray(__mfArgs.qualities) && __mfArgs.qualities.length
    ? __mfArgs.qualities : ["standard", "low", "high", "super"];
  var lastError = null;
  for (var i = 0; i < qualities.length; i++) {
    try {
      var result = await fn.call(__mfPlugin, __mfArgs.item, qualities[i]);
      if (typeof result === "string" && result.trim()) {
        return { url: result.trim(), headers: {}, userAgent: null, quality: qualities[i] };
      }
      if (result && typeof result.url === "string" && result.url.trim()) {
        return {
          url: result.url.trim(),
          headers: result.headers || {},
          userAgent: result.userAgent || null,
          quality: qualities[i]
        };
      }
    } catch (e) {
      lastError = e;
    }
  }
  if (lastError) throw lastError;
  throw new Error("插件没有返回播放地址");
}
function __mfProbe() {
  var methodNames = [
    "search", "getMediaSource", "getMusicInfo", "getAlbumInfo",
    "getArtistWorks", "getTopLists", "getTopListDetail", "getPlaylistInfo",
    "getMusicSheetInfo", "importMusicItem", "importPlaylist", "importMusicSheet",
    "getRecommendPlaylistTags", "getRecommendPlaylistsByTag", "getMusicComments"
  ];
  var methods = methodNames.filter(function (name) {
    return typeof __mfPlugin[name] === "function";
  });
  return {
    platform: __mfPlugin.platform != null ? String(__mfPlugin.platform) : null,
    version: __mfPlugin.version != null ? String(__mfPlugin.version) : null,
    author: __mfPlugin.author != null ? String(__mfPlugin.author) : null,
    description: __mfPlugin.description != null ? String(__mfPlugin.description) : null,
    srcUrl: __mfPlugin.srcUrl != null ? String(__mfPlugin.srcUrl) : null,
    supportedSearchType: Array.isArray(__mfPlugin.supportedSearchType)
      ? __mfPlugin.supportedSearchType.map(function (t) { return String(t); })
      : null,
    defaultSearchType: __mfPlugin.defaultSearchType != null
      ? String(__mfPlugin.defaultSearchType) : null,
    userVariables: Array.isArray(__mfPlugin.userVariables)
      ? __mfPlugin.userVariables : [],
    methods: methods
  };
}
async function __mfMain() {
  switch (__mfArgs.op) {
    case "probe": return __mfProbe();
    case "search": return __mfSearch();
    case "discover": return __mfDiscover();
    case "details": return __mfDetails();
    case "resolveAudio": return __mfResolveAudio();
    default: throw new Error("未知入口：" + __mfArgs.op);
  }
}
// 入口触发：代次守卫防上一次调用的迟到 Promise 写坏本次 __mfState
// （正常路径 settled 才返回、异常路径实例已淘汰，守卫是第二道保险）
var __mfGen = 0;
function __mfInvoke() {
  var gen = ++__mfGen;
  Promise.resolve().then(__mfMain).then(function (value) {
    if (gen !== __mfGen) return;
    try {
      __mfState.value = JSON.stringify(value === undefined ? null : value, function (k, v) {
        return typeof v === "bigint" ? v.toString() : v;
      });
      __mfState.state = "done";
    } catch (e) {
      __mfState.error = "插件返回了无法处理的数据";
      __mfState.state = "error";
    }
  }, function (err) {
    if (gen !== __mfGen) return;
    __mfState.error = err && err.message ? String(err.message) : String(err);
    __mfState.state = "error";
  });
  return JSON.stringify({ state: __mfState.state, gen: gen });
}
"""
}
