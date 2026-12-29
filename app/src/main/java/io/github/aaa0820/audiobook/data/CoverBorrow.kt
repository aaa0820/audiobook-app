package io.github.aaa0820.audiobook.data

import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * 借封面匹配逻辑（纯函数，可单测，2026-12-26 用户拍板「借封面和超分都加」）。
 *
 * 背景实测：小图源（听书网 400/有听网 ~300/275 部分小图）原图即上限，
 * 同一本书去其他源借大封面是真高清不用猜细节；12 本实测需借 8 本里
 * 6 本借到 ≥700px 方形大图，主力书音 FM（700 方形）、喜马（960+）；
 * 哔哩是横版视频封面带营销大字，不能用。
 *
 * 防串台规则（实测踩过：仙武帝尊的 700 图是续作的）：
 * 书名归一化精确相等才借——续作/第二部/带数字后缀归一化后不相等，
 * 天然被拒；作者/演播对得上优先；方形大图优先。
 */
object CoverBorrowRules {
    /** 播放页原图短边 <600 才触发借/超分（与 CoverSharpenParams.MAX_MIN_SIDE 同口径） */
    const val TRIGGER_MIN_SIDE = 600

    /** 借到的封面短边至少 600（不比原图好多少的不借，免得换了画风还糊） */
    const val MIN_BORROW_MIN_SIDE = 600

    /** ≥700 算理想大图，找到且人对得上可提前停搜 */
    const val IDEAL_MIN_SIDE = 700

    /** 近方形：长短边比 ≤1.43（简洁页方形卡/经典页全宽裁切都不变形） */
    const val MAX_ASPECT = 1.43f

    /** 单次借封面最多搜几个源（逐个顺序搜，找到合格即停，省流量不抢 JS 队列） */
    const val MAX_SOURCES_TO_TRY = 6

    /** 候选是否可借：书名精确相等、有封面、非哔哩横版 */
    fun isBorrowCandidate(original: Book, candidate: Book): Boolean {
        val url = candidate.coverUrl?.takeIf { it.isNotBlank() } ?: return false
        if (candidate.sourceKey.isNotEmpty() && candidate.sourceKey == original.sourceKey) {
            return false
        }
        // 哔哩横版视频封面带营销大字，借过来比小图还难看
        if (isBilibiliCover(candidate.sourceName, url)) return false
        val target = normalizeBookTitle(cleanBookTitle(original.title))
        if (target.isEmpty()) return false
        // 精确相等：续作「仙武帝尊2」「XXX 第二部」「XXX续」归一化后均不相等
        return normalizeBookTitle(cleanBookTitle(candidate.title)) == target
    }

    fun isBilibiliCover(sourceName: String, coverUrl: String): Boolean {
        if (sourceName.contains("哔哩") || sourceName.contains("bilibili", ignoreCase = true)) {
            return true
        }
        val host = coverUrl.substringAfter("://", "")
            .substringBefore('/').substringBefore(':').lowercase()
        return host == "hdslb.com" || host.endsWith(".hdslb.com")
    }

    /** 人对得上：作者或演播任一相同（净化后比，源常带「著/演播」后缀） */
    fun personMatches(original: Book, candidate: Book): Boolean {
        fun same(a: String, b: String): Boolean {
            val x = cleanPersonName(a)
            val y = cleanPersonName(b)
            return x.isNotEmpty() && x == y
        }
        return same(original.author, candidate.author) ||
            same(original.narrator, candidate.narrator)
    }

    /**
     * 借到封面的尺寸是否合格：短边 ≥600 且近方形。
     * 探不到尺寸（0）不合格——宁可不借也不换一张不知道大小的图。
     */
    fun coverSizeAcceptable(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        if (min(width, height) < MIN_BORROW_MIN_SIDE) return false
        return max(width, height).toFloat() / min(width, height) <= MAX_ASPECT
    }

