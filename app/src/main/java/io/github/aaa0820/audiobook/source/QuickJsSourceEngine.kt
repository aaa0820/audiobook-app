package io.github.aaa0820.audiobook.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.PaidCallCounter
import io.github.aaa0820.audiobook.data.SourceData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * 源运行时实现：JS 模块走 QuickJS 沙箱，声明式 JSON 模块走 DeclarativeInterpreter，
 * 按 source.isJavascript 分流，对外同一套 SourceEngine 接口。
 *
 * JS 绑定层（单宿主函数方案）：
 *  - 只暴露一个宿主函数 __hostCall(name, json) -> json 字符串；
 *    JS prelude 在脚本前注入，构造 ctx，http/request/html/md5 等全部转 __hostCall 同步调用
 *  - prelude + 脚本 + 入口调用拼在同一次 evaluate 里（脚本顶层 const/let 不跨段保留）
 *  - 入口结果 JSON.stringify 后以字符串取回，再走 SourceMapping 映射
 *  - 专用单线程 dispatcher 串行执行；每次调用新建 QuickJs 实例、用完 close（隔离状态），
 *    memoryLimit 64MB、maxStackSize 256KB（1.1.4 默认 1MB 栈在 1MB 线程栈上递归会崩进程）、
 *    evaluationTimeoutMillis 与总超时同为入口预算（见 timeoutBudgetMs）：
 *    模块 scriptTimeoutMs 上限 10s 是元气格式值，但 2026-12-24 本机联调实测
 *    官方源 search 12.5–22.8s、details 多页抓章 6–94s（6209 章），
 *    同步 http 阻塞在宿主函数里，硬卡 10s 会误杀正常源，故预算放宽到
 *    details 180s / 其余 90s，socket 层连接 10s/读 15s 兜底单请求
 *  - 沙箱：除 __hostCall 外不暴露文件/反射/系统；脚本只从已导入 .yqp 包内按
 *    scriptPath 读取，512KB 上限运行时再查一次，解析结果按包路径+修改时间缓存
 *
 * 错误映射中文：入口名映射中文、脚本英文错误不透传（见 SourceErrorText）；
 * HTTP 非 2xx 不直接抛（脚本自己判断），连接失败抛中文（见 SourceHttp）。
 */
class QuickJsSourceEngine : SourceEngine {

    // 单线程优先级队列：详情/点集取址插队，首页/搜索普通，后台预取垫底（见 JsPriority）
    private val jsDispatcher = PriorityDispatcher("source-js")
    private val scriptCache = ConcurrentHashMap<String, String>()

    override suspend fun search(source: InstalledSource, keyword: String, page: Int): List<Book> {
        if (source.format == "musicfree") return MusicFreeEngine.search(source, keyword, page)
        if (!source.isJavascript) {
            return withSourceTimeout(source, "search") { registry ->
                withContext(jsDispatcher) {
                    SyncHttpBridge.withCallRegistry(registry) {
                        DeclarativeInterpreter.search(source, keyword, page)
                    }
                }
            }
        }
        val json = callJs(source, "search", ctxFields(source, keyword = keyword, page = page))
        return SourceMapping.mapBookList(source.key, source.name, source.module.baseUrl, json)
    }

    override suspend fun discover(source: InstalledSource, categoryId: String, page: Int): List<Book> {
        if (source.format == "musicfree") return MusicFreeEngine.discover(source, categoryId, page)
        if (!source.isJavascript) {
            return withSourceTimeout(source, "discover") { registry ->
                withContext(jsDispatcher) {
                    SyncHttpBridge.withCallRegistry(registry) {
                        DeclarativeInterpreter.discover(source, categoryId, page)
                    }
                }
            }
        }
        val json = callJs(source, "discover", ctxFields(source, categoryId = categoryId, page = page))
        return SourceMapping.mapBookList(source.key, source.name, source.module.baseUrl, json)
    }

