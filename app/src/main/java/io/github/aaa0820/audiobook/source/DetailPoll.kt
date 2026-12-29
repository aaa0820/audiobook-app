package io.github.aaa0820.audiobook.source

import org.json.JSONObject

/**
 * 详情异步提取轮询（元气约定）：JS 模块 details(ctx) 可先返回
 * status:"pending"（带 message/retryAfterMs/progress/pollState），
 * App 在同一详情页自动轮询，下一次调用把 pollState 原样传回
 * ctx.pollState，直到 status:"ready"（或旧插件不返回 status，按 ready）。
 *
 * 节奏：首次等待按插件提示 retryAfterMs（钳 1000..30000，默认 3000），
 * 后续递增退避并与插件提示取较大值；总等待最多 5 分钟（只计前台等待，
 * 后台暂停不计入，见 QuickJsSourceEngine）；pending 结果不进详情缓存
 * （引擎只把 ready 交给上层缓存，超时抛错走错误态/保留旧缓存）。
 */
object DetailPoll {

    const val MAX_WAIT_MS = 5 * 60_000L
    const val DEFAULT_RETRY_AFTER_MS = 3_000L
    const val MIN_RETRY_AFTER_MS = 1_000L
    const val MAX_RETRY_AFTER_MS = 30_000L
    const val MAX_POLL_STATE_CHARS = 4096

    data class Pending(
        val message: String,
        val retryAfterMs: Long,
        val progress: Int?,
        val pollState: String,
    )

    /**
     * 解析 details 返回：ready/缺省 status 返回 null（可直接映射章节）；
     * pending 返回 [Pending]；其他 status 值按约定报错，不当空目录缓存。
     */
    fun parsePending(json: String): Pending? {
        val o = SourceMapping.parseJsonValue(json) as? JSONObject ?: return null
        if (!o.has("status") || o.isNull("status")) return null
        return when (val status = o.optString("status").trim().lowercase()) {
            "ready", "" -> null
            "pending" -> {
                val pollState = o.optString("pollState")
                if (pollState.length > MAX_POLL_STATE_CHARS) {
                    // 超限不静默截断：截断的 pollState 传回源必然对不上，
                    // 只会轮询到超时还查不出原因；直接报错走错误态
                    throw IllegalStateException(
                        "源详情轮询状态过长（${pollState.length} 字符，上限 " +
                            "$MAX_POLL_STATE_CHARS），换个源或稍后再试",
                    )
                }
                Pending(
                    message = o.optString("message").trim(),
                    retryAfterMs = o.optLong("retryAfterMs", DEFAULT_RETRY_AFTER_MS)
                        .coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS),
                    progress = if (o.has("progress") && !o.isNull("progress")) {
                        o.optInt("progress").coerceIn(0, 100)
                    } else {
                        null
                    },
                    pollState = pollState,
                )
            }
            else -> throw IllegalStateException(
                "源详情返回了不支持的状态「$status」，换个源或稍后再试",
            )
        }
    }

    /**
     * 第 [attempt] 次等待时长（attempt 从 0 起）：首次按插件提示；
     * 后续退避 3s→6s→12s→24s→30s 封顶，与插件提示取较大值。
     */
    fun nextDelayMs(attempt: Int, retryAfterMs: Long): Long {
        val hint = retryAfterMs.coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
        if (attempt <= 0) return hint
        val backoff = (DEFAULT_RETRY_AFTER_MS shl (attempt - 1).coerceAtMost(4))
            .coerceAtMost(MAX_RETRY_AFTER_MS)
        return maxOf(hint, backoff)
    }
}
