package io.github.aaa0820.audiobook.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 音效（用户 2026-12-26 点名，照喜马定制版移植开源音效的思路）：
 * 纯软件 DSP 在 Media3 音频链里处理解码后 PCM，不靠系统 Equalizer，
 * 蓝牙/扬声器都生效；原声档全关直通零损耗。
 *
 * 信号链参考开源项目 ChunLei-FM（MIT，https://github.com/Nya12138/ChunLei-FM）
 * 的顺序：10 段 EQ（RBJ peaking biquad）→ 低音 low-shelf → 虚拟环绕
 * （M/S 展宽 + 反相串音）→ Schroeder 混响（4 梳状 + 2 全通）→
 * 动态（门限压底噪 / 压缩）→ tanh 软限幅最后防削波。
 * 本文件为按听书场景重写的实现，预设参数为听书调校。
 *
 * 在整条链中的位置：音量均衡 → 音效 → 跳过静音 → 倍速 Sonic。
 * 均衡先把源间响度拉平，音效再塑形，末端软限幅兜住 EQ/低音抬升的峰值；
 * 跳静音在音效之后，底噪压制档还能帮它更干净地判静音。
 */

/** 一档音效的全部参数（强度 100% 时的值；强度缩放见 [scaled]） */
class AudioFxParams(
    /** 10 段 EQ 增益 dB，频点见 [AudioFxPresets.EQ_FREQS] */
    val eqDb: FloatArray = FloatArray(10),
    /** 低音 low-shelf（90Hz）增益 dB */
    val bassDb: Float = 0f,
    /** 环绕声场展宽倍数，1=不展宽（仅双声道） */
    val surroundWidth: Float = 1f,
    /** 环绕反相串音量 0..0.3（仅双声道） */
    val surroundCross: Float = 0f,
    /** 混响湿声量 0=无混响 */
    val reverbWet: Float = 0f,
    val reverbFeedback: Float = 0.72f,
    val reverbDamp: Float = 0.45f,
    val reverbScale: Float = 1f,
    /** 底噪门限：低于此电平按 gateDepthDb 压低（0=关）。不是真降噪，只压停顿底噪 */
    val gateThreshold: Float = 0f,
    val gateDepthDb: Float = 0f,
    /** 压缩门限（0=关）：超过部分按 compRatio 压，夜间防忽大忽小 */
    val compThreshold: Float = 0f,
    val compRatio: Float = 1f,
    /** 整体补增益 dB（压缩后抬回） */
    val makeupDb: Float = 0f,
) {
    /**
     * 响度补偿 dB（恒 ≤0）：EQ/低音/混响/makeup 只抬不压，
     * 原先切音效档整体比原声响 2-4dB（用户「我们的声音比别人的高」
     * 的另一半根因）。按人声频段权重估算档位净抬升并等量压回，
     * 切档只变音色不变响度；原声档为 0。
     */
    val loudnessTrimDb: Float
        get() {
            val weights = floatArrayOf(0.2f, 0.3f, 0.5f, 0.8f, 1f, 1f, 1f, 0.9f, 0.6f, 0.3f)
            var wSum = 0f
            var eqSum = 0f
            for (i in eqDb.indices) {
                val w = weights.getOrElse(i) { 0.5f }
                wSum += w
                eqSum += w * eqDb[i]
            }
            val eqLift = if (wSum > 0f) eqSum / wSum else 0f
            val lift = makeupDb + eqLift.coerceAtLeast(0f) * 0.8f +
                bassDb.coerceAtLeast(0f) * 0.25f + reverbWet * 3f
            return -lift.coerceAtLeast(0f)
        }

    val isFlat: Boolean
        get() = eqDb.all { it == 0f } && bassDb == 0f && surroundWidth == 1f &&
            surroundCross == 0f && reverbWet == 0f && gateThreshold == 0f &&
            compThreshold == 0f && makeupDb == 0f

    /** 强度缩放：0% = 原声，100% = 全档参数；各量线性缩放，门限/混响形状参数不缩放 */
    fun scaled(strength: Float): AudioFxParams {
        val s = strength.coerceIn(0f, 1f)
        if (s == 0f) return FLAT
        if (s == 1f) return this
        return AudioFxParams(
            eqDb = FloatArray(eqDb.size) { eqDb[it] * s },
            bassDb = bassDb * s,
            surroundWidth = 1f + (surroundWidth - 1f) * s,
            surroundCross = surroundCross * s,
            reverbWet = reverbWet * s,
            reverbFeedback = reverbFeedback,
            reverbDamp = reverbDamp,
            reverbScale = reverbScale,
            gateThreshold = gateThreshold,
            gateDepthDb = gateDepthDb * s,
            compThreshold = compThreshold,
            compRatio = 1f + (compRatio - 1f) * s,
            makeupDb = makeupDb * s,
        )
    }

    companion object {
        val FLAT = AudioFxParams()
    }
}

