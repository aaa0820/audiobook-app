package io.github.aaa0820.audiobook.player

import io.github.aaa0820.audiobook.data.AudioQuality

/**
 * 连播队列桥（2026-12-28 借鉴 XMPro 架构思路，AGPL 只借思路不搬代码）：
 * 界面（AppViewModel）每集起播成功后把「当前集 + 下一集」快照发布到这里，
 * 播放服务 STATE_ENDED 时先接事件——界面还在就交回界面 advance
 * （目录刷新/定时/换源等全套逻辑在界面侧），界面已被系统清掉
 * （endedHandler 注销）时服务凭快照自己解析下一集播，不再停在集尾。
 * 快照只含下一集的定位信息，地址解析走 PrefetchManager 已解析/已缓冲
 * 缓存（预缓冲通常已把后面几集解析+下载好），服务不重复实现源 JS 引擎。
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
) {
    val nextIndex: Int get() = chapterIndex + 1
    val hasNext: Boolean get() = nextIndex in chapters.indices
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

    fun publish(next: QueueSnapshot) {
        snapshot = next
    }

    /** 关胶囊/停播：快照作废，服务不再兜底顶起 */
    fun clear() {
        snapshot = null
    }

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
    ): Boolean {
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
