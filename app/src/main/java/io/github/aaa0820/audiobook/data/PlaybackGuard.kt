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
