package io.github.aaa0820.audiobook.player

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 自动识别跳片头/片尾（纯算法，无 Android 依赖，可单测）。
 *
 * 原理：同一本书相邻几集的片头/片尾通常是同一段音频（同一录音、同一编码参数），
 * 正文则每集不同。取相邻 2~3 集开头各前 [Fingerprint.WINDOW_SEC] 秒、
 * 结尾各后 [Fingerprint.WINDOW_SEC] 秒，切成 100ms 帧做频谱指纹，逐帧比对找
 * 持续共同段：共同段结束点 = 片头时长，共同后缀开始点 = 片尾起点。
 *
 * 2026-12-27 智能化升级（用户：听完第一集自动识别锁定、第二集前跳）：
 * - 指纹从 4 维粗特征升为 8 个对数频带形状 + 能量 + 过零率：同段音频换增益/
 *   重编码形状不变，不同语音段频谱形状明显不同，区分度高得多；
 * - 共同段不必从第 0 秒开始：前情提要每集不同、其后才是固定主题曲/报幕时，
 *   也能找到共同段并跳到其结束；段内允许 ≤2 秒的逐集报幕插入（间隙桥接），
 *   要求其后有 ≥2 秒强共同段才续上，防正文偶然相似误延；
 * - 置信度 = 段内平均相似度 × 覆盖率 × 集数因子 × 起点因子，
 *   不够（共同段太短/相似度低/整窗全共同/静音冒充）返回 null 回退手动，绝不乱跳。
 */

/** 一帧指纹：features 各维已归一到 0..1，energyDb 为帧能量（dBFS，静音约 -60 以下） */
class AudioFrame(val features: FloatArray, val energyDb: Float)

data class SegmentResult(
    /** 跳过秒数：片头共同段结束点，或片尾共同段时长 */
    val durationSec: Int,
    /** 0..1，低于 [CommonSegmentFinder.MIN_CONFIDENCE] 不应自动跳 */
    val confidence: Float,
    /** 共同段起点（秒，片头为距集首、片尾为距集尾），诊断/状态显示用 */
)

data class SkipDetection(
    val introSec: Int?,
    val outroSec: Int?,
    /** 总体置信（展示/落盘兼容）：有分段置信时为两者较大者 */
    val confidence: Float,
    val episodesUsed: Int,
    /** 识别所依据的起始集序号（缓存失效判断用） */
    val sourceChapterIndex: Int = 0,
    /** 用户对本书锁定值的 −1/+1 微调（2026-12-27）：非空时按用户值跳，
     *  后台复验只更新识别值、不覆盖微调值 */
    val userIntroSec: Int? = null,
    val userOutroSec: Int? = null,
    /**
     * 片头/片尾各自置信：原先 confidence=min(intro,outro) 一份共用，
     * 片尾弱识别会连带把可信片头判不可用（反之亦然）。空=旧缓存
     * 只有总体置信，两段回退用 [confidence]。
     */
    val introConfidence: Float? = null,
    val outroConfidence: Float? = null,
) {
    val introUsable: Boolean
        get() = introSec != null &&
            (introConfidence ?: confidence) >= CommonSegmentFinder.MIN_CONFIDENCE
    val outroUsable: Boolean
        get() = outroSec != null &&
            (outroConfidence ?: confidence) >= CommonSegmentFinder.MIN_CONFIDENCE
    val usable: Boolean get() = introUsable || outroUsable

    /** 落盘用保守置信：旧缓存格式只有一列，存两段较小者不虚报 */
    val persistConfidence: Float
        get() = listOfNotNull(introConfidence, outroConfidence)
            .minOrNull() ?: confidence
}

/** 跳头尾秒数上限：手动 chips 与 −1/+1 微调共用同一钳制 */
const val MAX_SKIP_SEC = 180

/** −1/+1 微调后的秒数，钳在 0..[MAX_SKIP_SEC]（纯函数，可单测） */
fun adjustedSkipSec(currentSec: Int, delta: Int): Int =
    (currentSec + delta).coerceIn(0, MAX_SKIP_SEC)

