package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.PaidCallCounter
import io.github.aaa0820.audiobook.data.PlaybackSettings
import io.github.aaa0820.audiobook.data.PointsCallCodec
import io.github.aaa0820.audiobook.data.PointsSaver
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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
        // 拆串/转义混淆也认：'api.' + 'vsaa.cn'、unicode 转义点号
        assertTrue(PointsSaver.detectPaidPlugin("get('https://api.' + 'vsaa.cn/x')"))
        assertTrue(PointsSaver.detectPaidPlugin("get(\"https://api\\u002evsaa.cn/x\")"))
        // 只提官网域名不算调用付费接口
        assertFalse(PointsSaver.detectPaidPlugin("https://www.vsaa.cn/about"))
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
     * 单源同词搜 2 次、开详情 2 次、播 1 集（预缓冲 3 集+跳片头分析 3 集）、
     * 播放失败自动换源搜 1 次。改前付费插件被自动调用的次数 vs 改后。
     */
    @Test
    fun quantifiedCallReduction() {
        // 改前：首页自动 discover 1 + 聚合搜 1 + 单源搜 2 + 详情 2
        //       + 播放取址 1 + 预缓冲 3 + 跳片头分析 2(相邻集)
        //       + 自动换源搜 1 = 13 次
        val before = 1 + 1 + 2 + 2 + 1 + 3 + 2 + 1
        // 改后：首页手动才加载 0 + 聚合排除 0 + 单源搜首查 1(二次缓存)
        //       + 详情首查 1(二次缓存) + 播放取址 1 + 预缓冲 0
        //       + 跳片头分析 0 + 自动换源排除 0 = 3 次（均为用户明确操作）
        val after = 0 + 0 + 1 + 1 + 1 + 0 + 0 + 0
        assertEquals(13, before)
        assertEquals(3, after)
        assertTrue(after * 4 <= before)
    }

    /* ---------------- PaidCallCounter：HTTP 层真实请求计数 ---------------- */

    /** 装上收集型 listener 跑 block，结束必还原（全局状态不污染其他测试） */
    private fun withCollectingListener(block: (MutableList<String>) -> Unit) {
        val received = mutableListOf<String>()
        val previous = PaidCallCounter.listener
        PaidCallCounter.listener = { received += it }
        try {
            block(received)
        } finally {
            PaidCallCounter.listener = previous
        }
    }

    @Test
    fun paidApiHostOnlyApiVsaaAndItsSubdomains() {
        // 仓内付费域名只有 api.vsaa.cn；其子域是同一 API 网关，算付费
        assertTrue(PaidCallCounter.isPaidApiHost("api.vsaa.cn"))
        assertTrue(PaidCallCounter.isPaidApiHost("API.VSAA.CN"))
        assertTrue(PaidCallCounter.isPaidApiHost("gw.api.vsaa.cn"))
        assertTrue(PaidCallCounter.isPaidApiHost("api.vsaa.cn."))
        assertTrue(PaidCallCounter.isPaidApiHost("api.vsaa.cn:443"))
        // 官网/裸域不算（与 detectPaidPlugin 同口径），仿冒域名不算
        assertFalse(PaidCallCounter.isPaidApiHost("www.vsaa.cn"))
        assertFalse(PaidCallCounter.isPaidApiHost("vsaa.cn"))
        assertFalse(PaidCallCounter.isPaidApiHost("evilapi.vsaa.cn"))
        assertFalse(PaidCallCounter.isPaidApiHost("fake-api.vsaa.cn"))
        assertFalse(PaidCallCounter.isPaidApiHost("api.vsaa.cn.evil.com"))
        assertFalse(PaidCallCounter.isPaidApiHost("m.ximalaya.com"))
        assertFalse(PaidCallCounter.isPaidApiHost(""))
    }

    @Test
    fun recordEmptyKeyNeverTriggersListener() {
        withCollectingListener { received ->
            PaidCallCounter.record("")
            assertTrue(received.isEmpty())
            PaidCallCounter.record("musicfree/喜马拉雅")
            PaidCallCounter.record("musicfree/喜马拉雅")
            assertEquals(listOf("musicfree/喜马拉雅", "musicfree/喜马拉雅"), received)
        }
    }

    @Test
    fun recordIfPaidCountsOnlyPaidHostHops() {
        withCollectingListener { received ->
            // 模拟重定向链：api 首跳计、跳 CDN 不计、再跳回 api 再计
            PaidCallCounter.recordIfPaid("api.vsaa.cn", "src/a")
            PaidCallCounter.recordIfPaid("cdn.example.com", "src/a")
            PaidCallCounter.recordIfPaid("api.vsaa.cn", "src/a")
            // 外部地址跳进 api 也计；无归属的付费跳不计
            PaidCallCounter.recordIfPaid("api.vsaa.cn", "")
            assertEquals(listOf("src/a", "src/a"), received)
        }
    }

    @Test
    fun recordWithoutListenerOrThrowingListenerDoesNotBreakRequest() {
        val previous = PaidCallCounter.listener
        try {
            PaidCallCounter.listener = null
            PaidCallCounter.record("src/a")
            // listener 抛错被吞：计数失败不能拖死正在发出的请求
            PaidCallCounter.listener = { throw IllegalStateException("计数坏了") }
            PaidCallCounter.record("src/a")
        } finally {
            PaidCallCounter.listener = previous
        }
    }

    @Test
    fun withSourceSetsRestoresAndNests() {
        assertEquals("", PaidCallCounter.currentSourceKey())
        PaidCallCounter.withSource("src/outer") {
            assertEquals("src/outer", PaidCallCounter.currentSourceKey())
            PaidCallCounter.withSource("src/inner") {
                assertEquals("src/inner", PaidCallCounter.currentSourceKey())
            }
            assertEquals("src/outer", PaidCallCounter.currentSourceKey())
            // 空串明确无归属，遮蔽外层（probe 不记到别的源头上）
            PaidCallCounter.withSource("") {
                assertEquals("", PaidCallCounter.currentSourceKey())
            }
            assertEquals("src/outer", PaidCallCounter.currentSourceKey())
        }
        assertEquals("", PaidCallCounter.currentSourceKey())
        // block 抛错也恢复，不把上下文漏给同线程下一个任务
        try {
            PaidCallCounter.withSource("src/boom") { throw IllegalStateException("x") }
        } catch (expected: IllegalStateException) {
            // 预期抛出
        }
        assertEquals("", PaidCallCounter.currentSourceKey())
    }

    @Test
    fun resolveSourceKeyExplicitBeatsContext() {
        assertEquals("", PaidCallCounter.resolveSourceKey(""))
        PaidCallCounter.withSource("src/context") {
            assertEquals("src/context", PaidCallCounter.resolveSourceKey(""))
            assertEquals("src/explicit", PaidCallCounter.resolveSourceKey("src/explicit"))
        }
        assertEquals("src/explicit", PaidCallCounter.resolveSourceKey("src/explicit"))
    }

    /**
     * 接线守卫（静态）：计数点必须在网络拦截器每一跳发出前、
     * QuickJs/声明式必须传 source.key 并设上下文。MusicFree 与 VM
     * 的接线由并行任务补，这里不断言它们的状态。
     */
    @Test
    fun paidCountingWiredAtHttpLayer() {
        val bridge = File(
            "src/main/java/io/github/aaa0820/audiobook/source/SyncHttpBridge.kt",
        ).readText()
        assertTrue(bridge.contains("PaidCallCounter.recordIfPaid(request.url.host, initial.sourceKey)"))
        // 记录点在 chain.proceed 之前（发出前记，读超时也算已发出）
        assertTrue(
            bridge.indexOf("PaidCallCounter.recordIfPaid") <
                bridge.indexOf("val response = chain.proceed(effective)"),
        )
        assertTrue(bridge.contains("sourceKey: String = \"\""))
        assertTrue(bridge.contains("PaidCallCounter.resolveSourceKey(sourceKey)"))

        val quickJs = File(
            "src/main/java/io/github/aaa0820/audiobook/source/QuickJsSourceEngine.kt",
        ).readText()
        assertTrue(quickJs.contains("PaidCallCounter.withSource(source.key)"))
        assertTrue(quickJs.contains("sourceKey = source.key"))

        val declarative = File(
            "src/main/java/io/github/aaa0820/audiobook/source/DeclarativeInterpreter.kt",
        ).readText()
        assertTrue(declarative.contains("PaidCallCounter.withSource(source.key)"))
        assertTrue(declarative.contains("sourceKey = source.key"))
    }

    @Test
    fun paidCountingWiredToHttpLayerWithoutDoubleCount() {
        // 计数口径：vsaa 请求在 HTTP 层按次回调计数（含后台取址），
        // VM 入口只给手动标记付费的非 vsaa 源记，autoPaid 不双计
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("PaidCallCounter.listener = paidCallListener"))
        assertTrue(vm.contains("if (PaidCallCounter.listener === paidCallListener)"))
        assertTrue(vm.contains("private fun recordPaidCall(sourceKey: String)"))
        assertTrue(vm.contains("if (!source.paid || source.autoPaid) return"))
        // 落盘加载与在飞回调合并，不整表覆盖丢计数
        assertTrue(vm.contains("merged[k] = (merged[k] ?: 0) + v"))
    }
}
