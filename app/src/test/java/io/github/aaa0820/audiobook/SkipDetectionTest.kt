package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.CommonSegmentFinder
import io.github.aaa0820.audiobook.player.Fingerprint
import io.github.aaa0820.audiobook.player.MAX_SKIP_SEC
import io.github.aaa0820.audiobook.player.INTRO_GUARD_MAX_RESUMES
import io.github.aaa0820.audiobook.player.INTRO_GUARD_WINDOW_MS
import io.github.aaa0820.audiobook.player.adjustedSkipSec
import io.github.aaa0820.audiobook.player.introGuardDone
import io.github.aaa0820.audiobook.player.IntroSeekDecision
import io.github.aaa0820.audiobook.player.introSeekDecision
import io.github.aaa0820.audiobook.player.introGuardRemainingSec
import io.github.aaa0820.audiobook.player.introGuardShouldResume
import io.github.aaa0820.audiobook.player.outroTriggerReady
import io.github.aaa0820.audiobook.player.safeIntroStartSec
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

    @Test
    fun recapThenThemeLateStartFound() {
        // 前情提要每集不同 20 秒，其后固定主题 25 秒，再正文：应跳到 45 秒
        val theme = toneSeq(7, 25, 260.0)
        val heads = (0 until 3).map { e ->
            val recap = toneSeq(600 + e, 20, 130.0 + e * 50)
            val body = toneSeq(700 + e, 75, 150.0 + e * 40)
            Fingerprint.fromPcm(noisy(recap + theme + silence + body, 900 + e), sr)
        }
        val result = CommonSegmentFinder.findIntro(heads)
        assertNotNull(result)
        assertTrue("跳到约45秒±1，实际${result!!.durationSec}", result.durationSec in 44..46)
        assertEquals(20, result.segmentStartSec)
    }

    @Test
    fun episodeAnnouncementGapBridged() {
        // 固定片头 15 秒 + 逐集报幕 1.5 秒 + 固定报幕尾 10 秒：间隙桥接跳到约 26 秒
        val head = toneSeq(11, 15, 240.0)
        val tail = toneSeq(12, 10, 300.0)
        val heads = (0 until 3).map { e ->
            val announce = toneSeq(800 + e, 2, 120.0 + e * 70).copyOf((1.5 * sr).toInt())
            val body = toneSeq(850 + e, 90, 145.0 + e * 40)
            Fingerprint.fromPcm(noisy(head + announce + tail + silence + body, 950 + e), sr)
        }
        val result = CommonSegmentFinder.findIntro(heads)
        assertNotNull(result)
        assertTrue(result!!.durationSec in 25..27)
    }

    @Test
    fun commonSilenceOnlyReturnsNull() {
        // 开头共同静音 10 秒后正文各不同：静音不是片头，不跳
        val heads = (0 until 3).map { e ->
            Fingerprint.fromPcm(
                noisy(FloatArray(10 * sr) + toneSeq(1000 + e, 110, 150.0 + e * 50), 1100 + e), sr,
            )
        }
        assertNull(CommonSegmentFinder.findIntro(heads))
    }

    @Test
    fun fineTuneAdjustClamps() {
        // 2026-12-27「跳头尾可以自定义加个+1-1」：±1 微调钳 0..上限
        assertEquals(18, adjustedSkipSec(19, -1))
        assertEquals(20, adjustedSkipSec(19, 1))
        assertEquals(0, adjustedSkipSec(0, -1))
        assertEquals(MAX_SKIP_SEC, adjustedSkipSec(MAX_SKIP_SEC, 1))
        assertEquals(25, adjustedSkipSec(19, 6)) // 长按连加等价多次 +1
    }

    @Test
    fun introLandingNeverStopsPlayback() {
        // 2026-12-27「跳完片头自动停止了」：落点进片尾区/越集尾不跳
        assertEquals(60, safeIntroStartSec(60, 600, 30)) // 正常集照跳
        assertEquals(0, safeIntroStartSec(90, 100, 30)) // 落点已在片尾区
        assertEquals(0, safeIntroStartSec(90, 60, 0)) // 落点越过集尾（试听集）
        assertEquals(0, safeIntroStartSec(565, 600, 30)) // 距片尾起点不足余量
        assertEquals(60, safeIntroStartSec(60, 0, 30)) // 时长未知保持落点
        assertEquals(0, safeIntroStartSec(0, 600, 30))
        // 片尾判定：刚跳完片头（未出声/头尾重叠）不推进，真到片尾才推进
        assertTrue(!outroTriggerReady(60f, 600f, 60, 30, isPlaying = false))
        assertTrue(!outroTriggerReady(90f, 100f, 90, 30, isPlaying = true))
        assertTrue(!outroTriggerReady(60f, 600f, 60, 30, isPlaying = true))
        assertTrue(outroTriggerReady(575f, 600f, 60, 30, isPlaying = true))
        assertTrue(!outroTriggerReady(600f, 600f, 60, 30, isPlaying = true))
    }

    @Test
    fun introGuardResumesAfterLandingPause() {
        // 2026-12-28「跳完了，片头也不播放」第360集落点00:23暂停：
        // seek 后被外部打停，守卫窗内自动恢复；真出声到落点完成
        assertTrue(introGuardShouldResume(1_000, playWhenReady = false, 0))
        assertTrue(
            introGuardShouldResume(
                INTRO_GUARD_WINDOW_MS - 1, playWhenReady = false,
                INTRO_GUARD_MAX_RESUMES - 1,
            ),
        )
        // 还在播/缓冲（playWhenReady=true）不干预
        assertTrue(!introGuardShouldResume(1_000, playWhenReady = true, 0))
        // 窗口过期或恢复封顶：放弃，不与来电等持续打断死磕
        assertTrue(
            !introGuardShouldResume(INTRO_GUARD_WINDOW_MS, playWhenReady = false, 0),
        )
        assertTrue(
            !introGuardShouldResume(1_000, playWhenReady = false, INTRO_GUARD_MAX_RESUMES),
        )
        // 完成判定：真出声且位置到落点附近；缓冲中/位置没到不算完成
        // 落点瞬间短暂出声不算完成（旧守卫疑似因此提前解除、随后被打停无人救）
        assertTrue(!introGuardDone(isPlaying = true, 23f, 23))
        assertTrue(introGuardDone(isPlaying = true, 28f, 23))
        assertTrue(!introGuardDone(isPlaying = false, 23f, 23))
        assertTrue(!introGuardDone(isPlaying = true, 5f, 23))
        // 日志负数bug：未武装until=0剩余必须0，不许0-now算出-17亿秒
        assertTrue(introGuardRemainingSec(0L, 1_798_440_081_000L) == 0L)
        assertTrue(introGuardRemainingSec(1_000L, 2_000L) == 0L)
        assertTrue(introGuardRemainingSec(91_000L, 1_000L) == 90L)
    }

    @Test
    fun introSeekWaitsForBuffer() {
        // 2026-12-28 374集：introSeek后无pwr=false，seek进未缓冲
        // 区间BUFFERING停落点像暂停。缓冲没到落点+2秒不许seek
        assertTrue(introSeekDecision(1f, 10f, 23) == IntroSeekDecision.Wait)
        assertTrue(introSeekDecision(1f, 24.9f, 23) == IntroSeekDecision.Wait)
        assertTrue(introSeekDecision(1f, 25f, 23) == IntroSeekDecision.Seek)
        // 位置自然播到落点：直接恢复音量，不seek
        assertTrue(introSeekDecision(22.6f, 23f, 23) == IntroSeekDecision.Unmute)
        assertTrue(introSeekDecision(30f, 30f, 23) == IntroSeekDecision.Unmute)
    }
}
