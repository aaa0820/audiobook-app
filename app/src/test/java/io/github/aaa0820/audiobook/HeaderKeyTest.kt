package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.canonicalHeaderKey
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** 请求头注册 key 与 OkHttp 请求 URL 同形态，中文/空格地址不因编码未命中 */
class HeaderKeyTest {

    @Test
    fun chineseAndSpaceCanonicalized() {
        val raw = "https://oss-links.guoguo.org.cn/uploads/青山 第1集.mp3"
        assertEquals(raw.toHttpUrl().toString(), canonicalHeaderKey(raw))
        // 已编码形态与未编码形态归一到同一 key
        assertEquals(
            canonicalHeaderKey(raw),
            canonicalHeaderKey(raw.toHttpUrl().toString()),
        )
    }

    @Test
    fun asciiUnchanged() {
        val url = "https://audio.bookan.com.cn/video1/audio/a.m4a"
        assertEquals(url, canonicalHeaderKey(url))
    }
}
