package io.github.aaa0820.audiobook.player

/**
 * 防暂停全链判定（2026-12-29 用户「不要再出现暂停情况了」全链审计）。
 *
 * 核心模型是「播放意图」：用户点播放后意图=true，直到用户自己暂停
 * （界面/通知栏/耳机键，reason=USER_REQUEST/REMOTE）或定时/夜间/
 * 儿童锁等用户配置的停播触发。焦点丢失、拔耳机（设置关时）、系统
 * 抑制等外部打停不改意图，服务侧看门狗据此自动恢复——界面被系统
 * 清掉时 VM 的 tick 看门狗全死，恢复必须在服务侧。
 *
 * reason 数值与 Media3 Player.PLAY_WHEN_READY_CHANGE_REASON_* 一致：
 * 1=USER_REQUEST 2=AUDIO_FOCUS_LOSS 3=AUDIO_BECOMING_NOISY
 * 4=REMOTE 5=END_OF_MEDIA_ITEM 6=SUPPRESSED_TOO_LONG。
 * 纯函数不引 Player 常量，单测直接喂数值。
 */
object KeepPlaying {
    const val REASON_USER = 1
    const val REASON_FOCUS_LOSS = 2
    const val REASON_NOISY = 3
    const val REASON_REMOTE = 4
    const val REASON_END = 5
    const val REASON_SUPPRESSED = 6

    /** 用户自己暂停（界面/通知栏/锁屏/耳机键）：意图改暂停，看门狗不许顶起 */
    fun isUserPauseReason(reason: Int): Boolean =
        reason == REASON_USER || reason == REASON_REMOTE

    /**
     * 外部打停后要不要立即恢复：
     * - 焦点丢失：不立即抢（来电/语音期间抢了也出不了声），
     *   交 [focusResumeDue] 延迟恢复；暂时打断焦点回来 ExoPlayer
     *   自己会续，延迟恢复只救「焦点永不回来」的停死。
     * - 拔耳机/蓝牙断开：按用户设置——设置开着暂停是用户配置的
     *   意图，不恢复；关着却被 ExoPlayer noisy 暂停（有线/蓝牙
     *   共用一个开关会误伤另一类）就立即恢复。增强模式全恢复。
     * - 系统抑制过久：恢复。
     * - 集尾：连播推进管，不在这里恢复本集。
     */
    fun resumeImmediatelyAfterKnock(
        reason: Int,
        fromBluetooth: Boolean,
        pauseOnHeadsetUnplug: Boolean,
        pauseOnBluetoothDisconnect: Boolean,
        simultaneousEnhanced: Boolean,
    ): Boolean = when (reason) {
        REASON_NOISY -> simultaneousEnhanced ||
            if (fromBluetooth) !pauseOnBluetoothDisconnect
            else !pauseOnHeadsetUnplug
        REASON_SUPPRESSED -> true
        else -> false
    }

    /** 焦点丢失延迟恢复：打停满 20 秒还没续上才抢一次 */
    const val FOCUS_RESUME_DELAY_MS = 20_000L

    /**
     * 焦点抢恢复封顶：10 分钟窗内最多抢 3 次。用户真去看视频时
     * 书抢回来、视频暂停，用户再点视频、书又被打停——不封顶会
     * 两边无限互抢；封顶后停下等用户点播放。来电类暂时打断
     * 焦点回来自动续、不走这里，不占额度。
     */
    const val FOCUS_RESUME_MAX_PER_WINDOW = 3
    const val FOCUS_RESUME_WINDOW_MS = 10 * 60_000L

    fun focusResumeDue(
        knockedAtMs: Long,
        nowMs: Long,
        recentResumeAtMs: List<Long>,
    ): Boolean {
        if (knockedAtMs <= 0 || nowMs - knockedAtMs < FOCUS_RESUME_DELAY_MS) {
            return false
        }
        val recent = recentResumeAtMs.count {
            nowMs - it in 0 until FOCUS_RESUME_WINDOW_MS
        }
        return recent < FOCUS_RESUME_MAX_PER_WINDOW
    }

    /**
     * 缓冲卡死分级自愈（BUFFERING 且位置/缓冲都不前进）：
     * 6 秒先 resume（不 seek，seek 重置加载慢源永远缓冲不完）；
     * 18 秒重装当前集同位置（prepare 重拉流，救连接半死）；
     * 36 秒失效旧地址重新取址装载（救直链过期/签名失效）；
     * 之后每 30 秒重复重新取址，网络恢复即续播，不停死。
     * attempts 为已执行过的自愈次数。
     */
    enum class StallAction { Wait, Resume, Reload, Reresolve }

    fun stallAction(stalledSec: Int, attempts: Int): StallAction = when {
        stalledSec < 6 -> StallAction.Wait
        attempts == 0 -> StallAction.Resume
        attempts == 1 && stalledSec >= 18 -> StallAction.Reload
        attempts >= 2 && stalledSec >= 36 + (attempts - 2) * 30 ->
            StallAction.Reresolve
        else -> StallAction.Wait
    }

    /**
     * 播放错误重试退避（秒）：同集重新取址重试，间隔拉长等网络恢复；
     * 用完退避表仍失败才考虑跳下一集/报停。界面在时 VM 侧
     * 自愈重试+自动换源先行，服务侧只在界面没人接时走这张表。
     */
    val ERROR_RETRY_DELAYS_SEC = listOf(2, 5, 12, 25)

    /**
     * 集尾推进取址重试退避（毫秒）：原先 3 次共约 4.5 秒就 giveUp
     * 停在集尾，网络抖一下就断播。拉长到约 50 秒覆盖网络切换/
     * 源站慢响应，过期旧地址兜底在最后。
     */
    val ADVANCE_RETRY_DELAYS_MS = listOf(1_500L, 3_000L, 6_000L, 12_000L, 25_000L)

    /**
     * 假播放判定：意图在播、playWhenReady=true、状态 READY/IDLE
     * 却不出声持续满 3 秒。READY 是被系统面按住，resume 即可；
     * IDLE 是媒体丢了，要重新 prepare 装载。
     */
    fun fakePlayingDue(notPlayingSec: Int): Boolean = notPlayingSec >= 3
}
