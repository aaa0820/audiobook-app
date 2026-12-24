package io.github.aaa0820.audiobook.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
class MediaCodecPcmExtractor : PcmExtractor {

    override suspend fun extract(
        url: String,
        headers: Map<String, String>,
        startSec: Int,
        durationSec: Int,
    ): PcmClip? = runCatching { extractBlocking(url, headers, startSec, durationSec) }
        .getOrNull()

    private fun extractBlocking(
        url: String,
        headers: Map<String, String>,
        startSec: Int,
        durationSec: Int,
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

            val out = ArrayList<Float>(durationSec * TARGET_SAMPLE_RATE)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var sampleRate = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val deadlineMs = System.currentTimeMillis() + TIMEOUT_MS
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
                        if (out.size >= durationSec * TARGET_SAMPLE_RATE) outputDone = true
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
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
            if (out.size < TARGET_SAMPLE_RATE * 3) return null // 不足 3 秒无分析价值
            return PcmClip(FloatArray(out.size) { out[it] }, TARGET_SAMPLE_RATE)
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
    }
}
