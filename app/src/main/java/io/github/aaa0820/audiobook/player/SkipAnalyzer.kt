package io.github.aaa0820.audiobook.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** 一集的可分析音频（第二阶段由源 resolveAudio 填充 url/headers） */
data class ChapterAudio(
    val chapterIndex: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val durationSec: Int,
    /** 实际音质显示名（源回退后如实标，如 高清/源默认） */
    val actualQuality: String = "源默认",
)

/** 解码出的单声道 PCM（-1..1），sampleRate 为抽取后采样率 */
class PcmClip(val samples: FloatArray, val sampleRate: Int)

/**
 * PCM 抽取接口：从音频地址解码 [startSec, startSec+durationSec) 一段。
 * 实现见 [MediaCodecPcmExtractor]；失败返回 null，绝不抛给播放流程。
 */
interface PcmExtractor {
    suspend fun extract(
        url: String,
        headers: Map<String, String>,
        startSec: Int,
        durationSec: Int,
    ): PcmClip?
}

/**
 * 后台分析编排（2026-12-27 智能化：听完第一集前锁定、第二集起跳）：
 * 先并行抽当前集+下一集头尾各 [Fingerprint.WINDOW_SEC] 秒做两集识别，
 * 可信即经 [onPartial] 立即锁定（不等第三集）；有第三集再并行抽取验证，
 * 三集结果为准（边界差 >3 秒以三集为准修正）。全部 IO 线程、不阻塞播放；
 * 抽取失败少一集样本，不足 2 集或置信度不够返回 null 回退手动秒数。
 */
class SkipAnalyzer(
    private val extractor: PcmExtractor,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun analyze(
        chapters: List<ChapterAudio>,
        onPartial: ((SkipDetection) -> Unit)? = null,
    ): SkipDetection? = withContext(ioDispatcher) {
        val eps = chapters.take(3)
        if (eps.size < 2) return@withContext null

        suspend fun extractEp(ep: ChapterAudio): Pair<List<AudioFrame>?, List<AudioFrame>?> =
            coroutineScope {
                val head = async {
                    runCatching {
                        extractor.extract(ep.url, ep.headers, 0, Fingerprint.WINDOW_SEC)
                    }.getOrNull()?.let { Fingerprint.fromPcm(it.samples, it.sampleRate) }
                }
                val tail = async {
                    // 时长未知无法定位集尾：不拿开头窗口冒充片尾分析，
                    // 否则片头共同段可能被误锁成片尾秒数
                    if (ep.durationSec <= 0) return@async null
                    val tailStart = (ep.durationSec - Fingerprint.WINDOW_SEC).coerceAtLeast(0)
                    runCatching {
                        extractor.extract(ep.url, ep.headers, tailStart, Fingerprint.WINDOW_SEC)
                    }.getOrNull()?.let { Fingerprint.fromPcm(it.samples, it.sampleRate) }
                }
                head.await() to tail.await()
            }

        fun detect(
            pairs: List<Pair<List<AudioFrame>?, List<AudioFrame>?>>,
        ): SkipDetection? {
            val heads = pairs.mapNotNull { it.first }
            val tails = pairs.mapNotNull { it.second }
            val intro = CommonSegmentFinder.findIntro(heads)
            val outro = CommonSegmentFinder.findOutro(tails)
            if (intro == null && outro == null) return null
            return SkipDetection(
                introSec = intro?.durationSec,
                outroSec = outro?.durationSec,
                // 总体取较大者、两段各自记置信：弱片尾不连带否掉可信片头
                confidence = listOfNotNull(intro?.confidence, outro?.confidence).max(),
                episodesUsed = maxOf(heads.size, tails.size),
                sourceChapterIndex = eps.first().chapterIndex,
                introConfidence = intro?.confidence,
                outroConfidence = outro?.confidence,
            )
        }

        // 第一阶段：当前集+下一集并行抽取，识别可信立即锁定
        val pairResults = coroutineScope {
            eps.take(2).map { ep -> async { extractEp(ep) } }.awaitAll()
        }
        val partial = detect(pairResults)
        if (partial?.usable == true) {
            withContext(Dispatchers.Main) { onPartial?.invoke(partial) }
        }
        if (eps.size < 3) return@withContext partial

        // 第二阶段：第三集验证修正（换演播/逐集报幕时三集结果更可信）
        val third = extractEp(eps[2])
        val full = detect(pairResults + third)
        // 三集识别失败但两集已锁定：保留两集结果，不因一集抽取失败丢锁定
        full?.takeIf { it.usable } ?: partial
    }
}
