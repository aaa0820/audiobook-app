package io.github.aaa0820.audiobook.player

import android.app.PendingIntent
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import androidx.media3.exoplayer.audio.SonicAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.BitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.net.HttpURLConnection
import java.net.URL
import io.github.aaa0820.audiobook.R
import io.github.aaa0820.audiobook.MainActivity
import io.github.aaa0820.audiobook.data.PlaybackGuard
import io.github.aaa0820.audiobook.data.SettingsStore
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.mediaNotificationText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放服务（真代码骨架）：Media3 MediaSessionService + ExoPlayer。
 *
 * 承担：后台播放、前台服务通知、锁屏/通知栏控制、耳机按键、倍速、断点位置。
 * UI 通过 MediaController 连接本服务（见 PlayerController），不直接持有播放器，
 * 这样杀掉界面进程播放不中断。音频请求头（防盗链 Referer 等）由
 * PlayerController 在 MediaItem 的 extras 里传，加载时注入 OkHttp 数据源。
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    /** 音量均衡处理器（设置开关实时翻 enabled，不重建播放器） */
    private val loudnessProcessor = LoudnessAudioProcessor()
    /** 音效处理器（档位/强度设置实时生效，不重建播放器） */
    private val audioFxProcessor = AudioFxProcessor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // ---- 连播过渡（借鉴 XMPro：ENDED 先由服务接，界面没人接服务兜底）----
    /** 正在解析/装载下一集：期间保持前台服务，30 秒超时自动解除 */
    @Volatile private var transitioning = false
    private var transitionTimeoutJob: kotlinx.coroutines.Job? = null
    private var fallbackJob: kotlinx.coroutines.Job? = null
    private var transitionWakeLock: android.os.PowerManager.WakeLock? = null
    /** 上次推进时刻（防误跳锁③：2 秒内不重复推进） */
    @Volatile private var lastAdvanceAtMs = 0L
    /** 服务兜底装载后的待跳片头（mediaId to 落点秒），出声后先武装守卫再 seek */
    private var fallbackIntroPending: Pair<String, Int>? = null
    /** 服务自己的预解析缓存入口（与界面共用落盘 resolved-audio.json） */
    private val servicePrefetch by lazy { PrefetchManager(this) }

    // ---- 防暂停意图看门狗（2026-12-29「不要再出现暂停」全链审计）----
    /**
     * 播放意图：用户点播放=true，用户自己暂停（界面/通知/耳机键）或
     * 定时/夜间/儿童锁等配置停播=false。焦点丢失/拔耳机/系统抑制
     * 等外部打停不改意图，看门狗据此恢复——界面被清时 VM tick 全死，
     * 恢复只能靠服务侧。判定纯逻辑见 KeepPlaying。
     */
    @Volatile private var wantPlaying = false
    @Volatile private var lastKnockReason = 0
    @Volatile private var lastKnockAtMs = 0L
    private val focusResumeAtMs = mutableListOf<Long>()
    @Volatile private var lastBluetoothRemovedAtMs = 0L
    @Volatile private var pausedByBluetooth = false
    // 设置缓存（settings collect 实时更新）：拔耳机/蓝牙/夜间/儿童锁
    @Volatile private var pauseOnHeadsetUnplug = true
    @Volatile private var pauseOnBluetoothDisconnect = true
    @Volatile private var autoPlayOnBluetooth = false
    @Volatile private var nightPauseEnabled = false
    @Volatile private var nightPauseMinute = 120
    @Volatile private var childLockEnabled = false
    @Volatile private var childLockStartMinute = 22 * 60 + 30
    @Volatile private var childLockEndMinute = 7 * 60
    @Volatile private var nightPauseFiredDate: String? = null
    // 缓冲卡死/假播放/集尾停死看门狗计数
    private var stallSec = 0
    private var stallAttempts = 0
    private var stallPosMs = -1L
    private var stallBufferedMs = -1L
    private var fakePlayingSec = 0
    private var endedSinceMs = 0L
    /** ENDED 无人接管的集（界面 handler 明确不接/兜底 giveUp 后） */
    @Volatile private var endedUnhandledMediaId: String? = null
    private var errorRecoveryJob: kotlinx.coroutines.Job? = null
    private var watchdogRunning = false
    // 服务错误恢复跨轮账本（同 mediaId 计数封顶，见 KeepPlaying）：
    // 装载成功不立即清账，真出声累计满 60 秒才清，防坏集无限循环
    private var errorRecoveryMediaId: String? = null
    private var errorRecoveryRounds = 0
    private var recoverySoundingMs = 0L
    private var recoverySoundingMediaId: String? = null
    /** 恢复失败连续跳集数（上限 2，防卡死连跳整本） */
    private var consecutiveRecoverySkips = 0
    // 集尾 giveUp 账本：同集计数+间隔放大封顶，不无限补推进
    // 服务端断点落盘账本（界面被清时看门狗自己写 shelf/history）
    private var lastProgressPersistAtMs = 0L
    private var lastPersistedMediaId: String? = null
    private var lastPersistedPositionSec = -1
    private var listenedSincePersistSec = 0
    @Volatile private var progressPersistInFlight = false
    private var giveUpMediaId: String? = null
    private var giveUpRounds = 0
    private var giveUpNextRetryAtMs = 0L
    /** 同时听焦点打停的内部暂停标记：不许被 pwr 监听误认用户暂停 */
    @Volatile private var focusInternalPause = false
    /**
     * 最近一次焦点丢失类别：同时听自管监听能分暂时/永久；
     * 普通模式 ExoPlayer 管焦点、Media3 不暴露 change，pwr
     * reason 只有 AUDIO_FOCUS_LOSS，记 Unknown 不超时抢回
     * （暂时靠焦点回来自动续，永久不互抢，见 KeepPlaying）。
     */
    @Volatile private var lastFocusLossKind =
        KeepPlaying.FocusLossKind.Unknown

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.isBluetoothAudio() }) {
                lastBluetoothRemovedAtMs = System.currentTimeMillis()
            }
        }

        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            // 连蓝牙自动播放原先只在 VM 注册，界面被清就不生效；
            // 服务侧补：蓝牙断开打停的、或设置开着且意图在播的，接回续播。
            // 手动暂停已清 pausedByBluetooth+意图（见 onExternalPause），
            // 重连不许顶起；儿童锁时段内重连不播并清待恢复标记。
            if (!addedDevices.any { it.isBluetoothAudio() }) return
            if (!::player.isInitialized) return
            val locked = childLockedNow()
            if (locked && (pausedByBluetooth || wantPlaying)) {
                pausedByBluetooth = false
                wantPlaying = false
                DiagLog.log("keepPlaying bluetoothReconnect childLocked")
                return
            }
            if (KeepPlaying.bluetoothReconnectShouldResume(
                    pausedByBluetooth = pausedByBluetooth,
                    autoPlayOnBluetooth = autoPlayOnBluetooth,
                    wantPlaying = wantPlaying,
                    childLocked = locked,
                    playWhenReady = player.playWhenReady,
                    ended = player.playbackState == Player.STATE_ENDED,
                    hasMedia = player.mediaItemCount > 0,
                )
            ) {
                pausedByBluetooth = false
                wantPlaying = true
                DiagLog.log("keepPlaying bluetoothReconnect resume")
                player.play()
            }
        }
    }

    private fun AudioDeviceInfo.isBluetoothAudio(): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    /** 当前是否儿童锁时段（看门狗停播/蓝牙重连/焦点恢复共用） */
    private fun childLockedNow(): Boolean {
        if (!childLockEnabled) return false
        val nowTime = java.time.LocalTime.now()
        return PlaybackGuard.isChildLocked(
            PlaybackGuard.minuteOfDay(nowTime.hour, nowTime.minute),
            childLockStartMinute, childLockEndMinute,
        )
    }

    /** 统一恢复音量：停播/装载/出错/暂停都走这里，不留静音残留 */
    private fun restoreVolume() {
        if (::player.isInitialized) player.volume = 1f
    }

    /** 清跳片头待跳并恢复音量（暂停/停播/切集/出错统一入口） */
    private fun clearFallbackIntroPending() {
        fallbackIntroPending = null
        restoreVolume()
    }

    /**
     * 取消 ExoPlayer 焦点待恢复：焦点暂时打停期间 pwr 已是 false，
     * 再 pause() 无状态变化、焦点管理器不更新，焦点回来它会
     * 自己续播顶起手动暂停/配置停播。关再开焦点处理让它放弃
     * 焦点并清待恢复（同时听模式自管焦点，靠标记+意图门控）。
     */
    private fun cancelPendingFocusResume() {
        if (simultaneous || !::player.isInitialized) return
        if (player.playWhenReady ||
            lastKnockReason !=
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
        ) return
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        player.setAudioAttributes(attrs, false)
        player.setAudioAttributes(attrs, true)
        lastKnockReason = 0
        DiagLog.log("keepPlaying focusPendingResume cancelled")
    }

    /**
     * 外部暂停意图（界面/通知/锁屏/耳机经转发层进来，含已暂停
     * 状态下再点暂停——pwr 无变化不发事件，原先意图不改，
     * 焦点/蓝牙回来会顶起手动暂停）：意图改停、清一切待恢复
     * 标记与跳片头待跳、恢复音量。服务内部暂停（焦点/定时/
     * 儿童锁）直连 ExoPlayer 不走这里，不误伤。
     */
    private fun onExternalPause() {
        wantPlaying = false
        pausedByBluetooth = false
        pausedByFocusLoss = false
        lastFocusLossKind = KeepPlaying.FocusLossKind.Unknown
        disarmIntroGuard()
        clearFallbackIntroPending()
        cancelPendingFocusResume()
    }

    /** 清错误恢复/连续跳集/giveUp 封顶账本（手动介入/出声满60秒） */
    private fun resetRecoveryLedgers() {
        errorRecoveryRounds = 0
        errorRecoveryMediaId = null
        recoverySoundingMs = 0L
        consecutiveRecoverySkips = 0
        giveUpRounds = 0
        giveUpMediaId = null
        giveUpNextRetryAtMs = 0L
        endedUnhandledMediaId = null
    }

    /**
     * 外部播放意图：意图改播、清待恢复标记；封顶停下后用户
     * 手动点播放清账重试，不许被旧账本立刻再封顶。
     */
    private fun onExternalPlay() {
        // 意图已在播时的自动 resume（守卫/看门狗经界面转发）
        // 不清账，防封顶额度被自动恢复刷回来；意图停着时
        // 点播放是用户介入，清账允许重试
        if (!wantPlaying) resetRecoveryLedgers()
        wantPlaying = true
        pausedByBluetooth = false
        pausedByFocusLoss = false
        // 永久丢失后用户手动点播放：类别清掉，重新正常判定
        lastFocusLossKind = KeepPlaying.FocusLossKind.Unknown
    }

    /** 服务兜底跳片头推进：静音播等缓冲到落点再 seek，
     *  位置自然到落点直接恢复音量；500ms 轮询直到处理完 */
    private fun maybeFallbackIntroSeek() {
        val pending = fallbackIntroPending ?: return
        // 静音期用户暂停/配置停播：清待跳恢复音量，缓冲追上后
        // 不许 seek+play 顶起暂停（审计项 1）
        if (KeepPlaying.introPendingShouldCancel(wantPlaying)) {
            clearFallbackIntroPending()
            DiagLog.log("serviceAdvance introPending cancelled want=false")
            return
        }
        if (player.currentMediaItem?.mediaId != pending.first) {
            clearFallbackIntroPending()
            return
        }
        // 焦点/耳机等外部打停（意图还在）：原地等恢复，不 seek+play
        // 跟焦点抢；恢复出声后轮询继续推进跳片头
        if (!player.playWhenReady) {
            mainHandler.postDelayed({ maybeFallbackIntroSeek() }, 500L)
            return
        }
        when (introSeekDecision(
            player.currentPosition / 1000f,
            player.bufferedPosition / 1000f,
            pending.second,
        )) {
            IntroSeekDecision.Wait ->
                mainHandler.postDelayed({ maybeFallbackIntroSeek() }, 500L)
            IntroSeekDecision.Unmute -> {
                fallbackIntroPending = null
                restoreVolume()
                player.play()
                DiagLog.log("serviceAdvance introUnmute target=${pending.second}")
            }
            IntroSeekDecision.Seek -> {
                if (!player.isPlaying &&
                    player.playbackState == Player.STATE_BUFFERING
                ) {
                    mainHandler.postDelayed({ maybeFallbackIntroSeek() }, 500L)
                    return
                }
                fallbackIntroPending = null
                armIntroGuard(pending.second)
                player.seekTo(pending.second * 1000L)
                player.play()
                mainHandler.postDelayed({
                    if (player.currentMediaItem?.mediaId == pending.first) {
                        restoreVolume()
                    }
                }, 1_000L)
                DiagLog.log(
                    "serviceAdvance introSeek target=${pending.second} " +
                        "buffered=${player.bufferedPosition / 1000}",
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 预缓冲缓存数据源：已预下载的集按 customCacheKey 命中 SimpleCache 秒开，
        // 未命中走 OkHttp 上游（请求头按 URL 注册表注入，见 Prefetch.kt）
        val dataSourceFactory = PrefetchCache.cacheDataSourceFactory(this)
        player = ExoPlayer.Builder(this)
            // 起播门槛：默认要攒 2.5 秒音频（重缓冲 5 秒）才出声。
            // 有声书码率低（32-64kbps），0.35 秒音频约 1.4-2.8KB 数据即可解码出声，
            // 降到 0.35/0.8 秒起播（2026-12-25 用户反馈播放慢再降一档），
            // 最小/最大缓冲 15/50 秒不变，起播后攒缓冲抗抖动不断流。
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 50_000, 350, 800)
                    .build(),
            )
            .setRenderersFactory(EnhanceRenderersFactory(this, loudnessProcessor, audioFxProcessor))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // 拔耳机暂停默认值，下面按设置实时改
            .setSeekBackIncrementMs(15_000) // 通知栏后退15秒
            .setSeekForwardIncrementMs(15_000) // 通知栏前进15秒
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        DiagLog.init(this)
        transitionEnder = endTransitionRef
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                DiagLog.log(
                    "pwr=$playWhenReady reason=$reason pos=${player.currentPosition / 1000} " +
                        "state=${player.playbackState} guardLeft=" +
                        "${introGuardRemainingSec(introGuardUntilMs, System.currentTimeMillis())}s",
                )
                if (playWhenReady) {
                    wantPlaying = true
                    pausedByBluetooth = false
                    lastFocusLossKind = KeepPlaying.FocusLossKind.Unknown
                    return
                }
                // 意图判定：用户自己暂停改意图，看门狗/守卫都不许顶起；
                // 外部打停只记 reason+时刻，意图不变、看门狗恢复。
                // 拔耳机/蓝牙按设置该停的（用户配置的意图）同样改意图停下，
                // 设置关着却被 noisy 误伤的意图不变、立即恢复。
                lastKnockReason = reason
                lastKnockAtMs = System.currentTimeMillis()
                if (reason ==
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                ) {
                    // 普通模式焦点归 ExoPlayer 管，Media3 不暴露
                    // change，暂时/永久分不开：记 Unknown，看门狗
                    // 不超时抢回（暂时焦点回来自动续，永久不互抢，
                    // 长通话不再 20 秒被抢一次）。同时听的暂时
                    // 丢失走自管监听内部暂停，不进这个 reason。
                    lastFocusLossKind = KeepPlaying.FocusLossKind.Unknown
                }
                val fromBluetooth =
                    lastKnockAtMs - lastBluetoothRemovedAtMs < 3_000
                // 同时听焦点打停的内部暂停 reason 也是 USER_REQUEST：
                // 意图不许被污染改停（焦点永不回来时看门狗还要救），
                // 待恢复标记 pausedByFocusLoss 已由焦点监听立好
                if (focusInternalPause &&
                    KeepPlaying.isUserPauseReason(reason)
                ) {
                    focusInternalPause = false
                    DiagLog.log("keepPlaying focusInternalPause want kept")
                    return
                }
                when {
                    KeepPlaying.isUserPauseReason(reason) -> {
                        // 用户暂停：清待恢复标记+跳片头待跳、恢复音量，
                        // 焦点/蓝牙回来与静音轮询都不许顶起
                        onExternalPause()
                        return
                    }
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY &&
                        !KeepPlaying.resumeImmediatelyAfterKnock(
                            reason, fromBluetooth, pauseOnHeadsetUnplug,
                            pauseOnBluetoothDisconnect, enhanced,
                        ) -> {
                        wantPlaying = false
                        pausedByBluetooth = fromBluetooth
                        disarmIntroGuard()
                        clearFallbackIntroPending()
                        DiagLog.log(
                            "keepPlaying noisyPause bluetooth=$fromBluetooth",
                        )
                        return
                    }
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM ->
                        return
                }
                if (System.currentTimeMillis() >= introGuardUntilMs) return
                // 位置已越过落点+5秒守卫已完成：isPlaying 事件只在落点
                // 附近发一次，越过 +5 不再发，只靠它解除会让 90 秒窗内
                // 通知栏暂停被强制恢复（审查修复）
                if (introGuardPastLanding(
                        player.currentPosition / 1000f, introGuardTargetSec,
                    )
                ) {
                    disarmIntroGuard()
                    return
                }
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
                // 焦点丢失守卫不抢：暂时打断焦点回来自动续
                // （同时听暂时丢失另有看门狗 20 秒封顶抢回），
                // 永久丢失等用户手动；通话中守卫不许 1.5 秒
                // 就把声音抢回来
                if (reason ==
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                ) return
                if (introGuardResumes >= INTRO_GUARD_MAX_RESUMES) return
                introGuardResumes++
                val delayMs = 300L
                DiagLog.log("serviceGuard forcePlay #$introGuardResumes reason=$reason delay=$delayMs")
                mainHandler.postDelayed({
                    if (wantPlaying &&
                        System.currentTimeMillis() < introGuardUntilMs &&
                        !player.playWhenReady
                    ) {
                        player.play()
                    }
                }, delayMs)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    if (endedSinceMs == 0L) {
                        endedSinceMs = System.currentTimeMillis()
                    }
                } else {
                    endedSinceMs = 0L
                    if (playbackState == Player.STATE_READY) {
                        stallSec = 0
                        stallAttempts = 0
                    }
                }
                when (playbackState) {
                    // 服务先接 ENDED：界面在就交回界面 advance，
                    // 界面已被清掉就凭队列快照自己连播（见 handleEnded）
                    Player.STATE_ENDED -> handleEnded()
                    // 下一集装载就绪/停播：过渡结束，解除前台保持
                    Player.STATE_READY, Player.STATE_IDLE -> endTransition()
                }
                // 守卫巡检：武装时 pwr 已 false 不会再发事件，靠状态变化+延迟复查救回；
                // 焦点打停的不巡检抢回（暂时等焦点回来自动续，永久等手动）
                if (System.currentTimeMillis() < introGuardUntilMs && !player.playWhenReady &&
                    playbackState != Player.STATE_ENDED &&
                    introGuardResumes < INTRO_GUARD_MAX_RESUMES &&
                    lastKnockReason !=
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                ) {
                    mainHandler.postDelayed({
                        if (wantPlaying &&
                            System.currentTimeMillis() < introGuardUntilMs &&
                            !player.playWhenReady &&
                            player.playbackState != Player.STATE_ENDED &&
                            introGuardResumes < INTRO_GUARD_MAX_RESUMES &&
                            !introGuardPastLanding(
                                player.currentPosition / 1000f, introGuardTargetSec,
                            )
                        ) {
                            introGuardResumes++
                            DiagLog.log("serviceGuard patrolPlay #$introGuardResumes state=${player.playbackState}")
                            player.play()
                        }
                    }, 800L)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // 服务兜底静音起播失败：清待跳并恢复音量，下一集/手动
                // 重播不许带着 0 音量出声（审查修复）
                if (fallbackIntroPending != null) {
                    clearFallbackIntroPending()
                }
                DiagLog.log(
                    "playerError code=${error.errorCode} " +
                        "collector=${PlaybackQueueBridge.hasEndedCollector()} " +
                        "want=$wantPlaying pos=${player.currentPosition / 1000}",
                )
                // 界面在：VM 自愈重试+自动换源接管，服务不抢。
                // 界面已被清：原先无人处理、错误即停播到用户回来；
                // 服务凭取址闭包同集重新取址重试（退避表），
                // 还失败跳下一集续播，不停死在坏集上。
                if (!PlaybackQueueBridge.hasEndedCollector() && wantPlaying) {
                    serviceErrorRecovery()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // 服务兜底跳片头：缓冲追上落点才 seek（与界面侧同一
                // 口径，seek 进未缓冲区间会 BUFFERING 停在落点像暂停）
                if (isPlaying) maybeFallbackIntroSeek()
                if (isPlaying && introGuardUntilMs > 0 &&
                    player.currentPosition / 1000 >= introGuardTargetSec + 5
                ) {
                    DiagLog.log("serviceGuard done pos=${player.currentPosition / 1000}")
                    disarmIntroGuard()
                }
            }
        })

        // 五键通知：默认 provider 只保留自定义命令按钮、Player 命令按钮
        // （±15）会被过滤只剩三键（2026-12-28 真机截图），故 ±15 走
        // 自定义命令 + 自订 provider 固定五键顺序
        setMediaNotificationProvider(FiveButtonNotificationProvider(this))
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        mediaSession = MediaSession.Builder(
            this,
            ChapterForwardingPlayer(
                player,
                onExternalPlay = { onExternalPlay() },
                onExternalPause = { onExternalPause() },
                onExternalLoadOrStop = {
                    // 外部装载/停播统一恢复音量+清服务待跳：
                    // 界面跳片头静音在装载后由界面自己再设 0
                    clearFallbackIntroPending()
                },
            ) { chapterJumpHandler ?: { d -> serviceJump(d) } },
        )
            .setSessionActivity(openApp)
            .setBitmapLoader(ArtworkBitmapLoader())
            .setCallback(SessionCallback())
            // 通知栏/锁屏控键：后退15 / 上一集 / 播放暂停(系统) / 下一集 / 前进15。
            // 单集队列里默认上一集/下一集命令不可用（截图只剩两个键即此因），
            // 上下集走自定义命令回 UI 侧 jumpChapter 解析同集直链；
            // ±15 走 Player 命令 + 上面 15 秒增量，服务内真生效。
            .setMediaButtonPreferences(mediaButtonPreferences())
            .build()

        // 拔耳机暂停开关（设置页）实时生效：关掉后拔耳机不暂停、走扬声器
        scope.launch {
            SettingsStore(this@PlaybackService).settings.collect { settings ->
                bluetoothNextChapter = settings.bluetoothNextChapter
                // 跳过静音（Media3 内置处理器开关）+ 音量均衡，设置改了立即生效
                player.skipSilenceEnabled = settings.skipSilence
                loudnessProcessor.enabled = settings.volumeBalance
                audioFxProcessor.presetId = settings.audioFxPreset
                audioFxProcessor.strengthPercent = settings.audioFxStrength
                pauseOnHeadsetUnplug = settings.pauseOnHeadsetUnplug
                pauseOnBluetoothDisconnect =
                    settings.pauseOnBluetoothDisconnect
                autoPlayOnBluetooth = settings.autoPlayOnBluetooth
                nightPauseEnabled = settings.nightPauseEnabled
                nightPauseMinute = PlaybackGuard.minuteOfDay(
                    settings.nightPauseHour, settings.nightPauseMinute,
                )
                childLockEnabled = settings.childLockEnabled
                childLockStartMinute = PlaybackGuard.minuteOfDay(
                    settings.childLockStartHour, settings.childLockStartMinute,
                )
                childLockEndMinute = PlaybackGuard.minuteOfDay(
                    settings.childLockEndHour, settings.childLockEndMinute,
                )
                // noisy 一个开关管有线+蓝牙两类：任一设置开着就先停，
                // 停错的那类由意图看门狗按设备类型立即恢复（见 pwr 监听）；
                // 两个都关/增强模式不暂停
                player.setHandleAudioBecomingNoisy(
                    (settings.pauseOnHeadsetUnplug ||
                        settings.pauseOnBluetoothDisconnect) &&
                        !settings.simultaneousEnhanced,
                )
                applyAudioFocusMode(settings.simultaneousPlay, settings.simultaneousEnhanced)
                PrefetchCache.setMaxCacheBytes(settings.cacheLimitMb * 1024L * 1024L)
            }
        }
        scope.launch {
            SettingsStore(this@PlaybackService).nightPauseFiredDate.collect {
                nightPauseFiredDate = it
            }
        }
        (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            ?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
        startKeepPlayingWatchdog()
    }

    @Volatile private var bluetoothNextChapter: Boolean = true
    private var simultaneous: Boolean = false
    private var enhanced: Boolean = false
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByFocusLoss: Boolean = false


    /**
     * 防暂停看门狗（每秒）：界面在不在都跑，VM tick 死了服务照样救。
     * 救四类停死：①外部打停后意图还在却没恢复（焦点永不回来/
     * noisy 误伤/系统抑制）；②假播放（READY/IDLE 不出声）；
     * ③缓冲卡死分级自愈；④集尾 ENDED 无人接管停死。
     * 同时执行分钟定时/夜间暂停/儿童锁的服务侧停播（原先只在
     * VM tick，界面被清定时永不触发、播过头）。
     * 用户自己暂停/配置停播已改意图，看门狗绝不顶起。
     */
    private fun startKeepPlayingWatchdog() {
        if (watchdogRunning) return
        watchdogRunning = true
        mainHandler.post(object : Runnable {
            override fun run() {
                if (!watchdogRunning) return
                runCatching { keepPlayingTick() }
                    .onFailure {
                        DiagLog.log("keepPlaying tickFailed ${it.message}")
                    }
                mainHandler.postDelayed(this, 1_000L)
            }
        })
    }

    /**
     * 服务端断点落盘：原先进度只靠 VM flushProgress（播放中每 5 秒），
     * 界面被系统清掉后服务连播几小时，shelf/history 断点停在界面
     * 被清那一刻，进程再被杀就回退到旧集旧位置。界面不在
     * （endedHandler 已注销）时看门狗每 15 秒自己落盘，暂停时
     * 位置变化补落一次；界面在时不写——收听秒数 VM 在记，
     * 两边都写会把 listenedSec 双记。口径与 VM flushProgress 一致：
     * 书架只更新已有行，历史按「书+天」累加实际收听秒数。
     */
    private fun persistProgressIfUiGone(snapshot: QueueSnapshot?, now: Long) {
        if (PlaybackQueueBridge.hasEndedCollector()) {
            // 界面在：VM 负责落盘与收听计数，服务账本清零不双记
            listenedSincePersistSec = 0
            return
        }
        if (snapshot == null || snapshot.shelfKey.isEmpty()) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        if (mediaId != snapshot.currentMediaId) return
        if (player.isPlaying) listenedSincePersistSec++
        val positionSec = (player.currentPosition / 1000L).toInt().coerceAtLeast(0)
        val due = serviceProgressPersistDue(
            nowMs = now,
            lastPersistAtMs = lastProgressPersistAtMs,
            intervalMs = PROGRESS_PERSIST_INTERVAL_MS,
            isPlaying = player.isPlaying,
            positionSec = positionSec,
            lastPersistedPositionSec = lastPersistedPositionSec,
            sameMedia = mediaId == lastPersistedMediaId,
        )
        if (!due || progressPersistInFlight) return
        val chapter = snapshot.chapters.getOrNull(snapshot.chapterIndex)
        val durationSec = when {
            player.duration > 0 -> (player.duration / 1000L).toInt()
            else -> chapter?.durationSec ?: 0
        }
        val chapterCount = maxOf(snapshot.knownTotal, snapshot.chapters.size)
        val listenedDelta = listenedSincePersistSec
        listenedSincePersistSec = 0
        lastProgressPersistAtMs = now
        lastPersistedMediaId = mediaId
        lastPersistedPositionSec = positionSec
        progressPersistInFlight = true
        scope.launch(Dispatchers.IO) {
            try {
                val db = io.github.aaa0820.audiobook.data.AppDatabase
                    .get(this@PlaybackService)
                db.shelfDao().get(snapshot.shelfKey)?.let { existing ->
                    db.shelfDao().upsert(
                        existing.copy(
                            sourceKey = snapshot.sourceKey,
                            bookUrl = snapshot.bookUrl,
                            urlAsIs = snapshot.urlAsIs,
                            sourceName = snapshot.sourceName,
                            chapterCount = chapterCount,
                            chapterIndex = snapshot.chapterIndex,
                            chapterTitle = chapter?.title ?: existing.chapterTitle,
                            durationSec = durationSec,
                            positionSec = positionSec,
                            progress = bookProgressFraction(
                                snapshot.chapterIndex, positionSec,
                                durationSec, chapterCount,
                            ),
                            updatedAt = now,
                        ),
                    )
                }
                val day = java.time.LocalDate.now().toEpochDay()
                val historyKey = "${snapshot.shelfKey}|$day"
                val old = db.historyDao().get(historyKey)
                // 删历史墓碑：同集不写回，进下一集解除
                val historyDeleted =
                    PlaybackQueueBridge.deletedHistoryShelfKey ==
                        snapshot.shelfKey &&
                        PlaybackQueueBridge.deletedHistoryChapter ==
                        snapshot.chapterIndex
                if (!historyDeleted &&
                    PlaybackQueueBridge.deletedHistoryShelfKey ==
                    snapshot.shelfKey
                ) {
                    PlaybackQueueBridge.deletedHistoryShelfKey = null
                }
                if (!historyDeleted && (old != null || listenedDelta > 0)) {
                    db.historyDao().upsert(
                        io.github.aaa0820.audiobook.data.HistoryEntity(
                            key = historyKey,
                            bookKey = snapshot.shelfKey,
                            dayEpoch = day,
                            sourceKey = snapshot.sourceKey,
                            bookUrl = snapshot.bookUrl,
                            urlAsIs = snapshot.urlAsIs,
                            title = snapshot.bookTitle,
                            author = snapshot.author,
                            narrator = snapshot.narrator,
                            sourceName = snapshot.sourceName,
                            coverUrl = snapshot.coverUrl,
                            coverColor = snapshot.coverColor,
                            chapterCount = chapterCount,
                            chapterIndex = snapshot.chapterIndex,
                            chapterTitle = chapter?.title ?: "",
                            durationSec = durationSec,
                            positionSec = positionSec,
                            progress = chapterProgressFraction(
                                positionSec, durationSec,
                            ),
                            listenedSec = (old?.listenedSec ?: 0) + listenedDelta,
                            updatedAt = now,
                        ),
                    )
                }
            } catch (t: Throwable) {
                DiagLog.log("progressPersist failed ${t.message}")
            } finally {
                progressPersistInFlight = false
            }
        }
    }

    private fun keepPlayingTick() {
        if (!::player.isInitialized || player.mediaItemCount == 0) return
        val now = System.currentTimeMillis()
        val snapshot = PlaybackQueueBridge.snapshot
        persistProgressIfUiGone(snapshot, now)

        // ---- 恢复账本清账：真出声累计满 60 秒才清 ----
        // 装载成功/刚出声几秒又报错不算真恢复，不刷回封顶额度；
        // 换集重新累计（新集的账本按新 mediaId 记）
        val soundingId = player.currentMediaItem?.mediaId
        if (soundingId != recoverySoundingMediaId) {
            recoverySoundingMediaId = soundingId
            recoverySoundingMs = 0L
        }
        if (player.isPlaying) {
            recoverySoundingMs += 1_000L
            if (KeepPlaying.errorRecoveryClears(recoverySoundingMs) &&
                (errorRecoveryRounds > 0 || consecutiveRecoverySkips > 0 ||
                    giveUpRounds > 0)
            ) {
                DiagLog.log(
                    "keepPlaying recoveryLedger cleared sounding60s " +
                        "rounds=$errorRecoveryRounds skips=$consecutiveRecoverySkips",
                )
                errorRecoveryRounds = 0
                errorRecoveryMediaId = null
                consecutiveRecoverySkips = 0
                giveUpRounds = 0
                giveUpMediaId = null
                giveUpNextRetryAtMs = 0L
            }
        }

        // ---- 配置停播（服务侧）：分钟定时/夜间/儿童锁 ----
        // 被焦点/耳机打停（pwr=false）时也要执行：只查 pwr 的话
        // 儿童锁时段内焦点一回来/蓝牙一重连就顶起播
        if (wantPlaying) {
            val deadline = snapshot?.sleepDeadlineMs ?: 0L
            if (deadline > 0 && now >= deadline) {
                wantPlaying = false
                // 截止时刻消费掉，防每秒重复触发；VM 若在，它的
                // 倒计时归零也会停一次，无害
                if (snapshot != null) {
                    PlaybackQueueBridge.publish(
                        snapshot.copy(sleepDeadlineMs = 0L),
                    )
                }
                DiagLog.log("keepPlaying sleepDeadline stop")
                clearFallbackIntroPending()
                cancelPendingFocusResume()
                player.pause()
                return
            }
            val nowTime = java.time.LocalTime.now()
            val nowMinute = PlaybackGuard.minuteOfDay(
                nowTime.hour, nowTime.minute,
            )
            if (childLockedNow()) {
                wantPlaying = false
                pausedByBluetooth = false
                pausedByFocusLoss = false
                DiagLog.log("keepPlaying childLock stop")
                clearFallbackIntroPending()
                cancelPendingFocusResume()
                player.pause()
                return
            }
            if (nightPauseEnabled &&
                PlaybackGuard.isNightPauseMinute(nowMinute, nightPauseMinute)
            ) {
                val today = java.time.LocalDate.now().toString()
                if (nightPauseFiredDate != today) {
                    nightPauseFiredDate = today
                    wantPlaying = false
                    scope.launch {
                        runCatching {
                            SettingsStore(this@PlaybackService)
                                .saveNightPauseFiredDate(today)
                        }
                    }
                    DiagLog.log("keepPlaying nightPause stop")
                    clearFallbackIntroPending()
                    cancelPendingFocusResume()
                    player.pause()
                    return
                }
            }
        }

        // ---- 集尾停死：ENDED 无人接管满 8 秒补推进 ----
        if (player.playbackState == Player.STATE_ENDED) {
            fakePlayingSec = 0
            stallSec = 0
            if (!wantPlaying || transitioning ||
                errorRecoveryJob?.isActive == true ||
                fallbackJob?.isActive == true
            ) return
            val mediaId = player.currentMediaItem?.mediaId ?: return
            if (endedSinceMs == 0L) endedSinceMs = now
            if (now - endedSinceMs < 8_000) return
            if (snapshot?.stopAfterThis == true) {
                wantPlaying = false
                clearFallbackIntroPending()
                DiagLog.log("keepPlaying ended sleepStop")
                return
            }
            val canAdvance = snapshot != null &&
                snapshot.currentMediaId == mediaId &&
                (snapshot.hasNext || snapshot.mayHaveMoreBeyondLoaded)
            // giveUp 账本：同集轮间隔放大未到/已封顶不补推进，
            // 不无限取址耗电（用户手动播放清账，见 onExternalPlay）
            if (endedUnhandledMediaId == mediaId &&
                giveUpMediaId == mediaId &&
                (KeepPlaying.giveUpExhausted(giveUpRounds) ||
                    now < giveUpNextRetryAtMs)
            ) return
            when {
                // 界面明确不接/兜底 giveUp 后停死：服务补推进
                endedUnhandledMediaId == mediaId && canAdvance -> {
                    endedUnhandledMediaId = null
                    endedSinceMs = now
                    DiagLog.log("keepPlaying endedUnhandled advance")
                    beginTransition()
                    fallbackAdvance(snapshot, mediaId)
                }
                // 界面不在且快照对得上却没推进（事件丢失等）：补推进
                !PlaybackQueueBridge.hasEndedCollector() && canAdvance -> {
                    endedSinceMs = now
                    DiagLog.log("keepPlaying endedNoCollector advance")
                    beginTransition()
                    fallbackAdvance(snapshot, mediaId)
                }
                // 真末尾：意图收掉，不再每秒空转判定
                snapshot != null && snapshot.currentMediaId == mediaId &&
                    !snapshot.hasNext && !snapshot.mayHaveMoreBeyondLoaded -> {
                    wantPlaying = false
                    clearFallbackIntroPending()
                    DiagLog.log("keepPlaying ended trueEnd")
                }
            }
            return
        }

        if (!wantPlaying) {
            fakePlayingSec = 0
            stallSec = 0
            stallAttempts = 0
            return
        }

        // ---- 外部打停未恢复：意图还在、pwr 被打停 ----
        if (!player.playWhenReady) {
            fakePlayingSec = 0
            val fromBluetooth = now - lastBluetoothRemovedAtMs < 3_000
            val resumeNow = KeepPlaying.resumeImmediatelyAfterKnock(
                lastKnockReason, fromBluetooth, pauseOnHeadsetUnplug,
                pauseOnBluetoothDisconnect, enhanced,
            ) || (
                lastKnockReason ==
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS &&
                    // 只有已知暂时丢失（同时听自管监听）才 20 秒
                    // 封顶抢回；永久/未知不抢（见 FocusLossKind）
                    KeepPlaying.focusResumeDue(
                        lastKnockAtMs, now, focusResumeAtMs,
                        lastFocusLossKind,
                    )
                ) || (
                // 无记录的打停（服务重建/事件丢失）：停满 10 秒恢复
                lastKnockReason == 0 && lastKnockAtMs > 0 &&
                    now - lastKnockAtMs >= 10_000
                )
            if (resumeNow && !transitioning) {
                if (lastKnockReason ==
                    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                ) {
                    focusResumeAtMs.add(now)
                    focusResumeAtMs.removeAll {
                        now - it >= KeepPlaying.FOCUS_RESUME_WINDOW_MS
                    }
                }
                DiagLog.log(
                    "keepPlaying resumeKnock reason=$lastKnockReason " +
                        "stoppedSec=${(now - lastKnockAtMs) / 1000}",
                )
                lastKnockReason = 0
                player.play()
            }
            return
        }

        // ---- 假播放：pwr=true 却不出声（READY 被按住/IDLE 媒体丢）----
        if (!player.isPlaying &&
            player.playbackState != Player.STATE_BUFFERING
        ) {
            fakePlayingSec++
            if (KeepPlaying.fakePlayingDue(fakePlayingSec)) {
                fakePlayingSec = 0
                DiagLog.log(
                    "keepPlaying fakePlaying state=${player.playbackState}",
                )
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                player.play()
            }
        } else {
            fakePlayingSec = 0
        }

        // ---- 缓冲卡死：位置与缓冲都不前进才算卡死 ----
        if (player.playbackState == Player.STATE_BUFFERING &&
            !player.isPlaying
        ) {
            val pos = player.currentPosition
            val buffered = player.bufferedPosition
            if (pos == stallPosMs && buffered == stallBufferedMs) {
                stallSec++
            } else {
                stallSec = 0
                stallAttempts = 0
                stallPosMs = pos
                stallBufferedMs = buffered
            }
            when (KeepPlaying.stallAction(stallSec, stallAttempts)) {
                KeepPlaying.StallAction.Wait -> Unit
                KeepPlaying.StallAction.Resume -> {
                    stallAttempts++
                    DiagLog.log(
                        "keepPlaying stall resume pos=${pos / 1000} " +
                            "buffered=${buffered / 1000}",
                    )
                    player.play()
                }
                KeepPlaying.StallAction.Reload -> {
                    stallAttempts++
                    DiagLog.log(
                        "keepPlaying stall reload pos=${pos / 1000} " +
                            "buffered=${buffered / 1000}",
                    )
                    // 同媒体同位置重装重拉流，救连接半死；
                    // 不 seek 到未缓冲位置之外，落点就是当前位置
                    player.currentMediaItem?.let { item ->
                        // 装载统一恢复音量；跳片头静音待跳同集除外
                        if (fallbackIntroPending?.first != item.mediaId) {
                            restoreVolume()
                        }
                        player.setMediaItem(item, pos)
                        player.prepare()
                        player.play()
                    }
                }
                KeepPlaying.StallAction.Reresolve -> {
                    stallAttempts++
                    DiagLog.log(
                        "keepPlaying stall reresolve pos=${pos / 1000} " +
                            "buffered=${buffered / 1000}",
                    )
                    // 界面在也救：卡死无 error 事件，VM 侧只有 resume
                    serviceErrorRecovery(allowCollector = true)
                }
            }
        } else {
            stallSec = 0
            stallAttempts = 0
            stallPosMs = -1L
            stallBufferedMs = -1L
        }
    }

    /** 恢复封顶停下：意图收掉+恢复音量，用户手动播放清账重试 */
    private fun stopRecoveryCapped(reason: String) {
        DiagLog.log("keepPlaying recoveryCapped stop reason=$reason")
        wantPlaying = false
        pausedByBluetooth = false
        pausedByFocusLoss = false
        clearFallbackIntroPending()
        cancelPendingFocusResume()
        player.pause()
        endTransition()
    }

    /**
     * 服务侧错误/卡死恢复（界面没人接时）：同集失效旧地址、凭
     * 取址闭包重新取址装载到出错位置，退避重试；全失败跳下一集
     * 续播（坏集不停死整本书）。界面回来接管/用户暂停/切集即停。
     * 同集跨轮计数封顶（见 KeepPlaying.ERROR_RECOVERY_MAX_ROUNDS）。
     */
    private fun serviceErrorRecovery(allowCollector: Boolean = false) {
        if (errorRecoveryJob?.isActive == true) return
        if (!wantPlaying) return
        val mediaId = player.currentMediaItem?.mediaId ?: return
        // 跨轮账本按 mediaId 记：换集清轮数，连续跳集数不清
        // （跳集链正是跨集累计），出声满 60 秒/手动播放才清
        if (errorRecoveryMediaId != mediaId) {
            errorRecoveryMediaId = mediaId
            errorRecoveryRounds = 0
        }
        if (!KeepPlaying.errorRecoveryAllowed(errorRecoveryRounds)) {
            // 同集恢复轮数封顶：不再无限重取址。能跳下一集就跳
            // （连续跳集上限内），跳满/无下一集停下等用户
            val snapshot = PlaybackQueueBridge.snapshot
            val canSkip = snapshot != null &&
                snapshot.currentMediaId == mediaId &&
                (snapshot.hasNext || snapshot.mayHaveMoreBeyondLoaded) &&
                !snapshot.stopAfterThis &&
                (allowCollector ||
                    !PlaybackQueueBridge.hasEndedCollector())
            DiagLog.log(
                "keepPlaying errorRecovery capped rounds=$errorRecoveryRounds " +
                    "skips=$consecutiveRecoverySkips canSkip=$canSkip",
            )
            if (canSkip &&
                KeepPlaying.recoverySkipAllowed(consecutiveRecoverySkips)
            ) {
                beginTransition()
                fallbackAdvance(snapshot, mediaId, recoverySkip = true)
            } else {
                stopRecoveryCapped("errorRounds")
            }
            return
        }
        val snapshot = PlaybackQueueBridge.snapshot
        val parsed = parseServiceMediaKey(mediaId)
        val bookId = snapshot?.takeIf { it.currentMediaId == mediaId }
            ?.bookId ?: parsed?.first ?: return
        val index = snapshot?.takeIf { it.currentMediaId == mediaId }
            ?.chapterIndex ?: parsed?.second ?: return
        val quality = snapshot?.quality
            ?: io.github.aaa0820.audiobook.data.AudioQuality.Standard
        val posMs = player.currentPosition.coerceAtLeast(0L)
        val resolver = PlaybackQueueBridge.addressResolver ?: return
        errorRecoveryRounds++
        val recoveryRound = errorRecoveryRounds
        beginTransition()
        errorRecoveryJob = scope.launch {
            // 跨轮退避：第 2/3 轮先等网络/源恢复再取址
            val roundDelayMs =
                KeepPlaying.errorRecoveryRoundDelayMs(recoveryRound)
            if (roundDelayMs > 0) delay(roundDelayMs)
            var recovered = false
            for ((attempt, delaySec) in
                KeepPlaying.ERROR_RETRY_DELAYS_SEC.withIndex()) {
                if (attempt > 0) delay(delaySec * 1_000L)
                if (!wantPlaying ||
                    player.currentMediaItem?.mediaId != mediaId
                ) break
                // 界面已回来：VM 自愈/换源接管，服务不抢（缓冲卡死
                // 无 error 事件时 allowCollector 例外，VM 救不了卡死）
                if (!allowCollector &&
                    PlaybackQueueBridge.hasEndedCollector()) break
                withContext(Dispatchers.IO) {
                    runCatching {
                        servicePrefetch.invalidateResolved(
                            bookId, index, quality, keepAudioCache = true,
                        )
                    }
                }
                val audio = runCatching {
                    withContext(
                        io.github.aaa0820.audiobook.source.JsPriority.High,
                    ) { resolver(bookId, index) }
                }.getOrNull()
                DiagLog.log(
                    "keepPlaying errorRecovery attempt=${attempt + 1} " +
                        "idx=$index ok=${audio != null}",
                )
                if (audio == null) continue
                if (!wantPlaying ||
                    player.currentMediaItem?.mediaId != mediaId
                ) break
                PrefetchCache.registerHeaders(audio.url, audio.headers)
                // 装载统一恢复音量；跳片头静音待跳同集除外
                if (fallbackIntroPending?.first != mediaId) {
                    restoreVolume()
                }
                val title = snapshot?.chapters?.getOrNull(index)?.title
                    ?: "第${index + 1}集"
                player.setMediaItem(
                    mediaItem(
                        mediaId, audio.url, title,
                        snapshot?.bookTitle ?: "", snapshot?.coverUrl,
                        mediaId,
                    ),
                    posMs,
                )
                player.prepare()
                player.play()
                recovered = true
                break
            }
            val skipWanted = !recovered && wantPlaying &&
                player.currentMediaItem?.mediaId == mediaId &&
                (allowCollector ||
                    !PlaybackQueueBridge.hasEndedCollector()) &&
                snapshot != null && snapshot.currentMediaId == mediaId &&
                (snapshot.hasNext || snapshot.mayHaveMoreBeyondLoaded) &&
                !snapshot.stopAfterThis
            when {
                skipWanted && KeepPlaying.recoverySkipAllowed(
                    consecutiveRecoverySkips,
                ) -> {
                    // 同集救不回：跳下一集续播并留日志，不停死在坏集；
                    // 连续跳集计数在真正装载下一集时累计（见 fallbackAdvance）
                    DiagLog.log(
                        "keepPlaying errorRecovery skipNext idx=$index " +
                            "skips=$consecutiveRecoverySkips",
                    )
                    fallbackAdvance(snapshot, mediaId, recoverySkip = true)
                }
                skipWanted -> {
                    // 连续跳满 2 集仍救不回：整源/整网坏了，停下
                    // 不连跳整本，用户手动播放清账
                    stopRecoveryCapped("consecutiveSkips")
                }
                else -> endTransition()
            }
        }
    }

    /** mediaId（bookId:idx[@quality]）解析，与 VM parseMediaKey 同口径 */
    private fun parseServiceMediaKey(mediaId: String): Pair<String, Int>? {
        val base = mediaId.substringBefore('@')
        val sep = base.lastIndexOf(':')
        if (sep <= 0) return null
        val index = base.substring(sep + 1).toIntOrNull() ?: return null
        if (index < 0) return null
        return base.substring(0, sep) to index
    }

    /**
     * 同时听：不让 ExoPlayer 独占焦点，自己以可混音方式申请；
     * 来电/语音等暂时打断（TRANSIENT）暂停、回来续播，其它软件播放不抢停。
     * 增强：完全不申请焦点、忽略一切打断。都关：恢复 ExoPlayer 独占焦点。
     */
    private fun applyAudioFocusMode(simultaneousPlay: Boolean, simultaneousEnhanced: Boolean) {
        val nextSimultaneous = simultaneousPlay || simultaneousEnhanced
        if (nextSimultaneous == simultaneous && simultaneousEnhanced == enhanced) return
        simultaneous = nextSimultaneous
        enhanced = simultaneousEnhanced
        // 切焦点模式后旧类别作废，按新模式重新判定
        lastFocusLossKind = KeepPlaying.FocusLossKind.Unknown
        // 切换模式时正被焦点打停：保留待恢复，申请到焦点/切回
        // ExoPlayer 独占后立即续播，不因切开关停死
        pausedByFocusLoss = wantPlaying && !player.playWhenReady &&
            player.mediaItemCount > 0 &&
            player.playbackState != Player.STATE_ENDED
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        if (!simultaneous) {
            player.setAudioAttributes(attrs, true)
            if (KeepPlaying.focusGainShouldResume(
                    pausedByFocusLoss, wantPlaying, childLockedNow(),
                )
            ) {
                pausedByFocusLoss = false
                player.play()
            } else if (childLockedNow()) {
                pausedByFocusLoss = false
                wantPlaying = false
            }
            return
        }
        player.setAudioAttributes(attrs, false)
        if (enhanced) {
            // 增强忽略一切打断：正被焦点打停的立即续播，
            // 不等看门狗 20 秒；手动暂停/儿童锁不顶起
            if (KeepPlaying.focusGainShouldResume(
                    pausedByFocusLoss, wantPlaying, childLockedNow(),
                )
            ) {
                pausedByFocusLoss = false
                player.play()
            } else if (childLockedNow()) {
                pausedByFocusLoss = false
                wantPlaying = false
            }
            return
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        // 只暂停意图在播的：用户已手动暂停时不立
                        // 待恢复标记，焦点回来不顶起手动暂停。
                        // 内部暂停立标记，pwr 监听不误认用户暂停
                        // 污染 wantPlaying（焦点永不回来靠看门狗救）
                        if (wantPlaying && player.playWhenReady) {
                            pausedByFocusLoss = true
                            focusInternalPause = true
                            // 自管监听拿得到 change：记暂时丢失，
                            // 焦点回来自动续；永不回来靠看门狗
                            // 20 秒封顶抢回（保留原口径）
                            lastFocusLossKind =
                                KeepPlaying.focusLossKind(change)
                            lastKnockReason = Player
                                .PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                            lastKnockAtMs = System.currentTimeMillis()
                            // 标记由 pwr 监听消费；万一事件丢失，
                            // 下一次外部暂停经转发层先改意图，
                            // 标记被吞也不影响手动暂停生效
                            player.pause()
                        }
                    }
                    // CAN_DUCK 是「可以压低音量继续播」，原先和暂时丢失
                    // 一样暂停，同时听被通知音/导航播报一打就停；
                    // 同时听本意一起出声，不暂停也不动音量
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Unit
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        // 永久丢失（其他 App 抢占）：本来在播的按
                        // 同时听不暂停，一起出声；暂时打断后升级
                        // 为永久丢失的，不再待恢复——清标记+打停
                        // 记录+意图，看门狗 20 秒不抢回、焦点回来
                        // 也不自动续，等用户手动点播放，不与
                        // 其他 App 互抢（2026-12-29 架构修复 D，
                        // 原先保留标记靠看门狗抢回）
                        lastFocusLossKind =
                            KeepPlaying.FocusLossKind.Permanent
                        if (pausedByFocusLoss) {
                            pausedByFocusLoss = false
                            wantPlaying = false
                            lastKnockReason = 0
                            lastKnockAtMs = 0L
                            clearFallbackIntroPending()
                            DiagLog.log(
                                "keepPlaying focusLossPermanent noGrab",
                            )
                        }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        // 永久丢失已清待恢复标记，焦点回来也不
                        // 自动续（等手动）；暂时丢失才走下面续播
                        lastFocusLossKind =
                            KeepPlaying.FocusLossKind.Unknown
                        // 焦点回来只续焦点打停的那次：期间手动
                        // 暂停已清标记+意图，不顶起；儿童锁不播
                        if (KeepPlaying.focusGainShouldResume(
                                pausedByFocusLoss, wantPlaying,
                                childLockedNow(),
                            )
                        ) {
                            pausedByFocusLoss = false
                            player.play()
                        } else if (pausedByFocusLoss && childLockedNow()) {
                            pausedByFocusLoss = false
                            wantPlaying = false
                            DiagLog.log(
                                "keepPlaying focusGain childLocked",
                            )
                        }
                    }
                }
            }
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)
    }

    /**
     * STATE_ENDED 服务先接（借鉴 XMPro）：防误跳三道锁过后，
     * 界面还在（endedHandler 已注册）就交回界面 advance——目录末尾
     * 刷新、定时停、真末尾明示、换源全在界面侧，服务不抢；
     * 界面已被系统清掉没人接，服务凭队列快照自己解析下一集播
     * （预解析/已缓冲优先，miss 凭桥上闭包真走源解析，3 次重试），不再停在集尾。
     */
    private fun handleEnded() {
        // 暂停不推进：用户已暂停（拖到集尾/集尾暂停）ENDED 不交
        // 界面也不兜底连播；真播完意图仍在播，不受影响
        if (!wantPlaying) {
            DiagLog.log("serviceEnded paused noAdvance")
            clearFallbackIntroPending()
            endTransition()
            return
        }
        val mediaId = player.currentMediaItem?.mediaId
        val snapshot = PlaybackQueueBridge.snapshot
        val now = System.currentTimeMillis()
        val sinceStartMs = if (snapshot != null && snapshot.currentMediaId == mediaId) {
            now - snapshot.startedAtMs
        } else {
            Long.MAX_VALUE / 2
        }
        // 锁①集ID对上：事件集须与队列快照当前集一致（无快照时以
        // 事件集为准，界面接管侧还会再核 mediaKeyLoaded）
        if (!AdvanceLocks.endedAccepted(
                mediaId, snapshot?.currentMediaId ?: mediaId,
                sinceStartMs, lastAdvanceAtMs, now,
                wantPlaying = wantPlaying,
            )
        ) {
            DiagLog.log(
                "serviceEnded rejected id=$mediaId sinceStartMs=$sinceStartMs " +
                    "lastAdvanceAgoMs=${now - lastAdvanceAtMs}",
            )
            // 锁②起播宽限内被拒：真播完的集延迟复查补推进，不丢连播；
            // 锁③重复推进被拒不复查（已有人推进过）
            if (sinceStartMs < AdvanceLocks.START_GRACE_MS) {
                scope.launch {
                    delay(AdvanceLocks.START_GRACE_MS + 200)
                    if (player.playbackState == Player.STATE_ENDED &&
                        player.currentMediaItem?.mediaId == mediaId
                    ) {
                        handleEnded()
                    }
                }
            }
            return
        }
        val hasCollector = PlaybackQueueBridge.hasEndedCollector()
        DiagLog.log(
            "serviceEnded id=$mediaId hasNext=${snapshot?.hasNext} collector=$hasCollector",
        )
        if (snapshot?.hasNext == true ||
            snapshot?.mayHaveMoreBeyondLoaded == true || !hasCollector
        ) beginTransition()
        if (hasCollector) {
            // 界面在先交界面（目录刷新/定时/换源全套在界面侧）；
            // 返回 false 多半是切集迟到事件不抢，但若播放器仍停在
            // 这集 ENDED（界面认领失败/状态对不上），看门狗 8 秒后
            // 补推进，不让它停死在集尾（防暂停审计）
            if (PlaybackQueueBridge.endedHandler?.invoke(mediaId!!) == true) {
                lastAdvanceAtMs = now
                endedUnhandledMediaId = null
            } else {
                endedUnhandledMediaId = mediaId
                endTransition()
            }
            return
        }
        fallbackAdvance(snapshot, mediaId!!)
    }

    /**
     * 界面没人接时的服务兜底连播：下一集地址缓存优先、miss 真走源
     * 解析（3 次重试）装载播放。[recoverySkip]=错误/卡死恢复跳集，
     * 真正装载时计入连续跳集上限，且界面在时也不放弃（卡死无
     * error 事件，界面救不了，放弃就停死在坏集）。
     */
    private fun fallbackAdvance(
        snapshot: QueueSnapshot?,
        endedMediaId: String,
        recoverySkip: Boolean = false,
    ) {
        // 暂停不推进（ENDED/恢复跳集共用门控）
        if (!wantPlaying) {
            DiagLog.log("serviceAdvance paused noAdvance")
            clearFallbackIntroPending()
            endTransition()
            return
        }
        // giveUp 已封顶的同集不再重试取址，用户手动播放清账
        if (giveUpMediaId == endedMediaId &&
            KeepPlaying.giveUpExhausted(giveUpRounds)
        ) {
            stopRecoveryCapped("giveUp")
            return
        }
        if (snapshot == null || snapshot.currentMediaId != endedMediaId ||
            (!snapshot.hasNext && !snapshot.mayHaveMoreBeyondLoaded) ||
            snapshot.stopAfterThis
        ) {
            DiagLog.log(
                "serviceAdvance giveUp snapshot=${snapshot != null} " +
                    "hasNext=${snapshot?.hasNext} stopAfter=${snapshot?.stopAfterThis}",
            )
            // 定时集数到/真末尾是配置停播：意图收掉看门狗不顶起；
            // 快照对不上不收意图，看门狗集尾判定再处理
            if (snapshot != null &&
                snapshot.currentMediaId == endedMediaId
            ) {
                wantPlaying = false
                clearFallbackIntroPending()
            }
            endTransition()
            return
        }
        lastAdvanceAtMs = System.currentTimeMillis()
        val next = snapshot.nextIndex
        // 已加载目录之外（部分前缀/旧缓存）：章节信息未知，
        // 取址闭包拉新目录确认有这集才解析得到，标题先占位
        val chapter = snapshot.chapters.getOrNull(next)
            ?: ChapterLite("第${next + 1}集", 0)
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            var audio: ChapterAudio? = null
            for (attempt in 1..3) {
                audio = withContext(Dispatchers.IO) {
                    runCatching {
                        servicePrefetch.peekResolved(
                            snapshot.bookId, next,
                            PrefetchManager.ADDRESS_TTL_MS, snapshot.quality,
                        ) ?: servicePrefetch.cachedAudio(
                            snapshot.bookId, next, snapshot.quality,
                        ) ?: servicePrefetch.partiallyCachedAudio(
                            snapshot.bookId, next, 0, chapter.durationSec,
                            snapshot.quality,
                        )
                    }.getOrNull()
                }
                if (audio != null) break
                // 预取缓存 miss 不再干等重试同一空表（2026-12-29 日志
                // 399 集 miss 三次 giveUp）：凭桥上取址闭包真走源解析，
                // 这是实际要播的下一集、与界面推进同口径；High 优先级
                // 不排在后台预取后面。解析成功已 storeResolved 落盘
                val resolver = PlaybackQueueBridge.addressResolver
                if (resolver != null) {
                    audio = runCatching {
                        withContext(
                            io.github.aaa0820.audiobook.source.JsPriority.High,
                        ) { resolver(snapshot.bookId, next) }
                    }.getOrNull()
                    DiagLog.log(
                        "serviceAdvance resolveViaSource next=$next " +
                            "ok=${audio != null}",
                    )
                    if (audio != null) break
                }
                DiagLog.log("serviceAdvance resolve miss attempt=$attempt next=$next")
                if (attempt < 3) delay(1_500L * attempt)
            }
            // 3 次约 4.5 秒就 giveUp 时网络抖一下就断播：退避拉长
            // 继续真解析（约 50 秒覆盖切网/源站慢），用户暂停/切集即停
            if (audio == null) {
                for (delayMs in KeepPlaying.ADVANCE_RETRY_DELAYS_MS) {
                    delay(delayMs)
                    if (!wantPlaying ||
                        player.currentMediaItem?.mediaId != endedMediaId ||
                        (!recoverySkip &&
                            PlaybackQueueBridge.hasEndedCollector())
                    ) break
                    val resolver = PlaybackQueueBridge.addressResolver
                        ?: break
                    audio = runCatching {
                        withContext(
                            io.github.aaa0820.audiobook.source.JsPriority.High,
                        ) { resolver(snapshot.bookId, next) }
                    }.getOrNull()
                    DiagLog.log(
                        "serviceAdvance resolveRetry next=$next " +
                            "ok=${audio != null}",
                    )
                    if (audio != null) break
                }
            }
            if (audio == null) {
                // 最后兜底：过期旧地址也试播——不少 CDN 直链寿命远超
                // 10 分钟 TTL，试播成功就不断播；真失效播放报错停下，
                // 与停在集尾同结果，不比 giveUp 更差
                audio = withContext(Dispatchers.IO) {
                    runCatching {
                        servicePrefetch.peekResolved(
                            snapshot.bookId, next,
                            PrefetchManager.RESOLVED_DISK_MAX_AGE_MS,
                            snapshot.quality,
                        )
                    }.getOrNull()
                }
                if (audio != null) {
                    DiagLog.log("serviceAdvance staleAddress next=$next")
                }
            }
            if (audio == null) {
                // 源解析也拿不到：标记无人接管，看门狗按放大间隔
                // 补推进（网络恢复即续播）；计数封顶后停下，
                // 不无限取址，用户手动播放清账
                if (giveUpMediaId != endedMediaId) {
                    giveUpMediaId = endedMediaId
                    giveUpRounds = 0
                }
                giveUpRounds++
                giveUpNextRetryAtMs = System.currentTimeMillis() +
                    KeepPlaying.giveUpRetryDelayMs(giveUpRounds)
                DiagLog.log(
                    "serviceAdvance giveUp noAddress next=$next " +
                        "round=$giveUpRounds",
                )
                endedUnhandledMediaId = endedMediaId
                endedSinceMs = System.currentTimeMillis()
                if (KeepPlaying.giveUpExhausted(giveUpRounds) &&
                    !PlaybackQueueBridge.hasEndedCollector()
                ) {
                    wantPlaying = false
                    clearFallbackIntroPending()
                    DiagLog.log("serviceAdvance giveUp capped stop")
                }
                endTransition()
                return@launch
            }
            // 解析期间界面已回来接管（重开 App）：不抢推进防双跳，
            // 界面 tick ENDED 兜底会接续（恢复跳集除外，见函数头）
            if (!recoverySkip && PlaybackQueueBridge.hasEndedCollector()) {
                endTransition()
                return@launch
            }
            // 解析期间用户已手动切集/暂停/停播：不许覆盖、不推进
            if (!wantPlaying ||
                player.currentMediaItem?.mediaId != endedMediaId
            ) {
                endTransition()
                return@launch
            }
            val nextMediaId = PrefetchCache.cacheKey(
                snapshot.bookId, next, snapshot.quality,
            )
            // 跳片头落点安全化：进片尾区/越集尾就不跳（与界面同口径简化版）
            val intro = snapshot.introSec.takeIf {
                it > 0 && (chapter.durationSec <= 0 || it < chapter.durationSec - 10)
            } ?: 0
            PrefetchCache.registerHeaders(audio.url, audio.headers)
            // 装载统一音量：跳片头静音起播，否则恢复 1 不留残留
            if (intro > 0) player.volume = 0f else restoreVolume()
            if (recoverySkip) consecutiveRecoverySkips++
            giveUpRounds = 0
            giveUpMediaId = null
            giveUpNextRetryAtMs = 0L
            endedUnhandledMediaId = null
            player.setMediaItem(
                mediaItem(
                    nextMediaId, audio.url, chapter.title,
                    snapshot.bookTitle, snapshot.coverUrl, nextMediaId,
                ),
                0L,
            )
            player.prepare()
            player.play()
            fallbackIntroPending = if (intro > 0) nextMediaId to intro else null
            // 快照前移一集：界面仍不在时再播完还能继续兜底连播
            PlaybackQueueBridge.publish(
                snapshot.copy(
                    currentMediaId = nextMediaId,
                    chapterIndex = next,
                    sleepLeft = if (snapshot.sleepLeft > 0) {
                        snapshot.sleepLeft - 1
                    } else {
                        0
                    },
                    startedAtMs = System.currentTimeMillis(),
                ),
            )
            DiagLog.log("serviceAdvance playing next=$next intro=$intro")
            // 滚动预解析后面两集地址：界面在时预取窗口每集前移，
            // 界面没了服务推进后不补窗口、连播几集就耗尽（399 集
            // giveUp 根因）。只预解析地址不下音频（不偷跑流量、
            // 不与界面 DownloadManager 双实例抢缓存），Low 优先级
            // 不抢当前集；付费省积分/prefetch=false 不提前取址，
            // 定时剩余集数之外的不解析（播不到的不白取）
            if (snapshot.prefetchAllowed) {
                val resolver = PlaybackQueueBridge.addressResolver
                val sleepLeftAfter = if (snapshot.sleepLeft > 0) {
                    snapshot.sleepLeft - 1
                } else {
                    0
                }
                if (resolver != null) {
                    scope.launch {
                        // 让当前集先起播攒缓冲，与界面预取同口径晚 3 秒
                        delay(PrefetchManager.PREFETCH_START_DELAY_MS)
                        for (ahead in 1..2) {
                            val idx = next + ahead
                            if (idx !in snapshot.chapters.indices) break
                            if (sleepLeftAfter in 1..ahead) break
                            // 界面已回来：预取窗口归界面 schedule 管，
                            // 服务不再重复取址堵 JS 队列；快照已作废/
                            // 换书（关胶囊/切书）同样停，不白取址
                            if (PlaybackQueueBridge.hasEndedCollector()) break
                            if (PlaybackQueueBridge.snapshot?.bookId !=
                                snapshot.bookId
                            ) break
                            val ok = runCatching {
                                withContext(
                                    io.github.aaa0820.audiobook.source
                                        .JsPriority.Low,
                                ) { resolver(snapshot.bookId, idx) }
                            }.getOrNull() != null
                            DiagLog.log(
                                "serviceAdvance preResolve idx=$idx ok=$ok",
                            )
                        }
                    }
                }
            }
            // 不做「5 秒没出声就 seek」兜底：seek 进未缓冲区间正是
            // 374 集停在落点像暂停的元凶。静音继续播等缓冲追上，
            // maybeFallbackIntroSeek 500ms 轮询到落点才 seek/恢复音量；
            // 出错时 onPlayerError 恢复音量，不永久静音。
        }
    }

    /** 过渡期保持前台+唤醒锁，30 秒超时自动解除防常驻耗电 */
    private fun beginTransition() {
        transitioning = true
        runCatching {
            val lock = transitionWakeLock ?: run {
                val pm = getSystemService(Context.POWER_SERVICE)
                    as? android.os.PowerManager
                pm?.newWakeLock(
                    android.os.PowerManager.PARTIAL_WAKE_LOCK,
                    "audiobook:track_transition",
                )?.apply { setReferenceCounted(false) }
                    ?.also { transitionWakeLock = it }
            }
            lock?.acquire(TRANSITION_TIMEOUT_MS)
        }
        transitionTimeoutJob?.cancel()
        transitionTimeoutJob = scope.launch {
            // 解析退避拉长后 30 秒可能还没解析完：兜底/恢复任务
            // 还在跑、或界面接管推进仍停在集尾解析/换源，就续期
            // 保持前台，不让系统冻结解析断连播（封顶见
            // KeepPlaying.transitionRenewDue）
            var renewals = 0
            while (true) {
                delay(TRANSITION_TIMEOUT_MS)
                if (fallbackJob?.isActive == true ||
                    errorRecoveryJob?.isActive == true ||
                    KeepPlaying.transitionRenewDue(
                        wantPlaying,
                        player.playbackState == Player.STATE_ENDED,
                        renewals,
                    )
                ) {
                    renewals++
                    runCatching {
                        transitionWakeLock?.acquire(TRANSITION_TIMEOUT_MS)
                    }
                    DiagLog.log("serviceAdvance transition extend")
                    continue
                }
                break
            }
            DiagLog.log("serviceAdvance transition timeout")
            endTransition()
        }
        // 立即刷新通知把服务顶回前台（解析下一集期间不被系统冻结）
        mediaSession?.let { onUpdateNotification(it, true) }
    }

    private val endTransitionRef: () -> Unit = { endTransition() }

    private fun endTransition() {
        if (!transitioning) return
        transitioning = false
        transitionTimeoutJob?.cancel()
        transitionTimeoutJob = null
        runCatching {
            if (transitionWakeLock?.isHeld == true) transitionWakeLock?.release()
        }
    }

    /**
     * 过渡期（解析下一集）保持前台：播完瞬间 playWhenReady 变假，
     * 默认逻辑会退前台，锁屏/后台策略可能冻结解析导致连播断掉。
     */
    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) {
        super.onUpdateNotification(session, startInForegroundRequired || transitioning)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 划掉任务时没在播且意图已停才停服务；在播/过渡中保留；
        // 被焦点打停但意图还在的也保留，看门狗恢复不被划掉杀掉
        if (((!player.playWhenReady && !wantPlaying && !transitioning)) ||
            player.mediaItemCount == 0
        ) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        focusRequest?.let {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .abandonAudioFocusRequest(it)
        }
        fallbackJob?.cancel()
        errorRecoveryJob?.cancel()
        watchdogRunning = false
        runCatching {
            (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                ?.unregisterAudioDeviceCallback(audioDeviceCallback)
        }
        endTransition()
        mainHandler.removeCallbacksAndMessages(null)
        scope.cancel()
        if (mediaSession != null) {
            mediaSession?.run {
                player.release()
                release()
            }
        } else if (::player.isInitialized) {
            player.release()
        }
        if (transitionEnder === endTransitionRef) transitionEnder = null
        mediaSession = null
        super.onDestroy()
    }

    /**
     * 界面不在时通知/锁屏/耳机上下集：原先 handler 未注册直接吞掉，
     * 后台按下一集没反应像停播。服务凭快照+取址闭包自己装载目标集，
     * 跳片头/快照前移与兜底连播同口径；目标不存在（已是首/末集且
     * 已知无更多）不动当前集。
     */
    private fun serviceJump(delta: Int) {
        val snapshot = PlaybackQueueBridge.snapshot ?: return
        val currentId = player.currentMediaItem?.mediaId ?: return
        if (snapshot.currentMediaId != currentId) return
        val target = snapshot.chapterIndex + delta
        if (target < 0) return
        if (target !in snapshot.chapters.indices &&
            !(delta > 0 && target < snapshot.knownTotal)
        ) return
        val resolver = PlaybackQueueBridge.addressResolver ?: return
        if (childLockedNow()) {
            DiagLog.log("keepPlaying serviceJump childLocked")
            return
        }
        // 手动跳集是用户介入：意图改播并清恢复封顶账本
        resetRecoveryLedgers()
        wantPlaying = true
        pausedByBluetooth = false
        pausedByFocusLoss = false
        beginTransition()
        fallbackJob?.cancel()
        fallbackJob = scope.launch {
            val chapter = snapshot.chapters.getOrNull(target)
                ?: ChapterLite("第${target + 1}集", 0)
            var audio: ChapterAudio? = withContext(Dispatchers.IO) {
                runCatching {
                    servicePrefetch.peekResolved(
                        snapshot.bookId, target,
                        PrefetchManager.ADDRESS_TTL_MS, snapshot.quality,
                    ) ?: servicePrefetch.cachedAudio(
                        snapshot.bookId, target, snapshot.quality,
                    )
                }.getOrNull()
            }
            if (audio == null) {
                audio = runCatching {
                    withContext(
                        io.github.aaa0820.audiobook.source.JsPriority.High,
                    ) { resolver(snapshot.bookId, target) }
                }.getOrNull()
            }
            DiagLog.log(
                "keepPlaying serviceJump delta=$delta target=$target " +
                    "ok=${audio != null}",
            )
            if (audio == null || !wantPlaying ||
                player.currentMediaItem?.mediaId != currentId
            ) {
                endTransition()
                return@launch
            }
            val targetId = PrefetchCache.cacheKey(
                snapshot.bookId, target, snapshot.quality,
            )
            val intro = snapshot.introSec.takeIf {
                it > 0 && (chapter.durationSec <= 0 ||
                    it < chapter.durationSec - 10)
            } ?: 0
            PrefetchCache.registerHeaders(audio.url, audio.headers)
            if (intro > 0) player.volume = 0f else restoreVolume()
            player.setMediaItem(
                mediaItem(
                    targetId, audio.url, chapter.title,
                    snapshot.bookTitle, snapshot.coverUrl, targetId,
                ),
                0L,
            )
            player.prepare()
            player.play()
            fallbackIntroPending =
                if (intro > 0) targetId to intro else null
            PlaybackQueueBridge.publish(
                snapshot.copy(
                    currentMediaId = targetId,
                    chapterIndex = target,
                    startedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun mediaButtonPreferences(): List<CommandButton> = listOf(
        // 五键排布（2026-12-28 用户换位）：后退15秒 / 上一集 /
        // 播放暂停（系统居中）/ 下一集 / 快进15秒，上下集靠中间，
        // ±15 在外侧；槽位 BACK/FORWARD 给上下集（紧凑视图取上下集+暂停），
        // SECONDARY 给 ±15，锁屏/vivo 原子同序
        CommandButton.Builder()
            .setDisplayName("后退15秒")
            .setIconResId(R.drawable.ic_notif_replay15)
            .setSessionCommand(SessionCommand(ACTION_SEEK_BACK_15, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build(),
        CommandButton.Builder()
            .setDisplayName("上一集")
            .setIconResId(R.drawable.ic_notif_prev)
            .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder()
            .setDisplayName("下一集")
            .setIconResId(R.drawable.ic_notif_next)
            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder()
            .setDisplayName("快进15秒")
            .setIconResId(R.drawable.ic_notif_forward15)
            .setSessionCommand(SessionCommand(ACTION_SEEK_FORWARD_15, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
            .build(),
    )

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(ACTION_PREV_CHAPTER, Bundle.EMPTY))
                        .add(SessionCommand(ACTION_NEXT_CHAPTER, Bundle.EMPTY))
                        .add(SessionCommand(ACTION_SEEK_BACK_15, Bundle.EMPTY))
                        .add(SessionCommand(ACTION_SEEK_FORWARD_15, Bundle.EMPTY))
                        .build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_SEEK_BACK_15 -> {
                    player.seekTo((player.currentPosition - 15_000).coerceAtLeast(0))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_SEEK_FORWARD_15 -> {
                    val target = player.currentPosition + 15_000
                    val duration = player.duration
                    player.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            val delta = when (customCommand.customAction) {
                ACTION_PREV_CHAPTER -> -1
                ACTION_NEXT_CHAPTER -> 1
                else -> return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED),
                )
            }
            // 界面不在时服务凭快照自己跳集，通知/锁屏上下集不死键
            (chapterJumpHandler ?: { d: Int -> serviceJump(d) })(delta)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        /** 耳机/线控上一集下一集键同样走章节跳转，不落到单集队列的 seekToPrevious 重播本集 */
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            val event = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
            if (event?.action == KeyEvent.ACTION_DOWN) {
                // 蓝牙下一集开关关：耳机下一集键吞掉不切集（上一集不受影响）
                if (event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT &&
                    !bluetoothNextChapter
                ) {
                    return true
                }
                val delta = when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> 1
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
                    else -> 0
                }
                if (delta != 0) {
                    // 界面不在服务自己跳，不落默认 seek 本集末尾/重播
                    (chapterJumpHandler ?: { d: Int -> serviceJump(d) })(delta)
                    return true
                }
            }
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
    }

    companion object {
        /**
         * 跳片头服务侧硬守卫（2026-12-28 v1.0.116 第363集落点00:23
         * 仍暂停，VM 侧守卫没救回）：VM 经 MediaController 异步 resume，
         * 链路断/焦点被抢时救不回。服务直连 ExoPlayer：守卫窗内
         * playWhenReady 被打停（非集尾）立即强制 play() 并记录 reason
         * （1用户/2焦点丢失/3拔耳机/4远程/5集尾/6抑制过久），
         * 真出声且位置越过落点+5秒才解除——落点瞬间短暂 isPlaying
         * 不许提前解除（旧守卫疑似因此失效）。用户主动暂停走 VM
         * cancelPendingIntroSeek 先 disarm，不会被顶起；通知栏暂停
         * 在守卫窗内会被恢复一次，出声后暂停正常。
         */
        @Volatile var introGuardUntilMs: Long = 0L
        @Volatile var introGuardTargetSec: Int = 0
        @Volatile var introGuardResumes: Int = 0

        fun armIntroGuard(targetSec: Int) {
            introGuardTargetSec = targetSec
            introGuardResumes = 0
            introGuardUntilMs = System.currentTimeMillis() + INTRO_GUARD_WINDOW_MS
        }

        fun disarmIntroGuard() {
            introGuardUntilMs = 0L
            introGuardTargetSec = 0
        }
        const val TRANSITION_TIMEOUT_MS = 30_000L
        /** 界面不在时服务端断点落盘间隔（播放中） */
        const val PROGRESS_PERSIST_INTERVAL_MS = 15_000L
        const val ACTION_PREV_CHAPTER = "io.github.aaa0820.audiobook.PREV_CHAPTER"
        const val ACTION_NEXT_CHAPTER = "io.github.aaa0820.audiobook.NEXT_CHAPTER"
        const val ACTION_SEEK_BACK_15 = "io.github.aaa0820.audiobook.SEEK_BACK_15"
        const val ACTION_SEEK_FORWARD_15 = "io.github.aaa0820.audiobook.SEEK_FORWARD_15"

        /**
         * 通知栏/耳机上下集回调（delta=-1/+1），由 AppViewModel 注册 jumpChapter；
         * UI 销毁时注销。未注册时自定义命令回错误码，不假装成功。
         */
        @Volatile
        var chapterJumpHandler: ((Int) -> Unit)? = null

        /**
         * 界面 advance 判定停播（定时到/真末尾/刷新确认末尾）时调用：
         * 解除 ENDED 过渡的前台保持+唤醒锁，不等 30 秒超时。
         * 服务未运行/无过渡时空操作。
         */
        @Volatile
        var transitionEnder: (() -> Unit)? = null

        fun notifyAdvanceStopped() {
            transitionEnder?.invoke()
        }

        /**
         * 构造带元数据的 MediaItem（2026-12-27 用户图「上面不好看」）：
         * 标题纯书名、副标题净化后章节名分行——通知栏/锁屏取 title+artist，
         * vivo 原子听书/原子岛取 title+subtitle/displaySubtitle，三处同填；
         * albumTitle 纯书名，封面由调用方升大图后传入。
         */
        fun mediaItem(
            mediaId: String,
            audioUrl: String,
            title: String,
            bookTitle: String,
            coverUrl: String?,
            cacheKey: String? = null,
        ): MediaItem {
            val (displayTitle, displaySubtitle) = mediaNotificationText(bookTitle, title)
            return MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(audioUrl)
                // 与预缓冲 DownloadRequest 同 key，命中缓存秒开
                .apply { cacheKey?.let { setCustomCacheKey(it) } }
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(displayTitle)
                        .setDisplayTitle(displayTitle)
                        .setSubtitle(displaySubtitle.ifEmpty { null })
                        .setArtist(displaySubtitle.ifEmpty { null })
                        .setAlbumTitle(cleanBookTitle(bookTitle))
                        .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK)
                        .setIsPlayable(true)
                        .apply { coverUrl?.let { setArtworkUri(android.net.Uri.parse(it)) } }
                        .build(),
                )
                .build()
        }
    }
}



/**
 * 五键通知 provider：后退15 / 上一集 / 播放暂停 / 下一集 / 快进15（上下集靠中间）。
 * 默认 getMediaButtons 只拼上一集/播放/下一集 + 尾部自定义按钮，
 * ±15 用 Player 命令时在 createNotification 就被过滤（只剩三键），
 * 且自定义按钮排在下一集之后顺序也错。故 ±15 走自定义 SessionCommand，
 * 这里按固定顺序拼五键；紧凑视图按槽位取上一集/播放/下一集。
 */
@UnstableApi
private class FiveButtonNotificationProvider(
    context: Context,
) : DefaultMediaNotificationProvider(context) {
    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        val seekBack = mediaButtonPreferences.firstOrNull {
            it.sessionCommand?.customAction == PlaybackService.ACTION_SEEK_BACK_15
        }
        val seekForward = mediaButtonPreferences.firstOrNull {
            it.sessionCommand?.customAction == PlaybackService.ACTION_SEEK_FORWARD_15
        }
        val buttons = ImmutableList.builder<CommandButton>()
        seekBack?.let { buttons.add(it) }
        buttons.add(
            CommandButton.Builder()
                .setDisplayName("上一集")
                .setIconResId(R.drawable.ic_notif_prev)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build(),
        )
        buttons.add(
            CommandButton.Builder()
                .setDisplayName(if (showPauseButton) "暂停" else "播放")
                .setIconResId(
                    if (showPauseButton) {
                        androidx.media3.session.R.drawable.media3_icon_pause
                    } else {
                        androidx.media3.session.R.drawable.media3_icon_play
                    },
                )
                .setPlayerCommand(Player.COMMAND_PLAY_PAUSE)
                .build(),
        )
        buttons.add(
            CommandButton.Builder()
                .setDisplayName("下一集")
                .setIconResId(R.drawable.ic_notif_next)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .build(),
        )
        seekForward?.let { buttons.add(it) }
        return buttons.build()
    }
}

/**
 * vivo 原子随身听/原子岛/锁屏等系统控键只发标准 MediaSession 命令
 * （seekToNext/Previous），不认自定义 SessionCommand。单集队列下标准命令
 * 默认不可用，系统面只剩播放暂停。故转发层声明上下集命令可用，
 * 并把标准上下集路由到章节跳转（解析同集直链），与通知栏/耳机一致。
 */
private class ChapterForwardingPlayer(
    player: Player,
    private val onExternalPlay: () -> Unit,
    private val onExternalPause: () -> Unit,
    private val onExternalLoadOrStop: () -> Unit,
    private val handler: () -> ((Int) -> Unit)?,
) : ForwardingPlayer(player) {
    // 外部意图拦截（界面/通知/锁屏/耳机都经会话转发层）：
    // 已被焦点/蓝牙打停时再点暂停 pwr 无变化不发事件，
    // 必须在这里改意图，否则焦点/蓝牙回来顶起手动暂停。
    // 服务内部播停直连 ExoPlayer 不走这里，不误伤。
    override fun play() {
        onExternalPlay()
        super.play()
    }

    override fun pause() {
        onExternalPause()
        super.pause()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) onExternalPlay() else onExternalPause()
        super.setPlayWhenReady(playWhenReady)
    }

    override fun stop() {
        onExternalPause()
        onExternalLoadOrStop()
        super.stop()
    }

    override fun clearMediaItems() {
        onExternalPause()
        onExternalLoadOrStop()
        super.clearMediaItems()
    }

    // 外部装载统一恢复音量+清服务待跳（界面跳片头静音装载后自设）
    override fun setMediaItem(mediaItem: MediaItem) {
        onExternalLoadOrStop()
        super.setMediaItem(mediaItem)
    }

    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
        onExternalLoadOrStop()
        super.setMediaItem(mediaItem, startPositionMs)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>) {
        onExternalLoadOrStop()
        super.setMediaItems(mediaItems)
    }

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ) {
        onExternalLoadOrStop()
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .addAll(
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                // ±15 系统面动作：单集队列/时长未探明时默认可能不可用，
                // 声明可用系统卡才不折叠掉后退/快进键
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            )
            .build()

    override fun seekToNext() = jump(1)
    override fun seekToNextMediaItem() = jump(1)
    override fun seekToPrevious() = jump(-1)
    override fun seekToPreviousMediaItem() = jump(-1)

    private fun jump(delta: Int) {
        // handler 未注册（Activity/VM 已销毁、服务后台续播）时宁可不动：
        // 回退 super 在单集队列下 seekToNext=跳本集末尾、Previous=重播本集，
        // 耳机/锁屏按上下集反而把正在听的集毁掉；重开 App 后 handler 恢复
        handler()?.invoke(delta)
    }
}

