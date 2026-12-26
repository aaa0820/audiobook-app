package io.github.aaa0820.audiobook.data

import io.github.aaa0820.audiobook.source.SubtitleLine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 共用文稿层 / 借文稿匹配与校准规则（纯函数，可单测，
 * 2026-12-26 用户「让所有的源共用一个接口」）。
 *
 * 本源无文稿（Empty）时，像借封面一样去其他已装源借同书同章文稿：
 * 一个源有文稿，全源共用。防串台口径比换源更严——借错章的文稿
 * 比没有文稿更误导，所以：
 *  - 书：书名归一化精确相等才借（续作/第二部/带数字后缀天然被拒，
 *    同 CoverBorrowRules 实测口径），作者/演播对得上优先试；
 *  - 章：集号相同最可信，其次章名归一化相等（不做包含匹配，
 *    「妖物」不借「妖物外传」的稿）；集号与章名冲突时（一方把
 *    序章算作第 1 集导致整体错位）唯一章名相等优先，防借到
 *    相邻章；同序号兜底仅集数接近且集号不矛盾时；集号重复
 *    （上/下分集）且章名分不清时拒绝，宁可没文稿也不借半章；
 *  - 时间轴：借到的 Timed 稿与本章时长比对，比例接近按比例缩放
 *    保留点跳，偏差大（不同演播/剪辑版本）降级纯文本不点跳；
 *    无时长可比时演播相同才保留时间轴，否则降纯文本。
 */
object TranscriptBorrowRules {
    /** 单次借文稿最多搜几个源（逐个顺序搜，借到合格即停） */
    const val MAX_SOURCES_TO_TRY = 6

    /** 每源最多试几个精确同名候选（不同演播版本，作者/演播优先） */
    const val MAX_CANDIDATES_PER_SOURCE = 2

    /** 单源搜索超时（同借封面口径） */
    const val SEARCH_TIMEOUT_MS = 20_000L

    /** 单源全流程超时：搜索+详情目录+借章文稿，大目录源给足时间 */
    const val SOURCE_TIMEOUT_MS = 60_000L

    /** 时长比（本章/借章）在此区间内认为同一演播版本，缩放时间轴保留 Timed */
    const val MIN_DURATION_RATIO = 0.85
    const val MAX_DURATION_RATIO = 1.18

    /** 同序号兜底：两边集数比不低于此值且绝对差不大于 [INDEX_FALLBACK_MAX_COUNT_DIFF] */
    const val INDEX_FALLBACK_MIN_RATIO = 0.9f
    const val INDEX_FALLBACK_MAX_COUNT_DIFF = 10

    /** 候选书是否可借：书名归一化精确相等、非本源（续作拒，同借封面） */
    fun isBorrowCandidate(original: Book, candidate: Book): Boolean {
        if (candidate.sourceKey.isNotEmpty() &&
            candidate.sourceKey == original.sourceKey
        ) {
            return false
        }
        val target = normalizeBookTitle(cleanBookTitle(original.title))
        if (target.isEmpty()) return false
        return normalizeBookTitle(cleanBookTitle(candidate.title)) == target
    }

    /** 演播相同（净化后比；「多人/群星」类泛称不算相同，防误认同一版本） */
    fun narratorMatches(original: Book, candidate: Book): Boolean =
        personSame(original.narrator, candidate.narrator)

    /** 作者相同（净化后比；「佚名」类泛称不算） */
    fun authorMatches(original: Book, candidate: Book): Boolean =
        personSame(original.author, candidate.author)

    private val GENERIC_PERSON_NAMES = setOf(
        "多人", "群星", "多人有声", "多人剧", "播音员", "主播",
        "未知", "佚名", "无名氏", "网络", "佚名著",
    )

    private fun personSame(a: String, b: String): Boolean {
        val x = cleanPersonName(a)
        val y = cleanPersonName(b)
        return x.isNotEmpty() && x == y && x !in GENERIC_PERSON_NAMES
    }

    /**
     * 候选排序分：演播相同最优先（时间轴最可能对得上），其次作者，
     * 集数接近加分。非精确同名返回 -1（不借）。
     */
    fun candidateScore(original: Book, candidate: Book): Int {
        if (!isBorrowCandidate(original, candidate)) return -1
        var score = 100
        if (narratorMatches(original, candidate)) score += 50
        if (authorMatches(original, candidate)) score += 30
        if (candidate.chapterCount > 0 && original.chapterCount > 0) {
            val ratio = min(candidate.chapterCount, original.chapterCount).toFloat() /
                max(candidate.chapterCount, original.chapterCount)
            if (ratio > 0.8f) score += 10
        }
        return score
    }

    /**
     * 借文稿搜源顺序档位（越小越先，同档保持用户源顺序）：
     * MusicFree 真有 getLyric（能力标签「歌词」）最可能借到；
     * 喜马/书音大源次之；声明了字幕能力的 yqp 再次；其余垫底。
     * 输入应已过滤启用+免费+非本源+JS 源（声明式源无 subtitles 入口）。
     */
    fun sourcePriority(name: String, capabilities: List<String>): Int = when {
        "歌词" in capabilities -> 0
        name.contains("喜马") -> 1
        name.contains("书音") -> 2
        "字幕" in capabilities -> 3
        else -> 4
    }
}

