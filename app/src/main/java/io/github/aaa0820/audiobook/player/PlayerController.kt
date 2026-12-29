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
    /** 定时按集数：还允许播完的集数（含当前集），0=未设；与分钟定时互斥 */
    val sleepEpisodes: Int = 0,
    /** 当前音量 0..1（定时淡出时渐小，平时 1） */
    val volume: Float = 1f,
)

/**
 * 播放错误码 -> 中文提示。绝不透传 PlaybackException.message（英文技术信息），
 * 只按 errorCode 分类给用户能懂、能照做的话。
 */
internal fun playbackErrorMessage(errorCode: Int): String = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
    PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
    PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
    PlaybackException.ERROR_CODE_TIMEOUT,
    -> "这一集加载失败，检查网络或换一集试试"

    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    -> "这一集的音频格式不支持，换一集或换个源试试"

    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    -> "这一集的音频解码失败，换一集试试"

    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
    -> "音频输出失败，检查耳机或重启应用试试"

    else -> when (errorCode) {
        in 2000..2999 -> "这一集加载失败，检查网络或换一集试试"
        in 3000..3999 -> "这一集的音频解码失败，换一集试试"
        in 4000..4999 -> "这一集的音频解码失败，换一集试试"
        else -> "播放出错，稍后重试或换一集试试"
    }
}

/**
 * 断开期间的播放意图账本（审计：pendingPause 误暂停）。
 * 暂停/恢复/停播互斥、后到意图覆盖先到：断开时点暂停又点
 * 播放/恢复，重连不许执行旧暂停；已连接时执行的暂停/停播
 * 不留 pending，下次重连不许误暂停新播放。纯逻辑可单测。
 */
internal class PendingPlaybackIntent {
    enum class Action { None, Pause, Resume, Stop }

    var pendingPause = false
        private set
    var pendingResume = false
        private set
    var pendingStop = false
        private set

    @Synchronized
    private fun clear() {
        pendingPause = false
        pendingResume = false
        pendingStop = false
    }

    @Synchronized
    fun onPause(connected: Boolean) {
        clear()
        pendingPause = !connected
    }

    @Synchronized
    fun onResume(connected: Boolean) {
        clear()
        pendingResume = !connected
    }

    @Synchronized
    fun onStop(connected: Boolean) {
        clear()
        pendingStop = !connected
    }

    /** 点集播放（无论成功与否）都是最新意图，旧 pending 作废 */
    @Synchronized
    fun onPlayAttempt() = clear()

