package io.github.aaa0820.audiobook.data

/**
* 播放失败自动换源的匹配逻辑（纯函数，可单测）：
* 同书名在其他源搜到的候选里挑同名书，再在它的目录里定位同集
* （集号优先，其次标题，最后同序号兜底）。
*/

/** 书名归一化：去括号附加信息（演播/版本）、标点空格、常见后缀 */
fun normalizeBookTitle(title: String): String {
var t = title.trim()
t = t.replace(Regex("[（(【\\[].*?[）)】\\]]"), "")
t = t.replace(Regex("[\\s·・:：\\-—_~～!！?？,，。.'\"“”‘’|/\\\\]"), "")
for (suffix in listOf("有声剧", "有声小说", "多人有声", "广播剧", "全本", "完结", "连载")) {
if (t.endsWith(suffix) && t.length > suffix.length + 1) {
t = t.dropLast(suffix.length)
}
}
return t.lowercase()
}

/** 候选里挑同名书：归一化相等优先，作者/演播者相同加分；无同名返回 null */
fun matchSameBook(candidates: List<Book>, original: Book): Book? {
val target = normalizeBookTitle(original.title)
if (target.isEmpty()) return null
fun score(b: Book): Int {
val t = normalizeBookTitle(b.title)
if (t.isEmpty()) return -1
var s = when {
t == target -> 100
t.contains(target) || target.contains(t) -> 60
else -> return -1
}
if (original.author.isNotEmpty() && b.author == original.author) s += 20
if (original.narrator.isNotEmpty() && b.narrator == original.narrator) s += 15
if (b.chapterCount > 0 && original.chapterCount > 0) {
val ratio = minOf(b.chapterCount, original.chapterCount).toFloat() /
maxOf(b.chapterCount, original.chapterCount)
if (ratio > 0.8f) s += 10
}
return s
}
return candidates.map { it to score(it)}
.filter { it.second >= 60}
.maxByOrNull { it.second}?.first
}

private val CN_DIGITS = mapOf(
'零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
'五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
)

/** 中文数字转整数（支持到万位，如 一千二百三十四）；解析不了返回 null */
fun chineseNumber(s: String): Int? {
if (s.isEmpty()) return null
var result = 0
var section = 0
var number = 0
var seen = false
for (c in s) {
when {
CN_DIGITS.containsKey(c) -> { number = CN_DIGITS.getValue(c); seen = true}
c == '十' -> { section += (if (number == 0) 1 else number) * 10; number = 0; seen = true}
c == '百' -> { section += (if (number == 0) 1 else number) * 100; number = 0; seen = true}
c == '千' -> { section += (if (number == 0) 1 else number) * 1000; number = 0; seen = true}
c == '万' -> {
section = (section + number).let { if (it == 0) 1 else it} * 10000
result += section; section = 0; number = 0; seen = true
}
else -> return null
}
}
return if (seen) result + section + number else null
}

/** 从章节标题抽集号：第12集 / 第十二章 / 012 身后的脚步 / 12. xxx */
fun episodeNumber(title: String): Int? {
val t = title.trim()
Regex("第\\s*(\\d+)\\s*[集章回话节]").find(t)?.let {
return it.groupValues[1].toIntOrNull()
}
Regex("第\\s*([零一二两三四五六七八九十百千万]+)\\s*[集章回话节]").find(t)?.let {
return chineseNumber(it.groupValues[1])
}
Regex("^(\\d{1,5})\\s*[.、\\-—_\\s]").find(t)?.let {
return it.groupValues[1].toIntOrNull()
}
Regex("[Ee][Pp]?\\s*(\\d{1,5})\\b").find(t)?.let {
return it.groupValues[1].toIntOrNull()
}
return null
}

private fun normalizeChapterTitle(title: String): String =
title.replace(Regex("[\\s·・:：\\-—_~～!！?？,，。.'\"“”‘’|/\\\\\\[\\]（）()]"), "")
.lowercase()

/**
* 在新源目录里定位同集，返回下标；找不到返回 -1。
* 集号相同最可信；其次标题归一化相等/包含；最后同序号兜底
* （仅当两边集数接近，避免错位太多）。
*/
fun matchChapterIndex(
chapters: List<Chapter>,
originalTitle: String,
originalIndex: Int,
originalCount: Int,
): Int {
if (chapters.isEmpty()) return -1
val ep = episodeNumber(originalTitle)
if (ep != null) {
val byEpisode = chapters.indexOfFirst { episodeNumber(it.title) == ep }
if (byEpisode >= 0) return byEpisode
}
val target = normalizeChapterTitle(originalTitle)
if (target.isNotEmpty()) {
val exact = chapters.indexOfFirst { normalizeChapterTitle(it.title) == target}
if (exact >= 0) return exact
val contains = chapters.indexOfFirst {
val t = normalizeChapterTitle(it.title)
t.isNotEmpty() && (t.contains(target) || target.contains(t))
}
if (contains >= 0) return contains
}
if (originalIndex in chapters.indices) {
val ratio = if (originalCount > 0) {
minOf(chapters.size, originalCount).toFloat() /
maxOf(chapters.size, originalCount)
} else {
1f
}
if (ratio > 0.7f) return originalIndex
}
return -1
}


/**
 * 自动换源只换音频来源、不换封面图（2026-12-26 用户要求）：
 * 新源书保留原书书名/作者/演播/封面显示，id/sourceKey/bookUrl/
 * 章节数等播放字段用新源；coverBookId 指向原书，借封面/超分
 * 缓存按原书走不重置，书架/历史落盘封面也是原图。
 * 连续换源时 coverBookId 透传最初那本书，不被中间源覆盖。
 */
fun keepOriginalDisplay(original: Book, switched: Book): Book = switched.copy(
    title = original.title,
    author = original.author,
    narrator = original.narrator,
    coverUrl = original.coverUrl,
    coverColor = original.coverColor,
    coverBookId = original.coverKey,
)
