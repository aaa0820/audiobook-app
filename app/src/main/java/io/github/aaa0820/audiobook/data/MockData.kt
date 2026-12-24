package io.github.aaa0820.audiobook.data

// 原型 mock 数据：书名虚构，封面纯色占位。第二阶段接真实源后整体替换。
object MockData {
    val books = listOf(
        Book("b1", "雾桥夜话", "沈砚秋", "陆长风", "示例源", "悬疑", 286, 0xFF46536E, intro = "雾起桥头，旧案重开。江南水镇连环谜局，每一集结尾都留一个钩子。十年前沉入桥洞的旧信再次出现，巡夜人、说书先生与归乡的女警被同一场大雾困在镇上。桥下水声日夜不停，谁在撒谎，谁又在替故人守口如瓶？", plays = "128万", playsCount = 1280000, rating = "9.2", updated = "更新至286集", tags = listOf("悬疑", "推理", "江南", "旧案")),
        Book("b2", "长安小饭馆", "顾南枝", "苏小满", "示例源", "都市", 412, 0xFFB06A3B, intro = "一间开在长安城根的小饭馆，迎来送往皆是故事，适合睡前慢慢听。", plays = "96万", playsCount = 960000, rating = "9.0", updated = "更新至412集", tags = listOf("都市", "生活", "治愈")),
        Book("b3", "星海拾遗者", "陈默", "江寒", "示例源", "科幻", 198, 0xFF2E6B72, intro = "在废弃空间站之间打捞文明残片的人，捡到了一段不该存在的录音。", plays = "74万", playsCount = 740000, rating = "9.4", updated = "已完结", tags = listOf("科幻", "星际", "探索")),
        Book("b4", "江湖夜雨十年灯", "白鹭洲", "顾长安", "示例源", "武侠", 530, 0xFF5E4A6E, intro = "少年佩剑出山门，十年夜雨江湖路。", plays = "210万", playsCount = 2100000, rating = "9.1", updated = "更新至530集", tags = listOf("武侠", "江湖", "成长")),
        Book("b5", "山外山", "林晚晴", "叶知秋", "示例源", "言情", 164, 0xFFA85A72, intro = "民宿老板娘与归乡建筑师，在云雾缭绕的山村里慢慢靠近。", plays = "58万", playsCount = 580000, rating = "8.9", updated = "已完结", tags = listOf("言情", "治愈", "慢生活")),
        Book("b6", "大唐工匠传", "赵铁山", "韩大锤", "示例源", "历史", 342, 0xFF8A6D3B, intro = "从一柄陌刀的锻造讲起，看盛唐工匠如何用双手撑起一个时代。", plays = "83万", playsCount = 830000, rating = "9.3", updated = "更新至342集", tags = listOf("历史", "人文", "纪实")),
        Book("b7", "深夜电台来信", "许静姝", "许静姝", "示例源", "情感", 96, 0xFF3E6B5A, intro = "每集一封听众来信，一段真实人生。深夜陪伴型节目。", plays = "45万", playsCount = 450000, rating = "9.5", updated = "更新至96集", tags = listOf("情感", "深夜", "陪伴")),
        Book("b8", "诡楼", "夜行者", "罗一刀", "示例源", "悬疑", 224, 0xFF4A4A55, intro = "一栋没有十三楼的老楼，电梯却总在深夜停在不存在的楼层。", plays = "167万", playsCount = 1670000, rating = "8.8", updated = "更新至224集", tags = listOf("悬疑", "推理", "江南", "旧案")),
        Book("b9", "田园杂记", "周禾", "田野", "示例源", "都市", 278, 0xFF6D8A4A, intro = "辞职回村种地的程序员，把日子过成了诗。", plays = "69万", playsCount = 690000, rating = "9.0", updated = "更新至278集", tags = listOf("都市", "生活", "治愈")),
        Book("b10", "剑来听雨", "谢听澜", "沈一白", "示例源", "玄幻", 688, 0xFF3E5E96, intro = "听雨楼上剑气纵横，少年自微末崛起。", plays = "320万", playsCount = 3200000, rating = "9.1", updated = "更新至688集", tags = listOf("玄幻", "热血", "成长")),
        Book("b11", "故宫夜巡人", "方未央", "秦朗", "示例源", "历史", 120, 0xFF96503E, intro = "闭馆之后的故宫，巡夜人听见了六百年前的脚步声。", plays = "92万", playsCount = 920000, rating = "9.4", updated = "已完结", tags = listOf("历史", "人文", "纪实")),
        Book("b12", "小城故事多", "何小满", "阿 May", "示例源", "言情", 203, 0xFFB98A4A, intro = "南方小城的夏天，冰镇汽水和少年心事。", plays = "51万", playsCount = 510000, rating = "8.7", updated = "更新至203集", tags = listOf("言情", "治愈", "慢生活")),
        Book("b13", "小熊邮局", "米粒", "朵朵姐姐", "示例源", "儿童", 180, 0xFF7A9E57, intro = "森林里的小熊邮差，每天把信送到小动物手里，也把道理讲给小朋友听。", plays = "88万", playsCount = 880000, rating = "9.6", updated = "更新至180集", tags = listOf("儿童", "故事", "睡前")),
        Book("b14", "茶馆笑谈", "老马小冯", "老马 小冯", "示例源", "相声", 260, 0xFF9E7A3E, intro = "传统相声新段子，茶馆里的一桌一椅，笑声不断。", plays = "143万", playsCount = 1430000, rating = "9.2", updated = "更新至260集", tags = listOf("相声", "喜剧")),
        Book("b15", "三侠五义新讲", "石玉昆", "单田芳传人", "示例源", "评书", 320, 0xFF6E4A3A, intro = "包公断案、展昭行侠，评书老本新讲，声声入扣。", plays = "176万", playsCount = 1760000, rating = "9.3", updated = "更新至320集", tags = listOf("评书", "侠义")),
        Book("b16", "云上仙门", "青冥子", "云舒", "示例源", "仙侠", 456, 0xFF4A7A8C, intro = "凡人少年拜入云上仙门，一步一劫，问鼎长生。", plays = "264万", playsCount = 2640000, rating = "9.0", updated = "更新至456集", tags = listOf("仙侠", "修真", "热血")),
        Book("b17", "重生之都市医仙", "洛长生", "阿木", "示例源", "都市", 720, 0xFF8C4A5E, intro = "仙尊重生回都市，一手医术一手神通，快意恩仇。", plays = "389万", playsCount = 3890000, rating = "8.9", updated = "更新至720集", tags = listOf("都市", "重生", "爽文")),
        Book("b18", "万古神帝传", "飞天鱼", "夜未央", "示例源", "玄幻", 810, 0xFF54457A, intro = "八百年后重生归来，誓要夺回属于自己的一切。", plays = "412万", playsCount = 4120000, rating = "9.1", updated = "更新至810集", tags = listOf("玄幻", "重生", "热血")),
    )

