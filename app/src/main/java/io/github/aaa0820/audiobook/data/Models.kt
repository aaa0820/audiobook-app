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
    /**
     * 封面身份键：自动换源后 id/sourceKey/bookUrl 已是新源（只换音频来源），
     * 但封面/书名显示保留原书，借封面/超分缓存按原书 id 走不重置。
     * 空=用自身 id（未换源的正常书）。
     */
    val coverBookId: String = "",
    /** 喜马主播 uid（内置发现/作者页带入，详情点演播进作者页；0=未知，点时按专辑反查） */
    val narratorUid: Long = 0,
) {
    val finished: Boolean get() = updated == "已完结"

    /** 封面增强（借封面/超分）缓存键：换源后仍是原书 */
    val coverKey: String get() = coverBookId.ifEmpty { id }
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
    /** 章节付费状态：free/paid/vip/vipFree，空=源未声明（目录徽章只认声明，不把未声明当免费） */
    val paidState: String = "",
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

/**
 * 简介清洗：剥掉源拼在简介开头的统计前缀（播放量只详情页结构化显示、简介里不重复，集数/完结/付费
 * 已有结构化字段另行显示），只留纯简介文本。
 * 例：「播放 114.2亿 · 1754集 · 完结 · 付费 【冒泡有奖】听说…」->「【冒泡有奖】听说…」
 * 只剥开头、且统计词后必须跟分隔符/空白/下一个统计词，避免误伤
 * 「完结撒花…」「1754集的故事」这类正文开头。
 */
fun cleanBookIntro(raw: String): String {
    var text = raw.trim()
    while (text.isNotEmpty()) {
        val match = INTRO_STAT_TOKEN.find(text) ?: break
        if (match.value.isEmpty()) break
        text = text.substring(match.value.length)
            .trimStart(' ', '\t', '\n', '·', '•', '・', '|', '｜', '/', '、', ',', '，', ';', '；', ':', '：', '-', '—')
    }
    return text.trim()
}

private val INTRO_STAT_CORE =
    """播放量?\s*[:：]?\s*[\d][\d,]*(?:\.\d+)?\s*(?:亿|万|千)?\s*次?""" +
        """|(?:共|全|更新至)?\s*[\d][\d,]*\s*集""" +
        """|(?:已)?完结|已完本|完本|连载中|连载|更新中""" +
        """|付费|限时免费|会员免费|免费|限免|会员|VIP""" +
        """|评分\s*[:：]?\s*[\d]+(?:\.\d+)?""" +
        """|(?:订阅|收藏|粉丝|热度)\s*[:：]?\s*[\d][\d,]*(?:\.\d+)?\s*(?:亿|万|千)?"""

// 带括号的统计词自带边界可直接剥；裸统计词后须跟分隔符/空白/下一个统计词
private val INTRO_STAT_TOKEN = Regex(
    """^(?:【\s*(?:$INTRO_STAT_CORE)\s*】|\[\s*(?:$INTRO_STAT_CORE)\s*\]""" +
        """|（\s*(?:$INTRO_STAT_CORE)\s*）|\(\s*(?:$INTRO_STAT_CORE)\s*\)""" +
        """|(?:$INTRO_STAT_CORE)(?=$|[\s·•・|｜/、,，;；:：\-—【\[（]|付费|免费|会员|VIP|完结|连载))""",
    RegexOption.IGNORE_CASE,
)

/**
 * 书名清洗：源常把演播/作者拼进书名（「第九特区 | 头陀渊演播」
 * 「大奉打更人 | 头陀渊领衔多人有声剧」「三体（刘慈欣著）」），
 * 只留纯书名。作者/演播已有独立字段另行显示。
 * 「|」后任意后缀段都剥（演播/多人剧/标签等写法无穷，标记表总漏，
 * 2026-12-24 真机「我的治愈系游戏|紫襟多人剧」未清洗）；正文书名不带「|」。
 * 分隔符不止半角/全角竖线：喜马标题常用汉字竖笔「丨」（U+4E28），
 * 2026-12-25 真机「第九特区 丨 头陀渊演播 丨 搞笑…」就是漏了这个，
 * 连带第二行书名前缀也剥不掉。制表符竖线等形近分隔符一并认。
 */
fun cleanBookTitle(raw: String): String {
    var text = raw.trim().trim('《', '》').trim()
    if (text.isEmpty()) return text
    // 「书名 | 任意后缀」：只留第一段（第一段为空则不剥，防误伤）
    val segments = text.split(*TITLE_SEPARATORS)
    if (segments.size > 1 && segments.first().isNotBlank() &&
        segments.drop(1).any { it.isNotBlank() }
    ) {
        text = segments.first().trim()
    }
    // 前置标签：「【完结】诡秘之主」「[付费]三体」只剥标签段
    text = text.replace(TITLE_TAG_PREFIX, "").trim()
    // 括号后缀：「三体（刘慈欣著）」「第九特区（头陀渊演播）」「三体（完结）」
    text = text.replace(TITLE_PAREN_SUFFIX, "").trim()
    text = text.replace(TITLE_STAT_SUFFIX, "").trim()
    // 分隔符后缀：「诡秘之主 - 爱潜水的乌贼著」「第九特区：头陀渊演播」
    text = text.replace(TITLE_SEP_SUFFIX, "").trim()
    return text.trim(' ', '-', '—', '·', ':', '：', *TITLE_SEPARATORS).ifEmpty { raw.trim() }
}

/** 书名后缀分隔符：半角/全角竖线、汉字竖笔「丨」、制表符竖线等形近字 */
private val TITLE_SEPARATORS = charArrayOf('|', '｜', '丨', '│', '┃', '❘', '︱', '⎮', '¦')

private val TITLE_TAG_PREFIX = Regex(
    """^[【\[][^【】\[\]]{1,12}[】\]]\s*""",
)
private val TITLE_PAREN_SUFFIX = Regex(
    """[（(【\[][^（）()【】\[\]]*?(?:演播|主播|播讲|朗读|领衔|有声剧|广播剧|多人剧|作者|原著|著|完结|完本|连载|付费|免费|会员|更新)[^（）()【】\[\]]*?[）)】\]]\s*$""",
)
private val TITLE_STAT_SUFFIX = Regex(
    """\s*[-—–·:：]\s*(?:已?完结|完本|连载中?|更新中|付费|免费|会员|全\d+集|共\d+集)\s*$""",
)
private val TITLE_SEP_SUFFIX = Regex(
    """\s*[-—–·:：]\s*[^|｜丨│┃❘︱⎮¦]*?(?:演播|主播|播讲|朗读|领衔[^|｜丨│┃❘︱⎮¦]*|有声剧|广播剧|多人剧|作者|原著|著)\s*$""",
)

/**
 * 章节名剥书名前缀：源常把章节名拼成「大奉打更人 第1集 牢狱之灾」，
 * 播放器第一行已是书名，第二行只留集名「第1集 牢狱之灾」。
 * 只剥开头与书名完全重复的前缀（含《书名》写法），剥后清掉分隔符；
 * 剥完为空或不以书名开头则原样返回，不误伤正文章节名。
 */
/**
 * 作者/演播人名净化：源字段常自带后缀（narrator="头陀渊演播"、
 * author="刘慈欣著"、"演播：头陀渊"），显示层统一剥掉再按
 * 「XX 著 · YY 演播」拼，避免「头陀渊演播 演播」重复。
 * 首页网格/排行榜/搜索/书架/详情共用，源给什么不等于显示什么。
 */
fun cleanPersonName(raw: String): String {
    var text = raw.trim()
    if (text.isEmpty()) return text
    text = text.replace(PERSON_PREFIX, "").trim()
    // 「头陀渊演播 | 都市」类：只留第一段
    val segments = text.split(*TITLE_SEPARATORS)
    if (segments.size > 1 && segments.first().isNotBlank()) {
        text = segments.first().trim()
    }
    text = text.replace(PERSON_SUFFIX, "").trim()
    return text.trim(' ', '-', '—', '·', ':', '：', *TITLE_SEPARATORS)
        .ifEmpty { raw.trim() }
}

private val PERSON_PREFIX = Regex("""^(?:作者|演播|主播|播讲|朗读|原著)\s*[:：]\s*""")
private val PERSON_SUFFIX = Regex(
    """\s*(?:领衔演播|领衔主播|演播|主播|播讲|朗读|领衔|作者|原著|著)\s*$""",
)

/** 章节名删括号内容：「七宗罪1（请订阅…）」→「七宗罪1」，全/半角圆括号与【】[]都删；删空则原样保留 */
private val CHAPTER_BRACKET_REGEX = Regex("""[（(【\[][^（）()【】\[\]]*[）)】\]]""")
private val WHITESPACE_REGEX = Regex("""\s+""")

fun cleanChapterTitle(raw: String): String {
    val cleaned = raw
        .replace(CHAPTER_BRACKET_REGEX, " ")
        .replace(WHITESPACE_REGEX, " ")
        .trim(' ', '-', '—', '·', ':', '：', ',', '，', *TITLE_SEPARATORS)
    return cleaned.ifEmpty { raw.trim() }
}

fun stripChapterBookPrefix(bookTitle: String, chapterTitle: String): String {
    // 按纯书名匹配：书名带演播后缀时章节前缀是纯书名，不清洗对不上
    val book = cleanBookTitle(bookTitle)
    var text = cleanChapterTitle(chapterTitle)
    if (book.isEmpty() || text.isEmpty()) return text
    while (true) {
        val rest = when {
            text.startsWith("《$book》") -> text.removePrefix("《$book》")
            text.startsWith(book) -> text.removePrefix(book)
            else -> break
        }
        val stripped = rest.trimStart(
            ' ', '\t', '\n', '-', '—', '–', '_', '·', '•', '・',
            '/', '、', ',', '，', ';', '；', ':', '：', *TITLE_SEPARATORS,
        ).trim()
        if (stripped.isEmpty()) return text
        text = stripped
    }
    return text
}

/**
 * 通知栏/锁屏/vivo 原子听书媒体文案（2026-12-27 用户图「上面不好看」）：
 * 标题纯书名、副标题净化后章节名，分行显示，不再书名+章节挤一行。
 * 书名剥演播/作者后缀，章节剥书名前缀与括号内容。
 * 返回 (标题, 副标题)；章节为空/与书名相同时副标题为空串。
 */
fun mediaNotificationText(bookTitle: String, chapterTitle: String): Pair<String, String> {
    val book = cleanBookTitle(bookTitle)
    val chapter = stripChapterBookPrefix(bookTitle, chapterTitle)
    return when {
        book.isEmpty() -> chapter to ""
        chapter.isEmpty() || chapter == book -> book to ""
        else -> book to chapter
    }
}

/** 播放量文案：3200000 -> 320万；360000000 -> 3.6亿；不足一万原样 */
