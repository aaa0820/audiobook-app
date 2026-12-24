package io.github.aaa0820.audiobook.player

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 自动识别跳片头/片尾（纯算法，无 Android 依赖，可单测）。
 *
 * 原理：同一本书相邻几集的片头/片尾通常是同一段音频（同一录音、同一编码参数），
 * 正文则每集不同。取相邻 2~3 集开头各前 [WINDOW_SEC] 秒、结尾各后 [WINDOW_SEC] 秒，
 * 切成 100ms 帧做指纹（能量/过零率/低频占比/高频占比），逐帧比对找共同段：
 * 共同前缀的结束点 = 片头时长，共同后缀的开始点 = 片尾起点。
 * 边界附近再用静音帧（片头结束常有停顿）吸附修正。
 *
 * 置信度不够（共同段太短、相似度低、只有 1 集样本）时返回 null，
 * 调用方回退手动秒数，绝不乱跳。每集片头不同（逐集报幕）的书识别不到，属预期限制。
 */

/** 一帧指纹：features 各维已归一到 0..1，energyDb 为帧能量（dBFS，静音约 -60 以下） */
class AudioFrame(val features: FloatArray, val energyDb: Float)

data class SegmentResult(
    /** 共同段时长（秒）：片头时长或片尾时长 */
    val durationSec: Int,
    /** 0..1，低于 [CommonSegmentFinder.MIN_CONFIDENCE] 不应自动跳 */
    val confidence: Float,
)

data class SkipDetection(
    val introSec: Int?,
    val outroSec: Int?,
    val confidence: Float,
    val episodesUsed: Int,
    /** 识别所依据的起始集序号（缓存失效判断用） */
    val sourceChapterIndex: Int = 0,
) {
    val usable: Boolean
        get() = confidence >= CommonSegmentFinder.MIN_CONFIDENCE &&
            (introSec != null || outroSec != null)
}

object Fingerprint {
    const val FRAME_MS = 100
    const val WINDOW_SEC = 180

    /**
     * 单声道 PCM（-1..1）切帧提指纹。特征：
     * [0] 能量（dB 归一） [1] 过零率（音高/噪声粗分）
     * [2] 低频能量占比（一阶低通） [3] 高频能量占比（一阶差分）
     * 同一段音频重新编码后这四维仍接近；不同语音段的能量包络与频谱占比则明显不同。
     */
    fun fromPcm(samples: FloatArray, sampleRate: Int): List<AudioFrame> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val frameSize = max(1, sampleRate * FRAME_MS / 1000)
        val frames = ArrayList<AudioFrame>(samples.size / frameSize + 1)
        // 一阶低通系数，截止约 400Hz：alpha = 1 - exp(-2π fc / sr)
        val alpha = (1.0 - kotlin.math.exp(-2.0 * Math.PI * 400.0 / sampleRate)).toFloat()
        var lp = 0f
        var i = 0
        while (i < samples.size) {
            val end = min(samples.size, i + frameSize)
            var sumSq = 0.0
            var lpSq = 0.0
            var hpSq = 0.0
            var crossings = 0
            var prev = samples[i]
            for (j in i until end) {
                val x = samples[j]
                lp += alpha * (x - lp)
                val hp = x - lp
                sumSq += x.toDouble() * x
                lpSq += lp.toDouble() * lp
                hpSq += hp.toDouble() * hp
                if ((x >= 0f) != (prev >= 0f)) crossings++
                prev = x
            }
            val n = (end - i).toDouble()
            val rms = sqrt(sumSq / n)
            val energyDb = (20.0 * ln(max(rms, 1e-6)) / ln(10.0)).toFloat()
            val total = sumSq + 1e-12
            frames.add(
                AudioFrame(
                    floatArrayOf(
                        ((energyDb + 60f) / 60f).coerceIn(0f, 1f),
                        (crossings / n * 4.0).toFloat().coerceIn(0f, 1f),
                        (lpSq / total).toFloat().coerceIn(0f, 1f),
                        (hpSq / total).toFloat().coerceIn(0f, 1f),
                    ),
                    energyDb,
                ),
            )
            i = end
        }
        return frames
    }

    /** 两帧相似度 0..1；双静音视为相同（片头前的静音本就共同） */
    fun similarity(a: AudioFrame, b: AudioFrame): Float {
        if (a.energyDb < -48f && b.energyDb < -48f) return 1f
        var sum = 0.0
        for (k in a.features.indices) {
            val d = (a.features[k] - b.features[k]).toDouble()
            sum += d * d
        }
        return (1.0 - sqrt(sum / a.features.size)).toFloat().coerceIn(0f, 1f)
    }
}

