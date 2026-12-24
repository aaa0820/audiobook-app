package io.github.aaa0820.audiobook

import androidx.media3.common.PlaybackException
import io.github.aaa0820.audiobook.player.playbackErrorMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 播放报错只显示中文，不透传 PlaybackException 的英文 message */
class PlaybackErrorMessageTest {

    @Test
    fun ioErrors() {
        val expected = "这一集加载失败，检查网络或换一集试试"
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_TIMEOUT))
    }

    @Test
    fun unsupportedFormat() {
        val expected = "这一集的音频格式不支持，换一集或换个源试试"
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED))
    }

    @Test
    fun decodingErrors() {
        val expected = "这一集的音频解码失败，换一集试试"
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(expected, playbackErrorMessage(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
    }

    @Test
    fun unknownAndNoEnglish() {
        assertEquals(
            "播放出错，稍后重试或换一集试试",
            playbackErrorMessage(PlaybackException.ERROR_CODE_UNSPECIFIED),
        )
        // 任意错误码的提示都不含英文字母（不透传英文技术信息）
        for (code in listOf(1000, 2001, 3001, 4003, 4005, 5001, 9999)) {
            assertFalse(playbackErrorMessage(code).any { it in 'a'..'z' || it in 'A'..'Z' })
        }
    }
}
