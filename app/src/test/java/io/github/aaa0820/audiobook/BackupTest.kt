package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.data.Backup
import io.github.aaa0820.audiobook.data.BackupData
import io.github.aaa0820.audiobook.data.HistoryEntity
import io.github.aaa0820.audiobook.data.PlaybackSettings
import io.github.aaa0820.audiobook.data.PlayerStyle
import io.github.aaa0820.audiobook.data.ShelfEntity
import io.github.aaa0820.audiobook.data.ThemeMode
import io.github.aaa0820.audiobook.data.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 备份导出/导入往返：书架/历史/全部设置一个字段不能丢；旧备份账号/等级字段忽略不报错 */
class BackupTest {
    @Test
    fun roundTripKeepsEverything() {
        val data = BackupData(
            shelf = listOf(
                ShelfEntity(
                    key = "ximalaya/main|book1", sourceKey = "ximalaya/main",
                    bookUrl = "book1", urlAsIs = true, title = "书一",
                    author = "作者", narrator = "主播", sourceName = "喜马拉雅",
                    category = "小说", coverUrl = "https://example.com/c.jpg",
                    coverColor = 0xFF46536E, intro = "简介", plays = "128万",
                    playsCount = 1280000, rating = "9.2", updatedText = "更新至286集",
                    tags = "悬疑\u0001推理", chapterCount = 286, chapterIndex = 47,
                    chapterTitle = "第48集", durationSec = 1500, positionSec = 642,
                    progress = 0.166f, updatedAt = 1766500000000,
                ),
                ShelfEntity(
                    key = "lazy/main|https://example.com/b2", sourceKey = "lazy/main",
                    bookUrl = "https://example.com/b2", urlAsIs = false, title = "书二",
                    author = "", narrator = "", sourceName = "懒人", category = "",
                    coverUrl = null, coverColor = 0xFF2E6B72, intro = "", plays = "",
                    playsCount = 0, rating = "", updatedText = "", tags = "",
                    chapterCount = 10, chapterIndex = 3, chapterTitle = "第4集",
                    durationSec = 900, positionSec = 12, progress = 0.01f,
                    updatedAt = 1766400000000,
                ),
            ),
            history = listOf(
                HistoryEntity(
                    key = "ximalaya/main|book1|20447", bookKey = "ximalaya/main|book1",
                    dayEpoch = 20447, sourceKey = "ximalaya/main", bookUrl = "book1",
                    urlAsIs = true, title = "书一", author = "作者", narrator = "主播",
                    sourceName = "喜马拉雅", coverUrl = "https://example.com/c.jpg",
                    coverColor = 0xFF46536E, chapterCount = 286, chapterIndex = 47,
                    chapterTitle = "第48集", durationSec = 1500, positionSec = 642,
                    progress = 0.5f, listenedSec = 2580, updatedAt = 1766500000000,
                ),
            ),
            settings = PlaybackSettings(
                defaultSpeed = 1.5f,
                skipIntroSec = 30,
                skipOutroSec = 15,
                autoSkipIntro = false,
                autoSkipOutro = true,
                wifiOnlyDownload = false,
                prefetchCount = 5,
                prefetchWifiOnly = false,
                resumeRewindSec = 10,
                sleepFadeOut = false,
                pauseOnHeadsetUnplug = false,
                autoPlayOnBluetooth = true,
                cacheLimitMb = 1024,
                themeMode = ThemeMode.Dark,
                playerStyle = PlayerStyle.Simple,
                audioFxPreset = "theater",
                audioFxStrength = 65,
                audioQuality = AudioQuality.High,
                coverBorrow = false,
                coverSuperRes = false,
            ),
        )
        val restored = Backup.decode(Backup.encode(data))
        assertEquals(data.shelf, restored.shelf)
        assertEquals(data.history, restored.history)
        assertEquals(data.settings, restored.settings)
    }

    @Test
    fun legacyAccountFieldsIgnored() {
        // 旧备份带 account/dailyGoalMinutes：解码忽略，不报错、其余字段照常恢复
        val legacy = """{"format":"audiobook-backup/v1","shelf":[],"history":[],
            "settings":{"dailyGoalMinutes":60,"defaultSpeed":1.5},
            "account":{"nickname":"听友","avatarImageBase64":"aGVsbG8=","taskBonus":75}}"""
        val restored = Backup.decode(legacy)
        assertEquals(1.5f, restored.settings.defaultSpeed)
        assertTrue(restored.shelf.isEmpty() && restored.history.isEmpty())
    }

