package io.github.aaa0820.audiobook.source

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * MusicFree 插件导入的纯逻辑（订阅解析 / 默认禁用 / 文件名安全化 /
 * 文件类型嗅探 / userVariables 存取），不碰 Android 与运行时，
 * 单测见 MusicFreeImportTest。运行时探测在 MusicFreeEngine。
 */

/** 订阅 JSON 里的一项：MusicFree 只认 url（.js 直链），name/version 仅展示 */
data class SubscriptionPlugin(
    val name: String,
    val url: String,
    val version: String?,
)

/** 单个订阅最多插件数（正常订阅几十个，500 已很宽裕） */
internal const val MAX_SUBSCRIPTION_PLUGINS = 500

/**
 * 解析订阅 JSON：`{"plugins":[{"name","url","version"}]}`，
 * 也容忍顶层直接是数组。缺 url 的项跳过；格式不对抛中文错。
 */
fun parseSubscriptionJson(text: String): List<SubscriptionPlugin> {
    val trimmed = text.trim().removePrefix("\uFEFF")
    val arr: JSONArray = try {
        when {
            trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("plugins")
                ?: throw IllegalArgumentException("订阅文件里没有 plugins 列表，检查链接是否正确")
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> throw IllegalArgumentException("订阅内容不是 JSON，检查链接是否正确")
        }
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (e: Exception) {
        throw IllegalArgumentException("订阅内容解析失败，检查链接是否正确")
    }
    val out = mutableListOf<SubscriptionPlugin>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val url = o.optString("url").trim()
        if (url.isEmpty()) continue
        val name = o.optString("name").trim().ifEmpty { "未命名插件" }
        val version = o.optString("version").trim().ifEmpty { null }
            ?: o.optString("currentVersion").trim().ifEmpty { null }
        out += SubscriptionPlugin(name = name, url = url, version = version)
    }
    if (out.isEmpty()) {
        throw IllegalArgumentException("订阅里没有可导入的插件，检查链接是否正确")
    }
    // 数量上限：异常订阅塞上万条会逐个下载安装耗流量/占盘
    if (out.size > MAX_SUBSCRIPTION_PLUGINS) {
        throw IllegalArgumentException("订阅里插件过多，疑似异常订阅")
    }
    return out
}

/**
 * 新装默认不启用的插件（用户既有偏好：央视 / 百家讲坛 / 新闻联播不要）。
 * 只在首次安装时生效，更新时保留用户原启停状态。
 */
private val DEFAULT_DISABLED_KEYWORDS = listOf(
    "央视", "百家讲坛", "百家", "新闻联播", "cctv",
)

fun isDefaultDisabledPlugin(name: String, platform: String): Boolean {
    val haystack = "$name $platform".lowercase()
    return DEFAULT_DISABLED_KEYWORDS.any { haystack.contains(it) }
}

/**
 * platform -> filesDir/musicfree/ 下的安全文件名（不含 .js）。
 * 中文等正常字符保留；路径分隔符/控制字符换下划线；
 * 被改动或过长时加短哈希后缀，防不同 platform 撞同一文件。
 */