    @Synchronized
    fun consume(): Action {
        val action = when {
            pendingStop -> Action.Stop
            pendingPause -> Action.Pause
            pendingResume -> Action.Resume
            else -> Action.None
        }
        clear()
        return action
    }
}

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
    /** 第 6 参为事件所属 mediaId：旧集迟到 error/ENDED 不得归到新集头上 */
    var onPlayerEvent: ((Boolean, Long, Long, Int, String?, String?) -> Unit)? = null

    /** 最近一次 playWhenReady 变化 reason（区分用户暂停/外部打停） */
    @Volatile
    var lastPlayWhenReadyReason: Int = 0
        private set

    /** 断开期间的播/停意图：重连后只执行最新一条，不误暂停 */
    private val pendingIntent = PendingPlaybackIntent()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = emit(null)
        override fun onPlaybackStateChanged(playbackState: Int) = emit(null)
        // playWhenReady 被外部打停（焦点/耳机/系统面）也要即时上报：
        // 跳片头守卫靠它立刻恢复，不等每秒 tick（2026-12-28 落点暂停）
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            lastPlayWhenReadyReason = reason
            emit(null)
        }
        override fun onPlayerError(error: PlaybackException) =
            emit(playbackErrorMessage(error.errorCode))

        private fun emit(error: String?) {
            val c = controller ?: return
            onPlayerEvent?.invoke(
                c.isPlaying,
                c.currentPosition.coerceAtLeast(0L),
                c.duration.takeIf { it > 0 } ?: 0L,
                c.playbackState,
                error,
                c.currentMediaItem?.mediaId,
            )
        }
    }

    /** 连接代次：release 后迟到的连接回调不得把已释放的 controller 复活 */
    private var connectGeneration = 0

    fun connect() {
        // 已连接且活着才跳过；服务进程重启后旧 controller 已断开，
        // 原先非空就永不重连，resume/pause 全空操作像暂停停死
        if (controller?.isConnected == true) return
        if (controller != null) {
            controller?.removeListener(listener)
            controller = null
            _connected.value = false
        }
        if (controllerFuture?.isDone == true) controllerFuture = null // 连接失败可重试
        if (controllerFuture != null) return
        val generation = ++connectGeneration
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token).buildAsync().also { future ->
            future.addListener(
                {
                    // 已 release/已发起新连接：本回调作废，释放掉迟到连接防泄漏
                    if (generation != connectGeneration) {
                        MediaController.releaseFuture(future)
                        return@addListener
                    }
                    runCatching { controller = future.get() }
                    controller?.addListener(listener)
                    _connected.value = controller != null
                    // 重连只执行最新意图：旧 pendingPause 已被
                    // 之后的播放/恢复覆盖时不许误暂停
                    when (pendingIntent.consume()) {
                        PendingPlaybackIntent.Action.Pause -> {
                            controller?.volume = 1f
                            controller?.pause()
                        }
                        PendingPlaybackIntent.Action.Resume ->
                            controller?.play()
                        PendingPlaybackIntent.Action.Stop -> {
                            controller?.volume = 1f
                            controller?.stop()
                            controller?.clearMediaItems()
                        }
                        PendingPlaybackIntent.Action.None -> Unit
                    }
                },
                MoreExecutors.directExecutor(),
            )
        }
    }

    fun release() {
        connectGeneration++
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
        coverUrl: String?,
        startPositionSec: Long,
        cacheKey: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Boolean {
        // 点集播放是最新意图：断开期间的旧暂停/停播 pending 作废，
        // 重连不许把刚点的播放误暂停
        pendingIntent.onPlayAttempt()
        // 先注册请求头再设 MediaItem：上游拦截器按 URL 注入防盗链头
        PrefetchCache.registerHeaders(audioUrl, headers)
        val c = controller
        // 断开的 controller 发命令会被丢弃：不许假成功返回 true，
        // 界面据 false 走重试；先触发重连
        if (c == null || !c.isConnected) {
            connect()
            return false
        }
        // 装载统一恢复音量，不留跳片头静音残留（界面跳片头
        // 静音在 play() 返回后自设 0，不受影响）
        c.volume = 1f
        c.setMediaItem(
            PlaybackService.mediaItem(mediaId, audioUrl, title, bookTitle, coverUrl, cacheKey),
            startPositionSec * 1000,
        )
        c.prepare()
        c.play()
        return true
    }

    fun pause() {
        val c = controller
        val connected = c?.isConnected == true
        pendingIntent.onPause(connected)
        if (!connected) {
            connect()
        } else {
            // 停播统一恢复音量：跳片头静音期暂停不留 0 音量
            c?.volume = 1f
            c?.pause()
        }
    }

    fun resume() {
        val c = controller
        val connected = c?.isConnected == true
        pendingIntent.onResume(connected)
        if (!connected) connect() else c?.play()
    }
    fun seekTo(positionSec: Long) = controller?.seekTo(positionSec * 1000)
    fun setSpeed(speed: Float) = controller?.setPlaybackSpeed(speed)

    /** 定时淡出调音量（0..1） */
    fun setVolume(volume: Float) {
        controller?.volume = volume.coerceIn(0f, 1f)
    }
    /** 停播并卸掉媒体：只 stop() 时 ExoPlayer 保留 MediaItem，
     *  currentMediaId 还在，UI 认领逻辑会把关掉的胶囊顶回来 */
    fun stop() {
        val connected = controller?.isConnected == true
        // 已连接执行的停播不留 pending，下次重连不误暂停；
        // 断开时记 pendingStop，重连真停播卸媒体
        pendingIntent.onStop(connected)
        if (connected) {
            controller?.volume = 1f
            controller?.stop()
            controller?.clearMediaItems()
        } else {
            connect()
        }
    }

    val isPlaying: Boolean get() = controller?.isPlaying == true
    val playWhenReady: Boolean get() = controller?.playWhenReady == true
    val positionMs: Long get() = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
    /** 已缓冲到位置：跳片头 seek 前核对落点已缓冲，防 seek 进未缓冲区间卡死 */
    val bufferedPositionMs: Long get() = controller?.bufferedPosition?.coerceAtLeast(0L) ?: 0L
    val durationMs: Long get() = controller?.duration?.takeIf { it > 0 } ?: 0L
    val playbackState: Int get() = controller?.playbackState ?: Player.STATE_IDLE
    /** 服务里当前 MediaItem 的 mediaId（无媒体为 null），UI 核对状态归属防串集 */
    val currentMediaId: String? get() = controller?.currentMediaItem?.mediaId
}