data class AudioFxPreset(val id: String, val name: String, val desc: String, val params: AudioFxParams)

object AudioFxPresets {
    /** 10 段 EQ 频点（倍频程分布，同参考项目） */
    val EQ_FREQS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    private fun eq(vararg db: Float) = FloatArray(10) { db.getOrElse(it) { 0f } }

    /** 16 档听书音效；每档参数真实不同，原声=全关直通 */
    val ALL: List<AudioFxPreset> = listOf(
        AudioFxPreset("original", "原声", "不加音效", AudioFxParams.FLAT),
        AudioFxPreset(
            "voice", "人声增强", "人声更靠前清晰",
            AudioFxParams(eqDb = eq(-2f, -2f, -1f, 0f, 2f, 3.5f, 4f, 3f, 1.5f, 0f), makeupDb = 1f),
        ),
        AudioFxPreset(
            "sleep", "助眠", "柔和高频，压动态",
            AudioFxParams(
                eqDb = eq(1f, 1f, 0.5f, 0f, 0f, -0.5f, -1.5f, -3f, -4.5f, -6f),
                bassDb = 1.5f, reverbWet = 0.06f, reverbFeedback = 0.66f, reverbDamp = 0.65f,
                compThreshold = 0.22f, compRatio = 2.5f, makeupDb = -1f,
            ),
        ),
        AudioFxPreset(
            "theater", "剧院混响", "大厅空间感",
            AudioFxParams(
                eqDb = eq(2f, 2f, 1f, 0f, 0f, 0.5f, 1f, 1.5f, 1f, 0.5f),
                bassDb = 2f, surroundWidth = 1.25f, surroundCross = 0.12f,
                reverbWet = 0.22f, reverbFeedback = 0.8f, reverbDamp = 0.35f, reverbScale = 1.08f,
            ),
        ),
        AudioFxPreset(
            "surround", "环绕立体声", "声场展宽",
            AudioFxParams(
                eqDb = eq(1f, 1f, 0f, 0f, 0f, 0.5f, 1f, 1.5f, 2f, 1.5f),
                surroundWidth = 1.45f, surroundCross = 0.22f, reverbWet = 0.05f,
            ),
        ),
        AudioFxPreset(
            "bass", "超重低音", "低频厚重",
            AudioFxParams(
                eqDb = eq(6f, 5.5f, 4f, 2f, 0f, -0.5f, 0f, 0.5f, 0f, 0f),
                bassDb = 7f, makeupDb = -1.5f,
            ),
        ),
        AudioFxPreset(
            "bright", "清亮高音", "高频通透",
            AudioFxParams(eqDb = eq(-1.5f, -1f, -0.5f, 0f, 0.5f, 1f, 2f, 3.5f, 5f, 5.5f), makeupDb = -0.5f),
        ),
        AudioFxPreset(
            "denoise", "底噪压制", "压停顿处底噪",
            AudioFxParams(
                eqDb = eq(-4f, -3f, -1.5f, 0f, 1f, 2f, 2.5f, 1.5f, -1f, -3f),
                gateThreshold = 0.018f, gateDepthDb = 14f, makeupDb = 1f,
            ),
        ),
        AudioFxPreset(
            "night", "夜间柔和", "大小声拉平不吵",
            AudioFxParams(
                eqDb = eq(0.5f, 0.5f, 0f, 0f, 0f, 0f, -0.5f, -1.5f, -2.5f, -3.5f),
                compThreshold = 0.16f, compRatio = 3.5f, makeupDb = 1.5f,
                gateThreshold = 0.012f, gateDepthDb = 8f,
            ),
        ),
        AudioFxPreset(
            "novel", "小说沉浸", "低频氛围+微混响",
            AudioFxParams(
                eqDb = eq(2.5f, 2.5f, 1.5f, 0.5f, 0f, 1f, 1.5f, 1f, 0.5f, 0f),
                bassDb = 2.5f, surroundWidth = 1.2f,
                reverbWet = 0.1f, reverbFeedback = 0.74f, reverbDamp = 0.45f,
            ),
        ),
        AudioFxPreset(
            "crosstalk", "相声评书", "干声靠前，包袱清楚",
            AudioFxParams(
                eqDb = eq(-3f, -2.5f, -1f, 0.5f, 2.5f, 3.5f, 3f, 2f, 0.5f, -0.5f),
                compThreshold = 0.3f, compRatio = 2f, makeupDb = 1.5f,
            ),
        ),
        AudioFxPreset(
            "kids", "儿童故事", "柔和明亮不刺耳",
            AudioFxParams(
                eqDb = eq(0f, 0f, 0.5f, 1f, 1.5f, 2f, 2f, 1f, -0.5f, -2f),
                reverbWet = 0.04f, compThreshold = 0.25f, compRatio = 2f, makeupDb = 0.5f,
            ),
        ),
        AudioFxPreset(
            "drama", "广播剧", "空间与动态都拉开",
            AudioFxParams(
                eqDb = eq(2f, 2f, 1f, 0f, 0.5f, 1.5f, 2f, 2f, 1.5f, 1f),
                bassDb = 2f, surroundWidth = 1.35f, surroundCross = 0.16f,
                reverbWet = 0.14f, reverbFeedback = 0.78f, reverbDamp = 0.4f,
            ),
        ),
        AudioFxPreset(
            "warmvoice", "低音人声", "磁性厚嗓",
            AudioFxParams(
                eqDb = eq(3f, 3.5f, 3f, 2f, 0.5f, 0f, 0.5f, 0f, -1f, -2f),
                bassDb = 3.5f, makeupDb = -0.5f,
            ),
        ),
        AudioFxPreset(
            "ethereal", "空灵混响", "飘渺回声",
            AudioFxParams(
                eqDb = eq(-1f, -0.5f, 0f, 0f, 0.5f, 1f, 1.5f, 2.5f, 3f, 2.5f),
                surroundWidth = 1.3f, surroundCross = 0.18f,
                reverbWet = 0.3f, reverbFeedback = 0.84f, reverbDamp = 0.3f, reverbScale = 1.12f,
                makeupDb = -1f,
            ),
        ),
        AudioFxPreset(
            "live", "现场感", "像在现场听",
            AudioFxParams(
                eqDb = eq(1.5f, 1.5f, 0.5f, 0f, 0f, 1f, 1.5f, 2f, 2f, 1.5f),
                bassDb = 1.5f, surroundWidth = 1.38f, surroundCross = 0.2f,
                reverbWet = 0.16f, reverbFeedback = 0.76f, reverbDamp = 0.42f, reverbScale = 1.04f,
            ),
        ),
    )

