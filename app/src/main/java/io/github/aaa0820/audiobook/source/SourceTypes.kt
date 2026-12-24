package io.github.aaa0820.audiobook.source

/**
 * 源格式：兼容元气听书 .yqp 插件（yuanqi.plugin/v1 + yuanqi.module/v1）。
 * 官方多插件包、用户自写的个人版插件都能直接导入，不另起一套格式。
 * 软件不带内容，源由用户自己添加；工程内不写任何密钥。
 */
data class YqpManifest(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int?,
    val author: String?,
    val description: String?,
    val homepage: String?,
    val testKeyword: String?,
    val enabledByDefault: Boolean,
    val updateManifestUrl: String?,
    val modules: List<String>,
    val rawJson: String,
)

data class DiscoverCategory(val id: String, val name: String)

data class YqpModule(
    val id: String,
    val name: String,
    val baseUrl: String?,
    val headers: Map<String, String>,
    /** true = JS 模块（QuickJS 执行），false = 声明式 JSON 模块 */
    val isJavascript: Boolean,
    val script: String?,
    val scriptTimeoutMs: Int,
    val categories: List<DiscoverCategory>,
    val loginUrl: String?,
    val allowedHttpHosts: List<String>,
    val rawJson: String,
)

data class ParsedPlugin(
    /** 包内目录前缀，单插件包为 ""，多插件包如 "ximalaya/" */
    val root: String,
    val manifest: YqpManifest,
    val modules: List<ParsedModule>,
)

data class ParsedModule(
    val path: String,
    val module: YqpModule,
    val scriptPath: String?,
    val scriptSize: Long?,
)

data class ParsedYqp(val plugins: List<ParsedPlugin>, val entryCount: Int)

/** 一个已导入源（存储模型见 data/SourceEntity） */
data class InstalledSource(
    val key: String,
    val pluginId: String,
    val moduleId: String,
    val name: String,
    val version: String,
    val author: String?,
    val isJavascript: Boolean,
    val enabled: Boolean,
    val packagePath: String,
    /** JS 脚本在 .yqp 包内的条目路径（声明式模块为 null）；旧存储数据缺失时运行时回退解析包 */
    val scriptPath: String? = null,
    val manifest: YqpManifest,
    val module: YqpModule,
)
