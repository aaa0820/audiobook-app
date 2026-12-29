package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.HeaderRegistry
import io.github.aaa0820.audiobook.player.SkipDetection
import io.github.aaa0820.audiobook.player.bookProgressFraction
import io.github.aaa0820.audiobook.player.chapterProgressFraction
import io.github.aaa0820.audiobook.player.serviceProgressPersistDue
import io.github.aaa0820.audiobook.source.ActiveCallRegistry
import io.github.aaa0820.audiobook.source.withTimeoutCancellingCalls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * 外部审查线B（播放/CI/P2）行为测试：真跑纯逻辑/注册表，
 * 不用 contains 文本守卫冒充验证。
 */
class AuditBPlaybackTest {

    private fun newCall() = OkHttpClient().newCall(
        Request.Builder().url("https://example.com/audio.mp3").build(),
    )

    @Test
    fun registryCancelAllCancelsActiveAndFutureCalls() {
        val registry = ActiveCallRegistry()
        val active = newCall()
        // register 是 internal，测试同模块可调
        registry.register(active)
        assertEquals(1, registry.activeCount)
        registry.cancelAll()
        assertTrue(active.isCanceled())
        // 超时后脚本再发的请求登记即取消，不占队列
        val late = newCall()
        registry.register(late)
        assertTrue(late.isCanceled())
        registry.unregister(active)
        assertEquals(1, registry.activeCount)
    }

    @Test(timeout = 10_000)
    fun timeoutCancelsBlockedCallInsteadOfWaitingBudget() = runBlocking {
        val registry = ActiveCallRegistry()
        val call = newCall()
        val startedAt = System.currentTimeMillis()
        val result = withTimeoutCancellingCalls(registry, 200L) {
            withContext(Dispatchers.IO) {
                registry.register(call)
                try {
                    // 模拟同步 execute() 阻塞：等取消才抛错退出
                    while (!call.isCanceled()) Thread.sleep(10)
                    throw IOException("Canceled")
                } finally {
                    registry.unregister(call)
                }
            }
        }
        val elapsed = System.currentTimeMillis() - startedAt
        assertNull(result)
        assertTrue(call.isCanceled())
        assertTrue("超时应快速返回而非等满阻塞，elapsed=$elapsed", elapsed < 5_000)
    }

    @Test
    fun headerRegistryAmbiguousHostPathStopsFallbackButKeepsExact() {
        val registry = HeaderRegistry(10)
        val refererA = mapOf("Referer" to "https://a.example/")
        val refererB = mapOf("Referer" to "https://b.example/")
        registry.register("https://cdn.example.com/book/1.mp3?sig=aaa", refererA)
        // 签名变化同 host+path、同头：兜底命中
        assertEquals(
            refererA,
            registry.lookup("https://cdn.example.com/book/1.mp3?sig=bbb"),
        )
        // 另一源同 CDN 同 path 不同头：兜底停用，防串头 403
        registry.register("https://cdn.example.com/book/1.mp3?sig=ccc", refererB)
        assertNull(registry.lookup("https://cdn.example.com/book/1.mp3?sig=ddd"))
        // 精确 URL 仍各自命中
        assertEquals(
            refererA,
            registry.lookup("https://cdn.example.com/book/1.mp3?sig=aaa"),
        )
        assertEquals(
            refererB,
            registry.lookup("https://cdn.example.com/book/1.mp3?sig=ccc"),
        )
        // 不同 path 不受歧义影响
        registry.register("https://cdn.example.com/book/2.mp3?sig=aaa", refererA)
        assertEquals(
            refererA,
            registry.lookup("https://cdn.example.com/book/2.mp3?sig=zzz"),
        )
    }

    @Test
    fun serviceProgressPersistDueThrottleAndPause() {
        // 播放中未到间隔不落盘，到间隔落
        assertFalse(
            serviceProgressPersistDue(10_000, 0, 15_000, true, 30, 20, true),
        )
        assertTrue(
            serviceProgressPersistDue(15_000, 0, 15_000, true, 30, 20, true),
        )
        // 暂停时位置没变不重复落，变了补落
        assertFalse(
            serviceProgressPersistDue(99_000, 0, 15_000, false, 30, 30, true),
        )
        assertTrue(
            serviceProgressPersistDue(99_000, 0, 15_000, false, 45, 30, true),
        )
        // 换集立即落（新集断点不能等间隔）
        assertTrue(
            serviceProgressPersistDue(1_000, 0, 15_000, true, 0, 300, false),
        )
    }

    @Test
    fun progressFractionsClampAndUnknownDuration() {
        assertEquals(0.5f, chapterProgressFraction(30, 60), 0.001f)
        assertEquals(1f, chapterProgressFraction(90, 60), 0.001f)
        assertEquals(0f, chapterProgressFraction(30, 0), 0.001f)
        assertEquals(0.25f, bookProgressFraction(2, 0, 60, 8), 0.001f)
        assertEquals(0f, bookProgressFraction(2, 30, 60, 0), 0.001f)
    }

    @Test
    fun skipSegmentConfidenceIndependent() {
        // 可信片头 + 弱片尾：片头可用、片尾不可用，不互相连带
        val detection = SkipDetection(
            introSec = 30,
            outroSec = 15,
            confidence = 0.95f,
            episodesUsed = 3,
            introConfidence = 0.95f,
            outroConfidence = 0.50f,
        )
        assertTrue(detection.introUsable)
        assertFalse(detection.outroUsable)
        assertTrue(detection.usable)
        // 落盘保守存较小者，旧缓存读回不虚报
        assertEquals(0.50f, detection.persistConfidence, 0.001f)
        // 旧缓存只有总体置信：两段回退总体
        val legacy = SkipDetection(30, 15, 0.9f, 3)
        assertTrue(legacy.introUsable)
        assertTrue(legacy.outroUsable)
        assertEquals(0.9f, legacy.persistConfidence, 0.001f)
    }
}