/**
 * 片头落点安全化（2026-12-27 用户「跳完片头自动停止了」）：
 * 章节时长已知且片头落点已进入片尾区/越过集尾（短集、试听集、
 * 识别秒数大于本集时长）时不跳——落点在集尾会让播放器直接
 * STATE_ENDED 连播级联到最后一集停下，或刚跳完就被片尾判定
 * 当成到片尾推进。宁可不跳，也不能跳完就停。时长未知（0）
 * 无法判断，保持原落点，靠片尾判定守卫兜底。
 */
fun safeIntroStartSec(introSec: Int, durationSec: Int, outroSec: Int): Int {
    if (introSec <= 0) return 0
    if (durationSec <= 0) return introSec
    val outroPoint = durationSec - outroSec.coerceAtLeast(0)
    return if (introSec >= outroPoint - INTRO_OUTRO_MARGIN_SEC) 0 else introSec
}

/** 片头落点与片尾起点之间至少留的正文秒数，不够就不跳片头 */
const val INTRO_OUTRO_MARGIN_SEC = 5

/**
 * 片尾判定守卫（纯函数，可单测）：必须真在出声（isPlaying）、
 * 片尾起点在片头落点之后（头尾不重叠）、位置已到片尾起点且
 * 未越过集尾。刚跳完片头时位置是乐观值、时长可能是源元数据，
 * 任一条件不满足都不推进——防跳完片头立刻被误判到片尾停下。
 */
fun outroTriggerReady(
    positionSec: Float,
    durationSec: Float,
    introSec: Int,
    outroSec: Int,
    isPlaying: Boolean,
): Boolean {
    if (!isPlaying || outroSec <= 0 || durationSec <= outroSec) return false
    val outroPoint = durationSec - outroSec
    if (outroPoint <= introSec + INTRO_OUTRO_MARGIN_SEC) return false
    return positionSec >= outroPoint && positionSec < durationSec
}

/**
 * 跳片头守卫判定（纯函数，可单测，2026-12-28「跳完了，片头也不播放」：
 * 第360集落点00:23暂停）：延迟 seek 落点后 playWhenReady 被外部打停
 * （音频焦点/耳机/系统面），旧逻辑只把 UI 同步成暂停、无人恢复，
 * 跳完就停在落点。守卫窗内（[INTRO_GUARD_WINDOW_MS]）非用户暂停
 * 自动 resume，封顶 [INTRO_GUARD_MAX_RESUMES] 次防与来电等持续打断
 * 死磕；真出声且位置到落点即守卫完成。用户点暂停/手动 seek/
 * 定时/拔耳机走 cancelPendingIntroSeek 清守卫，不会被顶起来。
 */
const val INTRO_GUARD_WINDOW_MS = 90_000L
const val INTRO_GUARD_MAX_RESUMES = 20

/** 守卫剩余秒数：未武装(until=0)或已过期一律0，禁止0-now算出负数误导诊断 */
fun introGuardRemainingSec(untilMs: Long, nowMs: Long): Long =
    if (untilMs <= nowMs) 0L else (untilMs - nowMs) / 1000L

/** 守卫完成：真出声且位置已到落点附近 */
fun introGuardDone(isPlaying: Boolean, positionSec: Float, targetSec: Int): Boolean =
    isPlaying && positionSec >= targetSec + 5f

/**
 * 位置已越过落点+5秒：守卫使命已完成。服务侧收到暂停事件时先查它——
 * isPlaying 变化事件只在落点附近触发一次，位置越过 +5 秒不会再发事件，
 * 若只靠那个事件解除守卫，90 秒窗内用户在通知栏暂停会被误判成
 * 「落点被打停」强制恢复（2026-12-28 审查）。
 */
fun introGuardPastLanding(positionSec: Float, targetSec: Int): Boolean =
    targetSec > 0 && positionSec >= targetSec + 5f

/** 守卫窗内被打停：该自动恢复播放 */
/** 跳片头落点决策：缓冲没到落点不许 seek（2026-12-28 374集日志：
 * introSeek 后无 pwr=false、守卫没被打停，是 seek 进未缓冲区间
 * BUFFERING 停在落点不出声，看着像暂停）。静音继续播等缓冲追上
 * 落点再 seek；位置自然播到落点就直接恢复音量不 seek。 */
enum class IntroSeekDecision { Wait, Seek, Unmute }