    override suspend fun details(
        source: InstalledSource,
        book: Book,
        onPartial: ((BookDetail) -> Unit)?,
        allowPaging: Boolean,
    ): BookDetail {
        if (source.format == "musicfree") {
            return MusicFreeEngine.details(source, book, onPartial, allowPaging)
        }
        if (!source.isJavascript) {
            return withSourceTimeout(source, "details") { registry ->
                withContext(jsDispatcher) {
                    SyncHttpBridge.withCallRegistry(registry) {
                        DeclarativeInterpreter.details(source, book, onPartial)
                    }
                }
            }
        }
        // yqp JS details 是同步全量返回（脚本内部多页抓章宿主插不进去），
        // 只能收到后先映射首批 60 集发渲染，剩余继续映射。
        // status:"pending"（源站异步提取）按元气约定轮询：pollState 原样
        // 传回、递增退避、后台暂停前台续、总等待最多 5 分钟；只有 ready
        // 才映射返回，pending 不进上层详情缓存，超时抛错走重试/旧缓存。
        var pollState = ""
        var attempt = 0
        var waitedMs = 0L
        while (true) {
            val json = callJs(
                source, "details",
                ctxFields(source, book = book, pollState = pollState),
            )
            val pending = DetailPoll.parsePending(json)
                ?: return SourceMapping.mapDetails(
                    source.key, source.name, source.module.baseUrl, book, json, onPartial,
                )
            pollState = pending.pollState
            val delayMs = DetailPoll.nextDelayMs(attempt, pending.retryAfterMs)
            attempt++
            if (waitedMs + delayMs > DetailPoll.MAX_WAIT_MS) {
                throw IllegalStateException(
                    pending.message.ifEmpty { "源站提取作品超时" } +
                        "，稍后点重试再试",
                )
            }
            waitedMs += delayMs
            waitForegroundDelay(delayMs)
        }
    }

    override suspend fun resolveAudio(
        source: InstalledSource,
        book: Book,
        chapter: Chapter,
        quality: AudioQuality,
    ): AudioSource {
        if (source.format == "musicfree") {
            return MusicFreeEngine.resolveAudio(source, book, chapter, quality)
        }
        if (!source.isJavascript) {
            return withSourceTimeout(source, "resolveAudio") { registry ->
                withContext(jsDispatcher) {
                    SyncHttpBridge.withCallRegistry(registry) {
                        DeclarativeInterpreter.resolveAudio(source, book, chapter, quality)
                    }
                }
            }
        }
        val json = callJs(
            source, "resolveAudio",
            ctxFields(source, book = book, chapter = chapter, quality = quality),
        )
        return SourceMapping.mapAudio(source.module.baseUrl, json)
    }

    /* ---------------- JS 执行 ---------------- */

    /**
     * pending 轮询等待：App 在后台时暂停计时与下一轮请求，回到前台
     * 继续剩余等待（元气约定）。分片检查，取消（离开详情/重试）立即响应。
     */
    private suspend fun waitForegroundDelay(delayMs: Long) {
        var remaining = delayMs
        while (remaining > 0) {
            if (!io.github.aaa0820.audiobook.AppForeground.isForeground) {
                kotlinx.coroutines.delay(250)
                continue
            }
            val step = minOf(remaining, 250L)
            kotlinx.coroutines.delay(step)
            remaining -= step
        }
    }

    private suspend fun <T> withSourceTimeout(
        source: InstalledSource,
        entry: String,
        block: suspend (ActiveCallRegistry) -> T,
    ): T {
        val totalMs = timeoutBudgetMs(entry)
        // 超时/取消时打断在途同步 HTTP（见 ActiveCallRegistry）：
        // 只靠 withTimeoutOrNull 取消不了阻塞中的 execute()，
        // 卡死请求会占满单线程队列整个预算
        val registry = ActiveCallRegistry()
        return withTimeoutCancellingCalls(registry, totalMs) { block(registry) }
            ?: throw IllegalStateException(
                SourceErrorText.timeoutMessage(source.name, entry, totalMs),
            )
    }

