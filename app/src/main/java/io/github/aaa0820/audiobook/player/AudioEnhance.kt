package io.github.aaa0820.audiobook.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.exp
import kotlin.math.roundToInt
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

    /**
     * 按块时长的时间常数平滑（2026-12-28 杂音排查）：
     * 原来每块固定 alpha（降 0.25/升 0.05）且目标由单块 RMS/峰值算，
     * 语音块间峰值乱跳，增益 std 0.17、单步最高跳 0.14（23ms 块），
     * 听感是音量抽吸+块边界咔哒。改长窗估计（见处理器）+
     * 时间常数平滑：降 tau 0.8s、升 tau 1.5s，单步 ≤0.01。
     */
    fun alphaFor(blockSec: Float, tauSec: Float): Float =
        if (blockSec <= 0f || tauSec <= 0f) 1f else 1f - exp(-blockSec / tauSec)

    const val GAIN_TAU_DOWN_SEC = 0.8f
    const val GAIN_TAU_UP_SEC = 1.5f
    /** 响度估计窗：均方 EMA 时间常数，估整段节目响度而非单块 */
    const val ESTIMATE_TAU_SEC = 3f
    /** 峰值估计衰减时间常数（快攻慢放） */
    const val PEAK_DECAY_TAU_SEC = 2f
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
    private var sampleRate: Int = 44100
    private var channels: Int = 2
    /** 长窗均方估计（-1=未建立）；目标增益由它算，不随单块峰值乱跳 */
    private var meanSquareEstimate: Double = -1.0
    private var peakEstimate: Float = 0f
    private var wasEnabled: Boolean = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
            channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val output = replaceOutputBuffer(remaining)
        if (!enabled) {
            wasEnabled = false
            output.put(inputBuffer)
            output.flip()
            return
        }
        if (!wasEnabled) {
            // 刚打开均衡：从 1 倍增益斜坡爬升，不一步跳到旧增益爆音
            wasEnabled = true
            gain = 1f
            meanSquareEstimate = -1.0
            peakEstimate = 0f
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
        val prevGain = gain
        if (samples > 0) {
            val frames = (samples / channels).coerceAtLeast(1)
            val blockSec = frames.toFloat() / sampleRate
            val rms = sqrt(sumSquares / samples).toFloat()
            if (rms >= LoudnessMath.SILENCE_RMS) {
                val ms = sumSquares / samples
                meanSquareEstimate = if (meanSquareEstimate < 0) {
                    ms
                } else {
                    val a = LoudnessMath.alphaFor(blockSec, LoudnessMath.ESTIMATE_TAU_SEC)
                    meanSquareEstimate + (ms - meanSquareEstimate) * a
                }
                val decay = exp(-blockSec / LoudnessMath.PEAK_DECAY_TAU_SEC)
                peakEstimate = maxOf(peak, peakEstimate * decay)
                val estRms = sqrt(meanSquareEstimate).toFloat()
                val target = LoudnessMath.targetGain(estRms, peakEstimate)
                if (!target.isNaN()) {
                    val tau = if (target < gain) {
                        LoudnessMath.GAIN_TAU_DOWN_SEC
                    } else {
                        LoudnessMath.GAIN_TAU_UP_SEC
                    }
                    gain += (target - gain) * LoudnessMath.alphaFor(blockSec, tau)
                }
            }
        }
        // 增益在块内逐帧线性斜坡（原块常量增益在边界阶跃出咔哒声）；
        // 软限幅兜住慢增益下的瞬态峰值，永不硬削波；
        // 四舍五入量化（原截断在低电平有死区失真，误差 RMS 0.58→0.30 LSB）
        val totalFrames = (samples / channels).coerceAtLeast(1)
        var j = start
        var frameIndex = 0
        while (j + 1 < start + remaining) {
            val t = if (totalFrames > 1) frameIndex.toFloat() / (totalFrames - 1) else 1f
            val g = prevGain + (gain - prevGain) * t
            for (c in 0 until channels) {
                if (j + 1 >= start + remaining) break
                val sample = inputBuffer.getShort(j) / 32768f
                val limited = AudioFxMath.softLimit(sample * g)
                val scaled = (limited * 32768f).roundToInt().coerceIn(-32768, 32767)
                output.putShort(scaled.toShort())
                j += 2
            }
            frameIndex++
        }
        if (j < start + remaining) output.put(inputBuffer.get(j))
        inputBuffer.position(start + remaining)
        output.flip()
    }

    // flush（seek/切集）不清增益与估计：原来清回 1 倍再爬升，
    // 每次 seek 音量先掉后涨还带咔哒；同书节目响度没变，保留更稳。
    override fun onFlush() = Unit

    override fun onReset() = Unit
}
