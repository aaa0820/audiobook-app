package io.github.aaa0820.audiobook.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * 定时按集数停止的纯逻辑：remaining 为还允许播完的集数（含当前集）。
 * 播完一集时调用：返回 (新的 remaining, 是否停下不再连播)。
 * remaining<=0 表示没设定时，正常连播。
 */
object SleepEpisodes {
    fun onEpisodeFinished(remaining: Int): Pair<Int, Boolean> = when {
        remaining <= 0 -> 0 to false
        remaining == 1 -> 0 to true
        else -> (remaining - 1) to false
    }
}

/** 音量均衡的纯增益数学（可单测）：把语音 RMS 拉向目标响度，峰值限幅防削波。 */
object LoudnessMath {
    /**
     * 目标 RMS 0.10（-20 dBFS 活跃语音段，约 -18 LUFS 上下）：
     * 原 0.12（-18.4 dBFS）把每本书都顶到同一高响度，用户反馈
     * 「手机音量同一设置，我们的声音比别人的高」（2026-12-27）。
     * 均衡只拉齐源间差异、不整体抬高：目标降 1.6dB，
     * 抬升上限 +8dB→+4.1dB（安静源不再硬抬），
     * 压低上限 -6dB→-8dB（响源拉得下来）。
     */
    const val TARGET_RMS = 0.10f
    const val MIN_GAIN = 0.4f
    const val MAX_GAIN = 1.6f
    /** 峰值天花板 -1dBFS：原 0.95 贴满刻度，听感更冲且易削波 */
    const val PEAK_CEIL = 0.89f
    /** 低于此 RMS 视为静音/停顿，不调整增益免得把底噪放大 */
    const val SILENCE_RMS = 0.003f

    fun targetGain(rms: Float, peak: Float): Float {
        if (rms < SILENCE_RMS) return Float.NaN // 静音：保持当前增益
        var gain = (TARGET_RMS / rms).coerceIn(MIN_GAIN, MAX_GAIN)
        // 峰值限幅：放大后峰值不超过 0.95，防爆音削波
        if (peak > 0f && peak * gain > PEAK_CEIL) gain = PEAK_CEIL / peak
        // 峰值限幅优先于 MIN_GAIN：峰值已贴顶的响源允许压到 MIN 以下，
        // 不许 coerce 回来把峰值顶过天花板削波
        return gain.coerceAtMost(MAX_GAIN)
    }

    /** 平滑过渡：变小快（防突然爆音）、变大慢（防音量忽大忽小抽吸） */
    fun smooth(current: Float, target: Float): Float {
        if (target.isNaN()) return current
        val alpha = if (target < current) 0.25f else 0.05f
        return current + (target - current) * alpha
    }
}

/**
 * 音量均衡处理器：插在 Media3 音频链最前面（跳静音/倍速之前），
 * 实时测每块 PCM 的 RMS/峰值，平滑调整增益，不同源音量差自动拉平。
 * 只处理 16bit PCM（有声书解码输出即此格式）；其它格式不激活、原样透传。
 * 开关走 volatile 标志，设置里切换立即生效，不用重建播放器。
 */
@androidx.media3.common.util.UnstableApi
class LoudnessAudioProcessor : BaseAudioProcessor() {
    @Volatile
    var enabled: Boolean = false

    private var gain: Float = 1f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        if (!enabled) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        // 先测 RMS/峰值（不移动 position，用绝对读）
        val start = inputBuffer.position()
        var sumSquares = 0.0
        var peak = 0f
        var i = start
        var samples = 0
        while (i + 1 < start + remaining) {
            val sample = inputBuffer.getShort(i) / 32768f
            sumSquares += (sample * sample).toDouble()
            val abs = if (sample < 0) -sample else sample
            if (abs > peak) peak = abs
            i += 2
            samples++
        }
        if (samples > 0) {
            val rms = sqrt(sumSquares / samples).toFloat()
            gain = LoudnessMath.smooth(gain, LoudnessMath.targetGain(rms, peak))
        }
        // 按当前增益逐采样放大并限幅写出；奇数字节尾原样拷贝不丢数据
        var j = start
        while (j + 1 < start + remaining) {
            val sample = inputBuffer.getShort(j)
            val scaled = (sample * gain).toInt().coerceIn(-32768, 32767)
            output.putShort(scaled.toShort())
            j += 2
        }
        if (j < start + remaining) output.put(inputBuffer.get(j))
        inputBuffer.position(start + remaining)
        output.flip()
    }

    override fun onFlush() {
        gain = 1f
    }

    override fun onReset() {
        gain = 1f
    }
}
