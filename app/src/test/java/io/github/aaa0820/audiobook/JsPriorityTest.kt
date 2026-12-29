package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.JsPriority
import io.github.aaa0820.audiobook.source.PriorityDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch

/**
 * 源 JS 优先级队列：详情目录/点集取址插队到队首，
 * 首页/搜索排队中的任务不再堵住用户正在等的操作（2026-12-25）。
 */
class JsPriorityTest {

    @Test
    fun highPriorityJumpsQueuedNormalAndLow() = runBlocking {
        val dispatcher = PriorityDispatcher("test-js")
        val order = Collections.synchronizedList(mutableListOf<String>())
        // 真阻塞占住单线程（挂起会让出线程），模拟正在跑的 discover
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val running = async(dispatcher) {
            started.countDown()
            gate.await()
            order += "running"
        }
        // 确保 running 已占住线程再入队，否则 high 会合法地排到它前面（CI 偶发）
        started.await()
        // 排队：低（预取）、普通（搜索）、普通（首页）、高（详情）
        val low = async(dispatcher + JsPriority.Low) { order += "low" }
        val normal1 = async(dispatcher) { order += "normal1" }
        val normal2 = async(dispatcher + JsPriority.Normal) { order += "normal2" }
        val high = async(dispatcher + JsPriority.High) { order += "high" }
        // 等四项都入队再放行
        Thread.sleep(200)
        gate.countDown()
        withTimeout(5_000) {
            running.await(); low.await(); normal1.await(); normal2.await(); high.await()
        }
        assertEquals(
            listOf("running", "high", "normal1", "normal2", "low"),
            order.toList(),
        )
    }

    @Test
    fun priorityPropagatesThroughWithContext() = runBlocking {
        val dispatcher = PriorityDispatcher("test-js2")
        val order = Collections.synchronizedList(mutableListOf<String>())
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val running = async(dispatcher) { started.countDown(); gate.await(); order += "running" }
        started.await()
        val normal = async(dispatcher) { order += "normal" }
        // 引擎内部 withContext(dispatcher) 应继承外层 High
        val high = async(Dispatchers.Default) {
            withContext(JsPriority.High) {
                withContext(dispatcher) { order += "high" }
            }
        }
        Thread.sleep(200)
        gate.countDown()
        withTimeout(5_000) { running.await(); normal.await(); high.await() }
        assertEquals(listOf("running", "high", "normal"), order.toList())
    }

    @Test
    fun enginesUsePriorityDispatcherAndBackgroundIsLow() {
        val quick = File(
            "src/main/java/io/github/aaa0820/audiobook/source/QuickJsSourceEngine.kt",
        ).readText()
        val mf = File(
            "src/main/java/io/github/aaa0820/audiobook/source/MusicFreeEngine.kt",
        ).readText()
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        val prefetch = File(
            "src/main/java/io/github/aaa0820/audiobook/player/Prefetch.kt",
        ).readText()
        assertTrue(quick.contains("PriorityDispatcher(\"source-js\")"))
        assertTrue(mf.contains("PriorityDispatcher(\"musicfree-js\")"))
        // 后台任务标低优先级：预取址、跳片头、预缓冲、追更
        assertTrue(vm.contains("withContext(JsPriority.Low) { resolveChapterAudio(book.id, index) }"))
        assertTrue(vm.contains("withContext(JsPriority.Low) { chapterAudioProvider(book.id, idx) }"))
        // 预缓冲取址 Low 只在 Prefetch.schedule 调用 provider 处加，
        // AppViewModel 注入处不重复包装
        assertTrue(prefetch.contains("withContext(JsPriority.Low) { provider(bookId, index) }"))
        assertTrue(vm.contains("provider = chapterAudioProvider"))
        assertTrue(!vm.contains("withContext(JsPriority.Low) { chapterAudioProvider(bookId, index) }"))
        // 点集取址高优先级
        assertTrue(vm.contains("withContext(JsPriority.High) {\n            prefetchManager.freshAudio("))
    }
}
