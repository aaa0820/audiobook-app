package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.AudioFxEngine
import io.github.aaa0820.audiobook.player.AudioFxMath
import io.github.aaa0820.audiobook.player.AudioFxPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/** 音效（2026-12-26 用户点名）：预设/强度/DSP 模拟信号/接线 */
class AudioFxTest {
    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun presetsAreDistinctAndOriginalIsFlat() {
        assertTrue(AudioFxPresets.ALL.size in 12..20)
        assertEquals("original", AudioFxPresets.ALL[0].id)
        assertTrue(AudioFxPresets.ALL[0].params.isFlat)
        // 每档参数真实不同（签名不重复）
        val sigs = AudioFxPresets.ALL.map { p ->
            val q = p.params
            (q.eqDb.joinToString(",") + "|${q.bassDb}|${q.surroundWidth}|${q.surroundCross}" +
                "|${q.reverbWet}|${q.gateThreshold}|${q.compThreshold}|${q.makeupDb}")
        }
        assertEquals(sigs.size, sigs.toSet().size)
        // 用户点名的档都在
        val names = AudioFxPresets.ALL.map { it.name }
        listOf("原声", "人声增强", "助眠", "剧院混响", "环绕立体声", "超重低音", "清亮高音", "夜间柔和")
            .forEach { assertTrue(it, it in names) }
        // 未知 id 回退原声，不误开
        assertEquals("original", AudioFxPresets.byId("nope").id)
    }

    @Test fun strengthScaling() {
        val voice = AudioFxPresets.byId("voice").params
        assertTrue(voice.scaled(0f).isFlat)
        assertEquals(voice.eqDb[6], voice.scaled(1f).eqDb[6], 0.001f)
        assertEquals(voice.eqDb[6] * 0.8f, voice.scaled(0.8f).eqDb[6], 0.001f)
        val theater = AudioFxPresets.byId("theater").params.scaled(0.5f)
        assertEquals(0.11f, theater.reverbWet, 0.001f)
        assertEquals(1.125f, theater.surroundWidth, 0.001f)
        // 超范围钳制
        assertTrue(voice.scaled(-1f).isFlat)
        assertEquals(voice.eqDb[6], voice.scaled(2f).eqDb[6], 0.001f)
    }

    private fun sineRms(freq: Double, sr: Int, frames: Int, amp: Float = 0.3f): FloatArray =
        FloatArray(frames) { (amp * sin(2 * PI * freq * it / sr)).toFloat() }

    private fun rms(a: FloatArray, from: Int = 0): Float {
        var s = 0.0
        for (i in from until a.size) s += a[i] * a[i]
        return sqrt(s / (a.size - from)).toFloat()
    }

    @Test fun dspBoostsAndLimits() {
        val sr = 44100
        // 人声档：2kHz 正弦应明显变大（EQ +4dB + 补增益）
        val input = sineRms(2000.0, sr, sr)
        val out = input.copyOf()
        val engine = AudioFxEngine(sr, 1)
        engine.setTarget(AudioFxPresets.byId("voice").params)
        engine.processBlock(out, sr)
        assertTrue("人声档 2k 应放大", rms(out, sr / 2) > rms(input, sr / 2) * 1.3f)
        // 超重低音：60Hz 放大且不削波（软限幅 ≤0.98）
        val low = sineRms(60.0, sr, sr, amp = 0.7f)
        val lowOut = low.copyOf()
        val bass = AudioFxEngine(sr, 1)
        bass.setTarget(AudioFxPresets.byId("bass").params)
        bass.processBlock(lowOut, sr)
        assertTrue(lowOut.all { abs(it) <= 0.981f })
        assertTrue(rms(lowOut, sr / 2) > rms(low, sr / 2))
        // 原声：逐采样不变
        val dry = sineRms(440.0, sr, 4096)
        val dryOut = dry.copyOf()
        val flat = AudioFxEngine(sr, 1)
        flat.setTarget(AudioFxPresets.byId("original").params)
        assertFalse(flat.active)
        flat.processBlock(dryOut, 4096)
        assertTrue(dry.contentEquals(dryOut))
    }

