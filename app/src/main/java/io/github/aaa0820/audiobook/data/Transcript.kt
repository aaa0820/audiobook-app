package io.github.aaa0820.audiobook.data

import io.github.aaa0820.audiobook.source.SubtitleLine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 文稿（2026-12-26 用户「加文稿」）：复用源字幕数据（yqp subtitles(ctx) /
 * MusicFree getLyric），整章逐句滚动、当前句高亮、点句跳转。
 *
 * 数据分三档，如实区分不假装：
 *  - Timed：带可信时间轴（≥3 行、≥3 个不同开始时间、最大开始 >0，
 *    与播放页字幕行同一可信口径），高亮跟随+点句跳转；
 *  - Plain：源只给纯文本（无时间戳，startSec=-1 哨兵），按段显示，
 *    无高亮无跳转；
 *  - Empty：本源没文稿时先向其他已装免费源借同书同章（共用文稿层，
 *    见 TranscriptBorrow.kt），借不到界面如实显示都没找到。
 * AI 转写不做：本地 ASR 模型（whisper 系）体积数十 MB 起、长音频
 * 转写耗时分钟级，与听书包体积/耗电不匹配，评估后放弃（见交付报告）。
 */
enum class TranscriptKind { Timed, Plain, Empty }

object TranscriptLogic {
    /** 纯文本段落哨兵：无时间戳 */
    const val NO_TIME = -1.0

    fun kindOf(lines: List<SubtitleLine>): TranscriptKind {
        val timed = lines.filter { it.startSec >= 0 }
        val credible = timed.size >= 3 &&
            timed.map { it.startSec }.distinct().size >= 3 &&
            timed.maxOf { it.startSec } > 0.0
        return when {
            credible -> TranscriptKind.Timed
            lines.any { it.text.isNotBlank() } -> TranscriptKind.Plain
            else -> TranscriptKind.Empty
        }
    }

    /** 只留可信时间轴行（Timed 档展示/跳转用），按开始时间排序 */
    fun timedLines(lines: List<SubtitleLine>): List<SubtitleLine> =
        lines.filter { it.startSec >= 0 }.sortedBy { it.startSec }

    /** Plain 档段落：去空白段，保留源顺序 */
    fun plainParagraphs(lines: List<SubtitleLine>): List<String> =
        lines.map { it.text.trim() }.filter { it.isNotEmpty() }

    /**
     * 当前句下标：最后一个 startSec <= pos 的行（句间空隙保持上一句高亮，
     * 文稿阅读不闪烁；与播放页字幕行「只显时间窗内」口径不同）。
     * pos 在首句之前返回 -1（不高亮）。
     */
    fun currentIndex(lines: List<SubtitleLine>, posSec: Double): Int {
        var idx = -1
        for ((i, line) in lines.withIndex()) {
            if (line.startSec <= posSec) idx = i else break
        }
        return idx
    }

    /** 纯文本切段：空行分段，段内单换行合并；无空行则逐行成段 */
    fun splitParagraphs(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) return emptyList()
        val byBlank = normalized.split(Regex("\n\\s*\n"))
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
        if (byBlank.size > 1) return byBlank
        return normalized.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** 字号钳制（sp）：14..24，默认 17 */
    fun clampFontSp(sp: Int): Int = sp.coerceIn(14, 24)
}

/**
 * 文稿缓存条目：一章一份，key=bookId:chapterIndex。
 * fromSourceName 非空=向其他源借到的文稿（共用文稿层，UI 标注来源）；
 * downgradeReason=借稿 Timed 降级纯文本原因名（TranscriptDowngradeReason）；
 * borrowChecked=Empty 负缓存是否已向其他源借过（旧版负缓存没借过，
 * 不算新鲜，进文稿页补借一次，不重拉本源防付费源重复扣分）。
 */
data class TranscriptEntry(
    val key: String,
    val lines: List<SubtitleLine>,
    val savedAtMs: Long,
    val fromSourceName: String = "",
    val downgradeReason: String = "",
    val borrowChecked: Boolean = false,
) {
    val kind: TranscriptKind get() = TranscriptLogic.kindOf(lines)

    /** 有文稿 30 天、负缓存（本源+借源都无文稿）7 天不重搜，防反复全源搜/付费扣分 */
    fun isFresh(nowMs: Long): Boolean {
        if (kind == TranscriptKind.Empty && !borrowChecked) return false
        val ttl = if (kind == TranscriptKind.Empty) NEGATIVE_TTL_MS else TTL_MS
        return nowMs - savedAtMs in 0 until ttl
    }

    companion object {
        const val TTL_MS = 30L * 24 * 3600 * 1000
        const val NEGATIVE_TTL_MS = 7L * 24 * 3600 * 1000
    }
}

object TranscriptCodec {
    fun encode(entry: TranscriptEntry): String {
        val arr = JSONArray()
        entry.lines.forEach { line ->
            arr.put(JSONObject().apply {
                put("s", line.startSec)
                put("e", line.endSec)
                put("t", line.text)
            })
        }
        return JSONObject().apply {
            put("key", entry.key)
            put("savedAtMs", entry.savedAtMs)
            put("lines", arr)
            put("fromSourceName", entry.fromSourceName)
            put("downgradeReason", entry.downgradeReason)
            put("borrowChecked", entry.borrowChecked)
        }.toString()
    }

    fun decode(json: String): TranscriptEntry? = runCatching {
        val root = JSONObject(json)
        val key = root.optString("key")
        if (key.isEmpty()) return null
        val arr = root.optJSONArray("lines") ?: JSONArray()
        val lines = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("t")
                if (text.isBlank()) continue
                add(
                    SubtitleLine(
                        startSec = o.optDouble("s", TranscriptLogic.NO_TIME),
                        endSec = o.optDouble("e", TranscriptLogic.NO_TIME),
                        text = text,
                    ),
                )
            }
        }
        TranscriptEntry(
            key = key,
            lines = lines,
            savedAtMs = root.optLong("savedAtMs", 0L),
            // 旧缓存无此三字段：默认本源稿/未借过，负缓存进页补借
            fromSourceName = root.optString("fromSourceName"),
            downgradeReason = root.optString("downgradeReason"),
            borrowChecked = root.optBoolean("borrowChecked"),
        )
    }.getOrNull()
}

/**
 * 文稿落盘缓存（仿 CoverEnhanceDiskCache）：一章一个 JSON，
 * 最多留 80 章；调用方放 IO 线程，全部 runCatching，坏了当没缓存。
 * 不进备份（含源返回文本，只本机缓存）。
 */
class TranscriptDiskCache(private val dir: File) {

    private fun hashOf(key: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun fileFor(key: String): File = File(dir, "${hashOf(key)}.json")

    fun load(key: String): TranscriptEntry? = runCatching {
        val file = fileFor(key)
        if (!file.isFile) return null
        TranscriptCodec.decode(file.readText(Charsets.UTF_8))
            ?.takeIf { it.key == key }
    }.getOrNull()

    fun save(entry: TranscriptEntry) {
        runCatching {
            dir.mkdirs()
            val target = fileFor(entry.key)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(TranscriptCodec.encode(entry), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            prune()
        }
    }

    private fun prune() {
        val files = dir.listFiles()
            ?.filter { it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_ENTRIES).forEach { it.delete() }
    }

    private companion object {
        const val MAX_ENTRIES = 80
    }
}