    val shelf = listOf(
        ShelfItem("b1", 47, 642, 0.17f, "昨天 23:12"),
        ShelfItem("b4", 128, 310, 0.24f, "昨天 21:40"),
        ShelfItem("b7", 12, 905, 0.13f, "周一 22:05"),
        ShelfItem("b10", 301, 128, 0.44f, "周日 18:22"),
        ShelfItem("b2", 66, 0, 0.16f, "上周五"),
        ShelfItem("b6", 20, 455, 0.06f, "上周三"),
    )

    // listenedSec/daysAgo 供记录页统计真算：今日 3900 秒=1小时5分，
    // 累计 17940 秒=4小时59分，连续天数 4（今天起往前 0/1/2/3 天都有记录）
    val history = listOf(
        HistoryItem("b1", 47, 642, 0.38f, "今天 08:12", listenedSec = 2580, daysAgo = 0),
        HistoryItem("b8", 32, 418, 0.31f, "今天 07:26", listenedSec = 1320, daysAgo = 0),
        HistoryItem("b7", 12, 905, 0.72f, "昨天 22:05", listenedSec = 2700, daysAgo = 1),
        HistoryItem("b4", 95, 860, 0.57f, "昨天 21:40", listenedSec = 3540, daysAgo = 1),
        HistoryItem("b3", 58, 264, 0.19f, "前天 12:30", listenedSec = 1800, daysAgo = 2),
        HistoryItem("b10", 88, 512, 0.44f, "3天前", listenedSec = 2400, daysAgo = 3),
        HistoryItem("b2", 66, 96, 0.08f, "上周五", listenedSec = 1500, daysAgo = 5),
        HistoryItem("b11", 21, 733, 0.63f, "上周四", listenedSec = 2100, daysAgo = 6),
    )

    /** 首页分类页签（横滑一行，选中下划线）；小说=小说类目合集，其余按类目过滤 */
    val homeTabs = listOf("推荐", "小说", "儿童", "相声", "评书", "历史", "悬疑", "都市", "玄幻", "言情")
    /** 首页分类宫格 4列x2行；排行榜/爆更/全部是规则筛选，其余按类目过滤 */
    val homeGrid = listOf("排行榜", "都市", "玄幻", "历史", "爆更", "仙侠", "悬疑", "全部")
    /** 首页横幅轮播书目（按播放量取前三的真字段顺序，写死 id 只定展示序） */
    val bannerBookIds = listOf("b18", "b17", "b10")

    fun homeBooks(tab: String, grid: String?): List<Book> {
        val base = when {
            grid == "排行榜" -> books.sortedByDescending { it.playsCount }
            grid == "爆更" -> books.filter { !it.finished && it.chapterCount >= 300 }
                .sortedByDescending { it.chapterCount }
            grid == "全部" -> books.sortedByDescending { it.playsCount }
            grid != null -> books.filter { it.category == grid }
                .sortedByDescending { it.playsCount }
            tab == "推荐" -> books.sortedByDescending { it.playsCount }
            tab == "小说" -> books.filter {
                it.category in listOf("悬疑", "玄幻", "都市", "言情", "历史", "科幻", "武侠", "仙侠")
            }.sortedByDescending { it.playsCount }
            else -> books.filter { it.category == tab }
                .sortedByDescending { it.playsCount }
        }
        return base
    }
    val hotWords = listOf("雾桥夜话", "江湖", "睡前故事", "相声", "历史", "治愈", "悬疑推理", "武侠")

    private val chapterTitles = listOf(
        "雾起桥头", "旧信", "夜访", "棋局", "雨夜来客", "暗流", "故人", "灯下",
        "山雨欲来", "破局", "回首", "长街", "听雨", "渡口", "归途", "新章",
    )

    fun bookById(id: String): Book = books.firstOrNull { it.id == id } ?: books[0]

    fun chaptersOf(book: Book): List<Chapter> =
        (0 until minOf(book.chapterCount, 120)).map { i ->
            Chapter(
                index = i,
                title = "第${i + 1}集 ${chapterTitles[i % chapterTitles.size]}",
                durationSec = 900 + (i * 137) % 720,
                publishedAt = "${2023 + i / 180}年${i / 15 % 12 + 1}月${i % 28 + 1}日",
            )
        }
}
