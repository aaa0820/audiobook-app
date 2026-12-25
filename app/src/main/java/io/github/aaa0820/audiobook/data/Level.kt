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
        LevelDef(1, "童生", 0, 0xFFF6ECD7, 0xFF9A7422),
        LevelDef(2, "秀才", 200, 0xFFF2E3C4, 0xFF94701F),
        LevelDef(3, "举人", 500, 0xFFEDD9AC, 0xFF8A6D3B),
        LevelDef(4, "贡士", 1200, 0xFFE8CF94, 0xFF7D5F1E),
        LevelDef(5, "进士", 2500, 0xFFDFC27C, 0xFF6B5210),
        LevelDef(6, "探花", 5000, 0xFFD6B465, 0xFF5F470E),
        LevelDef(7, "榜眼", 9000, 0xFFC79A4B, 0xFF4A380A),
        LevelDef(8, "状元", 15000, 0xFFB98A3E, 0xFF3A2C07),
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

/**
 * 「我的」页统计（2026-12-25 照 ts-agk 参考图）：历史本就是「书+天」一行
 * （HistoryEntity.dayEpoch + listenedSec + sourceName），今日/近7天/累计/
 * 一周柱状/按源分析/按书排行全部按行真算，不另建表、不编造。
 * 「本周」口径 = 近 7 天（含今天，与柱状图同窗）。
 */
data class ListenRow(
    val dayEpoch: Long,
    val sourceName: String,
    val bookKey: String,
    val title: String,
    val listenedSec: Int,
)

data class DayListen(val label: String, val sec: Int, val isToday: Boolean)

data class SourceListen(val name: String, val sec: Int, val percent: Int)

data class BookListen(val bookKey: String, val title: String, val sec: Int, val percent: Int)

data class MineListenStats(
    val todaySec: Int,
    val weekSec: Int,
    val totalSec: Int,
    val bookCount: Int,
    val week: List<DayListen>,
    val bySource: List<SourceListen>,
    val ranking: List<BookListen>,
)

private val WEEKDAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

fun mineListenStats(rows: List<ListenRow>, todayEpoch: Long): MineListenStats {
    val total = rows.sumOf { it.listenedSec }
    fun pct(sec: Int): Int = if (total <= 0) 0 else (sec * 100 + total / 2) / total
    val week = (6 downTo 0).map { ago ->
        val day = todayEpoch - ago
        DayListen(
            // epochDay 0 = 1970-01-01 周四，+3 后 0=周一
            label = WEEKDAY_LABELS[((day + 3) % 7).toInt()],
            sec = rows.filter { it.dayEpoch == day }.sumOf { it.listenedSec },
            isToday = ago == 0,
        )
    }
    return MineListenStats(
        todaySec = week.last().sec,
        weekSec = week.sumOf { it.sec },
        totalSec = total,
        bookCount = rows.map { it.bookKey }.toSet().size,
        week = week,
        bySource = rows.groupBy { it.sourceName.ifBlank { "未知来源" } }
            .map { (name, rs) -> rs.sumOf { it.listenedSec }.let { SourceListen(name, it, pct(it)) } }
            .filter { it.sec > 0 }
            .sortedByDescending { it.sec },
        ranking = rows.groupBy { it.bookKey }
            .map { (key, rs) ->
                val sec = rs.sumOf { it.listenedSec }
                BookListen(key, cleanBookTitle(rs.first().title), sec, pct(sec))
            }
            .filter { it.sec > 0 }
            .sortedByDescending { it.sec }
            .take(10),
    )
}

/** 每日目标可选档位（分钟），默认 30 */
val DAILY_GOAL_OPTIONS = listOf(15, 30, 60, 90, 120)

/** 目标完成百分比（可超 100，环形进度显示时再截断） */
fun goalPercent(todaySec: Int, goalMinutes: Int): Int =
    if (goalMinutes <= 0) 0 else (todaySec * 100 + goalMinutes * 30) / (goalMinutes * 60)

/** 鼓励文案按完成度分档 */
fun goalEncouragement(todaySec: Int, goalMinutes: Int): String {
    val pct = goalPercent(todaySec, goalMinutes)
    return when {
        todaySec <= 0 -> "开始你的第一段收听吧"
        pct >= 100 -> "今日目标已达成，听得真投入"
        pct >= 50 -> "过半了，继续保持"
        else -> "继续保持，明天也来听听吧"
    }
}

/**
 * 时长拆数字+单位（大字/小卡共用）：48秒 / 25分钟 / 1.5小时。
 * 返回 (数字, 单位)。
 */
fun fmtListenParts(sec: Int): Pair<String, String> = when {
    sec < 60 -> "$sec" to "秒"
    sec < 3600 -> "${sec / 60}" to "分钟"
    else -> {
        val h = sec / 3600.0
        (if (h % 1.0 == 0.0) "${h.toInt()}" else "%.1f".format(h)) to "小时"
    }
}

/** 时长短文案：48秒 / 25分钟 / 1.5小时 */
fun fmtListenShort(sec: Int): String = fmtListenParts(sec).let { "${it.first}${it.second}" }
