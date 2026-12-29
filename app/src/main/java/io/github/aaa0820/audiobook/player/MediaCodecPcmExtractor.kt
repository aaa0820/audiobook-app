package io.github.aaa0820.audiobook.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.max

/**
 * 用 MediaExtractor + MediaCodec 从音频地址解码一小段 PCM（片头/片尾分析用）。
 *
 * - 支持源 resolveAudio 给的直链（带 Referer 等 headers 透传给 extractor）。
 * - seek 到 startSec 后解码 durationSec 秒，下混单声道并抽稀到约 8kHz，
 *   指纹只需粗特征，8kHz 足够且内存小（180 秒 ≈ 5.8MB Float）。
 * - 任何失败（网络/格式/seek 不支持）返回 null，不影响播放；整体超时兜底防挂死。
 * - 注意：部分站点直链不支持 Range/seek，结尾抽取可能失败，此时只识别片头。
 */
/** 整数步长抽稀后的真实采样率（步长 = sr/8000 向下取整，至少 1） */
internal fun downsampledRate(sampleRate: Int): Int =
    if (sampleRate <= 0) 8000 else sampleRate / max(1, sampleRate / 8000)

class MediaCodecPcmExtractor : PcmExtractor {

    /**
     * 总超时含 setDataSource：原先 deadline 在 setDataSource 之后
     * 才起算，站点连上不回数据时 native 调用无限阻塞，分析协程
     * 与 IO 线程被永久占住（并行抽 6 段能占满）。抽取跑专用有界
     * 线程池，超时调用方先返回 null；native 阻塞的线程等 socket
     * 自己断（池有界，不拖垮 Dispatchers.IO），排队任务过期自弃。
     */
    override suspend fun extract(
        url: String,
        headers: Map<String, String>,
        startSec: Int,
        durationSec: Int,
    ): PcmClip? {
        val deadlineMs = System.currentTimeMillis() + TIMEOUT_MS
        val future = extractExecutor.submit<PcmClip?> {
            if (System.currentTimeMillis() > deadlineMs) {
                null
            } else {
                runCatching {
                    extractBlocking(url, headers, startSec, durationSec, deadlineMs)
                }.getOrNull()
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                future.get(
                    (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1L),
                    TimeUnit.MILLISECONDS,
                )
            } catch (e: TimeoutException) {
                future.cancel(true)
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                future.cancel(true)
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun extractBlocking(
        url: String,
        headers: Map<String, String>,
        startSec: Int,
        durationSec: Int,
        deadlineMs: Long,
    ): PcmClip? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(url, headers)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            val trackFormat = format ?: return null
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(trackIndex)
            if (startSec > 0) {
                extractor.seekTo(startSec * 1_000_000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            var sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            // 抽稀后真实采样率：44100/5=8820、22050/2=11025，不能一律
            // 标 8000——指纹帧长按标称率算，标错会让识别秒数系统性
            // 放大（44.1k 放大 10%、22.05k 放大 38%，片头跳过头吃正文）
            var outRate = downsampledRate(sampleRate)
            val out = ArrayList<Float>(durationSec * outRate)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && System.currentTimeMillis() < deadlineMs) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex) ?: continue
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex, 0, size, extractor.sampleTime, 0,
                            )
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex >= 0 -> {
                        val buffer = codec.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            appendPcm(buffer, info, channels, sampleRate, out)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                        if (out.size >= durationSec * outRate) outputDone = true
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        outRate = downsampledRate(sampleRate)
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) !=
                            AudioFormat.ENCODING_PCM_16BIT
                        ) {
                            // 非 16bit PCM（极少数 float 输出）不硬解，放弃本段
                            return null
                        }
                    }
                }
            }
            if (out.size < outRate * 3) return null // 不足 3 秒无分析价值
            return PcmClip(FloatArray(out.size) { out[it] }, outRate)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /** 16bit 小端 PCM 下混单声道并按步长抽稀到约 [TARGET_SAMPLE_RATE] */
    private fun appendPcm(
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
        channels: Int,
        sampleRate: Int,
        out: ArrayList<Float>,
    ) {
        val ch = max(1, channels)
        val step = max(1, sampleRate / TARGET_SAMPLE_RATE)
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        val shorts = buffer.duplicate().apply {
            position(info.offset)
            limit(info.offset + info.size)
        }.asShortBuffer()
        var frame = 0
        while (shorts.remaining() >= ch) {
            var sum = 0f
            for (c in 0 until ch) sum += shorts.get() / 32768f
            if (frame % step == 0) out.add(sum / ch)
            frame++
        }
    }

    private companion object {
        const val TARGET_SAMPLE_RATE = 8000
        const val TIMEOUT_MS = 90_000L

        /** 专用抽取池：native 卡死只占这里，不占 Dispatchers.IO */
        val extractExecutor = Executors.newFixedThreadPool(4) { r ->
            Thread(r, "pcm-extract").apply { isDaemon = true }
        }
    }
}