/** 同章定位方式（可信度从高到低），None=没定位到不借 */
enum class BorrowChapterMatchKind { Episode, Title, Index, None }

data class BorrowChapterMatch(
    val index: Int,
    val kind: BorrowChapterMatchKind,
) {
    companion object {
        val NONE = BorrowChapterMatch(-1, BorrowChapterMatchKind.None)
    }
}

/**
 * 章名归一化（借文稿专用，比换源严）：剥书名前缀、剥集号标记、
 * 括号只去括号留内容（「第12集（上）」留「上」，上下集分得清，
 * cleanChapterTitle 删括号内容会把上下集抹成一样故不用）、
 * 去标点空格。剥完只剩「上/下」等泛称时返回原样，调用方按长度拦截。
 */
fun normalizeBorrowChapterTitle(title: String, bookTitle: String): String {
    var t = title.trim()
    val book = cleanBookTitle(bookTitle)
    if (book.isNotEmpty()) {
        val rest = when {
            t.startsWith("《$book》") -> t.removePrefix("《$book》")
            t.startsWith(book) -> t.removePrefix(book)
            else -> null
        }
        if (rest != null) {
            val stripped = rest.trimStart(
                ' ', '\t', '-', '—', '–', '_', '·', '•', '・',
                '/', '、', ',', '，', ';', '；', ':', '：',
                '|', '｜', '丨',
            ).trim()
            if (stripped.isNotEmpty()) t = stripped
        }
    }
    t = t.replace(Regex("[（(【\\[]"), "").replace(Regex("[）)】\\]]"), "")
    t = t.replace(
        Regex("^第\\s*(?:\\d+|[零一二两三四五六七八九十百千万]+)\\s*[集章回话节]\\s*"),
        "",
    )
    t = t.replace(Regex("^[Ee][Pp]?\\s*\\d{1,5}\\s*[.、\\-—_\\s]*"), "")
    t = t.replace(Regex("^\\d{1,5}\\s*[集章回话节]\\s*"), "")
    t = t.replace(Regex("^\\d{1,5}\\s*[.、\\-—_\\s]"), "")
    return t.replace(
        Regex("[\\s·・:：\\-—_~～!！?？,，。.'\"“”‘’|/\\\\《》]"),
        "",
    ).lowercase()
}

/**
 * 在候选书目录里定位同章（借文稿口径，严于换源 matchChapterIndex）：
 * 1. 集号相同：唯一命中直接用；多个同集号（上/下分集）须章名
 *    归一化相等才能分清，分不清拒绝（不借半章）。例外：集号命中
 *    章的章名与本章明显不同、且别处有唯一章名相等章时，以章名为准
 *    （一方把序章算作第 1 集的整体错位，集号会系统性差一章，
 *    相邻章时长相近、时长校准也兜不住，必须靠章名互验）；
 * 2. 章名归一化相等：唯一命中才用（不做包含匹配，重复章名拒绝）；
 *    归一化后不足 2 字（只剩「上」等）不算章名证据；
 * 3. 同序号兜底：集数接近（比 ≥0.9 且差 ≤10）且该位置集号与
 *    本章不矛盾时才用；本章集数未知不兜底。
 */
fun matchBorrowChapter(
    chapters: List<Chapter>,
    originalBookTitle: String,
    candidateBookTitle: String,
    originalChapterTitle: String,
    originalIndex: Int,
    originalCount: Int,
): BorrowChapterMatch {
    if (chapters.isEmpty()) return BorrowChapterMatch.NONE
    val targetName = normalizeBorrowChapterTitle(originalChapterTitle, originalBookTitle)
    fun nameOf(chapter: Chapter): String =
        normalizeBorrowChapterTitle(chapter.title, candidateBookTitle)

    val byTitle = if (targetName.length >= 2) {
        chapters.indices.filter { nameOf(chapters[it]) == targetName }
    } else {
        emptyList()
    }
    val ep = episodeNumber(originalChapterTitle)
    if (ep != null) {
        val byEpisode = chapters.indices.filter { episodeNumber(chapters[it].title) == ep }
        if (byEpisode.size == 1) {
            val episodeIndex = byEpisode[0]
            // 集号/章名冲突互验：集号章章名明显不同且别处唯一同名，
            // 是序章计数错位，以章名为准防借到相邻章
            val episodeName = nameOf(chapters[episodeIndex])
            if (byTitle.size == 1 && byTitle[0] != episodeIndex &&
                episodeName.length >= 2 && episodeName != targetName
            ) {
                return BorrowChapterMatch(byTitle[0], BorrowChapterMatchKind.Title)
            }
            return BorrowChapterMatch(episodeIndex, BorrowChapterMatchKind.Episode)
        }
        if (byEpisode.size > 1) {
            // 上/下分集：章名能分清才借，分不清拒绝，不退到序号兜底
            val named = byEpisode.filter {
                targetName.length >= 2 && nameOf(chapters[it]) == targetName
            }
            return if (named.size == 1) {
                BorrowChapterMatch(named[0], BorrowChapterMatchKind.Episode)
            } else {
                BorrowChapterMatch.NONE
            }
        }
    }
    if (byTitle.size == 1) {
        return BorrowChapterMatch(byTitle[0], BorrowChapterMatchKind.Title)
    }
    if (byTitle.size > 1) return BorrowChapterMatch.NONE
    if (originalIndex in chapters.indices && originalCount > 0) {
        val ratio = min(chapters.size, originalCount).toFloat() /
            max(chapters.size, originalCount)
        val close = ratio >= TranscriptBorrowRules.INDEX_FALLBACK_MIN_RATIO &&
            abs(chapters.size - originalCount) <=
            TranscriptBorrowRules.INDEX_FALLBACK_MAX_COUNT_DIFF
        // 位置上集号与本章矛盾（对方多算序章等错位）时序号不可信
        val indexEpisode = episodeNumber(chapters[originalIndex].title)
        val episodeConsistent = ep == null || indexEpisode == null || indexEpisode == ep
        if (close && episodeConsistent) {
            return BorrowChapterMatch(originalIndex, BorrowChapterMatchKind.Index)
        }
    }
    return BorrowChapterMatch.NONE
}

