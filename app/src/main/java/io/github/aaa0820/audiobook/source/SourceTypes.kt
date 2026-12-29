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
    val author: String?,
    val description: String?,
    val enabledByDefault: Boolean,
    val updateManifestUrl: String?,
    val modules: List<String>,
    val rawJson: String,
    /** 元气清单 type：book（默认）/ radio。电台插件不进听书搜索/发现/换源链路 */
    val type: String = "book",
    /** capabilities.download：false 时用户点下载提示不支持（与 prefetch 独立） */
    val downloadAllowed: Boolean = true,
    /** capabilities.prefetch：false 时播放器不得预缓存该源章节（与 download 独立） */
    val prefetchAllowed: Boolean = true,
) {
    val isRadio: Boolean get() = type == "radio"
}

data class DiscoverCategory(val id: String, val name: String)

/** x-rumi 扩展（FORMAT.md）：兼容元气 .yqp 之上新增，官方包无此字段不受影响。
 *  只保留真消费的 loginApplyTo/settings；home.sections/sort 声明首页单网格
 *  不渲染、解析了也无效，已删（源包里带这些字段照常忽略）。 */
data class RumiExtensions(
    /** 登录 Cookie 应用范围：source / audio */
    val loginApplyTo: List<String> = listOf("source"),
    val settings: List<SourceSetting> = emptyList(),
)

data class SourceSetting(
    val key: String,
    val title: String,
    /** text / password / switch / select */
    val type: String,
    val options: List<Pair<String, String>> = emptyList(),
    val defaultValue: String? = null,
    val secret: Boolean = false,
    val placeholder: String? = null,
    val description: String? = null,
)

/** 元气格式 login 声明（官方模块在用，x-rumi 只补 persist/applyTo） */
data class LoginDecl(
    val url: String,
    val alternateUrl: String? = null,
    val cookieDomains: List<String> = emptyList(),
    val checkUrl: String? = null,
    val checkJsonPath: String? = null,
    val checkJsonValue: String? = null,
    val nicknameJsonPath: String? = null,
    val description: String? = null,
)

data class YqpModule(
    val id: String,
    val name: String,
    val baseUrl: String?,
    val headers: Map<String, String>,
    /** true = JS 模块（QuickJS 执行），false = 声明式 JSON 模块 */
    val isJavascript: Boolean,
    val script: String?,
    val categories: List<DiscoverCategory>,
    val allowedHttpHosts: List<String>,
    val rawJson: String,
    val login: LoginDecl? = null,
    val extensions: RumiExtensions? = null,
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
    /**
     * 该模块自身脚本/声明内容是否调用 vsaa 付费接口（按模块判定，
     * 不按整包：多源合包里一个付费模块不连累同包免费模块）。
     */
    val autoPaid: Boolean = false,
)

data class ParsedYqp(val plugins: List<ParsedPlugin>)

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
    /** yqp（元气 .yqp）/ musicfree（MusicFree 插件 .js） */
    val format: String = "yqp",
    /** 能力标签（搜索/播放/推荐/专辑/歌单/榜单/发现/详情），插件管理页展示 */
    val capabilities: List<String> = emptyList(),
    val description: String? = null,
    /** 插件更新地址（MusicFree srcUrl 或导入链接），更新插件时重拉 */
    val srcUrl: String? = null,
    /** 有效付费标记（手动覆盖优先于脚本自动判定，见 PointsSaver） */
    val paid: Boolean = false,
    /** 脚本自动判定付费（调用 api.vsaa.cn） */
    val autoPaid: Boolean = false,
    /** 手动付费标记：-1=自动 / 0=免费 / 1=付费 */
    val paidOverride: Int = -1,
    /** 用户拖动排序（越小越靠前，Room sources.sortOrder 落盘） */
    val sortOrder: Int = 0,
) {
    /** 电台插件（type=radio）：本 App 无电台页，不参与听书链路，只在插件管理里可见/可删 */
    val isRadio: Boolean get() = manifest.isRadio

    /** capabilities.prefetch=false 的源禁止预缓存（默认 true） */
    val prefetchAllowed: Boolean get() = manifest.prefetchAllowed

    /** capabilities.download=false 的源禁止手动下载（默认 true，与 prefetch 独立） */
    val downloadAllowed: Boolean get() = manifest.downloadAllowed
}