fun introSeekDecision(
    positionSec: Float,
    bufferedSec: Float,
    targetSec: Int,
): IntroSeekDecision = when {
    targetSec <= 0 -> IntroSeekDecision.Unmute
    positionSec >= targetSec - 0.5f -> IntroSeekDecision.Unmute
    bufferedSec >= targetSec + 2f -> IntroSeekDecision.Seek
    else -> IntroSeekDecision.Wait
}

fun introGuardShouldResume(
    elapsedMs: Long,
    playWhenReady: Boolean,
    resumeAttempts: Int,
): Boolean = !playWhenReady &&
    elapsedMs in 0 until INTRO_GUARD_WINDOW_MS &&
    resumeAttempts < INTRO_GUARD_MAX_RESUMES

object Fingerprint {
    const val FRAME_MS = 100

    /** 头尾各分析 2 分钟：片头片尾极少超过，窗口越小下载/解码越快、越早锁定 */
    const val WINDOW_SEC = 120

    /** 对数频带边界（Hz），8 带覆盖人声与主题音乐的主要能量区 */
    private val BAND_EDGES = doubleArrayOf(80.0, 160.0, 260.0, 420.0, 680.0, 1100.0, 1800.0, 2800.0, 4000.0)

    /**
     * 单声道 PCM（-1..1）切帧提指纹。特征：
     * [0] 能量（dB 归一） [1] 过零率（音高/噪声粗分）
     * [2..9] 8 频带对数能量形状（FFT 分带求和、减均值，增益不变；
     * 单频点 Goertzel 有谱零点、对噪声极敏感，必须分带积分）
     */
    fun fromPcm(samples: FloatArray, sampleRate: Int): List<AudioFrame> {
        if (samples.isEmpty() || sampleRate <= 0) return emptyList()
        val frameSize = max(1, sampleRate * FRAME_MS / 1000)
        val frames = ArrayList<AudioFrame>(samples.size / frameSize + 1)
        var fftSize = 256
        while (fftSize < frameSize) fftSize = fftSize shl 1
        val re = DoubleArray(fftSize)
        val im = DoubleArray(fftSize)
        var i = 0
        while (i < samples.size) {
            val end = min(samples.size, i + frameSize)
            val n = end - i
            var sumSq = 0.0
            var crossings = 0
            var prev = samples[i]
            re.fill(0.0); im.fill(0.0)
            for (j in i until end) {
                val x = samples[j]
                sumSq += x.toDouble() * x
                if ((x >= 0f) != (prev >= 0f)) crossings++
                prev = x
                // 汉宁窗压频谱泄漏
                val w = 0.5 - 0.5 * cos(2.0 * Math.PI * (j - i) / max(1, n - 1))
                re[j - i] = x * w
            }
            fft(re, im)
            val rms = sqrt(sumSq / max(1, n))
            val energyDb = (20.0 * ln(max(rms, 1e-6)) / ln(10.0)).toFloat()
            val bands = DoubleArray(BAND_EDGES.size - 1)
            for (bin in 1 until fftSize / 2) {
                val freq = bin.toDouble() * sampleRate / fftSize
                if (freq < BAND_EDGES.first() || freq >= BAND_EDGES.last()) continue
                var b = 0
                while (freq >= BAND_EDGES[b + 1]) b++
                bands[b] += re[bin] * re[bin] + im[bin] * im[bin]
            }
            // 对数形状：-50dB 相对地板防空频带被噪声主导，减均值去增益
            val floor = max(bands.max() * 1e-5, 1e-12)
            val logBands = DoubleArray(bands.size) { ln(max(bands[it], floor)) }
            val mean = logBands.average()
            val features = FloatArray(2 + bands.size)
            features[0] = ((energyDb + 60f) / 60f).coerceIn(0f, 1f)
            features[1] = (crossings.toDouble() / max(1, n) * 4.0).toFloat().coerceIn(0f, 1f)
            for (b in logBands.indices) {
                features[2 + b] = (0.5 + (logBands[b] - mean) / 8.0).toFloat().coerceIn(0f, 1f)
            }
            frames.add(AudioFrame(features, energyDb))
            i = end
        }
        return frames
    }

