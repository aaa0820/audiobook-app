package io.github.aaa0820.audiobook.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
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
 * 后台分析编排：取相邻最多 3 集，抽开头/结尾各 [Fingerprint.WINDOW_SEC] 秒，
 * 指纹比对找共同段。全部在 IO 线程跑，不阻塞播放；任何一集抽取失败就少一集样本，
 * 不足 2 集或置信度不够返回 null（调用方回退手动秒数）。
 */
class SkipAnalyzer(
    private val extractor: PcmExtractor,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun analyze(chapters: List<ChapterAudio>): SkipDetection? =
        withContext(ioDispatcher) {
            val eps = chapters.take(3)
            if (eps.size < 2) return@withContext null
            val heads = ArrayList<List<AudioFrame>>()
            val tails = ArrayList<List<AudioFrame>>()
            for (ep in eps) {
                runCatching {
                    extractor.extract(ep.url, ep.headers, 0, Fingerprint.WINDOW_SEC)
                }.getOrNull()?.let { heads.add(Fingerprint.fromPcm(it.samples, it.sampleRate)) }
                val tailStart = (ep.durationSec - Fingerprint.WINDOW_SEC).coerceAtLeast(0)
                runCatching {
                    extractor.extract(ep.url, ep.headers, tailStart, Fingerprint.WINDOW_SEC)
                }.getOrNull()?.let { tails.add(Fingerprint.fromPcm(it.samples, it.sampleRate)) }
            }
            val intro = CommonSegmentFinder.findIntro(heads)
            val outro = CommonSegmentFinder.findOutro(tails)
            if (intro == null && outro == null) return@withContext null
            SkipDetection(
                introSec = intro?.durationSec,
                outroSec = outro?.durationSec,
                confidence = listOfNotNull(intro?.confidence, outro?.confidence).min(),
                episodesUsed = maxOf(heads.size, tails.size),
                sourceChapterIndex = eps.first().chapterIndex,
            )
        }
}
