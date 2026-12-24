package io.github.aaa0820.audiobook.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class PlayerUiState(
    val bookId: String = "",
    val chapterIndex: Int = 0,
    val playing: Boolean = false,
    val positionSec: Float = 0f,
    val durationSec: Float = 0f,
    val speed: Float = 1.25f,
    val sleepMinutes: Int = 0,
    val sleepRemainSec: Int = 0,
    /** 当前音量 0..1（定时淡出时渐小，平时 1） */
    val volume: Float = 1f,
)

/**
 * UI 侧播放控制：连接 PlaybackService 的 MediaController。
 * 第二阶段接真链路：play() 带源 resolveAudio 的直链+请求头真播，
 * 请求头经 PrefetchCache 的 URL 注册表由上游 OkHttp 拦截器注入
 * （预下载与播放共用同一机制，见 Prefetch.kt），不另开通道。
 * 状态同步：isPlaying/ended/error 走 Player.Listener 回调 [onPlayerEvent]，
 * position/duration 由 UI 侧每秒轮询本类属性（MediaController 不连续发位置事件）。
 */
class PlayerController(private val context: Context) {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    /**
     * 播放状态回调（主线程）：isPlaying / positionMs / durationMs /
     * playbackState（Player.STATE_*）/ errorMessage（无错误为 null）。
     * 播完（STATE_ENDED）与播放错误都经此上报，UI 侧据此连播下一集/报错。
     */
    var onPlayerEvent: ((Boolean, Long, Long, Int, String?) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = emit(null)
        override fun onPlaybackStateChanged(playbackState: Int) = emit(null)
        override fun onPlayerError(error: PlaybackException) =
            emit(error.message ?: "播放出错")

        private fun emit(error: String?) {
            val c = controller ?: return
            onPlayerEvent?.invoke(
                c.isPlaying,
                c.currentPosition.coerceAtLeast(0L),
                c.duration.takeIf { it > 0 } ?: 0L,
                c.playbackState,
                error,
            )
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync().also { future ->
            future.addListener(
                {
                    runCatching { controller = future.get() }
                    controller?.addListener(listener)
                    _connected.value = controller != null
                },
                MoreExecutors.directExecutor(),
            )
        }
    }

    fun release() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        _connected.value = false
    }

    fun play(
        mediaId: String,
        audioUrl: String,
        title: String,
        bookTitle: String,
        narrator: String,
        coverUrl: String?,
        startPositionSec: Long,
        cacheKey: String? = null,
        headers: Map<String, String> = emptyMap(),
    ) {
        // 先注册请求头再设 MediaItem：上游拦截器按 URL 注入防盗链头
        PrefetchCache.registerHeaders(audioUrl, headers)
        val c = controller ?: return
        c.setMediaItem(
            PlaybackService.mediaItem(mediaId, audioUrl, title, bookTitle, narrator, coverUrl, cacheKey),
            startPositionSec * 1000,
        )
        c.prepare()
        c.play()
    }

    fun pause() = controller?.pause()
    fun resume() = controller?.play()
    fun seekTo(positionSec: Long) = controller?.seekTo(positionSec * 1000)
    fun setSpeed(speed: Float) = controller?.setPlaybackSpeed(speed)

    /** 定时淡出调音量（0..1） */
    fun setVolume(volume: Float) {
        controller?.volume = volume.coerceIn(0f, 1f)
    }
    fun stop() = controller?.stop()

    val isPlaying: Boolean get() = controller?.isPlaying == true
    val playWhenReady: Boolean get() = controller?.playWhenReady == true
    val positionMs: Long get() = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
    val durationMs: Long get() = controller?.duration?.takeIf { it > 0 } ?: 0L
    val playbackState: Int get() = controller?.playbackState ?: Player.STATE_IDLE
    /** 服务里当前 MediaItem 的 mediaId（无媒体为 null），UI 核对状态归属防串集 */
    val currentMediaId: String? get() = controller?.currentMediaItem?.mediaId
}
