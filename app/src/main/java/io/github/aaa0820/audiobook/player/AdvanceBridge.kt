package io.github.aaa0820.audiobook.player

import io.github.aaa0820.audiobook.data.AudioQuality

/**
 * 连播队列桥（2026-12-28 借鉴 XMPro 架构思路，AGPL 只借思路不搬代码）：
 * 界面（AppViewModel）每集起播成功后把「当前集 + 下一集」快照发布到这里，
 * 播放服务 STATE_ENDED 时先接事件——界面还在就交回界面 advance
 * （目录刷新/定时/换源等全套逻辑在界面侧），界面已被系统清掉
 * （endedHandler 注销）时服务凭快照自己解析下一集播，不再停在集尾。
 * 快照只含下一集的定位信息，地址先走 PrefetchManager 已解析/已缓冲
 * 缓存；缓存 miss 时服务凭 [PlaybackQueueBridge.addressResolver] 真走源
 * 解析（2026-12-29 日志实证：预取窗口只有界面在时才滚动，界面被清后
 * 服务连播 397→398 把预取的 3 集耗尽，399 集 resolve miss 三次
 * giveUp noAddress 停在集尾，界面回来才续——只靠预取缓存必然耗尽）。
 * 取址闭包由界面发布快照时注册、只捕获引擎/源/书/目录等独立对象，
 * 不捕获 ViewModel，界面被清后进程与服务同在、闭包仍可用；进程被杀
 * 服务与播放一起停，不存在闭包失效还要连播的场景。
 */
/** 目录轻量行：服务兜底连播只需标题+时长，不带源侧字段 */
data class ChapterLite(val title: String, val durationSec: Int)

data class QueueSnapshot(
    /** 当前集 mediaId（=cacheKey 形态 bookId:idx[@quality]） */
    val currentMediaId: String,
    val bookId: String,
    val chapterIndex: Int,
    /** 已加载目录（标题/时长）：服务兜底逐集推进，地址靠预解析缓存 */
    val chapters: List<ChapterLite>,
    val bookTitle: String,
    val coverUrl: String?,
    /** 生效跳片头秒数（智能锁定/微调/手动，界面侧算好） */
    val introSec: Int,
    val quality: AudioQuality,
    /** 定时按集数还允许播完的集数（含当前集），0=未设；=1 时播完停 */
    val sleepLeft: Int,
    /** 本集装载起播时刻（防误跳锁②：起播宽限） */
    val startedAtMs: Long,
    /**
     * 是否允许提前预解析后面集地址（滚动预取）：付费省积分/
     * capabilities.prefetch=false 时为 false，服务只在集尾真推进时
     * 解析下一集（实际播放调用），不提前取址扣分/违源约定。
     */
    val prefetchAllowed: Boolean = true,
    /**
     * 已知总集数（详情/书架口径）：已加载目录是部分前缀/旧缓存时
     * chapters.size 不是真末尾。服务兜底到已加载末尾但已知还有
     * 更多集时，凭取址闭包拉新目录确认，不直接 giveUp 停播。
     */
    val knownTotal: Int = 0,
    /**
     * 分钟定时截止时刻（epoch ms，0=未设）：分钟定时原先只在 VM
     * tick 里倒计时，界面被清就永不触发（播过头）。快照带截止
     * 时刻，服务看门狗到点停播，界面在不在都生效。
     */
    val sleepDeadlineMs: Long = 0L,
    /**
     * 服务端断点落盘所需书目字段（界面发布时填）：界面被系统清掉后
     * VM 的 flushProgress 不再跑，服务看门狗凭这些字段自己写
     * shelf/history（见 PlaybackService.persistProgressIfUiGone）。
     * shelfKey 是书架/历史行键（Book.coverKey，换源后仍是原书行），
     * 与 bookId（当前源 id）可能不同。旧快照/测试构造默认空=不落盘。
     */
    val shelfKey: String = "",
    val sourceKey: String = "",
    val bookUrl: String = "",
    val urlAsIs: Boolean = false,
    val author: String = "",
    val narrator: String = "",
    val sourceName: String = "",
    val coverColor: Long = 0L,
) {
    val nextIndex: Int get() = chapterIndex + 1
    val hasNext: Boolean get() = nextIndex in chapters.indices
    /** 已加载目录之外已知还有集（部分前缀/旧缓存）：末尾要先确认再停 */
    val mayHaveMoreBeyondLoaded: Boolean
        get() = !hasNext && nextIndex < knownTotal
    val stopAfterThis: Boolean get() = sleepLeft == 1
}

object PlaybackQueueBridge {
    @Volatile
    var snapshot: QueueSnapshot? = null
        private set

    /**
     * 界面侧 ENDED 接管回调：入参播完集 mediaId，返回 true=界面已接
     * （advance/定时停/真末尾明示都算接），false/null=没人接，
     * 服务走兜底连播。VM onCleared 时注销——这正是「界面没人接」的信号。
     */
    @Volatile
    var endedHandler: ((String) -> Boolean)? = null

