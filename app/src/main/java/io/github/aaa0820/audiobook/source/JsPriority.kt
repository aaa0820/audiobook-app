package io.github.aaa0820.audiobook.source

import kotlinx.coroutines.CoroutineDispatcher
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * 源 JS 执行优先级（2026-12-25 用户「进入详情页加载目录很慢」）：
 * 源 JS 是单线程串行队列，首页分区 discover、聚合搜索、预取、字幕
 * 全排在同一队里，用户点开详情时 details 排在队尾干等。
 * 给队列加优先级：用户正在等的（详情目录、点集取址）插队到队首，
 * 后台的（预取/字幕/跳片头分析/目录后台刷新）垫底。
 * 正在执行的那一个打不断（同步 evaluate），但排队中的不再堵路。
 *
 * 用法：withContext(JsPriority.High) { engine.details(...) }，
 * 优先级随协程上下文传进引擎内部的 withContext(dispatcher)。
 */
class JsPriority private constructor(val level: Int) : CoroutineContext.Element {
    override val key: CoroutineContext.Key<*> get() = Key

    companion object Key : CoroutineContext.Key<JsPriority> {
        /** 用户正在等：详情目录、点集取址 */
        val High = JsPriority(0)

        /** 普通前台：首页 discover、搜索 */
        val Normal = JsPriority(1)

        /** 后台：预取、字幕、跳片头分析、目录后台刷新 */
        val Low = JsPriority(2)
    }
}

/**
 * 单线程优先级调度器：同优先级 FIFO，高优先级先跑。
 * 替代 Dispatchers.IO.limitedParallelism(1)，串行语义不变（源脚本
 * 假设单线程、宿主状态不并发），只是排队顺序变了。
 * 任务被取消时协程框架在 run 时自行跳过，不需要从队列摘除。
 */
class PriorityDispatcher(threadName: String) : CoroutineDispatcher() {

    private class Task(
        val priority: Int,
        val seq: Long,
        val runnable: Runnable,
    ) : Comparable<Task> {
        override fun compareTo(other: Task): Int =
            if (priority != other.priority) priority - other.priority
            else seq.compareTo(other.seq)
    }

    private val queue = PriorityBlockingQueue<Task>()
    private val seq = AtomicLong(0)

    @Volatile
    private var worker: Thread? = null

    init {
        worker = Thread({
            while (true) {
                val task = try {
                    queue.take()
                } catch (e: InterruptedException) {
                    continue
                }
                try {
                    task.runnable.run()
                } catch (t: Throwable) {
                    // 协程任务异常由框架自己处理；这里兜底不让工作线程死掉，
                    // 线程死了整个源队列就永久卡住
                }
            }
        }, threadName).apply {
            isDaemon = true
            start()
        }
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        val priority = context[JsPriority]?.level ?: JsPriority.Normal.level
        queue.put(Task(priority, seq.getAndIncrement(), block))
    }

    override fun toString(): String = "PriorityDispatcher"
}