    fun byId(id: String): AudioFxPreset = ALL.firstOrNull { it.id == id } ?: ALL[0]
}

/** 纯数学（可单测）：RBJ biquad 系数、软限幅。系数 FloatArray(b0,b1,b2,a1,a2) 已归一化 */
object AudioFxMath {
    fun peakingCoeffs(freqHz: Float, sr: Int, q: Float, db: Float): FloatArray {
        if (db == 0f || freqHz >= sr * 0.45f) return floatArrayOf(1f, 0f, 0f, 0f, 0f)
        val a = 10.0.pow(db / 40.0).toFloat()
        val w0 = 2.0 * PI * freqHz / sr
        val c = cos(w0).toFloat()
        val alpha = sin(w0).toFloat() / (2f * q)
        val a0 = 1f + alpha / a
        return floatArrayOf(
            (1f + alpha * a) / a0, (-2f * c) / a0, (1f - alpha * a) / a0,
            (-2f * c) / a0, (1f - alpha / a) / a0,
        )
    }

    fun lowShelfCoeffs(freqHz: Float, sr: Int, db: Float, slope: Float = 0.8f): FloatArray {
        if (db == 0f) return floatArrayOf(1f, 0f, 0f, 0f, 0f)
        val f0 = minOf(freqHz, sr * 0.45f)
        val a = 10.0.pow(db / 40.0).toFloat()
        val w0 = 2.0 * PI * f0 / sr
        val c = cos(w0).toFloat()
        val s = sin(w0).toFloat()
        val sqrtA = sqrt(a)
        val alpha = s / 2f * sqrt((a + 1f / a) * (1f / slope - 1f) + 2f)
        val b0 = a * ((a + 1f) - (a - 1f) * c + 2f * sqrtA * alpha)
        val b1 = 2f * a * ((a - 1f) - (a + 1f) * c)
        val b2 = a * ((a + 1f) - (a - 1f) * c - 2f * sqrtA * alpha)
        val a0 = (a + 1f) + (a - 1f) * c + 2f * sqrtA * alpha
        val a1 = -2f * ((a - 1f) + (a + 1f) * c)
        val a2 = (a + 1f) + (a - 1f) * c - 2f * sqrtA * alpha
        return floatArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    /** 软膝限幅：0.9×ceil 以下直通，以上 tanh 压缩，严格以 ceil 为上界 */
    fun softLimit(x: Float, ceil: Float = 0.89f): Float {
        val ax = abs(x)
        val knee = ceil * 0.9f
        if (ax <= knee) return x
        val span = (ceil - knee).coerceAtLeast(0.01f)
        val compressed = knee + span * tanh((ax - knee) / span)
        return if (x < 0f) -compressed else compressed
    }

    /** 门限增益：电平 env 低于 threshold 时按深度压低（env→0 时压满 depthDb），以上直通 */
    fun gateGain(env: Float, threshold: Float, depthDb: Float): Float {
        if (threshold <= 0f || depthDb <= 0f || env >= threshold) return 1f
        val t = (env / threshold).coerceIn(0f, 1f)
        val db = -depthDb * (1f - t)
        return 10f.pow(db / 20f)
    }

    /** 压缩增益：env 超过 threshold 的部分按 ratio 压回 */
    fun compGain(env: Float, threshold: Float, ratio: Float): Float {
        if (threshold <= 0f || ratio <= 1f || env <= threshold) return 1f
        val overDb = 20f * kotlin.math.log10(env / threshold)
        val gainDb = -overDb * (1f - 1f / ratio)
        return 10f.pow(gainDb / 20f)
    }
}

/**
 * DSP 引擎（纯 Kotlin 可单测）：逐帧 float 处理，参数平滑过渡（约 30ms）
 * 切档/拖强度不爆音；参数全平且过渡完成时 [active]=false，处理器直通。
 */
class AudioFxEngine(private val sampleRate: Int, private val channels: Int) {
    private var target: AudioFxParams = AudioFxParams.FLAT
    private var current: AudioFxParams = AudioFxParams.FLAT
    private var coeffsFor: AudioFxParams? = null

