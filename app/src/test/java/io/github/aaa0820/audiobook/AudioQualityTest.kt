package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.player.PrefetchCache
import io.github.aaa0820.audiobook.source.MusicFreeEngine
import io.github.aaa0820.audiobook.source.SourceMapping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 音质（2026-12-26 用户「可以弄个音质」）：档位映射/回退/缓存分键/接线 */
class AudioQualityTest {
    private fun src(path: String) =
        File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun musicFreeQualityOrderFallsBack() {
        // 标准先 standard 再 low；高清先 high；无损优先先 super；每档都含全部四档回退
        assertEquals(listOf("standard", "low", "high", "super"), AudioQuality.Standard.musicFreeOrder)
        assertEquals("high", AudioQuality.High.musicFreeOrder.first())
        assertEquals("super", AudioQuality.Lossless.musicFreeOrder.first())
        AudioQuality.entries.forEach {
            assertEquals(setOf("low", "standard", "high", "super"), it.musicFreeOrder.toSet())
        }
        assertEquals("标准", AudioQuality.Standard.label)
        assertEquals("无损优先", AudioQuality.Lossless.label)
    }

    @Test fun cacheKeySplitsByQualityStandardKeepsLegacy() {
        // 标准档沿用旧 key，已有缓存/下载不丢；高档加后缀不命中旧档
        assertEquals("book:3", PrefetchCache.cacheKey("book", 3, AudioQuality.Standard))
        assertEquals("book:3@high", PrefetchCache.cacheKey("book", 3, AudioQuality.High))
        assertEquals("book:3@lossless", PrefetchCache.cacheKey("book", 3, AudioQuality.Lossless))
    }

    @Test fun yqpActualQualityPassthrough() {
        val withQ = SourceMapping.mapAudio(
            null, """{"url":"https://a.b/c.m4a","quality":"高清"}""",
        )
        assertEquals("高清", withQ.actualQuality)
        val noQ = SourceMapping.mapAudio(null, """{"url":"https://a.b/c.m4a"}""")
        assertEquals("源默认", noQ.actualQuality)
    }

    @Test fun qualityMemoryPromotesLastSuccess() {
        // 记住档提前、兜底顺序保留；无记忆/记住档即首选/不在顺序里都原样
        val order = AudioQuality.Lossless.musicFreeOrder // super,high,standard,low
        assertEquals(
            listOf("standard", "super", "high", "low"),
            MusicFreeEngine.qualityOrderWithMemory(order, "standard"),
        )
        assertEquals(order, MusicFreeEngine.qualityOrderWithMemory(order, null))
        assertEquals(order, MusicFreeEngine.qualityOrderWithMemory(order, "super"))
        assertEquals(order, MusicFreeEngine.qualityOrderWithMemory(order, "ultra"))
    }

    @Test fun qualityMemoryLifecycle() {
        val memory = MusicFreeEngine.QualityMemory(maxHits = 2)
        val order = AudioQuality.Lossless.musicFreeOrder
        // 首次 super/high 失败落 standard：记住，下次 standard 首试
        memory.record("src|Lossless", order, "standard")
        assertEquals("standard", memory.orderFor("src|Lossless", order).first())
        // 按源+档位分键：别的源/别的档位不受影响
        assertEquals(order, memory.orderFor("other|Lossless", order))
        assertEquals(
            AudioQuality.Standard.musicFreeOrder,
            memory.orderFor("src|Standard", AudioQuality.Standard.musicFreeOrder),
        )
        // 命中 maxHits 次后失效重探原顺序（防锁死低档）
        memory.record("src|Lossless", order, "standard")
        assertEquals("standard", memory.orderFor("src|Lossless", order).first())
        memory.record("src|Lossless", order, "standard")
        assertEquals(order, memory.orderFor("src|Lossless", order))
        // 首选档成功清记忆；成功档换了更新记忆
        memory.record("src|Lossless", order, "high")
        assertEquals("high", memory.orderFor("src|Lossless", order).first())
        memory.record("src|Lossless", order, "super")
        assertEquals(order, memory.orderFor("src|Lossless", order))
        // 顺序外的成功值不记
        memory.record("src|Lossless", order, "ultra")
        assertEquals(order, memory.orderFor("src|Lossless", order))
    }

    @Test fun wiring() {
        val mf = src("source/MusicFreeEngine.kt")
        assertTrue(mf.contains("quality.musicFreeOrder"))
        // 音质记忆接线：按源+档位分键、成功后记录
        assertTrue(mf.contains("val memoryKey = source.key + \"|\" + quality.name"))
        assertTrue(mf.contains("qualityMemory.orderFor(memoryKey, quality.musicFreeOrder)"))
        assertTrue(mf.contains("qualityMemory.record(memoryKey, quality.musicFreeOrder, successQuality)"))
        assertTrue(mf.contains("quality: qualities[i]"))
        assertTrue(mf.contains("\"super\" -> \"无损\""))
        val qjs = src("source/QuickJsSourceEngine.kt")
        assertTrue(qjs.contains("fields.put(\"quality\", quality.name.lowercase())"))
        val decl = src("source/DeclarativeInterpreter.kt")
        assertTrue(decl.contains("vars[\"quality\"] = quality.name.lowercase()"))
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("fun setAudioQuality(quality: AudioQuality)"))
        assertTrue(vm.contains("engine.resolveAudio(source, book, chapter, settings.audioQuality)"))
        assertTrue(vm.contains("currentActualQuality = audio.actualQuality"))
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("Panel.Quality"))
        assertTrue(player.contains("实际 \${vm.currentActualQuality}"))
        val profile = src("ui/ProfileScreen.kt")
        assertTrue(profile.contains("SegmentedRow(\"音质\")"))
        assertTrue(profile.contains("移动网络慎用"))
    }
}
