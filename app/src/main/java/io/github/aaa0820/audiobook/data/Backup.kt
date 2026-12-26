package io.github.aaa0820.audiobook.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 本地备份（用户 2026-12-24 定）：书架 / 播放历史 / 全部设置 /
 * 假账号与等级计数打成一个 JSON，经系统文件选择器导出/导入，
 * 换机或重装能真恢复。插件包本身不进备份（源文件自己保管），
 * 备份里也不含任何密钥。
 *
 * 第二阶段书架/历史换真源形态（Room 实体全字段，含 sourceKey/bookUrl），
 * 导入后点书能按源重建 Book 续播；旧原型备份（只有 bookId）也能解，
 * bookId 含 "|" 时拆 sourceKey/bookUrl，其余字段取默认。
 */
data class BackupData(
    val shelf: List<ShelfEntity>,
    val history: List<HistoryEntity>,
    val settings: PlaybackSettings,
    val account: AccountState,
    /**
     * 自定义头像 JPEG 的 base64（随账号进备份，换机恢复头像不丢）；
     * 空串=导出时无自定义头像（恢复时清掉），null=旧备份没有此字段
     * （恢复时保留本机现有头像，不误清）。
     */
    val avatarImageBase64: String? = null,
)

object Backup {
    const val FORMAT = "audiobook-backup/v1"

