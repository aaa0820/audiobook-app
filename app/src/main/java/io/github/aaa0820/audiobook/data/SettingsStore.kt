package io.github.aaa0820.audiobook.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

/** 深色模式：跟随系统 / 浅色 / 深色（用户 2026-12-24 定，全 App 真切换） */
enum class ThemeMode { System, Light, Dark }

/** 播放页样式（用户 2026-12-26 定再做一套）：经典=沉浸大封面（默认），简洁=封面卡片极简 */
enum class PlayerStyle { Classic, Simple }

/**
 * 音质档位（2026-12-26 用户「可以弄个音质」）：源支持哪档用哪档，不支持回退。
 * MusicFree getMediaSource(item, quality) 的 quality 取值 low/standard/high/super，
 * 按档位给尝试顺序，首个成功即实际音质；yqp 源经 ctx.quality 收到
 * standard/high/lossless，自行选址并可回传 quality 字段标实际档；
 * 声明式源模板变量 ${quality}。默认标准，不擅自多耗流量。
 */
enum class AudioQuality(val label: String, val musicFreeOrder: List<String>) {
    Standard("标准", listOf("standard", "low", "high", "super")),
    High("高清", listOf("high", "standard", "super", "low")),
    Lossless("无损优先", listOf("super", "high", "standard", "low")),
}

