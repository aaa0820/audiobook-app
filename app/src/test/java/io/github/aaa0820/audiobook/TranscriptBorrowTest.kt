package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.BorrowChapterMatchKind
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.TranscriptBorrowRules
import io.github.aaa0820.audiobook.data.TranscriptDowngradeReason
import io.github.aaa0820.audiobook.data.TranscriptKind
import io.github.aaa0820.audiobook.data.calibrateBorrowedTranscript
import io.github.aaa0820.audiobook.data.matchBorrowChapter
import io.github.aaa0820.audiobook.data.normalizeBorrowChapterTitle
import io.github.aaa0820.audiobook.source.SubtitleLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共用文稿层/借文稿（2026-12-26 用户「让所有的源共用一个接口」）：
 * 书名精确相等防续作串台、集号优先同章定位、时长比校准缩放/降级。
 * 借错章文稿比没有更误导，规则宁严勿松。
 */
class TranscriptBorrowTest {

    private fun book(
        title: String,
        author: String = "",
        narrator: String = "",
        sourceKey: String = "tingshu",
        chapterCount: Int = 0,
    ) = Book(
        id = "$sourceKey|$title", title = title, author = author,
        narrator = narrator, sourceName = sourceKey, category = "",
        chapterCount = chapterCount, coverColor = 0,
        intro = "", plays = "", rating = "", updated = "",
        sourceKey = sourceKey, bookUrl = "https://example.com/book",
    )

    private fun chapters(vararg titles: String) =
        titles.mapIndexed { i, t -> Chapter(index = i, title = t, durationSec = 0) }

    private fun timedLines() = listOf(
        SubtitleLine(0.0, 4.0, "第一句"),
        SubtitleLine(100.0, 104.0, "第二句"),
        SubtitleLine(500.0, 504.0, "第三句"),
        SubtitleLine(996.0, 1000.0, "最后一句"),
    )

    @Test
    fun exactTitleAcceptedSequelRejected() {
        val original = book("仙武帝尊", author = "某作者", narrator = "某演播")
        assertTrue(
            TranscriptBorrowRules.isBorrowCandidate(
                original,
                book("仙武帝尊", sourceKey = "ximalaya"),
            ),
        )
        // 源把演播拼进书名，清洗后精确相等可借
        assertTrue(
            TranscriptBorrowRules.isBorrowCandidate(
                book("大奉打更人"),
                book("大奉打更人 | 头陀渊领衔多人有声剧", sourceKey = "ximalaya"),
            ),
        )
        // 续作/第二部/后缀一律拒（借封面实测坑，文稿串台更误导）
        for (title in listOf(
            "仙武帝尊2", "仙武帝尊 第二部", "仙武帝尊续", "仙武帝尊之万域之王",
        )) {
            assertFalse(
                title,
                TranscriptBorrowRules.isBorrowCandidate(
                    original, book(title, sourceKey = "shuyin"),
                ),
            )
        }
        // 同源不借自己
        assertFalse(
            TranscriptBorrowRules.isBorrowCandidate(original, book("仙武帝尊")),
        )
    }

    @Test
    fun candidateScorePrefersNarratorThenAuthor() {
        val original = book(
            "三体", author = "刘慈欣", narrator = "王明军", chapterCount = 300,
        )
        val narratorSame = book(
            "三体", author = "别人", narrator = "王明军演播",
            sourceKey = "a", chapterCount = 300,
        )
        val authorSame = book(
            "三体", author = "刘慈欣著", narrator = "别人",
            sourceKey = "b", chapterCount = 300,
        )
        val neither = book("三体", sourceKey = "c", chapterCount = 300)
        assertTrue(
            TranscriptBorrowRules.candidateScore(original, narratorSame) >
                TranscriptBorrowRules.candidateScore(original, authorSame),
        )
        assertTrue(
            TranscriptBorrowRules.candidateScore(original, authorSame) >
                TranscriptBorrowRules.candidateScore(original, neither),
        )
        assertEquals(
            -1,
            TranscriptBorrowRules.candidateScore(
                original, book("三体2：黑暗森林", sourceKey = "d"),
            ),
        )
        // 「多人」泛称不算演播相同，防误认同一版本保留时间轴
        assertFalse(
            TranscriptBorrowRules.narratorMatches(
                book("三体", narrator = "多人演播"),
                book("三体", narrator = "多人", sourceKey = "a"),
            ),
        )
    }

