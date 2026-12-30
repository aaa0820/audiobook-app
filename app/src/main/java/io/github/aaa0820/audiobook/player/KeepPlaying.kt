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
     * 焦点丢失类别（2026-12-29 架构修复 D：20 秒抢回会在长通话/
     * 其他 App 播放时抢一次）。Android 语义：暂时丢失
     * （AUDIOFOCUS_LOSS_TRANSIENT，来电/语音/导航）打断方结束会
     * 把焦点还回来、自动续播；永久丢失（AUDIOFOCUS_LOSS，其他
     * App 开始播放抢占）不会还，用户是主动去听别的，不许抢回
     * 互抢，等用户手动点播放。
     *
     * 类别只有自管焦点监听拿得到：同时听模式自己的
     * OnAudioFocusChangeListener 有 change 值；普通模式焦点由
     * ExoPlayer 内部 AudioFocusManager 管，Media3 不对外暴露
     * onAudioFocusChange，onPlayWhenReadyChanged 的 reason 只有
     * AUDIO_FOCUS_LOSS 一种，暂时/永久分不开，记 [Unknown]。
     * Unknown 不走超时抢回：暂时打断焦点回来 ExoPlayer 自己续，
     * 永久丢失不抢——代价是「暂时打断方异常不还焦点」的停死
     * 不再 20 秒自救、等用户手动点（系统回收打断方进程时焦点
     * 会自动还回，此情形极少）；换来长通话/看视频不再被抢。
     * 要在普通模式也区分，只能把焦点管理从 ExoPlayer 手里
     * 整体接管自管（申请/鸭子/延迟授予全复刻），风险大于收益，
     * 本轮不做，取舍记在此处。
     */
    enum class FocusLossKind { Transient, Permanent, Unknown }

    // AudioManager.OnAudioFocusChangeListener 的 change 数值，
    // 纯函数不引 Android 常量，单测直接喂数值
    const val FOCUS_CHANGE_GAIN = 1
    const val FOCUS_CHANGE_LOSS = -1
    const val FOCUS_CHANGE_LOSS_TRANSIENT = -2
    const val FOCUS_CHANGE_LOSS_TRANSIENT_CAN_DUCK = -3

    fun focusLossKind(change: Int): FocusLossKind = when (change) {
        FOCUS_CHANGE_LOSS -> FocusLossKind.Permanent
        FOCUS_CHANGE_LOSS_TRANSIENT,
        FOCUS_CHANGE_LOSS_TRANSIENT_CAN_DUCK -> FocusLossKind.Transient
        else -> FocusLossKind.Unknown
    }

    /**
     * 外部打停后要不要立即恢复：
     * - 焦点丢失：不立即抢（来电/语音期间抢了也出不了声），
     *   交 [focusResumeDue] 按类别延迟恢复；暂时打断焦点回来
     *   自动续，延迟恢复只救「焦点永不回来」的停死。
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

    /** 焦点暂时丢失延迟恢复：打停满 20 秒还没续上才抢一次 */
    const val FOCUS_RESUME_DELAY_MS = 20_000L

    /**
     * 焦点抢恢复封顶：10 分钟窗内最多抢 3 次。暂时打断方异常
     * 不还焦点时抢回救停死；不封顶会与打断方无限互抢，封顶后
     * 停下等用户点播放。来电类暂时打断焦点回来自动续、不走
     * 这里，不占额度。永久丢失（其他 App 抢占）与类别未知
     * （普通模式 Media3 不暴露 change，见 [FocusLossKind]）
     * 一律不抢：前者用户主动去听别的，后者暂时打断靠焦点
     * 回来自动续、永久丢失靠不抢防互抢，长通话不再被抢一次。
     */
    const val FOCUS_RESUME_MAX_PER_WINDOW = 3
    const val FOCUS_RESUME_WINDOW_MS = 10 * 60_000L

    fun focusResumeDue(
        knockedAtMs: Long,
        nowMs: Long,
        recentResumeAtMs: List<Long>,
        kind: FocusLossKind,
    ): Boolean {
        if (kind != FocusLossKind.Transient) return false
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

    // ---- 服务错误恢复跨轮封顶（审计：同集反复报错无限循环）----
    /**
     * 同一 mediaId 服务侧错误/卡死恢复最多几轮。每轮内已有
     * [ERROR_RETRY_DELAYS_SEC] 退避；原先一轮「装载成功」就清账，
     * 装完立刻再报错又开新一轮，坏集/坏网下无限循环重取址。
     * 跨轮计数封顶后跳下一集（受连续跳集上限约束）或停下，
     * 用户手动点播放才清账重试。
     */
    const val ERROR_RECOVERY_MAX_ROUNDS = 3

    fun errorRecoveryAllowed(roundsAlready: Int): Boolean =
        roundsAlready < ERROR_RECOVERY_MAX_ROUNDS

    /** 跨轮退避（毫秒）：第 1 轮立即，第 2/3 轮先等网络/源恢复 */
    fun errorRecoveryRoundDelayMs(round: Int): Long = when (round) {
        1 -> 0L
        2 -> 10_000L
        else -> 30_000L
    }

    /**
     * 恢复成功出声累计满 60 秒才清跨轮计数：刚出声几秒又报错
     * 不算真恢复，不许把封顶额度刷回来无限循环。
     */
    const val ERROR_RECOVERY_SOUNDING_CLEAR_MS = 60_000L

    fun errorRecoveryClears(soundingMs: Long): Boolean =
        soundingMs >= ERROR_RECOVERY_SOUNDING_CLEAR_MS

    // ---- 缓冲卡死/错误恢复连续跳集封顶（审计：连跳整本）----
    /**
     * 恢复失败跳下一集最多连续 2 集：整源/整网坏掉时原先逐集
     * 卡死→跳集，把整本书跳完。跳满停下等用户，某一集真出声
     * 满 60 秒（同 [errorRecoveryClears]）或用户手动播放才清账。
     * 自然播完连播、手动上下集不占这个额度。
     */
    const val MAX_CONSECUTIVE_RECOVERY_SKIPS = 2

    fun recoverySkipAllowed(consecutiveSkips: Int): Boolean =
        consecutiveSkips < MAX_CONSECUTIVE_RECOVERY_SKIPS

    // ---- 集尾 giveUp 重试封顶（审计：无人接管无限重试）----
    /**
     * 下一集取不到地址 giveUp 后看门狗补推进的轮数上限。
     * 每轮本身已退避重试约 50 秒（[ADVANCE_RETRY_DELAYS_MS]），
     * 轮间隔再放大封顶；满轮仍拿不到就停下，不再无限耗电
     * 取址，用户手动点播放清账。
     */
    const val GIVE_UP_MAX_ROUNDS = 5

    fun giveUpExhausted(giveUpRounds: Int): Boolean =
        giveUpRounds >= GIVE_UP_MAX_ROUNDS

    /** giveUp 第 n 轮后下次补推进间隔：30s 起翻倍，封顶 5 分钟 */
    fun giveUpRetryDelayMs(giveUpRounds: Int): Long = when {
        giveUpRounds <= 1 -> 30_000L
        giveUpRounds == 2 -> 60_000L
        giveUpRounds == 3 -> 120_000L
        giveUpRounds == 4 -> 240_000L
        else -> 300_000L
    }

    // ---- 焦点/蓝牙恢复判定（审计：顶起手动暂停、儿童锁重连）----
    /**
     * 同时听焦点回来要不要续播：必须是焦点打停的那次暂停
     * （pausedByFocusLoss）且意图仍在播。用户在焦点暂停期间
     * 手动暂停会清标记+改意图，焦点回来不许顶起；儿童锁
     * 时段内不续播。
     */
    fun focusGainShouldResume(
        pausedByFocusLoss: Boolean,
        wantPlaying: Boolean,
        childLocked: Boolean,
    ): Boolean = pausedByFocusLoss && wantPlaying && !childLocked

    /**
     * 蓝牙重连要不要续播：蓝牙断开打停的（pausedByBluetooth，
     * 手动暂停会清标记）或设置开自动播放且意图在播；
     * 已在播/集尾/无媒体/儿童锁时段都不播。
     */
    fun bluetoothReconnectShouldResume(
        pausedByBluetooth: Boolean,
        autoPlayOnBluetooth: Boolean,
        wantPlaying: Boolean,
        childLocked: Boolean,
        playWhenReady: Boolean,
        ended: Boolean,
        hasMedia: Boolean,
    ): Boolean = hasMedia && !ended && !playWhenReady && !childLocked &&
        (pausedByBluetooth || (autoPlayOnBluetooth && wantPlaying))

    /**
     * 跳片头静音等待期意图已停（用户暂停/配置停播）：待跳必须
     * 取消并恢复音量，不许缓冲追上后 seek+play 顶起暂停。
     */
    fun introPendingShouldCancel(wantPlaying: Boolean): Boolean =
        !wantPlaying

    /** 集尾过渡期续期上限：30s×6=3 分钟，够取址失败+换源全程 */
    const val TRANSITION_MAX_RENEWALS = 6

    /**
     * 集尾过渡期（保持前台+唤醒锁）要不要续期：界面接管推进时
     * 解析下一集/自动换源可能超过 30s，原先只认服务兜底/错误
     * 恢复任务、界面在解析就到点退前台（2026-12-30 日志
     * transition timeout 后取址才失败），后台可能被系统冻结
     * 断连播。意图还在且停在集尾就续期，封顶防界面真死了
     * 常驻耗电；用户暂停（意图停）不续。
     */
    fun transitionRenewDue(
        wantPlaying: Boolean,
        ended: Boolean,
        renewalsAlready: Int,
    ): Boolean = wantPlaying && ended &&
        renewalsAlready < TRANSITION_MAX_RENEWALS
}