fun safeMusicFreeFileName(platform: String): String {
    val cleaned = buildString {
        platform.trim().forEach { c ->
            append(
                if (c in "\\/:*?\"<>|" || c.isISOControl() || c.isWhitespace()) '_' else c,
            )
        }
    }.trim('.', '_', ' ')
    val base = cleaned.ifEmpty { "plugin" }
    val truncated = if (base.length > 60) base.take(60) else base
    return if (truncated != platform.trim()) {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(platform.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(8)
        "$truncated-$hash"
    } else {
        truncated
    }
}

/** 本地文件导入分流 */
enum class PluginFileKind { Yqp, MusicFreeJs, SubscriptionJson, Unknown }

/**
 * 按扩展名 + 内容嗅探分流：.yqp 是 zip（PK 头）、.js 是插件脚本、
 * .json 是订阅文件。扩展名缺失/对不上时看内容（订阅 JSON 含 plugins，
 * 插件脚本含 module.exports / exports.）。
 */
fun sniffPluginFile(fileName: String?, head: ByteArray): PluginFileKind {
    if (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
        return PluginFileKind.Yqp
    }
    val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
    val text = runCatching {
        String(head, Charsets.UTF_8).trim().removePrefix("\uFEFF")
    }.getOrDefault("")
    return when {
        ext == "yqp" -> PluginFileKind.Yqp
        ext == "js" || ext == "mjs" -> PluginFileKind.MusicFreeJs
        ext == "json" -> PluginFileKind.SubscriptionJson
        text.startsWith("{") && text.contains("\"plugins\"") ->
            PluginFileKind.SubscriptionJson
        text.contains("module.exports") || text.contains("exports.") ->
            PluginFileKind.MusicFreeJs
        else -> PluginFileKind.Unknown
    }
}

/** .yqp 源的能力标签（真实能力） */
fun yqpCapabilities(hasCategories: Boolean): List<String> =
    buildList {
        if (hasCategories) add("发现")
        add("搜索")
        add("详情")
        add("播放")
    }

/** 链接只取域名展示（订阅链接可能带密钥，完整链接不进界面/日志） */
fun hostOfUrl(url: String): String =
    runCatching { java.net.URI(url.trim()).host }.getOrNull()
        ?.takeIf { it.isNotEmpty() } ?: "未知域名"

/** 订阅 id：链接的哈希（不可逆，id 本身不泄露带密钥链接） */
fun subscriptionIdOf(url: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(url.trim().toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }.take(16)

/** userVariables（SourceSetting 列表）<-> JSON 数组，存 SourceEntity.moduleJson */
fun encodeUserVariables(settings: List<SourceSetting>): String {
    val arr = JSONArray()
    settings.forEach { s ->
        val o = JSONObject()
            .put("key", s.key)
            .put("title", s.title)
            .put("type", s.type)
            .put("secret", s.secret)
        s.defaultValue?.let { o.put("default", it) }
        s.placeholder?.let { o.put("placeholder", it) }
        s.description?.let { o.put("description", it) }
        if (s.options.isNotEmpty()) {
            val opts = JSONArray()
            s.options.forEach { (value, title) ->
                opts.put(JSONObject().put("value", value).put("title", title))
            }
            o.put("options", opts)
        }
        arr.put(o)
    }
    return arr.toString()
}

fun decodeUserVariables(json: String): List<SourceSetting> {
    val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    val out = mutableListOf<SourceSetting>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val key = o.optString("key").trim()
        // 空 key/重复 key 丢弃后行：重复声明会让设置页同 key 两行互相覆盖
        if (key.isEmpty() || out.any { it.key == key }) continue
        val options = mutableListOf<Pair<String, String>>()
        o.optJSONArray("options")?.let { opts ->
            for (j in 0 until opts.length()) {
                val opt = opts.optJSONObject(j) ?: continue
                options += opt.optString("value") to
                    opt.optString("title").ifEmpty { opt.optString("value") }
            }
        }
        out += SourceSetting(
            key = key,
            title = o.optString("title").ifEmpty { key },
            type = o.optString("type").ifEmpty { "text" },
            options = options,
            defaultValue = o.optString("default").ifEmpty { null },
            secret = o.optBoolean("secret"),
            placeholder = o.optString("placeholder").ifEmpty { null },
            description = o.optString("description").ifEmpty { null },
        )
    }
    return out
}

// Android ICU 正则的 Unicode 类别本就 Unicode 感知；桌面 JVM 的 Unicode 字符类
// 内联标志 Android 不支持、编译即抛 IllegalArgumentException（v1.0.78 真机启动闪退根因），
// 切勿加回。静态守卫测试 SourceRestoreGuardTest 扫描全仓拦截。
private val PLUGIN_NAME_PREFIX = Regex("^[\\s\\p{P}\\p{S}卍卐]+")
private val PLUGIN_NAME_SEPARATOR = Regex("[\\s\\-_·|]+")

/** 插件名归一：去掉「卍-」这类前缀符号与空白，供 platform 改名时同名兜底匹配 */
fun normalizePluginName(name: String): String =
    name.trim().lowercase()
        .replace(PLUGIN_NAME_PREFIX, "")
        .replace(PLUGIN_NAME_SEPARATOR, "")

private fun isSecretLikeSetting(s: SourceSetting): Boolean {
    if (s.secret || s.type == "password") return true
    val hay = (s.key + s.title).lowercase()
    return listOf("key", "token", "secret", "密钥", "令牌").any { hay.contains(it) }
}

/**
 * 插件更新/重导入/订阅同步时要保留的用户变量值（只返回需补写的新变量）。
 * 旧版可能把 key 放在声明默认值里（昨天不用输、新版去掉默认就要输），
 * 也可能改了变量名/platform；已填的新值永不覆盖。值只在本机迁移，
 * 不记录、不外传。
 *
 * 密钥迁移收紧（跨插件找回时旧值可能来自同名异插件/孤儿存储）：
 * 密钥类变量（新声明或旧声明任一像密钥）只许同 key 迁移，
 * 禁止仅凭通用标题（如各插件都叫「API Key」）或「唯一密钥变量」
 * 启发式把密钥搬给另一个插件/变量——搬错等于把密钥交给无关插件。
 * 非密钥变量仍可按同标题迁移（改名保留普通设置）。
 * 代价：同插件更新若把密钥变量改名，用户需重填一次，安全优先。
 */
fun preservedUserVariableValues(
    oldDeclared: List<SourceSetting>,
    oldStored: Map<String, String>,
    newDeclared: List<SourceSetting>,
    newStored: Map<String, String>,
): Map<String, String> {
    fun oldValueOf(s: SourceSetting): String? =
        oldStored[s.key]?.takeIf { it.isNotBlank() }
            ?: s.defaultValue?.takeIf { it.isNotBlank() }
    val out = linkedMapOf<String, String>()
    newDeclared.forEach { s ->
        if (!newStored[s.key].isNullOrBlank()) return@forEach
        val sameKeyOld = oldDeclared.firstOrNull { it.key == s.key }
        val sameKeyValue = sameKeyOld?.let(::oldValueOf)
            ?: oldStored[s.key]?.takeIf { it.isNotBlank() }
        val value = sameKeyValue ?: if (isSecretLikeSetting(s)) {
            // 新变量是密钥类：同 key 之外一律不迁（标题/唯一密钥都不行）
            null
        } else {
            // 非密钥：同标题迁移，但旧声明是密钥类的不往外搬
            oldDeclared.firstOrNull {
                !isSecretLikeSetting(it) &&
                    it.title.isNotBlank() &&
                    normalizePluginName(it.title) == normalizePluginName(s.title)
            }?.let(::oldValueOf)
        }
        if (!value.isNullOrBlank()) out[s.key] = value
    }
    return out
}

/** 源报错是否在要用户填 API Key / 用户变量（界面给直达填写入口） */
fun isMissingUserVariableError(message: String?): Boolean {
    val msg = message.orEmpty()
    if (msg.isEmpty()) return false
    val lower = msg.lowercase()
    return (lower.contains("api key") || lower.contains("apikey")) ||
        msg.contains("用户变量") ||
        (msg.contains("填写") && lower.contains("key"))
}