    fun encode(data: BackupData): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("exportedAtMs", System.currentTimeMillis())
        root.put("shelf", JSONArray().apply {
            data.shelf.forEach { s ->
                put(JSONObject().apply {
                    put("key", s.key)
                    put("sourceKey", s.sourceKey)
                    put("bookUrl", s.bookUrl)
                    put("urlAsIs", s.urlAsIs)
                    put("title", s.title)
                    put("author", s.author)
                    put("narrator", s.narrator)
                    put("sourceName", s.sourceName)
                    put("category", s.category)
                    s.coverUrl?.let { put("coverUrl", it) }
                    put("coverColor", s.coverColor)
                    put("intro", s.intro)
                    put("plays", s.plays)
                    put("playsCount", s.playsCount)
                    put("rating", s.rating)
                    put("updatedText", s.updatedText)
                    put("tags", s.tags)
                    put("chapterCount", s.chapterCount)
                    put("chapterIndex", s.chapterIndex)
                    put("chapterTitle", s.chapterTitle)
                    put("durationSec", s.durationSec)
                    put("positionSec", s.positionSec)
                    put("progress", s.progress.toDouble())
                    put("updatedAt", s.updatedAt)
                })
            }
        })
        root.put("history", JSONArray().apply {
            data.history.forEach { h ->
                put(JSONObject().apply {
                    put("key", h.key)
                    put("bookKey", h.bookKey)
                    put("dayEpoch", h.dayEpoch)
                    put("sourceKey", h.sourceKey)
                    put("bookUrl", h.bookUrl)
                    put("urlAsIs", h.urlAsIs)
                    put("title", h.title)
                    put("author", h.author)
                    put("narrator", h.narrator)
                    put("sourceName", h.sourceName)
                    h.coverUrl?.let { put("coverUrl", it) }
                    put("coverColor", h.coverColor)
                    put("chapterCount", h.chapterCount)
                    put("chapterIndex", h.chapterIndex)
                    put("chapterTitle", h.chapterTitle)
                    put("durationSec", h.durationSec)
                    put("positionSec", h.positionSec)
                    put("progress", h.progress.toDouble())
                    put("listenedSec", h.listenedSec)
                    put("updatedAt", h.updatedAt)
                })
            }
        })
        root.put("settings", JSONObject().apply {
            val s = data.settings
            put("defaultSpeed", s.defaultSpeed.toDouble())
            put("skipIntroSec", s.skipIntroSec)
            put("skipOutroSec", s.skipOutroSec)
            put("autoSkipIntro", s.autoSkipIntro)
            put("autoSkipOutro", s.autoSkipOutro)
            put("wifiOnlyDownload", s.wifiOnlyDownload)
            put("prefetchCount", s.prefetchCount)
            put("prefetchWifiOnly", s.prefetchWifiOnly)
            put("resumeRewindSec", s.resumeRewindSec)
            put("sleepFadeOut", s.sleepFadeOut)
            put("pauseOnHeadsetUnplug", s.pauseOnHeadsetUnplug)
            put("autoPlayOnBluetooth", s.autoPlayOnBluetooth)
            put("cacheLimitMb", s.cacheLimitMb)
            put("themeMode", s.themeMode.name)
            put("miniCollapsed", s.miniCollapsed)
            put("pointsSaver", s.pointsSaver)
            put("followUpdateCount", s.followUpdateCount)
            put("simultaneousPlay", s.simultaneousPlay)
            put("simultaneousEnhanced", s.simultaneousEnhanced)
            put("pauseOnBluetoothDisconnect", s.pauseOnBluetoothDisconnect)
            put("bluetoothNextChapter", s.bluetoothNextChapter)
            put("nightPauseEnabled", s.nightPauseEnabled)
            put("nightPauseHour", s.nightPauseHour)
            put("nightPauseMinute", s.nightPauseMinute)
            put("childLockEnabled", s.childLockEnabled)
            put("childLockStartHour", s.childLockStartHour)
            put("childLockStartMinute", s.childLockStartMinute)
            put("childLockEndHour", s.childLockEndHour)
            put("childLockEndMinute", s.childLockEndMinute)
            put("skipSilence", s.skipSilence)
            put("volumeBalance", s.volumeBalance)
            put("dailyGoalMinutes", s.dailyGoalMinutes)
            put("playerStyle", s.playerStyle.name)
            put("audioFxPreset", s.audioFxPreset)
            put("audioFxStrength", s.audioFxStrength)
            put("audioQuality", s.audioQuality.name)
            put("coverBorrow", s.coverBorrow)
            put("coverSuperRes", s.coverSuperRes)
            put("transcriptFontSp", s.transcriptFontSp)
        })
        root.put("account", JSONObject().apply {
            val a = data.account
            put("nickname", a.nickname)
            put("avatarColor", a.avatarColor)
            // 头像图随备份走（base64）；null 时不写字段，与旧备份同形
            data.avatarImageBase64?.let { put("avatarImageBase64", it) }
            put("finishedEpisodes", a.finishedEpisodes)
            put("finishedToday", a.finishedToday)
            put("shelfAddedToday", a.shelfAddedToday)
            put("taskBonus", a.taskBonus)
            put("claimedTaskIds", JSONArray(a.claimedTaskIds.toList()))
            put("dayEpoch", a.dayEpoch)
        })
        return root.toString(2)
    }

    /** 解析备份；格式不对抛 IllegalArgumentException 并说明原因，不半恢复 */
    fun decode(json: String): BackupData {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalArgumentException("不是有效的备份文件（JSON 解析失败）")
        }
        if (root.optString("format") != FORMAT) {
            throw IllegalArgumentException("不是本软件的备份文件")
        }
        val d = PlaybackSettings()
        val s = root.optJSONObject("settings") ?: JSONObject()
        val settings = PlaybackSettings(
            defaultSpeed = s.optDouble("defaultSpeed", d.defaultSpeed.toDouble()).toFloat(),
            skipIntroSec = s.optInt("skipIntroSec", d.skipIntroSec),
            skipOutroSec = s.optInt("skipOutroSec", d.skipOutroSec),
            autoSkipIntro = s.optBoolean("autoSkipIntro", d.autoSkipIntro),
            autoSkipOutro = s.optBoolean("autoSkipOutro", d.autoSkipOutro),
            wifiOnlyDownload = s.optBoolean("wifiOnlyDownload", d.wifiOnlyDownload),
            prefetchCount = s.optInt("prefetchCount", d.prefetchCount),
            prefetchWifiOnly = s.optBoolean("prefetchWifiOnly", d.prefetchWifiOnly),
            resumeRewindSec = s.optInt("resumeRewindSec", d.resumeRewindSec),
            sleepFadeOut = s.optBoolean("sleepFadeOut", d.sleepFadeOut),
            pauseOnHeadsetUnplug = s.optBoolean("pauseOnHeadsetUnplug", d.pauseOnHeadsetUnplug),
            autoPlayOnBluetooth = s.optBoolean("autoPlayOnBluetooth", d.autoPlayOnBluetooth),
            cacheLimitMb = s.optInt("cacheLimitMb", d.cacheLimitMb),
            themeMode = ThemeMode.entries.firstOrNull { it.name == s.optString("themeMode") }
                ?: d.themeMode,
            miniCollapsed = s.optBoolean("miniCollapsed", d.miniCollapsed),
            pointsSaver = s.optBoolean("pointsSaver", d.pointsSaver),
            followUpdateCount = s.optInt("followUpdateCount", d.followUpdateCount),
            simultaneousPlay = s.optBoolean("simultaneousPlay", d.simultaneousPlay),
            simultaneousEnhanced = s.optBoolean("simultaneousEnhanced", d.simultaneousEnhanced),
            pauseOnBluetoothDisconnect = s.optBoolean("pauseOnBluetoothDisconnect", d.pauseOnBluetoothDisconnect),
            bluetoothNextChapter = s.optBoolean("bluetoothNextChapter", d.bluetoothNextChapter),
            nightPauseEnabled = s.optBoolean("nightPauseEnabled", d.nightPauseEnabled),
            nightPauseHour = s.optInt("nightPauseHour", d.nightPauseHour),
            nightPauseMinute = s.optInt("nightPauseMinute", d.nightPauseMinute),
            childLockEnabled = s.optBoolean("childLockEnabled", d.childLockEnabled),
            childLockStartHour = s.optInt("childLockStartHour", d.childLockStartHour),
            childLockStartMinute = s.optInt("childLockStartMinute", d.childLockStartMinute),
            childLockEndHour = s.optInt("childLockEndHour", d.childLockEndHour),
            childLockEndMinute = s.optInt("childLockEndMinute", d.childLockEndMinute),
            skipSilence = s.optBoolean("skipSilence", d.skipSilence),
            volumeBalance = s.optBoolean("volumeBalance", d.volumeBalance),
            dailyGoalMinutes = s.optInt("dailyGoalMinutes", d.dailyGoalMinutes),
            // 旧备份无此字段回退经典，不误切样式
            playerStyle = PlayerStyle.entries.firstOrNull { it.name == s.optString("playerStyle") }
                ?: d.playerStyle,
            // 旧备份无音效字段回退原声/80，不误开音效
            audioFxPreset = s.optString("audioFxPreset", d.audioFxPreset),
            audioFxStrength = s.optInt("audioFxStrength", d.audioFxStrength).coerceIn(0, 100),
            // 旧备份无音质字段回退标准，不误开高音质耗流量
            audioQuality = AudioQuality.entries.firstOrNull { it.name == s.optString("audioQuality") }
                ?: d.audioQuality,
            // 旧备份无封面增强字段回退默认开（与新装一致）
            coverBorrow = s.optBoolean("coverBorrow", d.coverBorrow),
            coverSuperRes = s.optBoolean("coverSuperRes", d.coverSuperRes),
            // 旧备份无文稿字号回退默认 17
            transcriptFontSp = TranscriptLogic.clampFontSp(s.optInt("transcriptFontSp", d.transcriptFontSp)),
        )
        val seed = AccountState()
        val a = root.optJSONObject("account") ?: JSONObject()
        val claimed = a.optJSONArray("claimedTaskIds")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } ?: seed.claimedTaskIds
        val account = AccountState(
            nickname = a.optString("nickname", seed.nickname),
            avatarColor = a.optLong("avatarColor", seed.avatarColor),
            finishedEpisodes = a.optInt("finishedEpisodes", seed.finishedEpisodes),
            finishedToday = a.optInt("finishedToday", seed.finishedToday),
            shelfAddedToday = a.optInt("shelfAddedToday", seed.shelfAddedToday),
            taskBonus = a.optInt("taskBonus", seed.taskBonus),
            claimedTaskIds = claimed,
            dayEpoch = a.optLong("dayEpoch", seed.dayEpoch),
        ).rolledToToday()
        return BackupData(
            shelf = root.optJSONArray("shelf").toShelf(),
            history = root.optJSONArray("history").toHistory(),
            settings = settings,
            account = account,
            avatarImageBase64 = if (a.has("avatarImageBase64")) {
                a.optString("avatarImageBase64")
            } else {
                null
            },
        )
    }

    /** 旧备份只有 bookId：含 "|" 时按首个 "|" 拆 sourceKey/bookUrl */
    private fun JSONObject.sourceAndUrl(keyField: String): Triple<String, String, String> {
        var sourceKey = optString("sourceKey")
        var bookUrl = optString("bookUrl")
        val key = optString(keyField).ifEmpty { optString("bookId") }
        if (sourceKey.isEmpty() && key.contains('|')) {
            sourceKey = key.substringBefore('|')
            if (bookUrl.isEmpty()) bookUrl = key.substringAfter('|')
        }
        val resolvedKey = when {
            key.isNotEmpty() && keyField == "key" -> key
            sourceKey.isNotEmpty() && bookUrl.isNotEmpty() -> "$sourceKey|$bookUrl"
            else -> key
        }
        return Triple(resolvedKey, sourceKey, bookUrl)
    }

    private fun JSONArray?.toShelf(): List<ShelfEntity> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            val o = optJSONObject(i) ?: return@mapNotNull null
            val (key, sourceKey, bookUrl) = o.sourceAndUrl("key")
            if (key.isEmpty()) return@mapNotNull null
            ShelfEntity(
                key = key,
                sourceKey = sourceKey,
                bookUrl = bookUrl,
                urlAsIs = o.optBoolean("urlAsIs"),
                title = cleanBookTitle(o.optString("title")),
                author = o.optString("author"),
                narrator = o.optString("narrator"),
                sourceName = o.optString("sourceName"),
                category = o.optString("category"),
                coverUrl = o.optString("coverUrl").ifEmpty { null },
                coverColor = o.optLong("coverColor", 0xFFC79A4B),
                intro = cleanBookIntro(o.optString("intro")),
                plays = o.optString("plays"),
                playsCount = o.optLong("playsCount"),
                rating = o.optString("rating"),
                updatedText = o.optString("updatedText"),
                tags = o.optString("tags"),
                chapterCount = o.optInt("chapterCount"),
                chapterIndex = o.optInt("chapterIndex"),
                chapterTitle = o.optString("chapterTitle"),
                durationSec = o.optInt("durationSec"),
                positionSec = o.optInt("positionSec"),
                progress = o.optDouble("progress").toFloat().coerceIn(0f, 1f),
                updatedAt = o.optLong("updatedAt"),
            )
        }
    }

    private fun JSONArray?.toHistory(): List<HistoryEntity> {
        if (this == null) return emptyList()
        val today = LocalDate.now().toEpochDay()
        return (0 until length()).mapNotNull { i ->
            val o = optJSONObject(i) ?: return@mapNotNull null
            val (bookKey, sourceKey, bookUrl) = o.sourceAndUrl("bookKey")
            if (bookKey.isEmpty()) return@mapNotNull null
            // 旧备份用 daysAgo 推 dayEpoch；新备份直接存 dayEpoch
            val dayEpoch = when {
                o.has("dayEpoch") -> o.optLong("dayEpoch", today)
                o.has("daysAgo") -> today - o.optInt("daysAgo")
                else -> today
            }
            HistoryEntity(
                key = o.optString("key").ifEmpty { "$bookKey|$dayEpoch" },
                bookKey = bookKey,
                dayEpoch = dayEpoch,
                sourceKey = sourceKey,
                bookUrl = bookUrl,
                urlAsIs = o.optBoolean("urlAsIs"),
                title = cleanBookTitle(o.optString("title")),
                author = o.optString("author"),
                narrator = o.optString("narrator"),
                sourceName = o.optString("sourceName"),
                coverUrl = o.optString("coverUrl").ifEmpty { null },
                coverColor = o.optLong("coverColor", 0xFFC79A4B),
                chapterCount = o.optInt("chapterCount"),
                chapterIndex = o.optInt("chapterIndex"),
                chapterTitle = o.optString("chapterTitle"),
                durationSec = o.optInt("durationSec"),
                positionSec = o.optInt("positionSec"),
                progress = o.optDouble("progress").toFloat().coerceIn(0f, 1f),
                listenedSec = o.optInt("listenedSec"),
                updatedAt = o.optLong("updatedAt"),
            )
        }
    }
}