    private val eqCoeffs = Array(10) { floatArrayOf(1f, 0f, 0f, 0f, 0f) }
    private val eqActive = BooleanArray(10)
    private var bassCoeffs = floatArrayOf(1f, 0f, 0f, 0f, 0f)
    private val eqStates = Array(channels) { FloatArray(20) }
    private val bassStates = Array(channels) { FloatArray(2) }

    private val surLen = (sampleRate * 0.025f).toInt().coerceAtLeast(64) + 2
    private val surDelay = (sampleRate * 0.009f).toInt().coerceIn(1, surLen - 1)
    private val surL = FloatArray(surLen)
    private val surR = FloatArray(surLen)
    private var surPos = 0

    private val reverbs = Array(channels) { ReverbChannel(sampleRate, if (it % 2 == 1) 23 else 0) }
    private var reverbConfiguredFor: AudioFxParams? = null

    private var envelope = 0f
    private var dynGain = 1f

    val active: Boolean get() = !target.isFlat || !current.isFlat

    fun setTarget(params: AudioFxParams) {
        target = params
    }

    fun reset() {
        current = AudioFxParams.FLAT
        coeffsFor = null
        reverbConfiguredFor = null
        eqStates.forEach { it.fill(0f) }
        bassStates.forEach { it.fill(0f) }
        surL.fill(0f); surR.fill(0f); surPos = 0
        reverbs.forEach { it.reset() }
        envelope = 0f
        dynGain = 1f
    }