    @Test fun dspStereoReverbAndGate() {
        val sr = 44100
        // 双声道剧院混响：输入停后仍有尾巴（混响真生效），且不爆音
        val frames = sr
        val buf = FloatArray(frames * 2)
        for (f in 0 until sr / 4) {
            val v = (0.4 * sin(2 * PI * 440.0 * f / sr)).toFloat()
            buf[f * 2] = v
            buf[f * 2 + 1] = v
        }
        val engine = AudioFxEngine(sr, 2)
        engine.setTarget(AudioFxPresets.byId("theater").params)
        engine.processBlock(buf, frames)
        var tail = 0f
        for (f in sr / 2 until frames) tail = maxOf(tail, abs(buf[f * 2]))
        assertTrue("混响尾巴应存在", tail > 0.001f)
        assertTrue(buf.all { abs(it) <= 0.891f })
        // 底噪压制：小信号被压、大信号基本直通
        assertTrue(AudioFxMath.gateGain(0.001f, 0.018f, 14f) < 0.3f)
        assertEquals(1f, AudioFxMath.gateGain(0.1f, 0.018f, 14f), 0.001f)
        // 压缩：大信号增益 <1
        assertTrue(AudioFxMath.compGain(0.8f, 0.16f, 3.5f) < 0.6f)
        assertEquals(1f, AudioFxMath.compGain(0.1f, 0.16f, 3.5f), 0.001f)
        // 软限幅上界
        assertTrue(AudioFxMath.softLimit(5f) <= 0.89f)
        assertEquals(0.5f, AudioFxMath.softLimit(0.5f), 0.001f)
    }

    /** 响度补偿（2026-12-27「我们的声音比别人的高」）：切档不变响 */
    @Test fun loudnessTrimCompensatesPresetLift() {
        // 原声零补偿；抬升档补偿为负且量级合理
        assertEquals(0f, AudioFxPresets.byId("original").params.loudnessTrimDb, 0.001f)
        val voice = AudioFxPresets.byId("voice").params.loudnessTrimDb
        assertTrue(voice in -3f..-1.5f)
        // 全部档位补偿恒 ≤0，不反向抬高
        assertTrue(AudioFxPresets.ALL.all { it.params.loudnessTrimDb <= 0f })
        // 强度 80% 时补偿同步缩放
        val scaled = AudioFxPresets.byId("voice").params.scaled(0.8f).loudnessTrimDb
        assertEquals(voice * 0.8f, scaled, 0.05f)
        // 接线：补偿进动态增益链
        assertTrue(src("player/AudioFx.kt").contains("p.makeupDb + p.loudnessTrimDb"))
    }

    @Test fun wiringIsReal() {
        val settings = src("data/SettingsStore.kt")
        val backup = src("data/Backup.kt")
        val service = src("player/PlaybackService.kt")
        val player = src("ui/PlayerScreen.kt")
        val profile = src("ui/ProfileScreen.kt")
        // 持久化 + 默认原声/80
        assertTrue(settings.contains("audio_fx_preset"))
        assertTrue(settings.contains("audio_fx_strength"))
        assertTrue(settings.contains("val audioFxPreset: String = \"original\""))
        assertTrue(settings.contains("val audioFxStrength: Int = 80"))
        // 备份往返
        assertTrue(backup.contains("put(\"audioFxPreset\", s.audioFxPreset)"))
        assertTrue(backup.contains("put(\"audioFxStrength\", s.audioFxStrength)"))
        // 服务实时生效 + 链顺序 均衡->音效
        assertTrue(service.contains("audioFxProcessor.presetId = settings.audioFxPreset"))
        assertTrue(service.contains("audioFxProcessor.strengthPercent = settings.audioFxStrength"))
        assertTrue(service.contains("arrayOf(loudnessProcessor, audioFxProcessor)"))
        // 两套播放页入口 + 弹层 + 设置入口
        assertTrue(player.contains("Panel.AudioFx"))
        assertTrue(player.contains("SimpleFxIcon"))
        assertTrue(player.contains("AudioFxPresets.ALL.forEach"))
        assertTrue(profile.contains("AudioFxPresets.ALL.forEach"))
        assertTrue(profile.contains("音效强度"))
    }
}