    /** 候选打分：尺寸为主、人对得上加分、越方越好；不合格返回 -1 */
    fun borrowScore(original: Book, candidate: Book, width: Int, height: Int): Int {
        if (!coverSizeAcceptable(width, height)) return -1
        var score = min(width, height)
        if (personMatches(original, candidate)) score += 400
        val aspect = max(width, height).toFloat() / min(width, height)
        if (aspect <= 1.05f) score += 100
        return score
    }

    /** 理想结果可提前停搜：≥700 且人对得上 */
    fun isIdeal(original: Book, candidate: Book, width: Int, height: Int): Boolean =
        min(width, height) >= IDEAL_MIN_SIDE && personMatches(original, candidate)

    /**
     * 借封面搜源顺序：书音/喜马实测命中率与尺寸最好排前面，其余保持原序。
     * 输入应已过滤启用+免费+非本源。
     */
    fun orderSourcesForBorrow(names: List<String>): List<Int> =
        names.indices.sortedBy { i ->
            val n = names[i]
            when {
                n.contains("书音") -> 0
                n.contains("喜马") -> 1
                // 听友 2026-12-29 用户「把听友去了」：已移出合包，不再给借封面优先序
                // （手机已装的听友不自动删，仍按其余源原序参与借封面）
                else -> 2
            }
        }
}

/** 封面增强结果种类：借到大图 / 本地超分图 / 无需或无果（负缓存） */
enum class CoverEnhanceKind { Borrowed, SuperRes, None }

/**
 * 按书封面增强缓存一条（一本书一张图，几千章复用）。
 * Borrowed 存借来的 URL + 借出源书页（请求头 Referer 跟随借出源）；
 * SuperRes 存本地 WebP 文件名；None 是负缓存（原图够大或借不到且超分关/失败）。
 */
data class CoverEnhanceEntry(
    val bookId: String,
    val kind: CoverEnhanceKind,
    val url: String = "",
    val refererBookUrl: String = "",
    val fromSourceName: String = "",
    val fileName: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val savedAtMs: Long = 0,
) {
    /** 借到/超分图 30 天有效（URL 可能失效，到期重借）；负缓存 7 天不重搜 */
    fun isFresh(nowMs: Long): Boolean {
        val ttl = if (kind == CoverEnhanceKind.None) NEGATIVE_TTL_MS else POSITIVE_TTL_MS
        return savedAtMs > 0 && nowMs - savedAtMs in 0 until ttl
    }

    companion object {
        const val POSITIVE_TTL_MS = 30L * 24 * 3600 * 1000
        const val NEGATIVE_TTL_MS = 7L * 24 * 3600 * 1000
    }
}

object CoverEnhanceCodec {
    fun encode(entry: CoverEnhanceEntry): String = JSONObject().apply {
        put("bookId", entry.bookId)
        put("kind", entry.kind.name)
        put("url", entry.url)
        put("refererBookUrl", entry.refererBookUrl)
        put("fromSourceName", entry.fromSourceName)
        put("fileName", entry.fileName)
        put("width", entry.width)
        put("height", entry.height)
        put("savedAtMs", entry.savedAtMs)
    }.toString()

    /** 坏缓存当没缓存，绝不抛（同 DetailCacheCodec 口径） */
    fun decode(json: String): CoverEnhanceEntry? = runCatching {
        val o = JSONObject(json)
        val kind = CoverEnhanceKind.entries.firstOrNull { it.name == o.optString("kind") }
            ?: return null
        CoverEnhanceEntry(
            bookId = o.optString("bookId"),
            kind = kind,
            url = o.optString("url"),
            refererBookUrl = o.optString("refererBookUrl"),
            fromSourceName = o.optString("fromSourceName"),
            fileName = o.optString("fileName"),
            width = o.optInt("width"),
            height = o.optInt("height"),
            savedAtMs = o.optLong("savedAtMs"),
        ).takeIf { it.bookId.isNotEmpty() }
    }.getOrNull()
}
