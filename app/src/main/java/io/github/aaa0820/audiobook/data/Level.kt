package io.github.aaa0820.audiobook.data

/**
 * 假账号等级（本地自娱，不联网不登录，照用户 2026-12-24 参考图「我的等级」）。
 * 科举称号 LV1-8：童生→秀才→举人→贡士→进士→探花→榜眼→状元。
 *
 * 成长值真算（不写死，规则页/明细弹层同口径展示）：
 *   累计收听分钟（1 分钟 = 1） + 累计收听天数 × 20
 *   + 听完集数 × 5 + 每日任务奖励累计（完成时真加、按天防重复领取）
 * mock 历史核对：累计 17940 秒 = 299 分钟、收听 6 天、听完 18 集、
 * 任务奖励累计 40 → 299 + 120 + 90 + 40 = 549，落 LV3 举人（500–1200）。
 */
data class LevelDef(
    val lv: Int,
    val title: String,
    /** 达到本级所需成长值 */
    val threshold: Int,
    /** 徽章底色 / 深色（ARGB），本地绘制徽章与头像框共用 */
    val colorLight: Long,
    val colorDeep: Long,
)

object Levels {
    val all = listOf(
        LevelDef(1, "童生", 0, 0xFFE3EDE4, 0xFF4A6B57),
        LevelDef(2, "秀才", 200, 0xFFDDE8F2, 0xFF3E5E96),
        LevelDef(3, "举人", 500, 0xFFE4E0F2, 0xFF4A3E7A),
        LevelDef(4, "贡士", 1200, 0xFFF2E8D8, 0xFF8A6D3B),
        LevelDef(5, "进士", 2500, 0xFFF2DDD8, 0xFF96503E),
        LevelDef(6, "探花", 5000, 0xFFF2DCE6, 0xFFA85A72),
        LevelDef(7, "榜眼", 9000, 0xFFD8ECEC, 0xFF2E6B72),
        LevelDef(8, "状元", 15000, 0xFFF6E8C8, 0xFF9E7A1E),
    )

    fun of(growth: Int): LevelDef = all.last { growth >= it.threshold }

    fun next(growth: Int): LevelDef? = all.firstOrNull { growth < it.threshold }

    /** 本级内进度 0..1（满级为 1） */
    fun progressInLevel(growth: Int): Float {
        val cur = of(growth)
        val nxt = next(growth) ?: return 1f
        return ((growth - cur.threshold).toFloat() / (nxt.threshold - cur.threshold))
            .coerceIn(0f, 1f)
    }
}

/** 成长值明细（等级页「明细」弹层逐项展示，与总数对得上） */
data class GrowthBreakdown(
    val listenMinutes: Int,
    val listenDays: Int,
    val finishedEpisodes: Int,
    val taskBonus: Int,
) {
    val fromMinutes: Int get() = listenMinutes
    val fromDays: Int get() = listenDays * 20
    val fromFinished: Int get() = finishedEpisodes * 5
    val total: Int get() = fromMinutes + fromDays + fromFinished + taskBonus
}

fun growthOf(
    history: List<HistoryItem>,
    finishedEpisodes: Int,
    taskBonus: Int,
): GrowthBreakdown = GrowthBreakdown(
    listenMinutes = history.sumOf { it.listenedSec } / 60,
    listenDays = history.map { it.daysAgo }.toSet().size,
    finishedEpisodes = finishedEpisodes,
    taskBonus = taskBonus,
)

/** 收听统计（今日/累计/连续天数），「我的」与成就页共用同一口径 */
data class ListenStats(
    val todaySec: Int,
    val totalSec: Int,
    val streakDays: Int,
    val listenDays: Int,
)

fun listenStats(history: List<HistoryItem>): ListenStats {
    val days = history.map { it.daysAgo }.toSet()
    var streak = 0
    while (streak in days) streak++
    return ListenStats(
        todaySec = history.filter { it.daysAgo == 0 }.sumOf { it.listenedSec },
        totalSec = history.sumOf { it.listenedSec },
        streakDays = streak,
        listenDays = days.size,
    )
}

/** 累计收听大字文案：17940 秒 -> 4 小时 59 分钟；不足 1 小时 -> 43 分钟 */
fun fmtListenLong(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "$h 小时 $m 分钟" else "$m 分钟"
}

/**
 * 每日任务：进度真算自今日数据（今日收听秒数 / 今日听完集数 / 今日加入书架数），
 * 完成打勾且成长值真加（奖励进 taskBonus，按天防重复领取，见 AppViewModel）。
 */
data class DailyTask(
    val id: String,
    val title: String,
    val desc: String,
    val reward: Int,
    val progress: Int,
    val target: Int,
    /** 未完成时的行动按钮文案与去向 */
    val actionLabel: String,
) {
    val done: Boolean get() = progress >= target
}

fun dailyTasks(todaySec: Int, finishedToday: Int, shelfAddedToday: Int): List<DailyTask> =
    listOf(
        DailyTask(
            "listen30", "收听 30 分钟", "今日已收听 ${todaySec / 60} 分钟",
            reward = 10, progress = (todaySec / 60).coerceAtMost(30), target = 30,
            actionLabel = "去收听",
        ),
        DailyTask(
            "finish1", "听完一集", "今日已听完 $finishedToday 集",
            reward = 10, progress = finishedToday.coerceAtMost(1), target = 1,
            actionLabel = "去收听",
        ),
        DailyTask(
            "listen60", "收听 60 分钟", "今日已收听 ${todaySec / 60} 分钟",
            reward = 15, progress = (todaySec / 60).coerceAtMost(60), target = 60,
            actionLabel = "去收听",
        ),
        DailyTask(
            "shelf1", "加入书架一本", "今日已加入 $shelfAddedToday 本",
            reward = 5, progress = shelfAddedToday.coerceAtMost(1), target = 1,
            actionLabel = "去书架",
        ),
    )
