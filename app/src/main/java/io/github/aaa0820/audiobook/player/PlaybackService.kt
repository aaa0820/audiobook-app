package io.github.aaa0820.audiobook.player

import android.app.PendingIntent
import android.content.Context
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
import io.github.aaa0820.audiobook.data.SettingsStore
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.mediaNotificationText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 播放服务（真代码骨架）：Media3 MediaSessionService + ExoPlayer。
 *
 * 承担：后台播放、前台服务通知、锁屏/通知栏控制、耳机按键、倍速、断点位置。
 * UI 通过 MediaController 连接本服务（见 PlayerController），不直接持有播放器，
 * 这样杀掉界面进程播放不中断。音频请求头（防盗链 Referer 等）由
 * PlayerController 在 MediaItem 的 extras 里传，加载时注入 OkHttp 数据源。
 */
class PlaybackService : MediaSessionService() {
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
    }

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    /** 音量均衡处理器（设置开关实时翻 enabled，不重建播放器） */
    private val loudnessProcessor = LoudnessAudioProcessor()
    /** 音效处理器（档位/强度设置实时生效，不重建播放器） */
    private val audioFxProcessor = AudioFxProcessor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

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
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                DiagLog.log(
                    "pwr=$playWhenReady reason=$reason pos=${player.currentPosition / 1000} " +
                        "state=${player.playbackState} guardUntil=" +
                        "${(introGuardUntilMs - System.currentTimeMillis()) / 1000}s",
                )
                if (playWhenReady) return
                if (System.currentTimeMillis() >= introGuardUntilMs) return
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) return
                if (introGuardResumes >= INTRO_GUARD_MAX_RESUMES) return
                introGuardResumes++
                // 焦点丢失先等焦点回来再抢；其余立即强制恢复
                val delayMs = if (
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                ) 1_500L else 300L
                DiagLog.log("serviceGuard forcePlay #$introGuardResumes reason=$reason delay=$delayMs")
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (System.currentTimeMillis() < introGuardUntilMs && !player.playWhenReady) {
                        player.play()
                    }
                }, delayMs)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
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
        mediaSession = MediaSession.Builder(this, ChapterForwardingPlayer(player) { chapterJumpHandler })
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
                // 同时听增强：拔耳机/蓝牙断开也不暂停
                player.setHandleAudioBecomingNoisy(
                    settings.pauseOnHeadsetUnplug && !settings.simultaneousEnhanced,
                )
                applyAudioFocusMode(settings.simultaneousPlay, settings.simultaneousEnhanced)
                PrefetchCache.setMaxCacheBytes(settings.cacheLimitMb * 1024L * 1024L)
            }
        }
    }

    @Volatile private var bluetoothNextChapter: Boolean = true
    private var simultaneous: Boolean = false
    private var enhanced: Boolean = false
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByFocusLoss: Boolean = false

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
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        if (!simultaneous) {
            player.setAudioAttributes(attrs, true)
            return
        }
        player.setAudioAttributes(attrs, false)
        if (enhanced) return
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        if (player.isPlaying) {
                            pausedByFocusLoss = true
                            player.pause()
                        }
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        if (pausedByFocusLoss) {
                            pausedByFocusLoss = false
                            player.play()
                        }
                    }
                    // AUDIOFOCUS_LOSS（其它软件开始播）：同时听不暂停，一起出声
                }
            }
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 划掉任务时若没在播就停服务；在播则保留前台服务继续
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        focusRequest?.let {
            (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
                .abandonAudioFocusRequest(it)
        }
        scope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun mediaButtonPreferences(): List<CommandButton> = listOf(
        // 五键排布（2026-12-27 用户「控件也不行」）：上一集 / 后退15秒 /
        // 播放暂停（系统居中）/ 快进15秒 / 下一集，锁屏/vivo 原子同序
        CommandButton.Builder()
            .setDisplayName("上一集")
            .setIconResId(R.drawable.ic_notif_prev)
            .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build(),
        CommandButton.Builder()
            .setDisplayName("后退15秒")
            .setIconResId(R.drawable.ic_notif_replay15)
            .setSessionCommand(SessionCommand(ACTION_SEEK_BACK_15, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder()
            .setDisplayName("快进15秒")
            .setIconResId(R.drawable.ic_notif_forward15)
            .setSessionCommand(SessionCommand(ACTION_SEEK_FORWARD_15, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder()
            .setDisplayName("下一集")
            .setIconResId(R.drawable.ic_notif_next)
            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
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
            val handler = chapterJumpHandler
                ?: return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE),
                )
            handler(delta)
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
                    // handler 未注册同样吞掉，不落默认 seek 本集末尾/重播
                    chapterJumpHandler?.invoke(delta)
                    return true
                }
            }
            return super.onMediaButtonEvent(session, controllerInfo, intent)
        }
    }

    companion object {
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
 * 五键通知 provider：上一集 / 后退15 / 播放暂停 / 快进15 / 下一集。
 * 默认 getMediaButtons 只拼上一集/播放/下一集 + 尾部自定义按钮，
 * ±15 用 Player 命令时在 createNotification 就被过滤（只剩三键），
 * 且自定义按钮排在下一集之后顺序也错。故 ±15 走自定义 SessionCommand，
 * 这里按固定顺序拼五键；紧凑视图仍取上一集/播放/下一集（下标 0/2/4）。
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
        buttons.add(
            CommandButton.Builder()
                .setDisplayName("上一集")
                .setIconResId(R.drawable.ic_notif_prev)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .build(),
        )
        seekBack?.let { buttons.add(it) }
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
        seekForward?.let { buttons.add(it) }
        buttons.add(
            CommandButton.Builder()
                .setDisplayName("下一集")
                .setIconResId(R.drawable.ic_notif_next)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .build(),
        )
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
    private val handler: () -> ((Int) -> Unit)?,
) : ForwardingPlayer(player) {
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
            throw IllegalStateException("封面 HTTP ${conn.responseCode}")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
        return BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: throw IllegalStateException("封面解码失败")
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
            SilenceSkippingAudioProcessor(),
            SonicAudioProcessor(),
        )
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessorChain(chain)
            .build()
    }
}
