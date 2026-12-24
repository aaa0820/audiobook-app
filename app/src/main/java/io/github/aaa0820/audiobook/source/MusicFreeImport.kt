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

/** .yqp 源的能力标签（真实能力）：JS 模块多字幕，声明式没有 */
fun yqpCapabilities(isJavascript: Boolean, hasCategories: Boolean): List<String> =
    buildList {
        if (hasCategories) add("发现")
        add("搜索")
        add("详情")
        add("播放")
        if (isJavascript) add("字幕")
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
        val key = o.optString("key")
        if (key.isEmpty()) continue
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
