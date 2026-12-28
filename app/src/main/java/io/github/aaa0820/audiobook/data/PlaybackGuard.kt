package io.github.aaa0820.audiobook.data

/**
 * 听书设置守卫（2026-12-24 照参考图补）：夜间暂停时刻、儿童锁时段、
 * 追更更新集数。纯函数便于单测，时刻统一用一天内分钟数 0..1439。
 */
object PlaybackGuard {
    fun minuteOfDay(hour: Int, minute: Int): Int =
        ((hour % 24 + 24) % 24) * 60 + ((minute % 60 + 60) % 60)

    /** 儿童锁：start<=end 为同日时段，start>end 为跨夜（如 22:30 至次日 7:00） */
    fun isChildLocked(nowMin: Int, startMin: Int, endMin: Int): Boolean {
        if (startMin == endMin) return false
        return if (startMin < endMin) nowMin in startMin until endMin
        else nowMin >= startMin || nowMin < endMin
    }

    /** 夜间暂停：到点那一分钟触发（VM 另按日期防同一天重复触发） */
    fun isNightPauseMinute(nowMin: Int, targetMin: Int): Boolean = nowMin == targetMin

    fun fmtClock(hour: Int, minute: Int): String =
        "%d:%02d".format(((hour % 24) + 24) % 24, ((minute % 60) + 60) % 60)
}

/**
 * 连播推进判定（2026-12-28「播放了一集又暂停了」：第353集播到集尾
 * 停下、下一集灰色）。播放列表是旧目录缓存/部分前缀时，当前集在
 * 列表里是「最后一集」但书其实还有下一集——到末尾先刷新目录再决定
 * 停不停，下一集按钮按已知总集数放行，ENDED 事件被吞时 tick 兜底。
 */
object AdvanceLogic {
    /** 目录缓存超过这个年龄，到列表末尾先刷新确认有没有新集 */
    const val END_REFRESH_STALE_MS = 30 * 60_000L

    /** 下一集是否存在：已加载列表里有，或已知总集数还没听完 */
    fun hasNext(chapterIndex: Int, loadedCount: Int, knownTotal: Int): Boolean =
        chapterIndex + 1 < loadedCount || chapterIndex + 1 < knownTotal

    /**
     * 已在已加载列表末尾、播完要不要先刷新目录：
     * 已知总集数比已加载多（部分前缀/旧缓存）必刷新；
     * 免费源到末尾一律刷新一次确认（2026-12-28 v1.0.114 仍停：
     * 原先靠目录缓存年龄>30分钟才刷，但起播每集都把缓存时间戳
     * 刷成现在，年龄永远只有一集时长，刷新永不触发、播完就停。
     * 末尾一集才刷一次，成本可忽略，不再看年龄）；
     * 付费源只在确定有更多集时刷新，不白扣积分；
     * 同一集刷新成功确认仍是末尾就真停（失败重试由调用方计数封顶）。
     */
    fun shouldRefreshAtEnd(
        loadedCount: Int,
        knownTotal: Int,
        cacheAgeMs: Long,
        paidSource: Boolean,
        alreadyRefreshed: Boolean,
    ): Boolean {
        if (alreadyRefreshed) return false
        if (knownTotal > loadedCount) return true
        return !paidSource
    }

    /**
     * ENDED tick 兜底：事件那一刻 playerLoading/advancing 挡住推进时，
     * 事件不会重发、集尾就永久暂停。tick 里状态仍 ENDED、位置在集尾、
     * 本集还没处理过播完、用户没暂停（playWhenReady）才补推进；
     * 刚装载 2.5 秒内的迟到 ENDED（旧集事件）不补。
     */
    fun endedWatchdogReady(
        positionMs: Long,
        durationMs: Long,
        sinceStartMs: Long,
        playWhenReady: Boolean,
        alreadyHandled: Boolean,
    ): Boolean {
        if (!playWhenReady || alreadyHandled) return false
        if (sinceStartMs < 2_500) return false
        return durationMs <= 0 || positionMs >= durationMs - 3_000
    }
}

/** 追更状态一行：上次已知总集数 + 本次新增集数 */
data class FollowState(val knownCount: Int, val newCount: Int)

/**
 * 追更状态编解码（存 SettingsStore，不进备份）：
 * 首行上次刷新日期，其余每行 known \t new \t bookKey（key 可含 |）。
 */
object FollowCodec {
    fun encode(date: String, states: Map<String, FollowState>): String =
        (listOf(date) + states.entries.map { (k, v) -> "${v.knownCount}\t${v.newCount}\t$k" })
            .joinToString("\n")

    fun decode(raw: String?): Pair<String?, Map<String, FollowState>> {
        val lines = raw?.split('\n')?.filter { it.isNotBlank() } ?: return null to emptyMap()
        if (lines.isEmpty()) return null to emptyMap()
        val states = lines.drop(1).mapNotNull { line ->
            val p = line.split('\t', limit = 3)
            if (p.size < 3) null
            else p[2] to FollowState(p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 0)
        }.toMap()
        return lines.first() to states
    }

    /** 刷新一本：新增 = 总集数超过已知部分，首次见到（known<=0）不算新增 */
    fun refreshed(knownCount: Int, totalCount: Int): FollowState =
        FollowState(
            knownCount = maxOf(knownCount, totalCount),
            newCount = if (knownCount > 0) maxOf(0, totalCount - knownCount) else 0,
        )
}
