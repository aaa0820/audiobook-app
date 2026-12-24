package io.github.aaa0820.audiobook.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.aaa0820.audiobook.R
import io.github.aaa0820.audiobook.MainActivity
import io.github.aaa0820.audiobook.data.SettingsStore
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.mediaNotificationTitle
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
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        // 预缓冲缓存数据源：已预下载的集按 customCacheKey 命中 SimpleCache 秒开，
        // 未命中走 OkHttp 上游（请求头按 URL 注册表注入，见 Prefetch.kt）
        val dataSourceFactory = PrefetchCache.cacheDataSourceFactory(this)
        player = ExoPlayer.Builder(this)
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

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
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
                player.setHandleAudioBecomingNoisy(settings.pauseOnHeadsetUnplug)
                PrefetchCache.setMaxCacheBytes(settings.cacheLimitMb * 1024L * 1024L)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 划掉任务时若没在播就停服务；在播则保留前台服务继续
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun mediaButtonPreferences(): List<CommandButton> = listOf(
        CommandButton.Builder()
            .setDisplayName("后退15秒")
            .setIconResId(R.drawable.ic_notif_replay15)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY)
            .build(),
        CommandButton.Builder()
            .setDisplayName("上一集")
            .setIconResId(R.drawable.ic_notif_prev)
            .setSessionCommand(SessionCommand(ACTION_PREV_CHAPTER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder()
            .setDisplayName("下一集")
            .setIconResId(R.drawable.ic_notif_next)
            .setSessionCommand(SessionCommand(ACTION_NEXT_CHAPTER, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder()
            .setDisplayName("前进15秒")
            .setIconResId(R.drawable.ic_notif_forward15)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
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
                        .build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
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
                val delta = when (event.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_NEXT -> 1
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> -1
                    else -> 0
                }
                if (delta != 0 && chapterJumpHandler != null) {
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

        /**
         * 通知栏/耳机上下集回调（delta=-1/+1），由 AppViewModel 注册 jumpChapter；
         * UI 销毁时注销。未注册时自定义命令回错误码，不假装成功。
         */
        @Volatile
        var chapterJumpHandler: ((Int) -> Unit)? = null

        /**
         * 构造带元数据的 MediaItem：通知栏/锁屏第一行只显示纯书名 + 章节名
         * （剥演播后缀、章节书名前缀与括号内容），副行不带演播者等杂项，
         * 故不设置 artist/albumArtist/subtitle/description。
         */
        fun mediaItem(
            mediaId: String,
            audioUrl: String,
            title: String,
            bookTitle: String,
            coverUrl: String?,
            cacheKey: String? = null,
        ): MediaItem {
            val displayTitle = mediaNotificationTitle(bookTitle, title)
            return MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(audioUrl)
                // 与预缓冲 DownloadRequest 同 key，命中缓存秒开
                .apply { cacheKey?.let { setCustomCacheKey(it) } }
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(displayTitle)
                        .setDisplayTitle(displayTitle)
                        .setAlbumTitle(cleanBookTitle(bookTitle))
                        .apply { coverUrl?.let { setArtworkUri(android.net.Uri.parse(it)) } }
                        .build(),
                )
                .build()
        }
    }
}