    /** 处理 frames 帧交织采样（原地）；参数按块平滑，块内系数不变 */
    fun processBlock(interleaved: FloatArray, frames: Int) {
        advanceParams(frames)
        val frame = FloatArray(channels)
        var pos = 0
        for (f in 0 until frames) {
            for (c in 0 until channels) frame[c] = interleaved[pos + c]
            processWithCurrent(frame)
            for (c in 0 until channels) interleaved[pos + c] = frame[c]
            pos += channels
        }
    }

    private fun advanceParams(frames: Int) {
        if (current === target) return
        val alpha = 1f - exp(-frames / (0.03f * sampleRate))
        val t = target
        val c = current
        fun lerp(a: Float, b: Float) = a + (b - a) * alpha
        val next = AudioFxParams(
            eqDb = FloatArray(10) { lerp(c.eqDb[it], t.eqDb[it]) },
            bassDb = lerp(c.bassDb, t.bassDb),
            surroundWidth = lerp(c.surroundWidth, t.surroundWidth),
            surroundCross = lerp(c.surroundCross, t.surroundCross),
            reverbWet = lerp(c.reverbWet, t.reverbWet),
            reverbFeedback = t.reverbFeedback,
            reverbDamp = t.reverbDamp,
            reverbScale = t.reverbScale,
            gateThreshold = t.gateThreshold,
            gateDepthDb = lerp(c.gateDepthDb, t.gateDepthDb),
            compThreshold = t.compThreshold,
            compRatio = lerp(c.compRatio, t.compRatio),
            makeupDb = lerp(c.makeupDb, t.makeupDb),
        )
        // 足够接近就吸附到目标，避免无限逼近永远不直通
        val settled = next.eqDb.indices.all { abs(next.eqDb[it] - t.eqDb[it]) < 0.02f } &&
            abs(next.bassDb - t.bassDb) < 0.02f &&
            abs(next.reverbWet - t.reverbWet) < 0.002f &&
            abs(next.surroundWidth - t.surroundWidth) < 0.005f &&
            abs(next.makeupDb - t.makeupDb) < 0.02f
        current = if (settled) t else next
    }

    private fun ensureCoeffs() {
        val p = current
        if (coeffsFor === p) return
        coeffsFor = p
        for (i in 0 until 10) {
            val db = p.eqDb[i]
            eqActive[i] = abs(db) > 0.01f
            eqCoeffs[i] = AudioFxMath.peakingCoeffs(
                AudioFxPresets.EQ_FREQS[i].toFloat(), sampleRate, 1.4f, db,
            )
        }
        bassCoeffs = AudioFxMath.lowShelfCoeffs(90f, sampleRate, p.bassDb)
        if (p.reverbWet > 0.001f && reverbConfiguredFor !== p) {
            // 混响形状参数只在档位变化时重配（强度缩放不改形状，避免拖滑杆清尾巴）
            val prev = reverbConfiguredFor
            if (prev == null || prev.reverbFeedback != p.reverbFeedback ||
                prev.reverbDamp != p.reverbDamp || prev.reverbScale != p.reverbScale
            ) {
                reverbs.forEach { it.configure(p.reverbScale) }
            }
            reverbConfiguredFor = p
        }
    }

