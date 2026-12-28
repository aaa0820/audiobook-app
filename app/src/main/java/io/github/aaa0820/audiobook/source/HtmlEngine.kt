package io.github.aaa0820.audiobook.source

/**
 * 纯 Kotlin HTML 解析 + CSS 选择器子集（不引 jsoup，单测可跑）。
 *
 * 覆盖官方声明式模块与 JS ctx.html.extract 实际用到的形态：
 *  - tag / .class / tag.class / #id / tag#id / * / 多 class
 *  - 后代（空格）、子代（>）
 *  - 属性选择器 [attr]、[attr="v"]（含 ~= |= ^= $= *=）
 *  - :nth-of-type(n) / :nth-child(n) / :first-of-type / :last-of-type 等
 *  - :not([src]) 一类 :not(复合选择器)
 *  - self（声明式字段取元素本身）
 *
 * 解析容错：未闭合标签、li/p/tr/td 隐含闭合、script/style 原文、注释/声明跳过、
 * 实体解码（命名常用集 + 数字/十六进制）。不是完整 HTML5 树构建，够源站列表/详情页用。
 */
object HtmlEngine {

    class TextNode(val rawText: String, val isRaw: Boolean = false)

    class Element(val tag: String) {
        /** 属性名统一小写存 */
        val attrs = LinkedHashMap<String, String>()
        val children = mutableListOf<Any>() // Element | TextNode
        var parent: Element? = null

        fun attr(name: String): String? = attrs[name.lowercase()]
        fun elementChildren(): List<Element> = children.filterIsInstance<Element>()

        /** 后代元素（文档序）；includeSelf 时把自己也算进候选 */
        fun descendants(includeSelf: Boolean = false): List<Element> {
            val out = mutableListOf<Element>()
            fun walk(el: Element) {
                for (child in el.children) {
                    if (child is Element) {
                        out += child
                        walk(child)
                    }
                }
            }
            if (includeSelf && tag != "#document") out += this
            walk(this)
            return out
        }

        /** 文本内容：实体解码、块级边界补空格、空白折叠 */
        fun text(): String {
            val sb = StringBuilder()
            fun walk(node: Any) {
                when (node) {
                    is TextNode -> sb.append(if (node.isRaw) node.rawText else decodeEntities(node.rawText))
                    is Element -> {
                        if (node.tag == "br") {
                            sb.append(' ')
                            return
                        }
                        val block = node.tag in BLOCK_TAGS
                        if (block) sb.append(' ')
                        node.children.forEach(::walk)
                        if (block) sb.append(' ')
                    }
                }
            }
            children.forEach(::walk)
            return sb.toString().replace(WHITESPACE, " ").trim()
        }

        fun innerHtml(): String {
            val sb = StringBuilder()
            children.forEach { appendNodeHtml(sb, it) }
            return sb.toString()
        }

        fun outerHtml(): String {
            val sb = StringBuilder()
            appendNodeHtml(sb, this)
            return sb.toString()
        }

        private fun appendNodeHtml(sb: StringBuilder, node: Any) {
            when (node) {
                is TextNode -> sb.append(node.rawText)
                is Element -> {
                    if (node.tag == "#document") {
                        node.children.forEach { appendNodeHtml(sb, it) }
                        return
                    }
                    sb.append('<').append(node.tag)
                    for ((k, v) in node.attrs) {
                        sb.append(' ').append(k).append("=\"")
                            .append(v.replace("&", "&amp;").replace("\"", "&quot;"))
                            .append('"')
                    }
                    sb.append('>')
                    if (node.tag !in VOID_TAGS) {
                        node.children.forEach { appendNodeHtml(sb, it) }
                        sb.append("</").append(node.tag).append('>')
                    }
                }
            }
        }
    }

