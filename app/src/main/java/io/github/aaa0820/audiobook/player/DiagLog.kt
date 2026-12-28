package io.github.aaa0820.audiobook.player

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * App 内诊断日志（2026-12-28 用户问「日志在哪」）：连播/跳头尾事件
 * 原先只进 logcat，用户看不到也发不出来。落盘 filesDir/diag-log.txt，
 * 设置→关于→诊断日志可看/复制/导出。保留最近 [MAX_LINES] 行。
 *
 * 写盘走单线程有界队列（2026-12-28 审查）：log() 多在主线程调用
 * （播放事件/tick/连播推进），原先同步 appendText + 每 100 行全量
 * readLines/writeText 修剪，主线程做文件 IO 会顿挫起播与切集；
 * 现在 log() 只入队，落盘/修剪在后台串行完成，顺序不变。
 * readAll/clear 排队等前面的写落盘后再执行，保证看到的是最新日志。
 */
object DiagLog {
    private const val MAX_LINES = 500
    @Volatile private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private var linesSinceTrim = 0

    private val writer = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(1000),
        { r -> Thread(r, "diag-log").apply { isDaemon = true } },
        // 队列满（日志风暴）丢弃诊断行，不阻塞播放主链
        ThreadPoolExecutor.DiscardPolicy(),
    )

    fun init(context: Context) {
        if (file == null) file = File(context.filesDir, "diag-log.txt")
    }

    fun log(msg: String) {
        Log.d("AdvanceDiag", msg)
        val f = file ?: return
        val at = Date()
        writer.execute {
            runCatching {
                f.appendText("${fmt.format(at)} $msg\n")
                if (++linesSinceTrim >= 100) {
                    linesSinceTrim = 0
                    val lines = f.readLines()
                    if (lines.size > MAX_LINES) {
                        f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
                    }
                }
            }
        }
    }

    fun readAll(): String = runCatching {
        writer.submit<String> {
            runCatching { file?.readText() ?: "" }.getOrDefault("")
        }.get(2, TimeUnit.SECONDS)
    }.getOrDefault("")

    fun clear() {
        runCatching {
            writer.submit(Runnable { runCatching { file?.writeText("") } })
                .get(2, TimeUnit.SECONDS)
        }
    }
}
