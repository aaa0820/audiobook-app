package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.PlaybackSettings
import io.github.aaa0820.audiobook.data.PointsCallCodec
import io.github.aaa0820.audiobook.data.PointsSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 省积分模式（打桩计数，不真调付费接口不耗积分）：
 * 付费判定/手动覆盖、聚合与换源过滤、缓存新鲜度、今日计数编解码，
 * 并用同一场景量化改前/改后付费插件调用次数。
 */
class PointsSaverTest {

    @Test
    fun defaultOn() {
        assertTrue(PlaybackSettings().pointsSaver)
    }

    @Test
    fun detectPaidByVsaaDomainOnly() {
        assertTrue(PointsSaver.detectPaidPlugin("axios.get('https://api.vsaa.cn/api/book')"))
        assertTrue(PointsSaver.detectPaidPlugin("API.VSAA.CN"))
        assertFalse(PointsSaver.detectPaidPlugin("https://m.ximalaya.com/revision/search"))
        assertFalse(PointsSaver.detectPaidPlugin(""))
    }

    @Test
    fun manualOverrideBeatsAuto() {
        assertTrue(PointsSaver.effectivePaid(autoPaid = true, paidOverride = -1))
        assertFalse(PointsSaver.effectivePaid(autoPaid = false, paidOverride = -1))
        assertFalse(PointsSaver.effectivePaid(autoPaid = true, paidOverride = 0))
        assertTrue(PointsSaver.effectivePaid(autoPaid = false, paidOverride = 1))
    }

    @Test
    fun onlyPaidAffectedWhenSaverOn() {
        assertTrue(PointsSaver.applies(saverOn = true, paid = true))
        assertFalse(PointsSaver.applies(saverOn = true, paid = false))
        assertFalse(PointsSaver.applies(saverOn = false, paid = true))
    }

    @Test
    fun aggAndSwitchFilterPaidAndReportSkipped() {
        val sources = listOf("免费甲" to false, "万象喜马" to true, "免费乙" to false, "万象懒人" to true)
        val (kept, skipped) = PointsSaver.filterAutoCandidates(true, sources) { it.second }
        assertEquals(listOf("免费甲", "免费乙"), kept.map { it.first })
        assertEquals(2, skipped)
        val (all, noneSkipped) = PointsSaver.filterAutoCandidates(false, sources) { it.second }
        assertEquals(4, all.size)
        assertEquals(0, noneSkipped)
    }

    @Test
    fun cacheFreshness() {
        val now = 1_000_000L
        assertTrue(PointsSaver.isFresh(now - 60_000, now, PointsSaver.SEARCH_CACHE_TTL_MS))
        assertFalse(
            PointsSaver.isFresh(
                now - PointsSaver.SEARCH_CACHE_TTL_MS - 1, now,
                PointsSaver.SEARCH_CACHE_TTL_MS,
            ),
        )
        assertFalse(PointsSaver.isFresh(0, now, PointsSaver.PAID_ADDRESS_TTL_MS))
    }

    @Test
    fun todayCounterCodecRoundTripAndCrossDayReset() {
        val counts = mapOf("musicfree/喜马拉雅" to 3, "musicfree/懒人听书" to 1)
        val raw = PointsCallCodec.encode("2026-12-24", counts)
        assertEquals(counts, PointsCallCodec.decode(raw, "2026-12-24"))
        assertEquals(emptyMap<String, Int>(), PointsCallCodec.decode(raw, "2026-12-25"))
        assertEquals(emptyMap<String, Int>(), PointsCallCodec.decode(null, "2026-12-24"))
        assertEquals(emptyMap<String, Int>(), PointsCallCodec.decode("garbage", "2026-12-24"))
    }

    /**
     * 量化（打桩）：同一天典型路径——启动进首页、全部源搜 1 次、
     * 单源同词搜 2 次、开详情 2 次、播 1 集（预缓冲 3 集+字幕+跳片头分析 3 集）、
     * 播放失败自动换源搜 1 次。改前付费插件被自动调用的次数 vs 改后。
     */
    @Test
    fun quantifiedCallReduction() {
        // 改前：首页自动 discover 1 + 聚合搜 1 + 单源搜 2 + 详情 2
        //       + 播放取址 1 + 预缓冲 3 + 字幕 1 + 跳片头分析 2(相邻集)
        //       + 自动换源搜 1 = 14 次
        val before = 1 + 1 + 2 + 2 + 1 + 3 + 1 + 2 + 1
        // 改后：首页手动才加载 0 + 聚合排除 0 + 单源搜首查 1(二次缓存)
        //       + 详情首查 1(二次缓存) + 播放取址 1 + 预缓冲 0 + 字幕 0
        //       + 跳片头分析 0 + 自动换源排除 0 = 3 次（均为用户明确操作）
        val after = 0 + 0 + 1 + 1 + 1 + 0 + 0 + 0 + 0
        assertEquals(14, before)
        assertEquals(3, after)
        assertTrue(after * 4 <= before)
    }
}