data class PlaybackSettings(
    val defaultSpeed: Float = 1.25f,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    /** 自动识别跳片头/片尾（识别不到或置信度不够回退上面手动秒数） */
    val autoSkipIntro: Boolean = true,
    val autoSkipOutro: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    /** 预缓冲后面集数：0=关 / 1 / 3 / 5 / 9（照参考图可调到 9 集，默认 3） */
    val prefetchCount: Int = 3,
    /** 仅 Wi-Fi 预缓冲音频；流量下只预取地址不下音频，默认开不偷跑流量 */
    val prefetchWifiOnly: Boolean = true,
    /** 续播回退秒数：0=关 / 3 / 5 / 10，接着听时往回退接上剧情，默认 5 */
    val resumeRewindSec: Int = 5,
    /** 定时结束淡出：最后 30 秒音量渐小再停，默认开 */
    val sleepFadeOut: Boolean = true,
    /** 拔耳机暂停（有线/蓝牙断开走 becoming-noisy），默认开 */
    val pauseOnHeadsetUnplug: Boolean = true,
    /** 连上蓝牙耳机/音箱自动播放，默认关（不擅自出声，用户开才生效） */
    val autoPlayOnBluetooth: Boolean = false,
    /** 预缓冲缓存上限 MB：200 / 500 / 1024 / 2048，LRU 清理最旧的，默认 500 */
    val cacheLimitMb: Int = 500,
    val themeMode: ThemeMode = ThemeMode.System,
    /** 已废弃：迷你播放器默认就是悬浮胶囊（2026-12-24），字段保留兼容旧备份 */
    val miniCollapsed: Boolean = true,
    /** 省积分模式（默认开）：只影响付费 vsaa 插件，免费源不变，见 PointsSaver */
    val pointsSaver: Boolean = true,
    /** 追更数量：每天自动刷新书架前 N 本连载并显示更新集数，0=关，默认 2 */
    val followUpdateCount: Int = 2,
    /** 同时听：和其它软件一起出声；来电/语音等暂时打断会暂停一下，默认关 */
    val simultaneousPlay: Boolean = false,
    /** 同时听增强：任何打断都不暂停（开此项同时听自动生效），默认关 */
    val simultaneousEnhanced: Boolean = false,
    /** 蓝牙断开自动暂停（与有线拔耳机分开管），默认开 */
    val pauseOnBluetoothDisconnect: Boolean = true,
    /** 蓝牙耳机下一集键；耳机太灵敏误触下一集的可关，默认开 */
    val bluetoothNextChapter: Boolean = true,
    /** 夜间暂停：到点强制暂停（默认凌晨 2:00），默认关 */
    val nightPauseEnabled: Boolean = false,
    val nightPauseHour: Int = 2,
    val nightPauseMinute: Int = 0,
    /** 儿童锁：时段内禁止播放（默认 22:30 至次日 7:00），默认关 */
    val childLockEnabled: Boolean = false,
    val childLockStartHour: Int = 22,
    val childLockStartMinute: Int = 30,
    val childLockEndHour: Int = 7,
    val childLockEndMinute: Int = 0,
    /** 跳过静音：长停顿自动快进（Media3 内置 SilenceSkipping），默认关 */
    val skipSilence: Boolean = false,
    /** 音量均衡：不同源音量差自动拉平（响度处理器），默认关 */
    val volumeBalance: Boolean = false,
    /** 每日收听目标分钟（「我的」页目标环/胶囊，15/30/60/90/120），默认 30 */
    val dailyGoalMinutes: Int = 30,
    /** 播放页样式：经典（默认，原沉浸页）/ 简洁（封面卡片极简页），设置-外观切换 */
    val playerStyle: PlayerStyle = PlayerStyle.Classic,
    /** 音效档位 id（见 AudioFxPresets，original=原声直通），默认原声不擅自改变听感 */
    val audioFxPreset: String = "original",
    /** 音效强度百分比 0..100，默认 80（照喜马定制版） */
    val audioFxStrength: Int = 80,
    /** 音质档位，默认标准省流量；源不支持自动回退，实际音质如实显示 */
    val audioQuality: AudioQuality = AudioQuality.Standard,
    /** 借封面（2026-12-26 用户拍板）：播放页原图短边<600 时去其他免费源借同书大封面，默认开 */
    val coverBorrow: Boolean = true,
    /** 封面超分：借不到时本地 Real-ESRGAN 处理一次缓存，默认开 */
    val coverSuperRes: Boolean = true,
    /** 文稿字号 sp（14..24，文稿页 A-/A+ 调节），默认 17 */
    val transcriptFontSp: Int = 17,
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val speed = floatPreferencesKey("default_speed")
        val skipIntro = intPreferencesKey("skip_intro_sec")
        val skipOutro = intPreferencesKey("skip_outro_sec")
        val autoSkipIntro = booleanPreferencesKey("auto_skip_intro")
        val autoSkipOutro = booleanPreferencesKey("auto_skip_outro")
        val wifiOnly = booleanPreferencesKey("wifi_only_download")
        val prefetchCount = intPreferencesKey("prefetch_count")
        val prefetchWifiOnly = booleanPreferencesKey("prefetch_wifi_only")
        val resumeRewind = intPreferencesKey("resume_rewind_sec")
        val sleepFadeOut = booleanPreferencesKey("sleep_fade_out")
        val pauseOnUnplug = booleanPreferencesKey("pause_on_headset_unplug")
        val autoPlayBluetooth = booleanPreferencesKey("auto_play_on_bluetooth")
        val cacheLimitMb = intPreferencesKey("cache_limit_mb")
        val themeMode = stringPreferencesKey("theme_mode")
        val miniCollapsed = booleanPreferencesKey("mini_collapsed")
        val searchHistory = stringPreferencesKey("search_history")
        val pointsSaver = booleanPreferencesKey("points_saver")
        val pointsCalls = stringPreferencesKey("points_calls_today")
        val followUpdateCount = intPreferencesKey("follow_update_count")
        val simultaneousPlay = booleanPreferencesKey("simultaneous_play")
        val simultaneousEnhanced = booleanPreferencesKey("simultaneous_enhanced")
        val pauseOnBluetoothDisconnect = booleanPreferencesKey("pause_on_bluetooth_disconnect")
        val bluetoothNextChapter = booleanPreferencesKey("bluetooth_next_chapter")
        val nightPauseEnabled = booleanPreferencesKey("night_pause_enabled")
        val nightPauseHour = intPreferencesKey("night_pause_hour")
        val nightPauseMinute = intPreferencesKey("night_pause_minute")
        val childLockEnabled = booleanPreferencesKey("child_lock_enabled")
        val childLockStartHour = intPreferencesKey("child_lock_start_hour")
        val childLockStartMinute = intPreferencesKey("child_lock_start_minute")
        val childLockEndHour = intPreferencesKey("child_lock_end_hour")
        val childLockEndMinute = intPreferencesKey("child_lock_end_minute")
        val followState = stringPreferencesKey("follow_state")
        val homeCache = stringPreferencesKey("home_cache")
        val skipSilence = booleanPreferencesKey("skip_silence")
        val volumeBalance = booleanPreferencesKey("volume_balance")
        val dailyGoalMinutes = intPreferencesKey("daily_goal_minutes")
        val playerStyle = stringPreferencesKey("player_style")
        val audioFxPreset = stringPreferencesKey("audio_fx_preset")
        val audioFxStrength = intPreferencesKey("audio_fx_strength")
        val audioQuality = stringPreferencesKey("audio_quality")
        val coverBorrow = booleanPreferencesKey("cover_borrow")
        val coverSuperRes = booleanPreferencesKey("cover_super_res")
        val transcriptFontSp = intPreferencesKey("transcript_font_sp")
    }

    private fun Preferences.toSettings(): PlaybackSettings {
        val d = PlaybackSettings()
        return PlaybackSettings(
            defaultSpeed = this[Keys.speed] ?: d.defaultSpeed,
            skipIntroSec = this[Keys.skipIntro] ?: d.skipIntroSec,
            skipOutroSec = this[Keys.skipOutro] ?: d.skipOutroSec,
            autoSkipIntro = this[Keys.autoSkipIntro] ?: d.autoSkipIntro,
            autoSkipOutro = this[Keys.autoSkipOutro] ?: d.autoSkipOutro,
            wifiOnlyDownload = this[Keys.wifiOnly] ?: d.wifiOnlyDownload,
            prefetchCount = this[Keys.prefetchCount] ?: d.prefetchCount,
            prefetchWifiOnly = this[Keys.prefetchWifiOnly] ?: d.prefetchWifiOnly,
            resumeRewindSec = this[Keys.resumeRewind] ?: d.resumeRewindSec,
            sleepFadeOut = this[Keys.sleepFadeOut] ?: d.sleepFadeOut,
            pauseOnHeadsetUnplug = this[Keys.pauseOnUnplug] ?: d.pauseOnHeadsetUnplug,
            autoPlayOnBluetooth = this[Keys.autoPlayBluetooth] ?: d.autoPlayOnBluetooth,
            cacheLimitMb = this[Keys.cacheLimitMb] ?: d.cacheLimitMb,
            themeMode = this[Keys.themeMode]
                ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                ?: d.themeMode,
            miniCollapsed = this[Keys.miniCollapsed] ?: d.miniCollapsed,
            pointsSaver = this[Keys.pointsSaver] ?: d.pointsSaver,
            followUpdateCount = this[Keys.followUpdateCount] ?: d.followUpdateCount,
            simultaneousPlay = this[Keys.simultaneousPlay] ?: d.simultaneousPlay,
            simultaneousEnhanced = this[Keys.simultaneousEnhanced] ?: d.simultaneousEnhanced,
            pauseOnBluetoothDisconnect = this[Keys.pauseOnBluetoothDisconnect]
                ?: d.pauseOnBluetoothDisconnect,
            bluetoothNextChapter = this[Keys.bluetoothNextChapter] ?: d.bluetoothNextChapter,
            nightPauseEnabled = this[Keys.nightPauseEnabled] ?: d.nightPauseEnabled,
            nightPauseHour = this[Keys.nightPauseHour] ?: d.nightPauseHour,
            nightPauseMinute = this[Keys.nightPauseMinute] ?: d.nightPauseMinute,
            childLockEnabled = this[Keys.childLockEnabled] ?: d.childLockEnabled,
            childLockStartHour = this[Keys.childLockStartHour] ?: d.childLockStartHour,
            childLockStartMinute = this[Keys.childLockStartMinute] ?: d.childLockStartMinute,
            childLockEndHour = this[Keys.childLockEndHour] ?: d.childLockEndHour,
            childLockEndMinute = this[Keys.childLockEndMinute] ?: d.childLockEndMinute,
            skipSilence = this[Keys.skipSilence] ?: d.skipSilence,
            volumeBalance = this[Keys.volumeBalance] ?: d.volumeBalance,
            dailyGoalMinutes = this[Keys.dailyGoalMinutes] ?: d.dailyGoalMinutes,
            playerStyle = this[Keys.playerStyle]
                ?.let { name -> PlayerStyle.entries.firstOrNull { it.name == name } }
                ?: d.playerStyle,
            audioFxPreset = this[Keys.audioFxPreset] ?: d.audioFxPreset,
            audioFxStrength = (this[Keys.audioFxStrength] ?: d.audioFxStrength).coerceIn(0, 100),
            audioQuality = this[Keys.audioQuality]
                ?.let { name -> AudioQuality.entries.firstOrNull { it.name == name } }
                ?: d.audioQuality,
            coverBorrow = this[Keys.coverBorrow] ?: d.coverBorrow,
            coverSuperRes = this[Keys.coverSuperRes] ?: d.coverSuperRes,
            transcriptFontSp = TranscriptLogic.clampFontSp(this[Keys.transcriptFontSp] ?: d.transcriptFontSp),
        )
    }

    val settings: Flow<PlaybackSettings> = context.dataStore.data.map { it.toSettings() }

    private fun MutablePreferences.write(next: PlaybackSettings) {
        this[Keys.speed] = next.defaultSpeed
        this[Keys.skipIntro] = next.skipIntroSec
        this[Keys.skipOutro] = next.skipOutroSec
        this[Keys.autoSkipIntro] = next.autoSkipIntro
        this[Keys.autoSkipOutro] = next.autoSkipOutro
        this[Keys.wifiOnly] = next.wifiOnlyDownload
        this[Keys.prefetchCount] = next.prefetchCount
        this[Keys.prefetchWifiOnly] = next.prefetchWifiOnly
        this[Keys.resumeRewind] = next.resumeRewindSec
        this[Keys.sleepFadeOut] = next.sleepFadeOut
        this[Keys.pauseOnUnplug] = next.pauseOnHeadsetUnplug
        this[Keys.autoPlayBluetooth] = next.autoPlayOnBluetooth
        this[Keys.cacheLimitMb] = next.cacheLimitMb
        this[Keys.themeMode] = next.themeMode.name
        this[Keys.miniCollapsed] = next.miniCollapsed
        this[Keys.pointsSaver] = next.pointsSaver
        this[Keys.followUpdateCount] = next.followUpdateCount
        this[Keys.simultaneousPlay] = next.simultaneousPlay
        this[Keys.simultaneousEnhanced] = next.simultaneousEnhanced
        this[Keys.pauseOnBluetoothDisconnect] = next.pauseOnBluetoothDisconnect
        this[Keys.bluetoothNextChapter] = next.bluetoothNextChapter
        this[Keys.nightPauseEnabled] = next.nightPauseEnabled
        this[Keys.nightPauseHour] = next.nightPauseHour
        this[Keys.nightPauseMinute] = next.nightPauseMinute
        this[Keys.childLockEnabled] = next.childLockEnabled
        this[Keys.childLockStartHour] = next.childLockStartHour
        this[Keys.childLockStartMinute] = next.childLockStartMinute
        this[Keys.childLockEndHour] = next.childLockEndHour
        this[Keys.childLockEndMinute] = next.childLockEndMinute
        this[Keys.skipSilence] = next.skipSilence
        this[Keys.volumeBalance] = next.volumeBalance
        this[Keys.dailyGoalMinutes] = next.dailyGoalMinutes
        this[Keys.playerStyle] = next.playerStyle.name
        this[Keys.audioFxPreset] = next.audioFxPreset
        this[Keys.audioFxStrength] = next.audioFxStrength.coerceIn(0, 100)
        this[Keys.audioQuality] = next.audioQuality.name
        this[Keys.coverBorrow] = next.coverBorrow
        this[Keys.coverSuperRes] = next.coverSuperRes
        this[Keys.transcriptFontSp] = TranscriptLogic.clampFontSp(next.transcriptFontSp)
    }

    suspend fun save(next: PlaybackSettings) {
        context.dataStore.edit { it.write(next) }
    }

    suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {
        context.dataStore.edit { p -> p.write(transform(p.toSettings())) }
    }

    /** 搜索历史（本地存，最多 20 条，换行分隔；可删单条/清空） */
    val searchHistory: Flow<List<String>> = context.dataStore.data.map { prefs ->
        prefs[Keys.searchHistory]?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    }

    suspend fun saveSearchHistory(list: List<String>) {
        context.dataStore.edit { it[Keys.searchHistory] = list.take(20).joinToString("\n") }
    }

    // ---- 付费插件今日调用计数（跨天清零，编解码见 PointsCallCodec）----
    // 放在 SettingsStore 同一 DataStore，单独 key，不进备份（计数无恢复价值）。

    /** 读今日计数原始串，解码/跨天判断在 VM（需注入今日日期便于测试口径一致） */
    val pointsCallsRaw: Flow<String?> = context.dataStore.data.map { it[Keys.pointsCalls] }

    suspend fun savePointsCalls(raw: String) {
        context.dataStore.edit { it[Keys.pointsCalls] = raw }
    }

    // ---- 追更状态（上次刷新日期 + 每本已知/新增集数，不进备份）----
    val followStateRaw: Flow<String?> = context.dataStore.data.map { it[Keys.followState] }

    suspend fun saveFollowState(raw: String) {
        context.dataStore.edit { it[Keys.followState] = raw }
    }

    // ---- 首页缓存（上次 discover 书目，冷启动先显后刷，不进备份）----
    val homeCacheRaw: Flow<String?> = context.dataStore.data.map { it[Keys.homeCache] }

    suspend fun saveHomeCache(raw: String) {
        context.dataStore.edit { it[Keys.homeCache] = raw }
    }
}