    /**
     * 服务兜底取址：(bookId, 集号) -> 直链，界面发布快照时注册。
     * 只捕获引擎/源/书/目录/预取管理器等独立对象，不捕获 ViewModel——
     * VM onCleared 注销 endedHandler 但绝不注销它，界面没人接时服务
     * 靠它真走源解析下一集，不再只等预取缓存（窗口耗尽必停，见文件头）。
     * 关胶囊/停播随快照一并作废。
     */
    @Volatile
    var addressResolver: (suspend (String, Int) -> ChapterAudio?)? = null

    fun publish(next: QueueSnapshot) {
        snapshot = next
    }

    /** 关胶囊/停播：快照与取址闭包一并作废，服务不再兜底顶起 */
    fun clear() {
        snapshot = null
        addressResolver = null
    }

    /**
     * 已删历史墓碑（界面删正在播的书历史时写）：界面被清后服务
     * 落盘不许把同集历史写回来复活；进下一集/显式点播解除。
     */
    @Volatile
    var deletedHistoryShelfKey: String? = null
    @Volatile
    var deletedHistoryChapter: Int = -1

    fun hasEndedCollector(): Boolean = endedHandler != null
}

/**
 * 防误跳三道锁（借鉴 XMPro 连播判定口径，纯函数可单测）：
 * ① 集 ID 对上：ENDED 事件的集必须就是当前装载集，旧集迟到事件不算；
 * ② 起播 1.5 秒内不算播完：刚装载就 ENDED 是旧集事件/装载竞态，
 *    真播完的集位置在集尾、tick/服务延迟复查会补推进，不丢连播；
 * ③ 2 秒内不重复推进：片尾触发与 ENDED 双路、事件重发只推进一次。
 * 界面 advance 与服务兜底共用同一判定，两边不打架。
 */
object AdvanceLocks {
    const val START_GRACE_MS = 1_500L
    const val DEDUP_MS = 2_000L

    fun endedAccepted(
        eventMediaId: String?,
        currentMediaId: String?,
        sinceStartMs: Long,
        lastAdvanceAtMs: Long,
        nowMs: Long,
        // 播放意图：用户已暂停（拖到集尾/集尾暂停）不推进，
        // ENDED 本身把 playWhenReady 打停不改意图，真播完仍推进。
        // 默认 true 兼容界面侧旧调用，服务侧传真实意图。
        wantPlaying: Boolean = true,
    ): Boolean {
        if (!wantPlaying) return false
        if (eventMediaId.isNullOrEmpty() || eventMediaId != currentMediaId) return false
        // 负值=系统时钟回拨：宽限/去重判定失效时放行（集 ID 锁仍在），
        // 否则 ENDED 被永久拒绝、服务延迟复查还会每 1.7 秒空转
        if (sinceStartMs in 0 until START_GRACE_MS) return false
        if (lastAdvanceAtMs > 0 && nowMs >= lastAdvanceAtMs &&
            nowMs - lastAdvanceAtMs < DEDUP_MS
        ) return false
        return true
    }
}

/**
 * 跳头尾用 SilenceSkipping 替代 seek 的评估结论（2026-12-28）：
 * 不能替代。实测片头 19–61 秒是主题音乐+逐集报幕、片尾是音乐拖尾，
 * 都不是静音，SilenceSkippingAudioProcessor 只裁静音段，裁不掉音乐/
 * 报幕；智能识别秒数 + seek 才是对的跳法（已落地）。静音跳只作
 * 「跳静音」独立功能保留（句间停顿），参数借 XMPro 口径调灵敏：
 * 静音 ≥300ms 才裁、最多保留 100ms，Media3 默认 2 秒才裁对有声书
 * 句间停顿几乎不生效。
 */
object SilenceSkipTuning {
    const val MIN_SILENCE_US = 300_000L
    const val MAX_KEEP_US = 100_000L
    const val THRESHOLD_LEVEL: Short = 0x200
}

/**
 * 服务端落盘的进度口径（与 VM flushProgress/bookProgress 同公式，
 * 纯函数可单测）：本集进度 = 位置/时长钳 0..1（时长未知为 0）；
 * 全书进度 = (已听集数 + 本集进度) / 总集数，总集数未知为 0。
 */
internal fun chapterProgressFraction(positionSec: Int, durationSec: Int): Float =
    if (durationSec > 0) {
        (positionSec.toFloat() / durationSec).coerceIn(0f, 1f)
    } else {
        0f
    }

internal fun bookProgressFraction(
    chapterIndex: Int,
    positionSec: Int,
    durationSec: Int,
    chapterCount: Int,
): Float = if (chapterCount > 0) {
    ((chapterIndex + chapterProgressFraction(positionSec, durationSec)) /
        chapterCount).coerceIn(0f, 1f)
} else {
    0f
}

/** 服务端落盘节流判定：播放中每 interval 落一次；暂停时位置变了补落一次 */
internal fun serviceProgressPersistDue(
    nowMs: Long,
    lastPersistAtMs: Long,
    intervalMs: Long,
    isPlaying: Boolean,
    positionSec: Int,
    lastPersistedPositionSec: Int,
    sameMedia: Boolean,
): Boolean = when {
    !sameMedia -> true
    isPlaying -> nowMs - lastPersistAtMs >= intervalMs
    else -> positionSec != lastPersistedPositionSec
}