    /**
     * 入口总预算：details 多页抓章最慢给 180s，resolveAudio 只给 30s，
     * 其余 90s。取址多是单请求，源站卡死时原先等满单请求 45s
     * callTimeout 才失败换源（2026-12-30 428 集连播干等 45s），
     * 30s 足够慢站正常返回、卡死早点失败走自动换源
     */
    private fun timeoutBudgetMs(entry: String): Long = when (entry) {
        "details" -> 180_000L
        "resolveAudio" -> 30_000L
        else -> 90_000L
    }

    /**
     * 执行一次 JS 入口，返回入口结果的 JSON 字符串；脚本没有该入口抛中文错。
     */
    private suspend fun callJs(
        source: InstalledSource,
        entry: String,
        fields: JSONObject,
    ): String {
        // 读脚本+拼代码+evaluate 一次派发完成：分两次派发中间会被别的
        // 任务插队，详情目录又要多等一轮队列。必须切到 jsDispatcher 再
        // evaluate：QuickJs.create(dispatcher) 只决定内部任务调度，
        // evaluate 在调用线程同步执行，宿主 http 同步阻塞，
        // 不切线程会在主线程抛 NetworkOnMainThreadException（真机已复现）。
        val result = withSourceTimeout(source, entry) { registry ->
            withContext(jsDispatcher) {
              SyncHttpBridge.withCallRegistrySuspend(registry) {
                // 付费计数归属：上下文必须设在 JS 线程上（协程切线程不传播
                // ThreadLocal），脚本内 http 请求据此记到本源；hostCall 另显式传 key
                PaidCallCounter.withSourceSuspend(source.key) {
                    val code = buildJsCode(fields, loadScript(source), entry)
                    val quickJs = QuickJs.create(jsDispatcher)
                    try {
                        quickJs.memoryLimit = 64L * 1024 * 1024
                        quickJs.maxStackSize = 256L * 1024
                        quickJs.evaluationTimeoutMillis = timeoutBudgetMs(entry)
                        quickJs.function<String>("__hostCall") { args ->
                            hostCall(source, args.getOrNull(0) as? String ?: "", args.getOrNull(1) as? String ?: "{}")
                        }
                        // evaluate<Any?> 绕开 dokar 类型转换器：入口已在 JS 侧
                        // JSON.stringify 正常返回 String；万一拿到 JsObject/List
                        // （如拼接/脚本异常形态）也手动归一化，不抛
                        // "No such type converter JsObject to String"。
                        normalizeJsResult(
                            quickJs.evaluate<Any?>(code, source.scriptPath ?: "${source.moduleId}.js"),
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        // 源脚本/宿主桥抛 Error（如 NoClassDefFound）也映射成错误态，不崩 App
                        throw mapJsError(source, entry, t)
                    } finally {
                        try {
                            quickJs.close()
                        } catch (ignored: Throwable) {
                            // 关闭失败不掩盖原始结果/错误
                        }
                    }
                }
              }
            }
        }
        if (result == MISSING_ENTRY) {
            throw IllegalStateException(
                "源「${source.name}」不支持${SourceErrorText.entryLabel(entry)}",
            )
        }
        return result
    }

    private fun mapJsError(source: InstalledSource, entry: String, e: Throwable): Exception {
        val raw = (e.message ?: e.javaClass.simpleName).trim()
        if (raw.contains("interrupt", ignoreCase = true) ||
            raw.contains("timeout", ignoreCase = true)
        ) {
            return IllegalStateException(
                SourceErrorText.timeoutMessage(source.name, entry, timeoutBudgetMs(entry)),
                e,
            )
        }
        return IllegalStateException(
            SourceErrorText.scriptErrorMessage(source.name, entry, raw),
            e,
        )
    }

    internal fun buildJsCode(fields: JSONObject, script: String, entry: String): String {
        // 字面替换：书名/简介含 $ 时 replaceFirst 会按正则组抛错。
        // 注意拼接的 + 不能写在行尾注释里（v1.0.24 真机 bug：+ 被注释掉，
        // evaluate 只跑了 prelude、返回 console 对象，报 JsObject 转 String 失败，
        // 全部 JS 源入口 discover/search/details/resolveAudio 一起坏）。
        return PRELUDE.replace(FIELDS_PLACEHOLDER, fields.toString()) +
            "\n;\n" + script + "\n;\n" + invocation(entry)
    }

    /** evaluate 返回值归一化为 JSON 字符串：String 直用，对象/数组递归转 JSON。 */
    internal fun normalizeJsResult(value: Any?): String = when (value) {
        null -> "null"
        is String -> value
        is Map<*, *> -> JSONObject().apply {
            for ((k, v) in value) put(k.toString(), jsonValue(v))
        }.toString()
        is List<*> -> JSONArray().apply {
            for (item in value) put(jsonValue(item))
        }.toString()
        is Number, is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

    private fun jsonValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply {
            for ((k, v) in value) put(k.toString(), jsonValue(v))
        }
        is List<*> -> JSONArray().apply { for (item in value) put(jsonValue(item)) }
        is String, is Number, is Boolean -> value
        else -> value.toString()
    }

    private fun invocation(entry: String): String =
        """
        (function () {
          var __fn = (typeof $entry === "function") ? $entry : null;
          if (!__fn) return "$MISSING_ENTRY";
          var __result = __fn(__ctx);
          if (__result && typeof __result.then === "function") {
            throw new Error("源脚本返回了 Promise，本运行时只支持同步返回");
          }
          return JSON.stringify(__result === undefined ? null : __result);
        })()
        """.trimIndent()

    /** ctx 字段：book 必须存在不判空（官方喜马拉雅直接用 ctx.book.title） */
    private fun ctxFields(
        source: InstalledSource,
        keyword: String = "",
        page: Int = 1,
        categoryId: String = "",
        book: Book? = null,
        chapter: Chapter? = null,
        quality: AudioQuality = AudioQuality.Standard,
        pollState: String = "",
    ): JSONObject {
        val fields = JSONObject()
            .put("keyword", keyword)
            .put("page", page)
            .put("categoryId", categoryId)
            .put("bookUrl", book?.bookUrl ?: "")
            .put("chapterUrl", chapter?.url ?: "")
            // 详情 pending 轮询：首次为空串，后续原样传回上一轮 pollState
            .put("pollState", pollState)
            .put("urlAsIs", chapter?.urlAsIs ?: book?.urlAsIs ?: false)
            .put(
                "book",
                JSONObject()
                    .put("title", book?.title ?: "")
                    .put("author", book?.author ?: "")
                    .put("narrator", book?.narrator ?: "")
                    .put("cover", book?.coverUrl ?: "")
                    .put("description", book?.intro ?: ""),
            )
        // x-rumi ctx 扩展：host/settings/account（源在元气宿主须判空）
        val (loggedIn, nickname) = SourceData.accountFor(source.key)
        fields.put("host", JSONObject().put("name", "rumi").put("extensions", 1))
        fields.put("settings", JSONObject(SourceData.settingsFor(source)))
        // 音质选档：standard/high/lossless，源据此选址并可回传 quality 标实际档；
        // 不覆盖源自有 settings.quality 设置项，旧源忽略此字段照旧播
        fields.put("quality", quality.name.lowercase())
        fields.put(
            "account",
            JSONObject().put("loggedIn", loggedIn).put("nickname", nickname ?: ""),
        )
        if (chapter != null) {
            fields.put(
                "chapter",
                JSONObject()
                    .put("title", chapter.title)
                    .put("url", chapter.url)
                    .put("duration", chapter.durationSec),
            )
        }
        return fields
    }

    /* ---------------- 宿主函数 ---------------- */

    /** __hostCall(name, json) -> json 字符串；抛错会变成 JS 异常，脚本可 catch */
    private fun hostCall(source: InstalledSource, name: String, json: String): String {
        val payload = try {
            JSONObject(json.ifEmpty { "{}" })
        } catch (e: Exception) {
            JSONObject()
        }
        return try {
            when (name) {
                "http" -> {
                    // 显式传归属源 key（付费计数）；callJs 的 withSource 上下文是兜底
                    val response = SourceHttp.executeOptions(
                        source.module, payload, sourceKey = source.key,
                    )
                    JSONObject()
                        .put("status", response.status)
                        .put("headers", JSONObject(response.headers))
                        .put("body", response.body)
                        .put("finalUrl", response.finalUrl)
                        .toString()
                }
                "htmlExtract" -> {
                    val attr = if (payload.isNull("attr")) null else payload.optString("attr")
                    val values = HtmlEngine.extract(
                        payload.optString("html"),
                        payload.optString("selector"),
                        attr?.ifEmpty { null },
                    )
                    JSONObject().put("value", JSONArray(values)).toString()
                }
                "md5" -> valueJson(SourceCrypto.md5(payload.optString("text")))
                "sha256" -> valueJson(SourceCrypto.sha256(payload.optString("text")))
                "base64Encode" -> valueJson(SourceCrypto.base64Encode(payload.optString("text")))
                "base64Decode" -> valueJson(SourceCrypto.base64Decode(payload.optString("text")))
                "aesEcbDecrypt" -> valueJson(
                    SourceCrypto.aesEcbDecrypt(
                        payload.optString("cipher"),
                        payload.optString("key"),
                    ),
                )
                "aesEcbEncrypt" -> valueJson(
                    SourceCrypto.aesEcbEncrypt(
                        payload.optString("text"),
                        payload.optString("key"),
                    ),
                )
                "desDecrypt" -> valueJson(
                    SourceCrypto.desDecrypt(
                        payload.optString("cipher"),
                        payload.optString("key"),
                    ),
                )
                "desEncrypt" -> valueJson(
                    SourceCrypto.desEncrypt(
                        payload.optString("text"),
                        payload.optString("key"),
                    ),
                )
                "log" -> "{}"
                else -> throw IllegalStateException("源调用了不支持的功能")
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            // 中文提示（如网络失败）保留，英文技术信息不透传
            val msg = e.message?.trim().orEmpty()
            throw IllegalStateException(
                if (msg.any { it in '一'..'鿿' }) msg.take(200)
                else "源请求处理失败，换个源或稍后再试",
                e,
            )
        }
    }

    private fun valueJson(value: String): String = JSONObject().put("value", value).toString()

    /* ---------------- 脚本加载 ---------------- */

    private fun loadScript(source: InstalledSource): String {
        val packageFile = File(source.packagePath)
        if (!packageFile.isFile) {
            throw IllegalStateException("源「${source.name}」包文件不存在：${source.packagePath}")
        }
        val scriptPath = source.scriptPath ?: resolveScriptPath(source, packageFile)
        val cacheKey = "${source.packagePath}|$scriptPath|" +
            "${packageFile.lastModified()}|${packageFile.length()}"
        scriptCache[cacheKey]?.let { return it }
        val bytes = try {
            ZipFile(packageFile).use { zip ->
                val entry = zip.getEntry(scriptPath)
                    ?: throw IllegalStateException(
                        "源「${source.name}」包里没有脚本：$scriptPath",
                    )
                // 上限读：脚本 512KB 封顶，不全量读入再查大小
                zip.getInputStream(entry).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        if (out.size() > MAX_SCRIPT_BYTES) break
                    }
                    out.toByteArray()
                }
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException(
                "源「${source.name}」脚本读取失败，重新导入试试",
                e,
            )
        }
        if (bytes.size > MAX_SCRIPT_BYTES) {
            throw IllegalStateException("源「${source.name}」脚本超过 512KB 上限：$scriptPath")
        }
        val script = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        if (scriptCache.size > 16) scriptCache.clear()
        scriptCache[cacheKey] = script
        return script
    }

    /** 旧存储数据没有 scriptPath 时回退：重新解析包，按 pluginId/moduleId 找脚本路径 */
    private fun resolveScriptPath(source: InstalledSource, packageFile: File): String {
        val parsed = try {
            YqpParser.parse(packageFile.readBytes())
        } catch (e: Exception) {
            throw IllegalStateException(
                "源「${source.name}」包解析失败，重新导入试试",
                e,
            )
        }
        for (plugin in parsed.plugins) {
            if (plugin.manifest.id != source.pluginId) continue
            for (parsedModule in plugin.modules) {
                if (parsedModule.module.id == source.moduleId) {
                    return parsedModule.scriptPath
                        ?: throw IllegalStateException("源「${source.name}」模块类型不对")
                }
            }
        }
        throw IllegalStateException("源「${source.name}」在包里找不到对应模块")
    }

    private companion object {
        const val MAX_SCRIPT_BYTES = 512 * 1024
        const val MISSING_ENTRY = "__MISSING_ENTRY__"
        const val FIELDS_PLACEHOLDER = "__FIELDS_JSON__"

        /**
         * JS prelude：构造 ctx，全部能力转 __hostCall 同步调用。
         * 注意不要在里面写 Kotlin 模板占位符形态的字符序列。
         */
        val PRELUDE: String = """
            var __host = __hostCall;
            function __call(name, payload) {
              var raw = __host(name, JSON.stringify(payload || {}));
              return raw ? JSON.parse(raw) : null;
            }
            function __wrapResponse(r) {
              r.json = function () { return JSON.parse(r.body); };
              return r;
            }
            function __doRequest(options) {
              return __wrapResponse(__call("http", options || {}));
            }
            function __httpRequest(urlOrOptions, opts, method) {
              var options = {};
              var source = null;
              if (typeof urlOrOptions === "string") {
                options.url = urlOrOptions;
                source = opts || {};
              } else {
                source = urlOrOptions || {};
              }
              for (var k in source) options[k] = source[k];
              if (method) options.method = method;
              if (!options.method) options.method = "GET";
              return __doRequest(options);
            }
            var __fields = __FIELDS_JSON__;
            var __ctx = {};
            for (var __fk in __fields) __ctx[__fk] = __fields[__fk];
            if (!__ctx.book) {
              __ctx.book = { title: "", author: "", narrator: "", cover: "", description: "" };
            }
            __ctx.request = function (options) { return __httpRequest(options, null, null); };
            __ctx.http = {
              get: function (url, opts) { return __httpRequest(url, opts, "GET"); },
              post: function (url, opts) {
                if (typeof opts === "string") opts = { body: opts };
                return __httpRequest(url, opts, "POST");
              },
              request: function (urlOrOptions, opts) {
                return __httpRequest(urlOrOptions, opts, null);
              }
            };
            __ctx.json = {
              parse: function (text) { return JSON.parse(text); },
              stringify: function (value) { return JSON.stringify(value); }
            };
            __ctx.html = {
              extract: function (html, selector, attr) {
                return __call("htmlExtract", {
                  html: String(html),
                  selector: String(selector),
                  attr: attr === undefined ? null : attr
                }).value;
              }
            };
            __ctx.md5 = function (text) { return __call("md5", { text: String(text) }).value; };
            __ctx.sha256 = function (text) {
              return __call("sha256", { text: String(text) }).value;
            };
            __ctx.base64 = {
              encode: function (text) {
                return __call("base64Encode", { text: String(text) }).value;
              },
              decode: function (text) {
                return __call("base64Decode", { text: String(text) }).value;
              }
            };
            __ctx.aesEcbDecrypt = function (cipher, key) {
              return __call("aesEcbDecrypt", { cipher: String(cipher), key: String(key) }).value;
            };
            __ctx.aesEcbEncrypt = function (text, key) {
              return __call("aesEcbEncrypt", { text: String(text), key: String(key) }).value;
            };
            __ctx.desDecrypt = function (cipher, key) {
              return __call("desDecrypt", { cipher: String(cipher), key: String(key) }).value;
            };
            __ctx.desEncrypt = function (text, key) {
              return __call("desEncrypt", { text: String(text), key: String(key) }).value;
            };
            __ctx.des = function (cipher, key) { return __ctx.desDecrypt(cipher, key); };
            __ctx.des.decrypt = __ctx.desDecrypt;
            __ctx.des.encrypt = __ctx.desEncrypt;
            var console = {
              log: function () {},
              info: function () {},
              warn: function () {},
              error: function () {},
              debug: function () {}
            };
        """.trimIndent()
    }
}
