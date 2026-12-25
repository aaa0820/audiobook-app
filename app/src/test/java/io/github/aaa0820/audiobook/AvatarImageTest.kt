package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.avatarSampleSize
import io.github.aaa0820.audiobook.data.centerCropSquare
import io.github.aaa0820.audiobook.data.sanitizeNickname
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 换头像裁切/采样与改昵称清洗的纯函数口径 */
class AvatarImageTest {
    @Test
    fun centerCropIsSquareAndCentered() {
        assertEquals(600, centerCropSquare(1000, 600).size)
        assertEquals(200, centerCropSquare(1000, 600).left)
        assertEquals(0, centerCropSquare(1000, 600).top)
        assertEquals(600, centerCropSquare(600, 1000).size)
        assertEquals(0, centerCropSquare(600, 1000).left)
        assertEquals(200, centerCropSquare(600, 1000).top)
        assertEquals(1, centerCropSquare(0, 0).size)
    }

    @Test
    fun sampleSizeKeepsEnoughPixels() {
        assertEquals(1, avatarSampleSize(400, 400))
        assertEquals(2, avatarSampleSize(2048, 1024))
        assertEquals(8, avatarSampleSize(4096, 4096))
        // 窄图短边不够就不采样，避免裁完糊
        assertEquals(1, avatarSampleSize(4000, 300))
    }

    @Test
    fun nicknameSanitizeTrimsLimitsRejectsEmpty() {
        assertEquals("听友", sanitizeNickname(" 听友 "))
        assertEquals(12, sanitizeNickname("一二三四五六七八九十甲乙丙丁")!!.length)
        assertNull(sanitizeNickname(""))
        assertNull(sanitizeNickname("   "))
    }
}