    private fun processWithCurrent(frame: FloatArray) {
        val p = current
        ensureCoeffs()
        // 1) 10 段 EQ
        for (c in 0 until channels) {
            var x = frame[c]
            if (!x.isFinite()) x = 0f
            val st = eqStates[c]
            for (b in 0 until 10) {
                if (!eqActive[b]) continue
                val cf = eqCoeffs[b]
                val i = b * 2
                val y = cf[0] * x + st[i]
                st[i] = cf[1] * x - cf[3] * y + st[i + 1]
                st[i + 1] = cf[2] * x - cf[4] * y
                x = y
            }
            // 2) 低音 shelf
            if (abs(p.bassDb) > 0.01f) {
                val cf = bassCoeffs
                val st2 = bassStates[c]
                val y = cf[0] * x + st2[0]
                st2[0] = cf[1] * x - cf[3] * y + st2[1]
                st2[1] = cf[2] * x - cf[4] * y
                x = y
            }
            frame[c] = if (x.isFinite()) x else 0f
        }
        // 3) 环绕（双声道 M/S 展宽 + 反相串音；单声道跳过）
        if (channels >= 2 && (p.surroundWidth != 1f || p.surroundCross > 0f)) {
            val l = frame[0]
            val r = frame[1]
            val mid = (l + r) * 0.5f
            val side = (l - r) * 0.5f * p.surroundWidth
            var nl = mid + side
            var nr = mid - side
            if (p.surroundCross > 0f) {
                var idx = surPos - surDelay
                if (idx < 0) idx += surLen
                nl -= p.surroundCross * surR[idx]
                nr -= p.surroundCross * surL[idx]
            }
            surL[surPos] = nl
            surR[surPos] = nr
            surPos = if (surPos + 1 >= surLen) 0 else surPos + 1
            frame[0] = if (nl.isFinite()) nl else 0f
            frame[1] = if (nr.isFinite()) nr else 0f
        }
        // 4) 混响
        if (p.reverbWet > 0.001f) {
            for (c in 0 until channels) {
                val wet = reverbs[c].process(frame[c], p.reverbFeedback, p.reverbDamp)
                val y = frame[c] + wet * p.reverbWet
                frame[c] = if (y.isFinite()) y else 0f
            }
        }
        // 5) 动态：包络跟随 → 门限压底噪 + 压缩 + 补增益 + 响度补偿，
        // 增益平滑防抽吸。补偿恒参与：只有 EQ 抬升的档（makeup=0）
        // 原先整段跳过、净抬升无人压回，切档就变响。
        val makeup = 10f.pow((p.makeupDb + p.loudnessTrimDb) / 20f)
        if (p.gateThreshold > 0f || p.compThreshold > 0f || makeup != 1f) {
            var peak = 0f
            for (c in 0 until channels) peak = maxOf(peak, abs(frame[c]))
            val attack = 1f - exp(-1f / (0.005f * sampleRate))
            val release = 1f - exp(-1f / (0.12f * sampleRate))
            envelope += (peak - envelope) * (if (peak > envelope) attack else release)
            val targetGain = AudioFxMath.gateGain(envelope, p.gateThreshold, p.gateDepthDb) *
                AudioFxMath.compGain(envelope, p.compThreshold, p.compRatio) * makeup
            val gAlpha = 1f - exp(-1f / (0.02f * sampleRate))
            dynGain += (targetGain - dynGain) * gAlpha
            for (c in 0 until channels) frame[c] *= dynGain
        }
        // 6) 软限幅最后
        for (c in 0 until channels) {
            val x = frame[c]
            frame[c] = if (x.isFinite()) AudioFxMath.softLimit(x) else 0f
        }
    }

    /** Schroeder 混响单声道：4 并联梳状（高频阻尼）+ 2 串联全通 */
    private class ReverbChannel(sr: Int, private val spread: Int) {
        private val combBase = intArrayOf(1116, 1188, 1277, 1356)
        private val allBase = intArrayOf(556, 441)
        private val combBuf: Array<FloatArray>
        private val allBuf: Array<FloatArray>
        private val combLen = IntArray(4)
        private val combIdx = IntArray(4)
        private val combLp = FloatArray(4)
        private val allLen = IntArray(2)
        private val allIdx = IntArray(2)
        private val srF = sr / 44100f

