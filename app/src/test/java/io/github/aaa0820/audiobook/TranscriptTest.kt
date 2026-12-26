package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.TranscriptCodec
import io.github.aaa0820.audiobook.data.TranscriptEntry
import io.github.aaa0820.audiobook.data.TranscriptKind
import io.github.aaa0820.audiobook.data.TranscriptLogic
import io.github.aaa0820.audiobook.source.MusicFreeEngine
import io.github.aaa0820.audiobook.source.SourceMapping
import io.github.aaa0820.audiobook.source.SubtitleLine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 文稿（2026-12-26 用户「加文稿」）：三档如实区分（带时间轴/纯文本/无），
 * 当前句定位、纯文本切段、缓存编解码与 TTL、入口接线守卫。
 */
class TranscriptTest {

    private fun timed(vararg starts: Double) =
        starts.map { SubtitleLine(it, it + 3, "句$it") }

    @Test
    fun kindClassification() {
        assertEquals(TranscriptKind.Timed, TranscriptLogic.kindOf(timed(0.0, 5.0, 9.0)))
        // 纯文本段落（-1 哨兵）
        assertEquals(
            TranscriptKind.Plain,
            TranscriptLogic.kindOf(listOf(SubtitleLine(-1.0, -1.0, "第一段"))),
        )
        // 时间全挤同一秒不算可信时间轴，降 Plain 不假装能跳转
        assertEquals(TranscriptKind.Plain, TranscriptLogic.kindOf(timed(0.0, 0.0, 0.0)))
        assertEquals(TranscriptKind.Empty, TranscriptLogic.kindOf(emptyList()))
        assertEquals(
            TranscriptKind.Empty,
            TranscriptLogic.kindOf(listOf(SubtitleLine(-1.0, -1.0, "  "))),
        )
    }

    @Test
    fun currentIndexFollowsPlayback() {
        val lines = timed(2.0, 6.0, 11.0, 20.0)
        assertEquals(-1, TranscriptLogic.currentIndex(lines, 0.0))
        assertEquals(0, TranscriptLogic.currentIndex(lines, 2.0))
        // 句间空隙保持上一句高亮
        assertEquals(1, TranscriptLogic.currentIndex(lines, 10.9))
        assertEquals(3, TranscriptLogic.currentIndex(lines, 999.0))
    }

    @Test
    fun splitParagraphsForms() {
        assertEquals(
            listOf("第一段 第一行续", "第二段"),
            TranscriptLogic.splitParagraphs("第一段\n第一行续\n\n第二段"),
        )
        assertEquals(
            listOf("一行", "二行"),
            TranscriptLogic.splitParagraphs("一行\n二行"),
        )
        assertTrue(TranscriptLogic.splitParagraphs("  \n ").isEmpty())
    }

    @Test
    fun plainTextParsingYqp() {
        // 无时间戳整篇 -> Plain 段落（旧行为整批丢弃）
        val plain = SourceMapping.parseSubtitles("第一段文字。\n\n第二段文字。")
        assertEquals(2, plain.size)
        assertEquals(-1.0, plain[0].startSec, 0.001)
        assertEquals(TranscriptKind.Plain, TranscriptLogic.kindOf(plain))
        // 数组条目无时间字段 -> Plain，不落 0 秒
        val arr = SourceMapping.parseSubtitles(
            """[{"text":"段一"},{"text":"段二"}]""",
        )
        assertEquals(2, arr.size)
        assertEquals(-1.0, arr[0].startSec, 0.001)
        // 带时间轴仍 Timed
        val timedLines = SourceMapping.parseSubtitles(
            "[00:01.00]一\n[00:05.00]二\n[00:09.00]三",
        )
        assertEquals(TranscriptKind.Timed, TranscriptLogic.kindOf(timedLines))
    }

    @Test
    fun plainTextParsingMusicFree() {
        // getLyric 只给纯文本 rawLrc -> Plain 段落
        val plain = MusicFreeEngine.parseLyricResult(
            JSONObject().put("rawLrc", "第一段。\n\n第二段。"),
        )
        assertEquals(2, plain.size)
        assertEquals(-1.0, plain[0].startSec, 0.001)
        // lines 无 time -> Plain
        val lines = MusicFreeEngine.parseLyricResult(
            JSONObject(
                """{"lines":[{"lyric":"段一"},{"lyric":"段二"}]}""",
            ),
        )
        assertEquals(2, lines.size)
        assertEquals(TranscriptKind.Plain, TranscriptLogic.kindOf(lines))
    }