    /** 原地迭代 FFT（长度须为 2 的幂） */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wr = cos(ang)
            val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var cwr = 1.0
                var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nextWr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nextWr
                }
                i += len
            }
            len = len shl 1
        }
    }

    /**
     * 两帧相似度 0..1。频带形状权重最高（同段音频的身份），
     * 能量包络次之（报幕节奏），过零率辅助。双静音视为相同。
     */
    fun similarity(a: AudioFrame, b: AudioFrame): Float {
        if (a.energyDb < -48f && b.energyDb < -48f) return 1f
        val dEnergy = abs(a.features[0] - b.features[0])
        val dZcr = abs(a.features[1] - b.features[1])
        var bandSq = 0.0
        var bandCount = 0
        for (k in 2 until min(a.features.size, b.features.size)) {
            val d = (a.features[k] - b.features[k]).toDouble()
            bandSq += d * d
            bandCount++
        }
        val dBand = if (bandCount > 0) sqrt(bandSq / bandCount) else 0.0
        val distance = 0.25 * dEnergy + 0.10 * dZcr + 0.65 * dBand
        // 真实音频校准（2026-12-27 喜马大奉打更人三集实测）：同一片头
        // 不同集编码/对齐微差使帧距约 0.10（相似度约 0.8），正文帧距约
        // 0.30（相似度约 0.45）；距离 0.55 归零拉开两档
        return (1.0 - distance / 0.55).toFloat().coerceIn(0f, 1f)
    }
}

object CommonSegmentFinder {
    const val MIN_CONFIDENCE = 0.80f

    /** 平滑后相似度达到此值算共同帧 */
    private const val SIM_THRESHOLD = 0.62f

    /** 强共同帧（间隙桥接后要求续上的强度） */
    private const val STRONG_THRESHOLD = 0.68f
    private const val MIN_SEGMENT_SEC = 3
    private const val MAX_SEGMENT_SEC = Fingerprint.WINDOW_SEC - 5

    /** 共同段起点最晚位置（秒）：再晚多半是正文巧合，不跳 */
    private const val MAX_START_SEC = 90

    /** 段内允许的逐集插入间隙（帧，2 秒） */
    private const val GAP_FRAMES = 20

    /** 间隙后必须续上的强共同帧数（2 秒） */
    private const val RESUME_FRAMES = 20

    /** 片头对齐搜索范围（帧）：抽取 seek 误差/编码延迟的容忍 */
    private const val ALIGN_FRAMES = 10

    /**
     * 片尾对齐搜索范围（帧，±6 秒）：真实素材实测各集片尾后拖尾/淡出长度
     * 不一，偏移可达 5.9 秒（盗墓笔记），±1 秒必然错位漏检
     */
    private const val OUTRO_ALIGN_FRAMES = 60

    /** heads：每集开头窗口的帧序列（从 0 秒起）。返回片头共同段。 */
    fun findIntro(heads: List<List<AudioFrame>>): SegmentResult? = findCommon(heads, ALIGN_FRAMES)

    /** tails：每集结尾窗口的帧序列（到集尾止）。反转后同理找共同后缀。 */
    fun findOutro(tails: List<List<AudioFrame>>): SegmentResult? =
        findCommon(tails.map { it.asReversed() }, OUTRO_ALIGN_FRAMES)