    @Test
    fun rejectsForeignJson() {
        try {
            Backup.decode("""{"format":"other/v1"}""")
            fail("应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("不是本软件的备份"))
        }
        try {
            Backup.decode("not json")
            fail("应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("不是有效的备份"))
        }
    }

    @Test
    fun versionCompareIsNumeric() {
        assertTrue(UpdateCheck.compareVersions("1.0.10", "1.0.9") > 0)
        assertTrue(UpdateCheck.compareVersions("1.0.9", "1.0.10") < 0)
        assertEquals(0, UpdateCheck.compareVersions("1.2.0", "1.2"))
        assertTrue(UpdateCheck.compareVersions("2.0", "1.9.9") > 0)
    }

    @Test
    fun decodeValidatesKeysDupesAndRanges() {
        // 重复主键留 updatedAt 最大行；key 与 sourceKey/bookUrl 不一致按后者重算；
        // 无源/无地址坏行丢弃；数值钳制（负数/越界/NaN 进度）
        val json = """{"format":"audiobook-backup/v1",
          "shelf":[
            {"key":"a/m|b1","sourceKey":"a/m","bookUrl":"b1","title":"旧行",
             "chapterCount":10,"chapterIndex":3,"updatedAt":100},
            {"key":"a/m|b1","sourceKey":"a/m","bookUrl":"b1","title":"新行",
             "chapterCount":10,"chapterIndex":99,"durationSec":600,
             "positionSec":9999,"progress":2.5,"playsCount":-5,"updatedAt":200},
            {"key":"错位key","sourceKey":"c/m","bookUrl":"b2","title":"错位",
             "chapterCount":-3,"chapterIndex":-1,"progress":"NaN","updatedAt":-9},
            {"key":"只有key没源","title":"坏行"},
            {"sourceKey":"d/m","bookUrl":"","title":"坏行二"},
            {"bookId":"e/m|b3","title":"旧格式"}],
          "history":[
            {"key":"乱写","bookKey":"a/m|b1","sourceKey":"a/m","bookUrl":"b1",
             "dayEpoch":99999999,"listenedSec":-10,"updatedAt":50},
            {"bookKey":"a/m|b1","sourceKey":"a/m","bookUrl":"b1",
             "daysAgo":-3,"listenedSec":120,"updatedAt":60}],
          "settings":{"defaultSpeed":99,"skipIntroSec":-5,"prefetchCount":999,
            "cacheLimitMb":-1,"followUpdateCount":-2,"nightPauseHour":25,
            "childLockEndMinute":99}}"""
        val restored = Backup.decode(json)
        assertEquals(
            listOf("a/m|b1", "c/m|b2", "e/m|b3"),
            restored.shelf.map { it.key },
        )
        val first = restored.shelf[0]
        assertEquals("新行", first.title)
        assertEquals(9, first.chapterIndex) // 已知 10 集，下标钳到末集
        assertEquals(600, first.positionSec) // 位置不超时长
        assertEquals(1f, first.progress)
        assertEquals(0L, first.playsCount)
        val second = restored.shelf[1]
        assertEquals(0, second.chapterCount)
        assertEquals(0, second.chapterIndex)
        assertEquals(0f, second.progress) // NaN 进度按 0，不写进 Room
        assertEquals(0L, second.updatedAt)
        // 历史：key 按 bookKey|dayEpoch 重算，未来日期钳到今天，
        // 两行同书同日去重留 updatedAt 大者
        assertEquals(1, restored.history.size)
        assertEquals(120, restored.history[0].listenedSec)
        assertTrue(restored.history[0].key.endsWith("|" + restored.history[0].dayEpoch))
        // 设置钳制
        assertEquals(4f, restored.settings.defaultSpeed)
        assertEquals(0, restored.settings.skipIntroSec)
        assertEquals(20, restored.settings.prefetchCount)
        assertEquals(0, restored.settings.cacheLimitMb)
        assertEquals(0, restored.settings.followUpdateCount)
        assertEquals(23, restored.settings.nightPauseHour)
        assertEquals(59, restored.settings.childLockEndMinute)
    }
}