        init {
            val k = srF * 1.12f
            combBuf = Array(4) { FloatArray((combBase[it] * k).toInt().coerceAtLeast(8) + spread + 6) }
            allBuf = Array(2) { FloatArray((allBase[it] * k).toInt().coerceAtLeast(4) + spread + 6) }
            configure(1f)
        }

        fun configure(scale: Float) {
            val k = srF * scale
            for (i in 0 until 4) {
                combLen[i] = ((combBase[i] * k).toInt() + spread).coerceIn(8, combBuf[i].size - 1)
                combIdx[i] = 0
                combLp[i] = 0f
                combBuf[i].fill(0f)
            }
            for (i in 0 until 2) {
                allLen[i] = ((allBase[i] * k).toInt() + spread).coerceIn(4, allBuf[i].size - 1)
                allIdx[i] = 0
                allBuf[i].fill(0f)
            }
        }

        fun reset() {
            combIdx.fill(0); combLp.fill(0f); combBuf.forEach { it.fill(0f) }
            allIdx.fill(0); allBuf.forEach { it.fill(0f) }
        }

        fun process(x: Float, feedback: Float, damp: Float): Float {
            var sum = 0f
            for (i in 0 until 4) {
                val buf = combBuf[i]
                val idx = combIdx[i]
                val out = buf[idx]
                combLp[i] = out * (1f - damp) + combLp[i] * damp
                buf[idx] = x + combLp[i] * feedback
                combIdx[i] = if (idx + 1 >= combLen[i]) 0 else idx + 1
                sum += out
            }
            var y = sum * 0.25f
            for (i in 0 until 2) {
                val buf = allBuf[i]
                val idx = allIdx[i]
                val bufOut = buf[idx]
                val o = -y + bufOut
                buf[idx] = y + bufOut * 0.5f
                allIdx[i] = if (idx + 1 >= allLen[i]) 0 else idx + 1
                y = o
            }
            return y
        }
    }
}

/**
 * Media3 处理器包装：16bit PCM 才激活，其它格式直通；
 * 原声档/强度 0 且过渡完成时逐字节直通零损耗。设置走 volatile 实时生效。
 */
@androidx.media3.common.util.UnstableApi
class AudioFxProcessor : BaseAudioProcessor() {
    @Volatile
    var presetId: String = "original"

    @Volatile
    var strengthPercent: Int = 80

    private var engine: AudioFxEngine? = null
    private var channels = 2
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            engine = AudioFxEngine(
                inputAudioFormat.sampleRate.coerceAtLeast(8000), channels,
            )
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val eng = engine
        val target = AudioFxPresets.byId(presetId).params.scaled(strengthPercent / 100f)
        if (eng == null || (target.isFlat && !eng.active)) {
            val output = replaceOutputBuffer(remaining)
            output.put(inputBuffer)
            output.flip()
            return
        }
        eng.setTarget(target)
        val frameBytes = 2 * channels
        val frames = remaining / frameBytes
        val start = inputBuffer.position()
        if (scratch.size < frames * channels) scratch = FloatArray(frames * channels)
        var i = start
        var n = 0
        while (n < frames * channels) {
            scratch[n++] = inputBuffer.getShort(i) / 32768f
            i += 2
        }
        eng.processBlock(scratch, frames)
        val output = replaceOutputBuffer(remaining)
        n = 0
        while (n < frames * channels) {
            // 四舍五入量化：截断在低电平有死区失真（误差 RMS 0.58→0.30 LSB）
            val q = (scratch[n++] * 32768f).roundToInt().coerceIn(-32768, 32767)
            output.putShort(q.toShort())
        }
        // 不足一帧的尾字节原样拷贝不丢数据
        var tail = start + frames * frameBytes
        while (tail < start + remaining) output.put(inputBuffer.get(tail++))
        inputBuffer.position(start + remaining)
        output.flip()
    }

    override fun onFlush() {
        engine?.reset()
    }

    override fun onReset() {
        engine?.reset()
        engine = null
    }
}
