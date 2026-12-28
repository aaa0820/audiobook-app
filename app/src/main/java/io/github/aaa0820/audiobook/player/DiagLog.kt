package io.github.aaa0820.audiobook.player

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App 内诊断日志（2026-12-28 用户问「日志在哪」）：连播/跳头尾事件
 * 原先只进 logcat，用户看不到也发不出来。落盘 filesDir/diag-log.txt，
 * 设置→关于→诊断日志可看/复制/导出。保留最近 [MAX_LINES] 行。
 */
object DiagLog {
    private const val MAX_LINES = 500
    @Volatile private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
    private var linesSinceTrim = 0

    fun init(context: Context) {
        if (file == null) file = File(context.filesDir, "diag-log.txt")
    }

    @Synchronized
    fun log(msg: String) {
        Log.d("AdvanceDiag", msg)
        val f = file ?: return
        runCatching {
            f.appendText("${fmt.format(Date())} $msg\n")
            if (++linesSinceTrim >= 100) {
                linesSinceTrim = 0
                val lines = f.readLines()
                if (lines.size > MAX_LINES) {
                    f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
                }
            }
        }
    }

    @Synchronized
    fun readAll(): String = runCatching { file?.readText() ?: "" }.getOrDefault("")

    @Synchronized
    fun clear() {
        runCatching { file?.writeText("") }
    }
}
