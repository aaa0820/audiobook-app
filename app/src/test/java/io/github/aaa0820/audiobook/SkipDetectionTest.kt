package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.CommonSegmentFinder
import io.github.aaa0820.audiobook.player.Fingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 合成波形验证共同段算法：3 集共享 32 秒片头 / 18 秒片尾、正文各不同，
 * 每集加不同噪声与增益模拟重新编码。期望边界误差 ≤1 秒；
 * 无共同段、整窗全共同时必须返回 null（不乱跳）。
 * 本机无 JDK 时已用同公式 Python 镜像跑通同样用例，CI 跑本测试为准。
 */
class SkipDetectionTest {

    private val sr = 8000

    private fun toneSeq(seed: Int, sec: Int, baseFreq: Double): FloatArray {
        val random = Random(seed)
        val out = ArrayList<Float>(sec * sr)
        var t = 0.0
        while (t < sec) {
            val seg = random.nextDouble(0.3, 0.9)
            val freq = baseFreq * random.nextDouble(0.8, 1.6)
            val amp = random.nextDouble(0.15, 0.5)
            val pause = random.nextDouble() < 0.25
            repeat((seg * sr).toInt()) {
                val tt = out.size.toDouble() / sr
                out.add(
                    if (pause) 0f
                    else (amp * (0.7 * sin(2 * PI * freq * tt) +
                        0.3 * sin(2 * PI * freq * 2.7 * tt))).toFloat(),
                )
            }
            t += seg
        }
        val arr = out.toFloatArray()
        // 分段截断会少几个样本，补零/截断到精确长度
        return if (arr.size >= sec * sr) arr.copyOf(sec * sr)
        else arr + FloatArray(sec * sr - arr.size)
    }

    private fun noisy(samples: FloatArray, seed: Int, gain: Float = 1f): FloatArray {
        val random = Random(seed)
        return FloatArray(samples.size) {
            (samples[it] * gain + random.nextGaussian() * 0.008).toFloat().coerceIn(-1f, 1f)
        }
    }

    private fun Random.nextGaussian(): Double {
        // Box-Muller，kotlin.random 无高斯
        val u1 = nextDouble().coerceAtLeast(1e-9)
        val u2 = nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) *
            kotlin.math.cos(2.0 * PI * u2)
    }

    private val intro = toneSeq(1, 32, 220.0)
    private val outro = toneSeq(2, 18, 330.0)
    private val silence = FloatArray((0.4 * sr).toInt())

    private fun heads(episodes: Int) = (0 until episodes).map { e ->
        val body = toneSeq(100 + e, 150, 140.0 + e * 40)
        Fingerprint.fromPcm(
            noisy(intro + silence + body, 200 + e, 0.95f + 0.05f * e), sr,
        )
    }

    private fun tails() = (0 until 3).map { e ->
        val body = toneSeq(100 + e, 150, 140.0 + e * 40)
        Fingerprint.fromPcm(
            noisy(body.copyOfRange(body.size - 140 * sr, body.size) + silence + outro, 300 + e),
            sr,
        )
    }

    @Test
    fun introCommonSegmentFound() {
        val result = CommonSegmentFinder.findIntro(heads(3))
        assertNotNull(result)
        assertEquals(32, result!!.durationSec)
        assertTrue(result.confidence >= CommonSegmentFinder.MIN_CONFIDENCE)
    }

    @Test
    fun outroCommonSegmentFound() {
        val result = CommonSegmentFinder.findOutro(tails())
        assertNotNull(result)
        assertEquals(18, result!!.durationSec)
    }

    @Test
    fun twoEpisodesStillFoundWithDiscountedConfidence() {
        val result = CommonSegmentFinder.findIntro(heads(2))
        assertNotNull(result)
        assertEquals(32, result!!.durationSec)
    }

    @Test
    fun noCommonIntroReturnsNull() {
        val heads = (0 until 3).map { e ->
            Fingerprint.fromPcm(toneSeq(500 + e, 180, 150.0 + e * 60), sr)
        }
        assertNull(CommonSegmentFinder.findIntro(heads))
    }

    @Test
    fun wholeWindowCommonReturnsNull() {
        val same = intro + toneSeq(9, 148, 180.0)
        val heads = (0 until 3).map { e ->
            Fingerprint.fromPcm(noisy(same, 800 + e), sr)
        }
        assertNull(CommonSegmentFinder.findIntro(heads))
    }

    @Test
    fun singleEpisodeReturnsNull() {
        assertNull(CommonSegmentFinder.findIntro(heads(1)))
    }
}
