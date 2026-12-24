package io.github.aaa0820.audiobook.data

/** 书目（来自源的搜索/发现结果；真实源接入后 coverUrl 填封面地址） */
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val narrator: String,
    val sourceName: String,
    val category: String,
    val chapterCount: Int,
    /** 封面占位底色（ARGB），真实源接入后优先用 coverUrl */
    val coverColor: Long,
    val coverUrl: String? = null,
    val intro: String,
    val plays: String,
    /** 播放量数值（首页网格小字按此格式化、排行榜按此排序；0 时回退 plays 文案） */
    val playsCount: Long = 0,
    val rating: String,
    val updated: String,
    /** 详情页标签胶囊；真实源接入后由源详情填充 */
    val tags: List<String> = emptyList(),
    /** 来源源 key（InstalledSource.key）；mock 书为空。id 仍为 "$sourceKey|$bookUrl" */
    val sourceKey: String = "",
    /** 源给的书目标识（链接或内部编码，配合 urlAsIs 原样透传给 details/resolveAudio） */
    val bookUrl: String = "",
    /** bookUrl 是内部编码而非网址时为 true，不当网址解析 */
    val urlAsIs: Boolean = false,
    /** 付费状态（x-rumi 结构化）：free/paid/vip/vipFree，空=源未声明 */
    val paidState: String = "",
) {
    val finished: Boolean get() = updated == "已完结"
}

data class Chapter(
    val index: Int,
    val title: String,
    val durationSec: Int,
    /** 源给的章节标识（链接或内部编码，配合 urlAsIs） */
    val url: String = "",
    val urlAsIs: Boolean = false,
    /** 章节发布日期文案，如 2024年3月26日；源未提供时为空 */
    val publishedAt: String = "",
    /** 付费集（x.paid 结构化，旧源回退标题「（付费）」后缀识别） */
    val paid: Boolean = false,
    /** 会员集（x.vip） */
    val vip: Boolean = false,
)

data class ShelfItem(
    val bookId: String,
    val chapterIndex: Int,
    val positionSec: Int,
    val progress: Float,
    val lastPlayed: String,
)

/** 收听记录一条：最近听过的一本书及其断点 */
data class HistoryItem(
    val bookId: String,
    val chapterIndex: Int,
    val positionSec: Int,
    /** 本集进度 0..1 */
    val progress: Float,
    val playedAt: String,
    /** 这条记录实际收听秒数（统计区按此汇总，不写死） */
    val listenedSec: Int = 0,
    /** 距今天数：0=今天，1=昨天（统计今日/连续天数按此算） */
    val daysAgo: Int = 0,
)

/** 收听时长文案：65 分钟 -> 1小时5分；40 分钟 -> 40分钟 */
fun fmtListen(sec: Int): String {
    val m = sec / 60
    return when {
        m >= 60 && m % 60 == 0 -> "${m / 60}小时"
        m >= 60 -> "${m / 60}小时${m % 60}分"
        else -> "${m}分钟"
    }
}

fun fmtTime(sec: Number): String {
    val s = sec.toInt().coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

/** 播放量文案：3200000 -> 320万；360000000 -> 3.6亿；不足一万原样 */
fun fmtPlays(book: Book): String {
    val n = book.playsCount
    if (n <= 0) return book.plays
    return when {
        n >= 100_000_000 -> {
            val v = n / 100_000_000.0
            (if (v % 1.0 == 0.0) "%.0f".format(v) else "%.1f".format(v)) + "亿"
        }
        n >= 10_000 -> "${n / 10_000}万"
        else -> n.toString()
    }
}
