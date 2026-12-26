package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.AccountState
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

/** 备份导出/导入往返：书架/历史/全部设置/账号等级一个字段不能丢 */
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
                transcriptFontSp = 20,
            ),
            account = AccountState(
                nickname = "听书人",
                avatarColor = 0xFF2E6B72,
                finishedEpisodes = 42,
                taskBonus = 75,
            ),
        )
        val restored = Backup.decode(Backup.encode(data))
        assertEquals(data.shelf, restored.shelf)
        assertEquals(data.history, restored.history)
        assertEquals(data.settings, restored.settings)
        assertEquals(data.account.nickname, restored.account.nickname)
        assertEquals(data.account.avatarColor, restored.account.avatarColor)
        assertEquals(data.account.finishedEpisodes, restored.account.finishedEpisodes)
        assertEquals(data.account.taskBonus, restored.account.taskBonus)
        assertEquals(data.account.claimedTaskIds, restored.account.claimedTaskIds)
        // 旧式构造（无头像字段）解出 null：恢复时保留本机现有头像
        assertEquals(null, restored.avatarImageBase64)
    }

    @Test
    fun avatarImageRoundTripsInBackup() {
        val data = BackupData(
            shelf = emptyList(), history = emptyList(),
            settings = PlaybackSettings(),
            account = AccountState(nickname = "听友"),
            avatarImageBase64 = "aGVsbG8=",
        )
        assertEquals("aGVsbG8=", Backup.decode(Backup.encode(data)).avatarImageBase64)
        val noAvatar = data.copy(avatarImageBase64 = "")
        assertEquals("", Backup.decode(Backup.encode(noAvatar)).avatarImageBase64)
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
}
