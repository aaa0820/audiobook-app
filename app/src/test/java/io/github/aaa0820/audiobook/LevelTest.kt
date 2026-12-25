package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.HistoryItem
import io.github.aaa0820.audiobook.data.Levels
import io.github.aaa0820.audiobook.data.dailyTasks
import io.github.aaa0820.audiobook.data.fmtListenLong
import io.github.aaa0820.audiobook.data.growthOf
import io.github.aaa0820.audiobook.data.ListenRow
import io.github.aaa0820.audiobook.data.fmtListenShort
import io.github.aaa0820.audiobook.data.goalEncouragement
import io.github.aaa0820.audiobook.data.goalPercent
import io.github.aaa0820.audiobook.data.listenStats
import io.github.aaa0820.audiobook.data.mineListenStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelTest {
    // 累计 17940 秒、今日 3900 秒、连续 4 天、共 6 天（原 history 口径）
    private val history = listOf(
        HistoryItem("b1", 47, 642, 0.38f, "今天 08:12", listenedSec = 2580, daysAgo = 0),
        HistoryItem("b8", 32, 418, 0.31f, "今天 07:26", listenedSec = 1320, daysAgo = 0),
        HistoryItem("b7", 12, 905, 0.72f, "昨天 22:05", listenedSec = 2700, daysAgo = 1),
        HistoryItem("b4", 95, 860, 0.57f, "昨天 21:40", listenedSec = 3540, daysAgo = 1),
        HistoryItem("b3", 58, 264, 0.19f, "前天 12:30", listenedSec = 1800, daysAgo = 2),
        HistoryItem("b10", 88, 512, 0.44f, "3天前", listenedSec = 2400, daysAgo = 3),
        HistoryItem("b2", 66, 96, 0.08f, "上周五", listenedSec = 1500, daysAgo = 5),
        HistoryItem("b11", 21, 733, 0.63f, "上周四", listenedSec = 2100, daysAgo = 6),
    )

    @Test
    fun mockHistoryGrowthIs549Level3() {
        // mock 历史：累计 17940 秒=299 分钟、收听 6 天；种子听完 18 集、任务奖励 40
        val g = growthOf(history, finishedEpisodes = 18, taskBonus = 40)
        assertEquals(299, g.listenMinutes)
        assertEquals(6, g.listenDays)
        assertEquals(299 + 120 + 90 + 40, g.total)
        assertEquals(549, g.total)
        val level = Levels.of(g.total)
        assertEquals(3, level.lv)
        assertEquals("举人", level.title)
        assertEquals(1200, Levels.next(g.total)?.threshold)
    }

    @Test
    fun statsFromMockHistory() {
        val stats = listenStats(history)
        assertEquals(3900, stats.todaySec) // 今日 1小时5分
        assertEquals(17940, stats.totalSec) // 累计 4小时59分
        assertEquals(4, stats.streakDays)
        assertEquals(6, stats.listenDays)
        assertEquals("4 小时 59 分钟", fmtListenLong(stats.totalSec))
    }

    @Test
    fun thresholdsAndProgress() {
        assertEquals("童生", Levels.of(0).title)
        assertEquals("秀才", Levels.of(200).title)
        assertEquals("举人", Levels.of(1199).title)
        assertEquals("贡士", Levels.of(1200).title)
        assertEquals("状元", Levels.of(99999).title)
        assertEquals(null, Levels.next(15000))
        assertTrue(Levels.progressInLevel(549) in 0.06f..0.08f) // 49/700
        assertEquals(1f, Levels.progressInLevel(15000))
    }

    @Test
    fun dailyTasksFromTodayData() {
        // mock 今日 65 分钟、听完 2 集、未加书架
        val tasks = dailyTasks(todaySec = 3900, finishedToday = 2, shelfAddedToday = 0)
        val byId = tasks.associateBy { it.id }
        assertTrue(byId.getValue("listen30").done)
        assertTrue(byId.getValue("finish1").done)
        assertTrue(byId.getValue("listen60").done)
        assertTrue(!byId.getValue("shelf1").done)
        assertEquals(35, tasks.filter { it.done }.sumOf { it.reward })
    }

    @Test
    fun mineStatsFromDayRows() {
        // 今天 = epochDay 20447（2025-12-25 周四）；旧数据只进累计不冒充今日
        val today = 20447L
        val rows = listOf(
            ListenRow(today, "喜马拉雅", "b1", "大奉打更人 | 头陀渊领衔多人有声剧", 48),
            ListenRow(today - 1, "喜马拉雅", "b1", "大奉打更人", 3600),
            ListenRow(today - 30, "听友", "b2", "三体（刘慈欣著）", 1800),
        )
        val m = mineListenStats(rows, today)
        assertEquals(48, m.todaySec)
        assertEquals(48 + 3600, m.weekSec)
        assertEquals(48 + 3600 + 1800, m.totalSec)
        assertEquals(2, m.bookCount)
        assertEquals(7, m.week.size)
        assertEquals("四", m.week.last().label)
        assertTrue(m.week.last().isToday)
        assertEquals(48, m.week.last().sec)
        assertEquals(3600, m.week[5].sec)
        // 按源：喜马 3648 秒占 67%，听友 1800 秒占 33%
        assertEquals("喜马拉雅", m.bySource[0].name)
        assertEquals(67, m.bySource[0].percent)
        assertEquals(33, m.bySource[1].percent)
        // 排行书名净化、百分比真算
        assertEquals("大奉打更人", m.ranking[0].title)
        assertEquals(3648, m.ranking[0].sec)
        assertEquals("三体", m.ranking[1].title)
        // 目标环：48 秒 / 30 分钟 ≈ 3%（四舍五入，照参考图）；达标 100%
        assertEquals(3, goalPercent(48, 30))
        assertEquals(100, goalPercent(1800, 30))
        assertEquals("开始你的第一段收听吧", goalEncouragement(0, 30))
        assertEquals("今日目标已达成，听得真投入", goalEncouragement(1800, 30))
        assertEquals("48秒", fmtListenShort(48))
        assertEquals("25分钟", fmtListenShort(1500))
        assertEquals("1.5小时", fmtListenShort(5400))
        // 空历史全真 0
        val empty = mineListenStats(emptyList(), today)
        assertEquals(0, empty.todaySec)
        assertTrue(empty.bySource.isEmpty() && empty.ranking.isEmpty())
    }

    @Test
    fun emptyHistoryIsLevel1() {
        val g = growthOf(emptyList<HistoryItem>(), finishedEpisodes = 0, taskBonus = 0)
        assertEquals(0, g.total)
        assertEquals(1, Levels.of(g.total).lv)
    }
}
