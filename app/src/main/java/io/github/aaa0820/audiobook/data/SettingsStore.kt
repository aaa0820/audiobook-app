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

data class PlaybackSettings(
    val defaultSpeed: Float = 1.25f,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    /** 自动识别跳片头/片尾（识别不到或置信度不够回退上面手动秒数） */
    val autoSkipIntro: Boolean = true,
    val autoSkipOutro: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    /** 预缓冲后面集数：0=关 / 1 / 3 / 5（用户 2026-12-24 定，默认 3） */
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
}