/**
 * 系统面（原子随身听/锁屏/通知）封面加载：默认加载器不带 UA/Referer，
 * 防盗链图床直接拒、系统面只剩占位。带移动 UA + 图床根 Referer 拉图，
 * 解码缩放至 1024px 内，通知/锁屏大图清晰又不撑爆。
 */
private const val MAX_ARTWORK_BYTES = 8 * 1024 * 1024

@UnstableApi
private class ArtworkBitmapLoader : BitmapLoader {
    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(
                data, 0, data.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: throw IllegalStateException("封面解码失败")
            future.set(bmp)
        } catch (e: Exception) {
            future.setException(e)
        }
        return future
    }

    // 上一张成功封面：切集时同一本书封面不变，拉图偶发失败回退它，
    // 不让通知/锁屏封面丢成默认图标（2026-12-27 用户证据图）
    @Volatile private var lastGoodBitmap: Bitmap? = null
    @Volatile private var lastGoodUri: String? = null

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        Thread {
            // 候选链：原址 -> 剥尺寸后缀/查询串的原图 -> 上一张成功封面
            val raw = uri.toString()
            val candidates = listOf(
                raw,
                raw.substringBefore('!'),
                raw.substringBefore('?'),
            ).distinct()
            var lastError: Exception? = null
            for (candidate in candidates) {
                try {
                    val bmp = fetchBitmap(candidate)
                    lastGoodBitmap = bmp
                    lastGoodUri = raw
                    future.set(bmp)
                    return@Thread
                } catch (e: Exception) {
                    lastError = e
                }
            }
            // 只回退同一封面（同书切集/参数变体）：换书后新封面全拉失败时
            // 回退上一张会跨书串图，宁可报错显占位
            val cached = lastGoodBitmap
            if (cached != null && !cached.isRecycled &&
                lastGoodUri != null && sameCoverUri(lastGoodUri!!, raw)
            ) {
                future.set(cached)
            } else {
                future.setException(lastError ?: IllegalStateException("封面加载失败"))
            }
        }.start()
        return future
    }

    /** 同一封面判定：原址相等或剥尺寸后缀/查询串后相等（同书参数变体） */
    private fun sameCoverUri(a: String, b: String): Boolean {
        fun base(u: String) = u.substringBefore('!').substringBefore('?')
        return a == b || base(a) == base(b)
    }

    private fun fetchBitmap(url: String): Bitmap {
        val uri = Uri.parse(url)
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
            )
            conn.setRequestProperty("Accept", "image/*")
            uri.scheme?.let { scheme ->
                uri.host?.let { host -> conn.setRequestProperty("Referer", "$scheme://$host/") }
            }
            if (conn.responseCode !in 200..299) {
                // 读掉 errorStream 再断开：不读直接抛，连接池里留半截
                // 响应，后续同 host 拉图要等连接回收/复用失败重试
                runCatching {
                    conn.errorStream?.use { it.readBytes() }
                }
                throw IllegalStateException("封面 HTTP ${conn.responseCode}")
            }
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_ARTWORK_BYTES) {
                        throw IllegalStateException("封面过大")
                    }
                }
                out.toByteArray()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
            return BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: throw IllegalStateException("封面解码失败")
        } finally {
            // 成功读完 body 本可复用连接，但封面拉取低频且候选链
            // 会连试多址，统一 disconnect 不留悬空连接
            conn.disconnect()
        }
    }
}

/**
 * 自定义音频链：音量均衡（最前）-> 音效 -> 跳过静音 -> 倍速 Sonic。
 * 默认链只有后两者；不加均衡时 loudnessProcessor 关闭透传，无副作用。
 * 跳静音开关由 player.skipSilenceEnabled 控制（Media3 标准做法）。
 */
@UnstableApi
private class EnhanceRenderersFactory(
    context: Context,
    private val loudnessProcessor: LoudnessAudioProcessor,
    private val audioFxProcessor: AudioFxProcessor,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val chain = DefaultAudioSink.DefaultAudioProcessorChain(
            arrayOf(loudnessProcessor, audioFxProcessor),
            SilenceSkippingAudioProcessor(
                SilenceSkipTuning.MIN_SILENCE_US,
                SilenceSkipTuning.MAX_KEEP_US,
                SilenceSkipTuning.THRESHOLD_LEVEL,
            ),
            SonicAudioProcessor(),
        )
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(chain)
            .build()
    }
}