object CommonSegmentFinder {
    const val MIN_CONFIDENCE = 0.80f
    private const val SIM_THRESHOLD = 0.93f
    private const val MIN_SEGMENT_SEC = 3
    private const val MAX_SEGMENT_SEC = Fingerprint.WINDOW_SEC - 5
    /** 连续多少帧不相似才判定共同段结束（0.5 秒，容忍偶发噪声帧） */
    private const val BAD_RUN = 5
    /** 对齐搜索范围（帧）：结尾抽取 seek 误差/编码延迟的容忍 */
    private const val ALIGN_FRAMES = 10

    /** heads：每集开头窗口的帧序列（从 0 秒起）。返回片头共同段。 */
    fun findIntro(heads: List<List<AudioFrame>>): SegmentResult? = findCommon(heads)

    /** tails：每集结尾窗口的帧序列（到集尾止）。反转后同理找共同后缀。 */
    fun findOutro(tails: List<List<AudioFrame>>): SegmentResult? =
        findCommon(tails.map { it.asReversed() })

    private fun findCommon(episodes: List<List<AudioFrame>>): SegmentResult? {
        val eps = episodes.filter { it.size > MIN_SEGMENT_SEC * 10 }
        if (eps.size < 2) return null
        val base = eps[0]
        // 其余各集相对第一集做 ±1 秒对齐（取前 30 秒平均相似度最高者）
        val shifts = eps.drop(1).map { alignShift(base, it) }
        val maxFrames = min(
            base.size,
            eps.drop(1).mapIndexed { i, ep -> ep.size - abs(shifts[i]) }.min(),
        )
        if (maxFrames <= MIN_SEGMENT_SEC * 10) return null

        var badRun = 0
        var boundary = maxFrames // 共同段结束帧（不含）
        var simSum = 0.0
        var simCount = 0
        for (i in 0 until maxFrames) {
            val sim = meanSimilarity(base, eps, shifts, i)
            if (sim >= SIM_THRESHOLD) {
                badRun = 0
                simSum += sim
                simCount++
            } else {
                badRun++
                if (badRun >= BAD_RUN) {
                    boundary = i - BAD_RUN + 1
                    break
                }
            }
        }
        if (simCount == 0) return null
        boundary = snapToSilence(base, eps, shifts, boundary)
        val durationSec = (boundary * Fingerprint.FRAME_MS / 1000.0).toInt()
        if (durationSec < MIN_SEGMENT_SEC || durationSec > MAX_SEGMENT_SEC) return null
        val meanSim = (simSum / simCount).toFloat()
        // 2 集样本置信打折：两集偶然同开头（如同一句报幕+正文衔接）风险更高
        val episodeFactor = if (eps.size >= 3) 1f else 0.88f
        val confidence = meanSim * episodeFactor
        if (confidence < MIN_CONFIDENCE) return null
        return SegmentResult(durationSec, confidence)
    }

    private fun meanSimilarity(
        base: List<AudioFrame>,
        eps: List<List<AudioFrame>>,
        shifts: List<Int>,
        i: Int,
    ): Float {
        var sum = 0f
        for (e in 1 until eps.size) {
            val j = i + shifts[e - 1]
            sum += if (j in eps[e].indices) {
                Fingerprint.similarity(base[i], eps[e][j])
            } else {
                0f
            }
        }
        return sum / (eps.size - 1)
    }

    private fun alignShift(base: List<AudioFrame>, other: List<AudioFrame>): Int {
        val probe = min(300, min(base.size, other.size) - ALIGN_FRAMES)
        if (probe <= 0) return 0
        var bestShift = 0
        var bestScore = -1f
        for (shift in -ALIGN_FRAMES..ALIGN_FRAMES) {
            var sum = 0f
            for (i in 0 until probe) {
                val j = i + shift
                if (j in other.indices) sum += Fingerprint.similarity(base[i], other[j])
            }
            val score = sum / probe
            if (score > bestScore) {
                bestScore = score
                bestShift = shift
            }
        }
        return bestShift
    }

    /** 边界 ±1 秒内若有各集共同静音帧，吸附到静音中心（片头结束常有停顿） */
    private fun snapToSilence(
        base: List<AudioFrame>,
        eps: List<List<AudioFrame>>,
        shifts: List<Int>,
        boundary: Int,
    ): Int {
        var best = boundary
        var bestEnergy = Float.MAX_VALUE
        for (i in max(0, boundary - 10)..min(base.size - 1, boundary + 10)) {
            var energy = base[i].energyDb
            for (e in 1 until eps.size) {
                val j = i + shifts[e - 1]
                if (j in eps[e].indices) energy = max(energy, eps[e][j].energyDb)
            }
            if (energy < -40f && energy < bestEnergy) {
                bestEnergy = energy
                best = i
            }
        }
        return best
    }
}