/** Timed 借稿降级纯文本的原因；None=未降级 */
enum class TranscriptDowngradeReason { None, DurationMismatch, UnknownDuration }

data class TranscriptCalibration(
    val lines: List<SubtitleLine>,
    val kind: TranscriptKind,
    val downgradeReason: TranscriptDowngradeReason,
    /** 时间轴缩放比（本章时长/借章时长）；未缩放为 1.0 */
    val scale: Double = 1.0,
) {
    val downgraded: Boolean get() = downgradeReason != TranscriptDowngradeReason.None
}

/**
 * 借到文稿的时间轴校准（纯函数）：
 *  - 本来就是 Plain：原样保留，不算降级；
 *  - Timed 且两边时长可比（借章时长优先用目录时长，缺失用末行
 *    结束/开始时间估）：比值在 0.85..1.18 内按比例缩放时间轴
 *    保留 Timed（同演播版本，片头片尾/语速小差异被缩放吸收）；
 *    偏差大说明不同演播/剪辑版本，降级 Plain 纯文本不点跳；
 *  - 无时长可比（本章时长未知等）：演播相同才保留 Timed 原轴，
 *    否则降 Plain。
 */
fun calibrateBorrowedTranscript(
    lines: List<SubtitleLine>,
    localDurationSec: Double,
    borrowedChapterDurationSec: Double,
    narratorMatches: Boolean,
): TranscriptCalibration {
    val kind = TranscriptLogic.kindOf(lines)
    if (kind != TranscriptKind.Timed) {
        return TranscriptCalibration(lines, kind, TranscriptDowngradeReason.None)
    }
    val timed = TranscriptLogic.timedLines(lines)
    val borrowedDuration = if (borrowedChapterDurationSec > 0) {
        borrowedChapterDurationSec
    } else {
        timed.maxOf { max(it.endSec, it.startSec) }
    }
    fun downgrade(reason: TranscriptDowngradeReason): TranscriptCalibration =
        TranscriptCalibration(
            lines = timed.map {
                SubtitleLine(TranscriptLogic.NO_TIME, TranscriptLogic.NO_TIME, it.text)
            },
            kind = TranscriptKind.Plain,
            downgradeReason = reason,
        )
    if (localDurationSec <= 0 || borrowedDuration <= 0) {
        return if (narratorMatches) {
            TranscriptCalibration(timed, TranscriptKind.Timed, TranscriptDowngradeReason.None)
        } else {
            downgrade(TranscriptDowngradeReason.UnknownDuration)
        }
    }
    val ratio = localDurationSec / borrowedDuration
    if (ratio < TranscriptBorrowRules.MIN_DURATION_RATIO ||
        ratio > TranscriptBorrowRules.MAX_DURATION_RATIO
    ) {
        return downgrade(TranscriptDowngradeReason.DurationMismatch)
    }
    val scaled = timed.mapIndexed { i, line ->
        val start = line.startSec * ratio
        // 源 end 缺失/不大于 start 时补到下一句开始（末句 +3 秒），
        // 播放页字幕行靠 end 时间窗显示，借稿喂字幕行也不能挂死/不显
        val end = when {
            line.endSec > line.startSec -> line.endSec * ratio
            i + 1 < timed.size -> timed[i + 1].startSec * ratio
            else -> start + 3.0
        }
        SubtitleLine(start, max(end, start), line.text)
    }
    return TranscriptCalibration(
        lines = scaled,
        kind = TranscriptKind.Timed,
        downgradeReason = TranscriptDowngradeReason.None,
        scale = ratio,
    )
}