    private fun findCommon(episodes: List<List<AudioFrame>>, alignFrames: Int): SegmentResult? {
        val eps = episodes.filter { it.size > MIN_SEGMENT_SEC * 10 }
        if (eps.size < 2) return null
        val base = eps[0]
        // 其余各集相对第一集做 ±1 秒对齐（取前 30 秒平均相似度最高者）
        val shifts = eps.drop(1).map { alignShift(base, it, alignFrames) }
        val maxFrames = min(
            base.size,
            eps.drop(1).mapIndexed { i, ep -> ep.size - abs(shifts[i]) }.min(),
        )
        if (maxFrames <= MIN_SEGMENT_SEC * 10) return null

        // 逐帧相似度 + 1 秒平滑：真实片头帧级相似度抖动大（对齐微差），
        // 秒级均值才稳（大奉实测片头约 0.81、正文约 0.45）
        val raw = FloatArray(maxFrames) { meanSimilarity(base, eps, shifts, it) }
        val sims = FloatArray(maxFrames) { i ->
            var sum = 0f
            var count = 0
            for (k in max(0, i - 5)..min(maxFrames - 1, i + 5)) {
                sum += raw[k]; count++
            }
            sum / count
        }

        // 找持续共同段：从最早的共同帧起，允许 ≤2 秒间隙（逐集报幕插入），
        // 间隙后须有 ≥2 秒强共同才续；段后必须确认掉下去（整窗全共同不跳）
        var i = 0
        while (i < maxFrames) {
            if (sims[i] < SIM_THRESHOLD) {
                i++
                continue
            }
            val start = i
            if (start > MAX_START_SEC * 10) return null
            var lastGood = i
            var j = i
            while (j < maxFrames) {
                if (sims[j] >= SIM_THRESHOLD) {
                    lastGood = j
                    j++
                    continue
                }
                // 间隙：向前看 GAP 内是否恢复强共同并持续 RESUME
                var resume = -1
                var k = j
                while (k < min(maxFrames, j + GAP_FRAMES)) {
                    if (sims[k] >= STRONG_THRESHOLD) {
                        resume = k
                        break
                    }
                    k++
                }
                if (resume < 0) break
                var strongRun = 0
                var m = resume
                while (m < maxFrames && sims[m] >= SIM_THRESHOLD) {
                    strongRun++
                    m++
                }
                if (strongRun < RESUME_FRAMES) break
                j = resume
            }
            val end = lastGood + 1 // 共同段结束（不含）
            val segFrames = end - start
            // 段太短或贴到窗口尾（没确认边界）-> 不是可信片头，继续往后找
            if (segFrames < MIN_SEGMENT_SEC * 10 || end >= maxFrames - 10) {
                if (end >= maxFrames - 10 && segFrames >= MIN_SEGMENT_SEC * 10) {
                    // 整窗共同：边界在窗口外，不乱跳
                    return null
                }
                i = max(start + 1, end)
                continue
            }
            // 静音冒充检查：段内非静音帧占比太低不算（共同静音不是片头；
            // 阈值 -38dB：带底噪的静音约 -42dB，人声/音乐帧多在 -35dB 以上）
            var nonSilent = 0
            var goodFrames = 0
            var simSum = 0.0
            for (f in start until end) {
                if (base[f].energyDb >= -38f) nonSilent++
                if (sims[f] >= SIM_THRESHOLD) {
                    goodFrames++
                    simSum += sims[f]
                }
            }
            if (nonSilent < segFrames * 0.5) {
                i = end
                continue
            }
            val boundary = snapToSilence(base, eps, shifts, end)
            val durationSec = (boundary * Fingerprint.FRAME_MS / 1000.0).toInt()
            if (durationSec < MIN_SEGMENT_SEC || durationSec > MAX_SEGMENT_SEC) {
                i = end
                continue
            }
            val meanSim = if (goodFrames > 0) (simSum / goodFrames).toFloat() else 0f
            // 对比度门：段后 5 秒相似度须明显掉下去，否则是同演播正文基线
            // 冒充共同段（无片头书基线与弱共同段只差 0.05~0.15）
            val afterEnd = min(maxFrames, end + 50)
            if (afterEnd > end) {
                var afterSum = 0f
                for (f in end until afterEnd) afterSum += sims[f]
                val afterMean = afterSum / (afterEnd - end)
                if (meanSim - afterMean < 0.08f) {
                    i = end
                    continue
                }
            }
            val coverage = goodFrames.toFloat() / segFrames
            // 2 集样本置信打折：两集偶然同开头风险更高；3 集验证后满额
            val episodeFactor = if (eps.size >= 3) 1f else 0.93f
            // 共同段起点越晚越可疑（前情提要后主题曲是真场景，只轻微打折）
            val startFactor = 1f - min(0.08f, start / 10f * 0.001f)
            // 相似度重标定：0.45 以下视为正文级、0.85 以上满置信
            val simScore = ((meanSim - 0.45f) / 0.40f).coerceIn(0f, 1f)
            val confidence = simScore * (0.7f + 0.3f * coverage) * episodeFactor * startFactor
            if (confidence < MIN_CONFIDENCE) {
                i = end
                continue
            }
            return SegmentResult(
                durationSec = durationSec,
                confidence = confidence,
            )
        }
        return null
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

    private fun alignShift(base: List<AudioFrame>, other: List<AudioFrame>, alignFrames: Int): Int {
        val probe = min(300, min(base.size, other.size) - alignFrames)
        if (probe <= 0) return 0
        var bestShift = 0
        var bestScore = -1f
        for (shift in -alignFrames..alignFrames) {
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
