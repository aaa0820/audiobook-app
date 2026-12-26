package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.player.PrefetchCache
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

    @Test fun wiring() {
        val mf = src("source/MusicFreeEngine.kt")
        assertTrue(mf.contains("quality.musicFreeOrder"))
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