    @Test
    fun codecAndTtl() {
        val now = 1_700_000_000_000L
        val entry = TranscriptEntry("book|1:3", timed(0.0, 5.0, 9.0), now)
        val decoded = TranscriptCodec.decode(TranscriptCodec.encode(entry))
        assertEquals(entry.key, decoded?.key)
        assertEquals(3, decoded?.lines?.size)
        assertEquals(5.0, decoded!!.lines[1].startSec, 0.001)
        assertTrue(entry.isFresh(now + 29L * 24 * 3600 * 1000))
        assertFalse(entry.isFresh(now + 31L * 24 * 3600 * 1000))
        // 负缓存 7 天（已向其他源借过才算新鲜）
        val negative = TranscriptEntry(
            "book|1:4", emptyList(), now, borrowChecked = true,
        )
        assertTrue(negative.isFresh(now + 6L * 24 * 3600 * 1000))
        assertFalse(negative.isFresh(now + 8L * 24 * 3600 * 1000))
        // 旧版负缓存没借过：不算新鲜，进文稿页补借一次
        val legacyNegative = TranscriptEntry("book|1:5", emptyList(), now)
        assertFalse(legacyNegative.isFresh(now + 3600_000L))
        // 借稿条目编解码保留来源与降级原因（重进文稿页标注不丢）
        val borrowed = TranscriptEntry(
            key = "book|1:6",
            lines = listOf(SubtitleLine(-1.0, -1.0, "借来的段落")),
            savedAtMs = now,
            fromSourceName = "喜马拉雅",
            downgradeReason = "DurationMismatch",
            borrowChecked = true,
        )
        val borrowedDecoded = TranscriptCodec.decode(TranscriptCodec.encode(borrowed))
        assertEquals("喜马拉雅", borrowedDecoded?.fromSourceName)
        assertEquals("DurationMismatch", borrowedDecoded?.downgradeReason)
        assertTrue(borrowedDecoded?.borrowChecked == true)
        assertNull(TranscriptCodec.decode("不是JSON"))
        assertEquals(14, TranscriptLogic.clampFontSp(10))
        assertEquals(24, TranscriptLogic.clampFontSp(99))
        assertEquals(17, TranscriptLogic.clampFontSp(17))
    }

    @Test
    fun wiringGuards() {
        val root = listOf(
            File("app/src/main/java/io/github/aaa0820/audiobook"),
            File("src/main/java/io/github/aaa0820/audiobook"),
        ).first { it.exists() }
        val player = File(root, "ui/PlayerScreen.kt").readText()
        val vm = File(root, "ui/AppViewModel.kt").readText()
        // 入口：经典功能行 + 简洁更多 + 字幕点击，不重复
        assertTrue(player.contains("label = \"文稿\""))
        assertTrue(player.contains("panel = Panel.None; showTranscript = true"))
        assertTrue(player.contains("onTranscript = { showTranscript = true }"))
        assertTrue(player.contains("fun TranscriptOverlay"))
        assertTrue(player.contains("本源和其他源都没找到本章文稿"))
        assertTrue(player.contains("正在向其他源借文稿…"))
        assertTrue(player.contains("文稿来自 \$fromSource"))
        assertTrue(player.contains("版本时长不一致按纯文本显示"))
        assertTrue(player.contains("回到当前句"))
        // 进页才拉：openTranscript 计付费一次 + 缓存优先；自动字幕省积分口径不变
        assertTrue(vm.contains("fun openTranscript()"))
        assertTrue(vm.contains("transcriptCache.load(key)"))
        assertTrue(vm.contains("if (pointsSaverApplies(source)) return"))
        // 共用文稿层：本源 Empty 才借、只搜启用+免费+非本源（绝不耗积分）、
        // 逐个顺序低优先级、单源超时、借到落盘标注来源
        assertTrue(vm.contains("private suspend fun borrowTranscript("))
        assertTrue(
            vm.contains(
                "it.enabled && !it.paid && it.key != book.sourceKey && it.isJavascript",
            ),
        )
        assertTrue(vm.contains("TranscriptBorrowRules.MAX_SOURCES_TO_TRY"))
        assertTrue(vm.contains("TranscriptBorrowRules.SOURCE_TIMEOUT_MS"))
        assertTrue(vm.contains("calibrateBorrowedTranscript("))
        assertTrue(vm.contains("fromSourceName = source.name"))
    }
}
