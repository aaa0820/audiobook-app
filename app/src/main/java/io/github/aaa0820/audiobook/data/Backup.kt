package io.github.aaa0820.audiobook.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 本地备份（用户 2026-12-24 定）：书架 / 播放历史 / 全部设置
 * 打成一个 JSON，经系统文件选择器导出/导入，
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
            put("playerStyle", s.playerStyle.name)
            put("audioFxPreset", s.audioFxPreset)
            put("audioFxStrength", s.audioFxStrength)
            put("audioQuality", s.audioQuality.name)
            put("coverBorrow", s.coverBorrow)
            put("coverSuperRes", s.coverSuperRes)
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
        // 条数上限：异常备份塞十万条会把 Room 写爆/界面卡死
        if ((root.optJSONArray("shelf")?.length() ?: 0) > 10_000 ||
            (root.optJSONArray("history")?.length() ?: 0) > 10_000
        ) {
            throw IllegalArgumentException("备份内容过多，疑似异常文件")
        }
        val d = PlaybackSettings()
        val s = root.optJSONObject("settings") ?: JSONObject()
        val settings = PlaybackSettings(
            defaultSpeed = s.optDouble("defaultSpeed", d.defaultSpeed.toDouble())
                .takeIf { it.isFinite() }?.toFloat()?.coerceIn(0.25f, 4f) ?: d.defaultSpeed,
            skipIntroSec = s.optInt("skipIntroSec", d.skipIntroSec).coerceIn(0, 3600),
            skipOutroSec = s.optInt("skipOutroSec", d.skipOutroSec).coerceIn(0, 3600),
            autoSkipIntro = s.optBoolean("autoSkipIntro", d.autoSkipIntro),
            autoSkipOutro = s.optBoolean("autoSkipOutro", d.autoSkipOutro),
            wifiOnlyDownload = s.optBoolean("wifiOnlyDownload", d.wifiOnlyDownload),
            prefetchCount = s.optInt("prefetchCount", d.prefetchCount).coerceIn(0, 20),
            prefetchWifiOnly = s.optBoolean("prefetchWifiOnly", d.prefetchWifiOnly),
            resumeRewindSec = s.optInt("resumeRewindSec", d.resumeRewindSec).coerceIn(0, 300),
            sleepFadeOut = s.optBoolean("sleepFadeOut", d.sleepFadeOut),
            pauseOnHeadsetUnplug = s.optBoolean("pauseOnHeadsetUnplug", d.pauseOnHeadsetUnplug),
            autoPlayOnBluetooth = s.optBoolean("autoPlayOnBluetooth", d.autoPlayOnBluetooth),
            cacheLimitMb = s.optInt("cacheLimitMb", d.cacheLimitMb).coerceIn(0, 10240),
            themeMode = ThemeMode.entries.firstOrNull { it.name == s.optString("themeMode") }
                ?: d.themeMode,
            pointsSaver = s.optBoolean("pointsSaver", d.pointsSaver),
            followUpdateCount = s.optInt("followUpdateCount", d.followUpdateCount).coerceIn(0, 100),
            simultaneousPlay = s.optBoolean("simultaneousPlay", d.simultaneousPlay),
            simultaneousEnhanced = s.optBoolean("simultaneousEnhanced", d.simultaneousEnhanced),
            pauseOnBluetoothDisconnect = s.optBoolean("pauseOnBluetoothDisconnect", d.pauseOnBluetoothDisconnect),
            bluetoothNextChapter = s.optBoolean("bluetoothNextChapter", d.bluetoothNextChapter),
            nightPauseEnabled = s.optBoolean("nightPauseEnabled", d.nightPauseEnabled),
            nightPauseHour = s.optInt("nightPauseHour", d.nightPauseHour).coerceIn(0, 23),
            nightPauseMinute = s.optInt("nightPauseMinute", d.nightPauseMinute).coerceIn(0, 59),
            childLockEnabled = s.optBoolean("childLockEnabled", d.childLockEnabled),
            childLockStartHour = s.optInt("childLockStartHour", d.childLockStartHour).coerceIn(0, 23),
            childLockStartMinute = s.optInt("childLockStartMinute", d.childLockStartMinute).coerceIn(0, 59),
            childLockEndHour = s.optInt("childLockEndHour", d.childLockEndHour).coerceIn(0, 23),
            childLockEndMinute = s.optInt("childLockEndMinute", d.childLockEndMinute).coerceIn(0, 59),
            skipSilence = s.optBoolean("skipSilence", d.skipSilence),
            volumeBalance = s.optBoolean("volumeBalance", d.volumeBalance),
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
        )
        return BackupData(
            shelf = root.optJSONArray("shelf").toShelf(),
            history = root.optJSONArray("history").toHistory(),
            settings = settings,
        )
    }

    /**
     * 旧备份只有 bookId：含 "|" 时按首个 "|" 拆 sourceKey/bookUrl。
     * 一致性口径：sourceKey/bookUrl 齐全时 key 必须等于 "$sourceKey|$bookUrl"
     * （Book.id 的定义），不一致以 sourceKey/bookUrl 为准重算 key，
     * 不让错位 key 进 Room 后点书对不上源；任一为空视为坏行返回 null 丢弃
     * （无源/无地址的书恢复了也打不开）。首尾空白先 trim。
     */
    private fun JSONObject.sourceAndUrl(keyField: String): Triple<String, String, String>? {
        var sourceKey = optString("sourceKey").trim()
        var bookUrl = optString("bookUrl").trim()
        val key = optString(keyField).trim().ifEmpty { optString("bookId").trim() }
        if (sourceKey.isEmpty() && key.contains('|')) {
            sourceKey = key.substringBefore('|').trim()
            if (bookUrl.isEmpty()) bookUrl = key.substringAfter('|').trim()
        }
        if (sourceKey.isEmpty() || bookUrl.isEmpty()) return null
        if (sourceKey.any { it.isISOControl() } || bookUrl.any { it.isISOControl() }) return null
        return Triple("$sourceKey|$bookUrl", sourceKey, bookUrl)
    }

    /** 进度钳制：NaN/Infinity（optDouble 对坏值可返回）按 0，不把 NaN 写进 Room */
    private fun JSONObject.progressValue(): Float {
        val v = optDouble("progress", 0.0)
        return if (v.isFinite()) v.toFloat().coerceIn(0f, 1f) else 0f
    }

    /** 章节数/下标钳制：负数归零；已知总集数时下标不越界（越界钳到末集） */
    private fun JSONObject.chapterCountValue(): Int =
        optInt("chapterCount").coerceIn(0, MAX_BACKUP_CHAPTERS)

    private fun JSONObject.chapterIndexValue(chapterCount: Int): Int {
        val idx = optInt("chapterIndex").coerceIn(0, MAX_BACKUP_CHAPTERS)
        return if (chapterCount > 0) idx.coerceAtMost(chapterCount - 1) else idx
    }

    /** 时长/位置钳制：非负；已知时长时位置不超时长 */
    private fun JSONObject.durationValue(): Int =
        optInt("durationSec").coerceIn(0, MAX_BACKUP_DURATION_SEC)

    private fun JSONObject.positionValue(durationSec: Int): Int {
        val pos = optInt("positionSec").coerceIn(0, MAX_BACKUP_DURATION_SEC)
        return if (durationSec > 0) pos.coerceAtMost(durationSec) else pos
    }

    /**
     * 重复主键去重：同 key 多行只留 updatedAt 最大的一行（并列取后出现行，
     * 与导出顺序一致）；位置取首次出现，恢复后书架顺序不乱跳。
     */
    private fun <T> List<T>.dedupeByKey(key: (T) -> String, updatedAt: (T) -> Long): List<T> {
        val byKey = LinkedHashMap<String, T>()
        for (row in this) {
            val k = key(row)
            val prev = byKey[k]
            if (prev == null || updatedAt(row) >= updatedAt(prev)) byKey[k] = row
        }
        return byKey.values.toList()
    }

    private fun JSONArray?.toShelf(): List<ShelfEntity> {
        if (this == null) return emptyList()
        val rows = (0 until length()).mapNotNull { i ->
            val o = optJSONObject(i) ?: return@mapNotNull null
            val (key, sourceKey, bookUrl) = o.sourceAndUrl("key") ?: return@mapNotNull null
            val chapterCount = o.chapterCountValue()
            val durationSec = o.durationValue()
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
                coverColor = o.optLong("coverColor", 0xFF8A8A8A),
                intro = cleanBookIntro(o.optString("intro")),
                plays = o.optString("plays"),
                playsCount = o.optLong("playsCount").coerceAtLeast(0),
                rating = o.optString("rating"),
                updatedText = o.optString("updatedText"),
                tags = o.optString("tags"),
                chapterCount = chapterCount,
                chapterIndex = o.chapterIndexValue(chapterCount),
                chapterTitle = o.optString("chapterTitle"),
                durationSec = durationSec,
                positionSec = o.positionValue(durationSec),
                progress = o.progressValue(),
                updatedAt = o.optLong("updatedAt").coerceAtLeast(0),
            )
        }
        return rows.dedupeByKey({ it.key }, { it.updatedAt })
    }

    private fun JSONArray?.toHistory(): List<HistoryEntity> {
        if (this == null) return emptyList()
        val today = LocalDate.now().toEpochDay()
        val rows = (0 until length()).mapNotNull { i ->
            val o = optJSONObject(i) ?: return@mapNotNull null
            val (bookKey, sourceKey, bookUrl) = o.sourceAndUrl("bookKey")
                ?: return@mapNotNull null
            // 旧备份用 daysAgo 推 dayEpoch；新备份直接存 dayEpoch。
            // 未来日期/负数钳到 [0, today]，不让坏行污染统计
            val dayEpoch = when {
                o.has("dayEpoch") -> o.optLong("dayEpoch", today)
                o.has("daysAgo") -> today - o.optInt("daysAgo").coerceAtLeast(0)
                else -> today
            }.coerceIn(0, today)
            val chapterCount = o.chapterCountValue()
            val durationSec = o.durationValue()
            HistoryEntity(
                // key 与 bookKey/dayEpoch 不一致时按定义重算，同书架口径
                key = "$bookKey|$dayEpoch",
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
                coverColor = o.optLong("coverColor", 0xFF8A8A8A),
                chapterCount = chapterCount,
                chapterIndex = o.chapterIndexValue(chapterCount),
                chapterTitle = o.optString("chapterTitle"),
                durationSec = durationSec,
                positionSec = o.positionValue(durationSec),
                progress = o.progressValue(),
                listenedSec = o.optInt("listenedSec").coerceIn(0, MAX_BACKUP_LISTENED_SEC),
                updatedAt = o.optLong("updatedAt").coerceAtLeast(0),
            )
        }
        return rows.dedupeByKey({ it.key }, { it.updatedAt })
    }

    private const val MAX_BACKUP_CHAPTERS = 20_000
    private const val MAX_BACKUP_DURATION_SEC = 7 * 24 * 3600
    private const val MAX_BACKUP_LISTENED_SEC = 7 * 24 * 3600
}
