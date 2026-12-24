package io.github.aaa0820.audiobook.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.aaa0820.audiobook.MainActivity
import io.github.aaa0820.audiobook.data.SettingsStore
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

    companion object {
        /** 构造带元数据的 MediaItem：通知栏/锁屏显示书名、章节、封面 */
        fun mediaItem(
            mediaId: String,
            audioUrl: String,
            title: String,
            bookTitle: String,
            narrator: String,
            coverUrl: String?,
            cacheKey: String? = null,
        ): MediaItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(audioUrl)
            // 与预缓冲 DownloadRequest 同 key，命中缓存秒开
            .apply { cacheKey?.let { setCustomCacheKey(it) } }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setAlbumTitle(bookTitle)
                    .setArtist(narrator)
                    .apply { coverUrl?.let { setArtworkUri(android.net.Uri.parse(it)) } }
                    .build(),
            )
            .build()
    }
}