    private val VOID_TAGS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr",
    )
    private val RAW_TAGS = setOf("script", "style")
    private val BLOCK_TAGS = setOf(
        "p", "div", "li", "ul", "ol", "tr", "td", "th", "table", "section",
        "article", "header", "footer", "h1", "h2", "h3", "h4", "h5", "h6",
        "blockquote", "pre", "form", "fieldset",
    )
    private val WHITESPACE = Regex("\\s+")
    private const val MAX_DEPTH = 512

    /* ---------------- 解析 ---------------- */

    fun parse(html: String): Element {
        val root = Element("#document")
        val stack = mutableListOf(root)
        var i = 0
        val n = html.length
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt < 0) {
                appendText(stack.last(), html.substring(i))
                break
            }
            if (lt > i) appendText(stack.last(), html.substring(i, lt))
            when {
                html.startsWith("<!--", lt) -> {
                    val end = html.indexOf("-->", lt + 4)
                    i = if (end < 0) n else end + 3
                }
                html.startsWith("<!", lt) || html.startsWith("<?", lt) -> {
                    val end = html.indexOf('>', lt + 2)
                    i = if (end < 0) n else end + 1
                }
                html.startsWith("</", lt) -> {
                    val end = html.indexOf('>', lt + 2)
                    if (end < 0) break
                    val name = html.substring(lt + 2, end).trim()
                        .takeWhile { !it.isWhitespace() }.lowercase()
                    // 弹栈到匹配的开标签（没匹配的闭标签忽略）
                    val idx = stack.indexOfLast { it.tag == name }
                    if (idx > 0) {
                        while (stack.size > idx) stack.removeAt(stack.size - 1)
                    }
                    i = end + 1
                }
                lt + 1 < n && html[lt + 1].isLetter() -> {
                    i = parseOpenTag(html, lt, stack)
                }
                else -> {
                    appendText(stack.last(), "<")
                    i = lt + 1
                }
            }
        }
        return root
    }

    private fun appendText(parent: Element, text: String) {
        if (text.isNotEmpty()) parent.children += TextNode(text)
    }

    /** 解析一个开标签，返回其后下标 */
    private fun parseOpenTag(html: String, lt: Int, stack: MutableList<Element>): Int {
        val n = html.length
        var i = lt + 1
        val nameStart = i
        while (i < n && (html[i].isLetterOrDigit() || html[i] == '-' || html[i] == ':')) i++
        val tag = html.substring(nameStart, i).lowercase()
        val el = Element(tag)
        var selfClosing = false
        while (i < n) {
            while (i < n && html[i].isWhitespace()) i++
            if (i >= n) break
            when {
                html[i] == '>' -> {
                    i++
                    break
                }
                html[i] == '/' && i + 1 < n && html[i + 1] == '>' -> {
                    selfClosing = true
                    i += 2
                    break
                }
                html[i] == '/' -> i++
                else -> {
                    val attrStart = i
                    while (i < n && !html[i].isWhitespace() && html[i] != '=' &&
                        html[i] != '>' && html[i] != '/'
                    ) i++
                    val attrName = html.substring(attrStart, i).lowercase()
                    while (i < n && html[i].isWhitespace()) i++
                    var attrValue = ""
                    if (i < n && html[i] == '=') {
                        i++
                        while (i < n && html[i].isWhitespace()) i++
                        if (i < n && (html[i] == '"' || html[i] == '\'')) {
                            val quote = html[i]
                            val valueStart = ++i
                            val close = html.indexOf(quote, i)
                            if (close < 0) {
                                attrValue = html.substring(valueStart)
                                i = n
                            } else {
                                attrValue = html.substring(valueStart, close)
                                i = close + 1
                            }
                        } else {
                            val valueStart = i
                            while (i < n && !html[i].isWhitespace() && html[i] != '>') i++
                            attrValue = html.substring(valueStart, i)
                            if (attrValue.endsWith("/") && i < n && html[i] == '>') {
                                attrValue = attrValue.dropLast(1)
                                selfClosing = true
                            }
                        }
                    }
                    if (attrName.isNotEmpty()) {
                        el.attrs[attrName] = decodeEntities(attrValue)
                    }
                }
            }
        }

        applyImplicitClose(tag, stack)
        el.parent = stack.last()
        stack.last().children += el
        if (selfClosing || tag in VOID_TAGS) return i
        if (tag in RAW_TAGS || tag == "textarea" || tag == "title") {
            val closeStart = indexOfCloseTag(html, tag, i)
            if (closeStart < 0) {
                if (i < n) el.children += TextNode(html.substring(i), isRaw = tag in RAW_TAGS)
                return n
            }
            if (closeStart > i) {
                el.children += TextNode(html.substring(i, closeStart), isRaw = tag in RAW_TAGS)
            }
            val closeEnd = html.indexOf('>', closeStart)
            return if (closeEnd < 0) n else closeEnd + 1
        }
        // 深度上限：服务端深嵌套 HTML（上万层 div）会让 descendants/
        // text 等递归遍历栈溢出崩进程；超深后不再入栈、子节点拍平
        // 挂当前层，文本保留、结构截断（正常页面深度远小于 512）
        if (stack.size < MAX_DEPTH) stack += el
        return i
    }

    private fun indexOfCloseTag(html: String, tag: String, from: Int): Int {
        val needle = "</$tag"
        var idx = html.indexOf(needle, from, ignoreCase = true)
        while (idx >= 0) {
            val after = idx + needle.length
            if (after >= html.length || html[after] == '>' || html[after].isWhitespace() || html[after] == '/') {
                return idx
            }
            idx = html.indexOf(needle, idx + 1, ignoreCase = true)
        }
        return -1
    }

    /** li/p/tr/td 等隐含闭合（源站列表页常省略闭标签） */
    private fun applyImplicitClose(tag: String, stack: MutableList<Element>) {
        fun popIf(tags: Set<String>) {
            while (stack.size > 1 && stack.last().tag in tags) {
                stack.removeAt(stack.size - 1)
            }
        }
        when (tag) {
            "li" -> popIf(setOf("li"))
            "dt", "dd" -> popIf(setOf("dt", "dd"))
            "option" -> popIf(setOf("option"))
            "tr" -> popIf(setOf("td", "th", "tr"))
            "td", "th" -> popIf(setOf("td", "th"))
            "thead", "tbody", "tfoot" -> popIf(setOf("td", "th", "tr", "thead", "tbody", "tfoot"))
            in BLOCK_TAGS -> popIf(setOf("p"))
        }
    }

    /* ---------------- 选择器 ---------------- */

    private enum class Combinator { DESCENDANT, CHILD }

    private class Compound {
        var tag: String? = null
        val classes = mutableListOf<String>()
        var id: String? = null
        val attrs = mutableListOf<Triple<String, String, String?>>() // name, op, value
        val pseudos = mutableListOf<Pair<String, String?>>()
        val nots = mutableListOf<Compound>()
    }

    fun select(root: Element, selector: String): List<Element> {
        val trimmed = selector.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed == "self") {
            return if (root.tag == "#document") emptyList() else listOf(root)
        }
        val steps = parseSelector(trimmed)
        var scopes = listOf(root)
        steps.forEachIndexed { stepIndex, (combinator, compound) ->
            val next = LinkedHashSet<Element>()
            for (scope in scopes) {
                val pool = when (combinator) {
                    Combinator.CHILD -> scope.elementChildren()
                    // 首段允许命中 scope 本身（字段选择器写在 item 元素上时常见）
                    Combinator.DESCENDANT -> scope.descendants(includeSelf = stepIndex == 0)
                }
                for (el in pool) {
                    if (matches(el, compound)) next += el
                }
            }
            scopes = next.toList()
            if (scopes.isEmpty()) return emptyList()
        }
        return scopes
    }

    fun selectFirst(root: Element, selector: String): Element? = select(root, selector).firstOrNull()

    private fun parseSelector(selector: String): List<Pair<Combinator, Compound>> {
        val parts = mutableListOf<Pair<Combinator, String>>()
        var combinator = Combinator.DESCENDANT
        var i = 0
        val n = selector.length
        while (i < n) {
            while (i < n && selector[i].isWhitespace()) i++
            if (i >= n) break
            if (selector[i] == '>') {
                combinator = Combinator.CHILD
                i++
                continue
            }
            val start = i
            var bracket = 0
            var paren = 0
            var quote: Char? = null
            while (i < n) {
                val c = selector[i]
                when {
                    quote != null -> if (c == quote) quote = null
                    c == '"' || c == '\'' -> quote = c
                    c == '[' -> bracket++
                    c == ']' -> bracket--
                    c == '(' -> paren++
                    c == ')' -> paren--
                    bracket == 0 && paren == 0 && (c.isWhitespace() || c == '>') -> break
                }
                i++
            }
            if (i > start) {
                parts += combinator to selector.substring(start, i)
                combinator = Combinator.DESCENDANT
            }
        }
        return parts.map { (comb, text) -> comb to parseCompound(text) }
    }

    private fun parseCompound(text: String): Compound {
        val compound = Compound()
        var i = 0
        val n = text.length
        if (i < n && (text[i].isLetter() || text[i] == '*')) {
            val start = i
            while (i < n && (text[i].isLetterOrDigit() || text[i] == '-' || text[i] == '*')) i++
            val tag = text.substring(start, i).lowercase()
            if (tag != "*") compound.tag = tag
        }
        while (i < n) {
            when (text[i]) {
                '.' -> {
                    i++
                    val start = i
                    while (i < n && isIdentChar(text[i])) i++
                    if (i > start) compound.classes += text.substring(start, i)
                }
                '#' -> {
                    i++
                    val start = i
                    while (i < n && isIdentChar(text[i])) i++
                    if (i > start) compound.id = text.substring(start, i)
                }
                '[' -> {
                    val close = findClosing(text, i, '[', ']')
                    val inner = text.substring(i + 1, if (close < 0) n else close).trim()
                    parseAttrSelector(inner)?.let { compound.attrs += it }
                    i = if (close < 0) n else close + 1
                }
                ':' -> {
                    i++
                    if (i < n && text[i] == ':') i++ // 伪元素按伪类容错
                    val start = i
                    while (i < n && (text[i].isLetter() || text[i] == '-')) i++
                    val name = text.substring(start, i).lowercase()
                    var arg: String? = null
                    if (i < n && text[i] == '(') {
                        val close = findClosing(text, i, '(', ')')
                        arg = text.substring(i + 1, if (close < 0) n else close).trim()
                        i = if (close < 0) n else close + 1
                    }
                    if (name == "not" && arg != null) {
                        compound.nots += parseCompound(arg)
                    } else if (name.isNotEmpty()) {
                        compound.pseudos += name to arg
                    }
                }
                else -> i++
            }
        }
        return compound
    }

    private fun isIdentChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '-' || c == '_' || c.code > 127

    private fun findClosing(text: String, openIndex: Int, open: Char, close: Char): Int {
        var depth = 0
        var quote: Char? = null
        for (i in openIndex until text.length) {
            val c = text[i]
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == open -> depth++
                c == close -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun parseAttrSelector(inner: String): Triple<String, String, String?>? {
        val match = ATTR_SELECTOR.matchEntire(inner) ?: return null
        val name = match.groupValues[1].lowercase()
        val op = match.groupValues[2].ifEmpty { "" }
        val rawValue = match.groupValues[3]
        val value = when {
            rawValue.length >= 2 &&
                ((rawValue.first() == '"' && rawValue.last() == '"') ||
                    (rawValue.first() == '\'' && rawValue.last() == '\'')) ->
                rawValue.substring(1, rawValue.length - 1)
            rawValue.isEmpty() -> null
            else -> rawValue
        }
        return Triple(name, op, value)
    }

    private val ATTR_SELECTOR =
        Regex("""([\w-]+)\s*(~=|\|=|\^=|\$=|\*=|=)?\s*("[^"]*"|'[^']*'|[^\]]*?)?\s*""")

    private fun matches(el: Element, compound: Compound): Boolean {
        if (el.tag == "#document") return false
        if (compound.tag != null && el.tag != compound.tag) return false
        if (compound.id != null && el.attr("id") != compound.id) return false
        if (compound.classes.isNotEmpty()) {
            val own = (el.attr("class") ?: "").split(WHITESPACE).filter { it.isNotEmpty() }.toSet()
            if (!own.containsAll(compound.classes)) return false
        }
        for ((name, op, value) in compound.attrs) {
            val actual = el.attr(name) ?: return false
            if (value == null) continue
            val ok = when (op) {
                "=", "" -> actual == value
                "~=" -> actual.split(WHITESPACE).contains(value)
                "|=" -> actual == value || actual.startsWith("$value-")
                "^=" -> actual.startsWith(value)
                "$=" -> actual.endsWith(value)
                "*=" -> actual.contains(value)
                else -> actual == value
            }
            if (!ok) return false
        }
        for ((name, arg) in compound.pseudos) {
            if (!matchesPseudo(el, name, arg)) return false
        }
        for (not in compound.nots) {
            if (matches(el, not)) return false
        }
        return true
    }

    private fun matchesPseudo(el: Element, name: String, arg: String?): Boolean {
        val siblings = el.parent?.elementChildren() ?: listOf(el)
        return when (name) {
            "nth-of-type" -> {
                val sameTag = siblings.filter { it.tag == el.tag }
                nthMatches(sameTag.indexOf(el) + 1, arg)
            }
            "nth-child" -> nthMatches(siblings.indexOf(el) + 1, arg)
            "nth-last-of-type" -> {
                val sameTag = siblings.filter { it.tag == el.tag }
                nthMatches(sameTag.size - sameTag.indexOf(el), arg)
            }
            "nth-last-child" -> nthMatches(siblings.size - siblings.indexOf(el), arg)
            "first-of-type" -> siblings.firstOrNull { it.tag == el.tag } === el
            "last-of-type" -> siblings.lastOrNull { it.tag == el.tag } === el
            "first-child" -> siblings.firstOrNull() === el
            "last-child" -> siblings.lastOrNull() === el
            "empty" -> el.children.isEmpty()
            // 不认识的伪类不误杀（源站选择器宁可多匹配也不要整页空）
            else -> true
        }
    }

    /** 支持 n / odd / even / an+b */
    private fun nthMatches(position: Int, arg: String?): Boolean {
        val expr = (arg ?: "").replace(" ", "").lowercase()
        if (expr.isEmpty()) return false
        expr.toIntOrNull()?.let { return position == it }
        return when (expr) {
            "odd" -> position % 2 == 1
            "even" -> position % 2 == 0
            else -> {
                val match = Regex("""([+-]?\d*)n([+-]\d+)?""").matchEntire(expr) ?: return false
                val a = when (val raw = match.groupValues[1]) {
                    "", "+" -> 1
                    "-" -> -1
                    else -> raw.toIntOrNull() ?: return false
                }
                val b = match.groupValues[2].toIntOrNull() ?: 0
                if (a == 0) {
                    position == b
                } else {
                    val diff = position - b
                    diff % a == 0 && diff / a >= 0
                }
            }
        }
    }

    /* ---------------- 便捷入口（ctx.html.extract / meta 提取） ---------------- */

    /**
     * ctx.html.extract(html, selector[, attr])：无 attr 取文本，有 attr 取属性值；
     * attr="html" 取内部 HTML、attr="text" 取文本。移植 tools/yqp-harness.js 语义，
     * 选择器能力比 harness 子集更全（声明式解释器共用同一引擎）。
     */
    fun extract(html: String, selector: String, attr: String? = null): List<String> {
        val root = parse(html)
        return select(root, selector).map { el -> elementValue(el, attr) }
    }

    fun elementValue(el: Element, attr: String?): String = when {
        attr.isNullOrEmpty() || attr == "text" -> el.text()
        attr == "html" -> el.innerHtml().trim()
        attr == "outerHtml" -> el.outerHtml().trim()
        else -> el.attr(attr) ?: ""
    }

    /** <meta name=X content=...> 或 <meta property=X content=...>，取不到返回 "" */
    fun metaContent(html: String, name: String): String = metaContent(parse(html), name)

    fun metaContent(root: Element, name: String): String {
        for (el in select(root, "meta")) {
            val key = el.attr("name") ?: el.attr("property") ?: continue
            if (key.equals(name, ignoreCase = true)) return el.attr("content") ?: ""
        }
        return ""
    }

    /* ---------------- 实体 ---------------- */

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "hellip" to "…", "mdash" to "—", "ndash" to "–",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”",
        "copy" to "©", "reg" to "®", "trade" to "™", "middot" to "·",
        "laquo" to "«", "raquo" to "»", "times" to "×", "divide" to "÷",
        "plusmn" to "±", "deg" to "°", "micro" to "µ", "para" to "¶",
        "sect" to "§", "bull" to "•", "dagger" to "†", "permil" to "‰",
        "prime" to "′", "Prime" to "″", "euro" to "€", "pound" to "£",
        "yen" to "¥", "cent" to "¢", "curren" to "¤", "brvbar" to "¦",
        "uml" to "¨", "ordf" to "ª", "ordm" to "º", "iexcl" to "¡",
        "iquest" to "¿", "szlig" to "ß", "agrave" to "à", "aacute" to "á",
        "eacute" to "é", "egrave" to "è", "ccedil" to "ç", "ntilde" to "ñ",
        "ouml" to "ö", "uuml" to "ü", "auml" to "ä", "aring" to "å",
        "oslash" to "ø", "ae" to "æ", "oe" to "œ",
    )

    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z][a-zA-Z0-9]+);""")

    fun decodeEntities(text: String): String {
        if (!text.contains('&')) return text
        return ENTITY.replace(text) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x", ignoreCase = true) ->
                    body.substring(2).toIntOrNull(16)?.let { codePointToString(it) } ?: match.value
                body.startsWith("#") ->
                    body.substring(1).toIntOrNull()?.let { codePointToString(it) } ?: match.value
                else -> NAMED_ENTITIES[body] ?: match.value
            }
        }
    }

    private fun codePointToString(codePoint: Int): String =
        if (codePoint in 0..0x10FFFF) String(Character.toChars(codePoint)) else ""
}
