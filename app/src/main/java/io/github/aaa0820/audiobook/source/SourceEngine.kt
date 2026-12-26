package io.github.aaa0820.audiobook.source

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.data.Chapter

/**
 * 源运行时接口（第二阶段 A 路落地，实现见 QuickJsSourceEngine，JS 与声明式模块都走它）。
 *
 * JS 模块是同步模型：入口是全局函数 discover/search/details/resolveAudio(ctx)
 * （可选 subtitles(ctx)），不支持 Promise/async。宿主在专用单线程里跑 QuickJS，
 * ctx.http.* 用 OkHttp 同步请求阻塞等待，脚本超时按模块 scriptTimeoutMs
 * （默认 3000、上限 10000，解析时已钳 500..10000）。
 *
 * ctx 垫片清单（2026-12-24 审计官方 11 源包+本地 6 包共 15 份脚本定版，
 * 详表与地面联调工具见 tools/README.md、tools/yqp-harness.js）：
 *  - ctx.keyword / page / categoryId / bookUrl / chapterUrl / urlAsIs
 *  - ctx.book{title,author,narrator,cover,description}：details/resolveAudio/subtitles
 *    时回填书目，官方喜马拉雅不判空，宿主保证存在（至少空字段对象）
 *  - ctx.request({url,method,query,headers,jsonBody,body,form})、
 *    ctx.http.get/post/request(url,{headers,query,...}) 同步返回
 *    {status,headers,body,finalUrl,json()}；HTTP 非 2xx 不抛，脚本自己判断，
 *    连接失败抛中文错误
 *  - ctx.json.parse/stringify
 *  - ctx.html.extract(html, 选择器[, 属性]) 返回数组（不是 html.parse；
 *    选择器子集 tag/.class/tag.class/#id/后代）
 *  - ctx.md5 / sha256 / base64.encode|decode / aesEcbDecrypt / desDecrypt
 *  - 登录 Cookie：请求自动带 Cookie（CookieJar 按域存，见 SyncHttpBridge）
 *  - urlAsIs：书目/章节 url 是内部编码时原样透传，不当网址解析
 *  - 明文 HTTP 只允许模块 allowedHttpHosts 白名单域名，HTTPS 始终允许
 *  - 沙箱：不暴露文件/反射/系统，脚本最大 512KB，只执行包内脚本
 *
 * 声明式 JSON 模块（官方 5/11）：search/details/discover={request|categories,json|html}、
 * audio={steps?,url,headers,rewrite?}，模板变量 ${keyword}/${page}/${bookUrl}/
 * ${chapterUrl}/${baseUrl}/${vars.x}/${urlencode(keyword)}，解释器见 DeclarativeInterpreter。
 *
 * 错误一律抛中文 IllegalStateException（带源名+入口+原始 message 截断），UI 直接展示。
 */
/**
 * 目录部分加载（2026-12-25 用户「第一次不能只缓冲一部分目录吗」）：
 * 能真分页的源（MusicFree getAlbumInfo/getPlaylistInfo 带 page+isEnd）
 * 首块拉够约 100 集先回调显示，续块低优先级补全；一次全量返回的源
 * （yqp JS details 同步全量、声明式单请求）收到后先映射首批 60 集回调，
 * 再补全剩余映射。onPartial 回调的永远是正序前缀（index=正序位置），
 * 倒序源不发部分（前缀位置对不上正序 index，宁可等全量）。
 * 部分结果只供展示，绝不进内存/落盘缓存冒充完整目录。
 */
object DetailPartial {
    /** 全量返回后先映射渲染的首批集数（约 7 屏，与 UI reveal 首批一致） */
    const val FIRST_BATCH = 60

    /** 真分页首块目标集数：拉够这么多就先显示，不等全部页 */
    const val FIRST_PAGE_TARGET = 100

    /** 真分页续块集数：一块一低优先级任务，点播取址可插队到块间 */
    const val CHUNK = 500
}

interface SourceEngine {
    suspend fun search(source: InstalledSource, keyword: String, page: Int): List<Book>
    suspend fun discover(source: InstalledSource, categoryId: String, page: Int): List<Book>

    /**
     * 拉详情目录。onPartial 非空时部分目录先回调（正序前缀），返回值仍是完整目录；
     * allowPaging=false（付费源）禁止真分页增加请求次数，保持一次全量+增量映射。
     */
    suspend fun details(
        source: InstalledSource,
        book: Book,
        onPartial: ((BookDetail) -> Unit)? = null,
        allowPaging: Boolean = false,
    ): BookDetail
    /** quality 为用户选档；源不支持回退，实际档见 [AudioSource.actualQuality] */
    suspend fun resolveAudio(
        source: InstalledSource,
        book: Book,
        chapter: Chapter,
        quality: AudioQuality = AudioQuality.Standard,
    ): AudioSource

    /** 字幕/文稿行；源没实现 subtitles 入口（或声明式模块）时返回空列表，不报错 */
    suspend fun subtitles(source: InstalledSource, book: Book, chapter: Chapter): List<SubtitleLine>
}

data class BookDetail(
    val book: Book,
    val chapters: List<Chapter>,
    /** true = 章节列表是倒序（最新在前），列表保持源顺序，展示顺序由 UI 决定 */
    val chapterOrderDesc: Boolean,
    /** false = 部分目录（正序前缀，补全中），只展示不缓存 */
    val complete: Boolean = true,
)

data class AudioSource(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** 实际音质显示名（如 标准/高清/无损/源默认）；源没分档如实标源默认，不假装 */
    val actualQuality: String = "源默认",
)

data class SubtitleLine(
    val startSec: Double,
    val endSec: Double,
    val text: String,
)