    @Test
    fun sourcePriorityPutsLyricCapableFirst() {
        assertEquals(
            0,
            TranscriptBorrowRules.sourcePriority("某插件", listOf("搜索", "歌词")),
        )
        assertTrue(
            TranscriptBorrowRules.sourcePriority("喜马拉雅", listOf("字幕")) <
                TranscriptBorrowRules.sourcePriority("275听书", listOf("字幕")),
        )
        assertTrue(
            TranscriptBorrowRules.sourcePriority("275听书", listOf("字幕")) <
                TranscriptBorrowRules.sourcePriority("某源", emptyList()),
        )
    }

    @Test
    fun chapterMatchByEpisodeNumber() {
        val list = chapters("第1集 牢狱之灾", "第2集 税银案", "第3集 妖物")
        val match = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "002 税银案",
            originalIndex = 1,
            originalCount = 3,
        )
        assertEquals(1, match.index)
        assertEquals(BorrowChapterMatchKind.Episode, match.kind)
        // 中文集号同样对得上
        val cn = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "第二集 税银案",
            originalIndex = 1,
            originalCount = 3,
        )
        assertEquals(1, cn.index)
    }

    @Test
    fun chapterMatchByTitleWhenEpisodeOffset() {
        // 对方多算序章集号错位：章名归一化相等定位真同章
        val list = chapters("序章", "第1集 牢狱之灾", "第2集 税银案")
        val match = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "第1集 税银案",
            originalIndex = 0,
            originalCount = 2,
        )
        // 集号 1 在对方是「牢狱之灾」、章名明显不同且别处唯一同名：
        // 序章计数错位互验，以章名为准不借相邻章
        assertEquals(2, match.index)
        assertEquals(BorrowChapterMatchKind.Title, match.kind)
        // 本章无集号时章名定位
        val byTitle = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "税银案",
            originalIndex = 0,
            originalCount = 2,
        )
        assertEquals(2, byTitle.index)
        assertEquals(BorrowChapterMatchKind.Title, byTitle.kind)
        // 不做包含匹配：「妖物」不借「妖物外传」
        val contains = matchBorrowChapter(
            chapters = chapters("第1集 妖物外传"),
            originalBookTitle = "某书",
            candidateBookTitle = "某书",
            originalChapterTitle = "妖物",
            originalIndex = 0,
            originalCount = 100,
        )
        assertEquals(-1, contains.index)
    }

    @Test
    fun chapterMatchSplitEpisodeAmbiguity() {
        // 上/下分集同集号：章名分得清才借
        val list = chapters("第12集 税银案（上）", "第12集 税银案（下）")
        val lower = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "第12集 税银案（下）",
            originalIndex = 11,
            originalCount = 100,
        )
        assertEquals(1, lower.index)
        // 本章整集、对方分上下：借半章不如不借
        val whole = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "大奉打更人",
            candidateBookTitle = "大奉打更人",
            originalChapterTitle = "第12集 税银案",
            originalIndex = 11,
            originalCount = 100,
        )
        assertEquals(-1, whole.index)
        assertEquals(
            "税银案下",
            normalizeBorrowChapterTitle("大奉打更人 第12集 税银案（下）", "大奉打更人"),
        )
        assertEquals(
            "税银案",
            normalizeBorrowChapterTitle("12集 税银案", "大奉打更人"),
        )
    }

    @Test
    fun chapterMatchIndexFallbackOnlyWhenCountsClose() {
        val list = chapters("牢狱之灾", "税银案", "妖物")
        // 无集号无同名、集数一致：同序号兜底
        val fallback = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "某书",
            candidateBookTitle = "某书",
            originalChapterTitle = "无名章节",
            originalIndex = 1,
            originalCount = 3,
        )
        assertEquals(1, fallback.index)
        assertEquals(BorrowChapterMatchKind.Index, fallback.kind)
        // 集数差太多不兜底
        val far = matchBorrowChapter(
            chapters = list,
            originalBookTitle = "某书",
            candidateBookTitle = "某书",
            originalChapterTitle = "无名章节",
            originalIndex = 1,
            originalCount = 100,
        )
        assertEquals(-1, far.index)
        // 位置集号矛盾（对方错位）不兜底
        val conflict = matchBorrowChapter(
            chapters = chapters("第1集 a章", "第2集 b章", "第3集 c章"),
            originalBookTitle = "某书",
            candidateBookTitle = "某书",
            originalChapterTitle = "第99集 zzz章",
            originalIndex = 1,
            originalCount = 3,
        )
        assertEquals(-1, conflict.index)
    }

    @Test
    fun calibrateScalesTimelineWithinRatio() {
        // 本章 900 秒、借章 1000 秒，比 0.9 在 0.85..1.18 内：缩放保留 Timed
        val result = calibrateBorrowedTranscript(
            lines = timedLines(),
            localDurationSec = 900.0,
            borrowedChapterDurationSec = 1000.0,
            narratorMatches = false,
        )
        assertEquals(TranscriptKind.Timed, result.kind)
        assertFalse(result.downgraded)
        assertEquals(0.9, result.scale, 0.0001)
        assertEquals(90.0, result.lines[1].startSec, 0.0001)
        assertEquals(93.6, result.lines[1].endSec, 0.0001)
        assertEquals(896.4, result.lines[3].startSec, 0.0001)
        // 边界比值含端点
        assertEquals(
            TranscriptKind.Timed,
            calibrateBorrowedTranscript(timedLines(), 850.0, 1000.0, false).kind,
        )
        assertEquals(
            TranscriptKind.Timed,
            calibrateBorrowedTranscript(timedLines(), 1180.0, 1000.0, false).kind,
        )
        // 借章时长缺失用末行结束时间估（末行 end=1000）
        val byLastLine = calibrateBorrowedTranscript(
            lines = timedLines(),
            localDurationSec = 950.0,
            borrowedChapterDurationSec = 0.0,
            narratorMatches = false,
        )
        assertEquals(TranscriptKind.Timed, byLastLine.kind)
        assertEquals(0.95, byLastLine.scale, 0.0001)
    }

    @Test
    fun calibrateDowngradesOnDurationMismatch() {
        // 本章 600 秒、借章 1000 秒（不同演播/剪辑版）：降 Plain 不点跳
        val result = calibrateBorrowedTranscript(
            lines = timedLines(),
            localDurationSec = 600.0,
            borrowedChapterDurationSec = 1000.0,
            narratorMatches = true,
        )
        assertEquals(TranscriptKind.Plain, result.kind)
        assertTrue(result.downgraded)
        assertEquals(
            TranscriptDowngradeReason.DurationMismatch, result.downgradeReason,
        )
        assertEquals(4, result.lines.size)
        assertTrue(result.lines.all { it.startSec < 0 })
        assertEquals("第一句", result.lines[0].text)
        // 刚出界也降
        assertEquals(
            TranscriptKind.Plain,
            calibrateBorrowedTranscript(timedLines(), 849.0, 1000.0, true).kind,
        )
        assertEquals(
            TranscriptKind.Plain,
            calibrateBorrowedTranscript(timedLines(), 1181.0, 1000.0, true).kind,
        )
    }

    @Test
    fun calibrateNoDurationNeedsSameNarrator() {
        // 无本章时长：演播相同保留 Timed 原轴
        val same = calibrateBorrowedTranscript(
            lines = timedLines(),
            localDurationSec = 0.0,
            borrowedChapterDurationSec = 1000.0,
            narratorMatches = true,
        )
        assertEquals(TranscriptKind.Timed, same.kind)
        assertEquals(1.0, same.scale, 0.0001)
        assertEquals(100.0, same.lines[1].startSec, 0.0001)
        // 演播不同：降 Plain 并标注原因
        val different = calibrateBorrowedTranscript(
            lines = timedLines(),
            localDurationSec = 0.0,
            borrowedChapterDurationSec = 1000.0,
            narratorMatches = false,
        )
        assertEquals(TranscriptKind.Plain, different.kind)
        assertEquals(
            TranscriptDowngradeReason.UnknownDuration, different.downgradeReason,
        )
    }

    @Test
    fun calibratePlainStaysPlainNotDowngraded() {
        val plain = listOf(
            SubtitleLine(-1.0, -1.0, "第一段"),
            SubtitleLine(-1.0, -1.0, "第二段"),
        )
        val result = calibrateBorrowedTranscript(
            lines = plain,
            localDurationSec = 900.0,
            borrowedChapterDurationSec = 1000.0,
            narratorMatches = false,
        )
        assertEquals(TranscriptKind.Plain, result.kind)
        assertFalse(result.downgraded)
        assertEquals(plain, result.lines)
    }
}
