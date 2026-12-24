package io.github.aaa0820.audiobook.data

/**
 * 省积分模式（2026-12-24 用户定）：万象 vsaa 插件每次调用扣积分，
 * 默认开启省积分，只影响付费插件，免费源行为不变。
 *
 * 付费判定：插件脚本调用 api.vsaa.cn 即自动判付费（导入/恢复时扫描，
 * 只看域名标记，不读不存任何密钥）；插件页可手动改付费/免费，
 * 手动标记优先于自动判定（paidOverride: -1=自动 / 0=免费 / 1=付费）。
 */
object PointsSaver {
    const val OVERRIDE_AUTO = -1
    const val OVERRIDE_FREE = 0
    const val OVERRIDE_PAID = 1

    /** 搜索结果缓存有效期：同词重复搜不重复扣分 */
    const val SEARCH_CACHE_TTL_MS = 30 * 60 * 1000L

    /** 付费插件播放地址缓存有效期（免费源仍 10 分钟临播刷新） */
    const val PAID_ADDRESS_TTL_MS = 2 * 60 * 60 * 1000L

    /** 脚本/包内容是否调用 vsaa 付费接口（只匹配域名，不碰密钥） */
    fun detectPaidPlugin(content: String): Boolean =
        content.contains("api.vsaa.cn", ignoreCase = true)

    /** 有效付费标记：手动覆盖优先，否则用自动判定 */
    fun effectivePaid(autoPaid: Boolean, paidOverride: Int): Boolean =
        when (paidOverride) {
            OVERRIDE_PAID -> true
            OVERRIDE_FREE -> false
            else -> autoPaid
        }

    /** 省积分是否作用于该源：开关开且源为付费 */
    fun applies(saverOn: Boolean, paid: Boolean): Boolean = saverOn && paid

    /**
     * 聚合搜索/自动换源候选过滤：省积分开时剔除付费源，
     * 返回 (参与的源, 被省下的付费源数) 供界面如实标注，不静默消失。
     */
    fun <T> filterAutoCandidates(
        saverOn: Boolean,
        candidates: List<T>,
        isPaid: (T) -> Boolean,
    ): Pair<List<T>, Int> {
        if (!saverOn) return candidates to 0
        val kept = candidates.filterNot(isPaid)
        return kept to (candidates.size - kept.size)
    }

    /** 缓存是否仍新鲜（存入时刻 + TTL 未过期） */
    fun isFresh(storedAtMs: Long, nowMs: Long, ttlMs: Long): Boolean =
        storedAtMs > 0 && nowMs - storedAtMs in 0 until ttlMs
}

/**
 * 今日调用计数编解码：`yyyy-MM-dd|sourceKey=次数;sourceKey=次数`。
 * 跨天自动清零（日期不符整表丢弃）；sourceKey 含 `|`/`=` 时
 * 由调用方保证不出现（源 key 形如 plugin/module，无分隔符冲突）。
 */
object PointsCallCodec {
    fun encode(day: String, counts: Map<String, Int>): String =
        day + "|" + counts.entries
            .filter { it.value > 0 }
            .joinToString(";") { "${it.key}=${it.value}" }

    fun decode(raw: String?, today: String): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val day = raw.substringBefore('|')
        if (day != today) return emptyMap()
        val body = raw.substringAfter('|', "")
        if (body.isEmpty()) return emptyMap()
        return body.split(';').mapNotNull { part ->
            val key = part.substringBeforeLast('=')
            val count = part.substringAfterLast('=', "").toIntOrNull()
            if (key.isEmpty() || count == null || count <= 0) null else key to count
        }.toMap()
    }
}
