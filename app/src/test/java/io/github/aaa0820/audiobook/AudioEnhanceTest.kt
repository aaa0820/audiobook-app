package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.LoudnessMath
import io.github.aaa0820.audiobook.player.SleepEpisodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 定时播完本集/播 N 集停止 + 跳过静音/音量均衡（2026-12-25 用户挑 7、9） */
class AudioEnhanceTest {
    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun sleepEpisodesCountdown() {
        // 没设：正常连播
        assertEquals(0 to false, SleepEpisodes.onEpisodeFinished(0))
        // 播完本集：停
        assertEquals(0 to true, SleepEpisodes.onEpisodeFinished(1))
        // 播 3 集：播完第 1 集还剩 2 集继续，第 3 集播完停
        assertEquals(2 to false, SleepEpisodes.onEpisodeFinished(3))
        assertEquals(1 to false, SleepEpisodes.onEpisodeFinished(2))
    }

    @Test fun loudnessGainMath() {
        // 2026-12-27 校准：目标 RMS 0.10、抬升封顶 1.6 倍（+4.1dB），
        // 只拉齐不整体抬高（原 0.12/2.5 倍比别家响）
        assertEquals(1.6f, LoudnessMath.targetGain(0.03f, 0.2f), 0.001f)
        assertEquals(1.25f, LoudnessMath.targetGain(0.08f, 0.5f), 0.001f)
        // 声音偏大（RMS 0.24）：压到 0.42 倍
        assertEquals(0.10f / 0.24f, LoudnessMath.targetGain(0.24f, 0.8f), 0.001f)
        // 刚好目标响度：增益 1
        assertEquals(1f, LoudnessMath.targetGain(0.10f, 0.5f), 0.001f)
        // 峰值限幅：RMS 小但峰值已 0.9，放大后峰值不超 -1dBFS 天花板
        val limited = LoudnessMath.targetGain(0.04f, 0.9f)
        assertTrue(0.9f * limited <= 0.891f)
        // 静音不调增益（NaN 表示保持）
        assertTrue(LoudnessMath.targetGain(0.001f, 0.01f).isNaN())
        assertEquals(1.3f, LoudnessMath.smooth(1.3f, Float.NaN), 0.001f)
        // 平滑：变大慢、变小快，不抽吸
        assertTrue(LoudnessMath.smooth(1f, 2f) < 1.1f)
        assertTrue(LoudnessMath.smooth(2f, 1f) < 1.8f)
        // 2026-12-28 杂音修复：23ms 块的时间常数 alpha 很小，
        // 增益单步变化 ≤0.01（原固定 alpha 单步最高跳 0.14 抽吸咔哒）
        val blockSec = 1024f / 44100f
        assertTrue(LoudnessMath.alphaFor(blockSec, LoudnessMath.GAIN_TAU_DOWN_SEC) < 0.03f)
        assertTrue(LoudnessMath.alphaFor(blockSec, LoudnessMath.GAIN_TAU_UP_SEC) < 0.02f)
        assertEquals(1f, LoudnessMath.alphaFor(0f, 1f), 0.001f)
    }

    @Test fun loudnessNoZipperWiring() {
        val enhance = src("player/AudioEnhance.kt")
        val fx = src("player/AudioFx.kt")
        // 长窗估计 + 逐帧增益斜坡 + 软限幅 + 四舍五入，flush 不清增益
        assertTrue(enhance.contains("meanSquareEstimate"))
        assertTrue(enhance.contains("prevGain + (gain - prevGain)"))
        assertTrue(enhance.contains("AudioFxMath.softLimit(sample * g)"))
        assertTrue(enhance.contains("roundToInt()"))
        assertTrue(enhance.contains("override fun onFlush() = Unit"))
        assertFalse(enhance.contains("(sample * gain).toInt()"))
        assertTrue(fx.contains("roundToInt()"))
        assertFalse(fx.contains("(scratch[n++] * 32768f).toInt()"))
    }

    @Test fun wiringIsReal() {
        val vm = src("ui/AppViewModel.kt")
        val service = src("player/PlaybackService.kt")
        val settings = src("data/SettingsStore.kt")
        val player = src("ui/PlayerScreen.kt")
        val profile = src("ui/ProfileScreen.kt")
        // 集数定时：入口、连播拦截、最后 1 集不跳片尾、分钟互斥
        assertTrue(vm.contains("fun setSleepEpisodes"))
        assertTrue(vm.contains("SleepEpisodes"))
        assertTrue(vm.contains("player.sleepEpisodes != 1"))
        assertTrue(player.contains("播完本集"))
        assertTrue(player.contains("剩\${vm.player.sleepEpisodes}集"))
        // 跳静音/均衡：设置落盘、服务实时生效、音频链真插处理器
        assertTrue(settings.contains("skip_silence"))
        assertTrue(settings.contains("volume_balance"))
        assertTrue(service.contains("player.skipSilenceEnabled = settings.skipSilence"))
        assertTrue(service.contains("loudnessProcessor.enabled = settings.volumeBalance"))
        assertTrue(service.contains("SilenceSkippingAudioProcessor("))
        assertTrue(service.contains("SilenceSkipTuning.MIN_SILENCE_US"))
        assertTrue(service.contains("EnhanceRenderersFactory"))
        assertTrue(profile.contains("跳过静音"))
        assertTrue(profile.contains("音量均衡"))
        // 默认关，不擅自改变听感
        assertTrue(settings.contains("val skipSilence: Boolean = false"))
        assertTrue(settings.contains("val volumeBalance: Boolean = false"))
        assertFalse(service.contains("skipSilenceEnabled = true"))
    }
}
