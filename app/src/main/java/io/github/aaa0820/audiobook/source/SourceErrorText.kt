package io.github.aaa0820.audiobook.source

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 源报错文案：只给用户看中文，不透传英文技术信息。
 *
 * 入口名（discover/search/details/resolveAudio）映射中文；
 * IOException 按类型/关键词映射中文原因；源脚本抛的中文提示（如收费集）
 * 原样保留，英文脚本错误换成中文兜底。原始异常仍挂 cause 供日志排查。
 */
internal object SourceErrorText {

    fun entryLabel(entry: String): String = when (entry) {
        "discover" -> "发现"
        "search" -> "搜索"
        "details" -> "详情"
        "resolveAudio" -> "播放"
        else -> "加载"
    }

    /** 网络失败中文文案；host 是站点域名，保留方便用户判断是哪个站连不上 */
    fun networkMessage(host: String, e: IOException): String =
        "网络请求失败：$host（${networkReason(e)}），检查网络或稍后再试"

    fun networkReason(e: IOException): String {
        val msg = (e.message ?: "").lowercase()
        return when {
            "明文" in msg -> "站点跳到不安全连接，已拦截"
            msg == "canceled" || "cancelled" in msg -> "请求已取消"
            "内网" in msg -> "不允许连接内网地址"
            "过大" in msg -> "站点返回数据过大"
            e is UnknownHostException ||
                "unable to resolve host" in msg || "no address associated" in msg ->
                "无网络或域名解析失败"
            e is SocketTimeoutException ||
                (e is InterruptedIOException && "timeout" in msg) ||
                "timed out" in msg || "timeout" in msg ->
                "请求超时"
            e is SSLException || "certificate" in msg || "ssl" in msg || "tls" in msg ->
                "安全连接失败"
            e is ConnectException || e is NoRouteToHostException ||
                "connection refused" in msg || "failed to connect" in msg ||
                "network is unreachable" in msg || "no route to host" in msg ->
                "连不上服务器"
            e is EOFException || e is SocketException ||
                "connection closed" in msg || "connection reset" in msg ||
                "broken pipe" in msg || "unexpected end of stream" in msg ||
                "socket closed" in msg ->
                "连接断开"
            else -> "网络异常"
        }
    }

    /**
     * JS 入口失败文案。raw 是 QuickJS 抛回的 message，可能裹着宿主的
     * 中文网络报错（带英文堆栈尾巴）或源脚本自己的中文提示，只摘中文部分；
     * 纯英文技术错误不透传，给中文兜底。
     */
    fun scriptErrorMessage(sourceName: String, entry: String, raw: String): String {
        val label = entryLabel(entry)
        val cleaned = raw.trim()
            .removePrefix("Error:").removePrefix("error:").trim()
        // 宿主中文网络报错被 JS 异常裹住时，只摘那一句
        val network = Regex("网络请求失败：[^\\n]*?检查网络或稍后再试")
            .find(cleaned)?.value?.trim()
            ?: Regex("网络请求失败：[^\\n]+").find(cleaned)?.value?.trim()
        if (network != null) {
            val sentence = if (network.endsWith("检查网络或稍后再试")) {
                network
            } else {
                "$network，检查网络或稍后再试"
            }
            return "源「$sourceName」$label 失败：$sentence"
        }
        // 源脚本自己的中文提示（如收费集需购买）保留；混入的英文长串截掉
        val firstLine = cleaned.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine.any { it in '一'..'鿿' }) {
            return "源「$sourceName」$label 失败：${firstLine.take(120)}"
        }
        return "源「$sourceName」$label 失败，源脚本出错，换个源或稍后再试"
    }

    fun timeoutMessage(sourceName: String, entry: String, budgetMs: Long): String =
        "源「$sourceName」${entryLabel(entry)}超时（${budgetMs / 1000}秒），稍后再试"
}
