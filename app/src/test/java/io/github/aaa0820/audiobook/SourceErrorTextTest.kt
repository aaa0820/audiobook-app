package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.SourceErrorText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/** 源报错只显示中文：入口名映射中文，IOException 不透传英文原文 */
class SourceErrorTextTest {

    @Test
    fun entryLabels() {
        assertEquals("发现", SourceErrorText.entryLabel("discover"))
        assertEquals("搜索", SourceErrorText.entryLabel("search"))
        assertEquals("详情", SourceErrorText.entryLabel("details"))
        assertEquals("播放", SourceErrorText.entryLabel("resolveAudio"))
        assertEquals("字幕", SourceErrorText.entryLabel("subtitles"))
    }

    @Test
    fun networkReasons() {
        // 真机原样：i275.com (connection closed)
        assertEquals(
            "连接断开",
            SourceErrorText.networkReason(IOException("i275.com (connection closed)")),
        )
        assertEquals("连接断开", SourceErrorText.networkReason(SocketException("Connection reset")))
        assertEquals("请求超时", SourceErrorText.networkReason(SocketTimeoutException("timeout")))
        assertEquals(
            "无网络或域名解析失败",
            SourceErrorText.networkReason(UnknownHostException("Unable to resolve host")),
        )
        assertEquals(
            "连不上服务器",
            SourceErrorText.networkReason(ConnectException("Connection refused")),
        )
        assertEquals(
            "安全连接失败",
            SourceErrorText.networkReason(SSLHandshakeException("certificate expired")),
        )
        assertEquals("网络异常", SourceErrorText.networkReason(IOException("something odd")))
    }

    @Test
    fun networkMessageKeepsHostOnly() {
        assertEquals(
            "网络请求失败：i275.com（连接断开），检查网络或稍后再试",
            SourceErrorText.networkMessage("i275.com", IOException("connection closed")),
        )
    }

    @Test
    fun scriptErrorExtractsChineseNetworkSentence() {
        val raw = "Error: 网络请求失败：i275.com（连接断开），检查网络或稍后再试\n" +
            "    at discover (275.js:10)"
        assertEquals(
            "源「275听书」发现 失败：网络请求失败：i275.com（连接断开），检查网络或稍后再试",
            SourceErrorText.scriptErrorMessage("275听书", "discover", raw),
        )
    }

    @Test
    fun scriptErrorKeepsChineseSourceHint() {
        assertEquals(
            "源「懒人」播放 失败：这一集是收费集，需购买后收听",
            SourceErrorText.scriptErrorMessage("懒人", "resolveAudio", "这一集是收费集，需购买后收听"),
        )
    }

    @Test
    fun scriptErrorDropsEnglishTech() {
        val msg = SourceErrorText.scriptErrorMessage(
            "275听书",
            "search",
            "TypeError: cannot read property 'list' of undefined",
        )
        assertEquals("源「275听书」搜索 失败，源脚本出错，换个源或稍后再试", msg)
        assertFalse(msg.any { it in 'a'..'z' || it in 'A'..'Z' })
    }

    @Test
    fun timeoutMessageChinese() {
        assertEquals(
            "源「275听书」发现超时（90秒），稍后再试",
            SourceErrorText.timeoutMessage("275听书", "discover", 90_000),
        )
    }
}
