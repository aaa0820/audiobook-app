package io.github.aaa0820.audiobook.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import io.github.aaa0820.audiobook.data.AccountState
import io.github.aaa0820.audiobook.data.AccountStore
import io.github.aaa0820.audiobook.data.AppDatabase
import io.github.aaa0820.audiobook.data.Backup
import io.github.aaa0820.audiobook.data.BackupData
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.HistoryEntity
import io.github.aaa0820.audiobook.data.PlaybackSettings
import io.github.aaa0820.audiobook.data.SettingsStore
import io.github.aaa0820.audiobook.data.SourceData
import io.github.aaa0820.audiobook.data.ShelfEntity
import io.github.aaa0820.audiobook.data.SkipCacheEntity
import io.github.aaa0820.audiobook.data.SourceEntity
import io.github.aaa0820.audiobook.data.UpdateCheck
import io.github.aaa0820.audiobook.data.dailyTasks
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.data.growthOf
import io.github.aaa0820.audiobook.data.listenStats
import io.github.aaa0820.audiobook.data.matchChapterIndex
import io.github.aaa0820.audiobook.data.matchSameBook
import io.github.aaa0820.audiobook.data.normalizeBookTitle
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.data.toHistoryItem
import io.github.aaa0820.audiobook.data.toShelfEntity
import io.github.aaa0820.audiobook.player.ChapterAudio
import io.github.aaa0820.audiobook.player.CommonSegmentFinder
import io.github.aaa0820.audiobook.player.MediaCodecPcmExtractor
import io.github.aaa0820.audiobook.player.PlaybackService
import io.github.aaa0820.audiobook.player.PlayerController
import io.github.aaa0820.audiobook.player.PlayerUiState
import io.github.aaa0820.audiobook.player.PrefetchCache
import io.github.aaa0820.audiobook.player.PrefetchManager
import io.github.aaa0820.audiobook.player.PrefetchState
import io.github.aaa0820.audiobook.player.PrefetchStatus
import io.github.aaa0820.audiobook.player.SkipAnalyzer
import io.github.aaa0820.audiobook.player.SkipDetection
import io.github.aaa0820.audiobook.source.DiscoverCategory
import io.github.aaa0820.audiobook.source.HomeSection
import io.github.aaa0820.audiobook.source.InstalledSource
import io.github.aaa0820.audiobook.source.QuickJsSourceEngine
import io.github.aaa0820.audiobook.source.SourceEngine
import io.github.aaa0820.audiobook.source.YqpManifest
import io.github.aaa0820.audiobook.source.YqpModule
import io.github.aaa0820.audiobook.source.YqpParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

/** 底栏三入口 Home/Shelf/Profile（用户 2026-12-24 定，记录统计/历史/插件都进「我的」）；
 *  Sources/PlaybackSettings/Level/Achievement 是「我的」子页，全屏带返回 */
enum class Screen { Home, Shelf, Search, CategoryList, Detail, Player, Sources, PlaybackSettings, Level, Achievement, SourceLogin }

val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
val SLEEP_OPTIONS = listOf(0, 10, 20, 30, 45, 60, 90)

/**
 * 全局状态（第二阶段接真源）：源导入落盘 filesDir/sources/ + Room，
 * 首页/搜索/详情走当前源 discover/search/details，播放走 resolveAudio
 * 直链+请求头经 MediaController 真播，书架/历史/断点落 Room。
 * 无源时各页空状态引导导入，不再有 mock 数据。
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    var screen by mutableStateOf(Screen.Home)
    /** 当前底栏入口，搜索/详情/播放器等子页不改变它，选中态不跳 */
    var tab by mutableStateOf(Screen.Home)
    /** 详情/播放器来处，返回时回原页面（见 BackLogic） */
    private var detailOrigin: Screen? = null
    private var playerOrigin: Screen? = null
    /** 列表滚动状态放 VM，详情返回列表时保留滚动位置 */
    val homeListState = LazyListState()
    val categoryListState = LazyListState()
    val shelfListState = LazyListState()
    /** 书架页分区：0=书架藏书 1=播放历史（用户 2026-12-24：历史转回书架分开） */
    var shelfTab by mutableStateOf(0)
    val searchListState = LazyListState()
    val profileListState = LazyListState()

    fun selectTab(target: Screen) {
        tab = target
        screen = target
    }

    /** 迷你播放器进播放器：记来处，返回回当时页面 */
    fun openPlayer() {
        if (screen != Screen.Player) playerOrigin = screen
        screen = Screen.Player
    }

    /**
     * 统一返回（系统返回键与界面返回按钮共用）。
     * 返回 true=已处理；false=在首页，调用方做双击退出。
     */
    fun goBack(): Boolean {
        val target = BackLogic.target(screen, tab, detailOrigin, playerOrigin)
            ?: return false
        screen = target
        if (target == Screen.Home || target == Screen.Shelf) {
            tab = target
        }
        return true
    }

    init {
        SourceData.init(app)
    }

    private val db = AppDatabase.get(app)
    private val engine: SourceEngine = QuickJsSourceEngine()

    // ---- 书架 / 历史（Room Flow 恢复，重启还在）----
    val shelf = mutableStateListOf<ShelfEntity>()
    /** 历史全部行（书+天一行），统计按此汇总 */
    val history = mutableStateListOf<HistoryEntity>()

    /** 历史列表展示：按书取最新一行，updatedAt 降序 */
    val historyBooks: List<HistoryEntity>
        get() = history.groupBy { it.bookKey }
            .map { (_, rows) -> rows.maxBy { it.updatedAt } }
            .sortedByDescending { it.updatedAt }

    /** 删一条播放历史（该书全部集记录） */
    fun deleteHistory(bookKey: String) {
        viewModelScope.launch { db.historyDao().deleteByBook(bookKey) }
    }

    /** 某本书累计收听秒数（成就页每本书时长） */
    fun listenedSecOf(bookKey: String): Int =
        history.filter { it.bookKey == bookKey }.sumOf { it.listenedSec }

    fun isInShelf(bookId: String): Boolean = shelf.any { it.key == bookId }

    init {
        viewModelScope.launch {
            db.shelfDao().observeShelf().collect { rows ->
                shelf.clear(); shelf.addAll(rows)
                rows.forEach { bookCache[it.key] = it.toBook() }
            }
        }
        viewModelScope.launch {
            db.historyDao().observeHistory().collect { rows ->
                history.clear(); history.addAll(rows)
                rows.forEach { bookCache[it.bookKey] = it.toBook() }
                restoreLastPlayed(rows)
            }
        }
    }

    // ---- 假账号 / 等级（本地存，不联网不登录）----
    private val accountStore = AccountStore(app)
    var account by mutableStateOf(AccountState())
        private set

    /** 成长值明细与等级：按真历史/听完集数/任务奖励真算（口径见 data/Level.kt） */
    val growth get() = growthOf(
        history.map { it.toHistoryItem(LocalDate.now().toEpochDay()) },
        account.finishedEpisodes, account.taskBonus,
    )
    val stats get() = listenStats(
        history.map { it.toHistoryItem(LocalDate.now().toEpochDay()) },
    )
    val tasks get() = dailyTasks(stats.todaySec, account.finishedToday, account.shelfAddedToday)

    init {
        viewModelScope.launch {
            accountStore.account.collect { account = it }
        }
    }

    private fun updateAccount(transform: (AccountState) -> AccountState) {
        account = transform(account.rolledToToday())
        val snapshot = account
        viewModelScope.launch { accountStore.save(snapshot) }
    }

    fun saveProfile(nickname: String, avatarColor: Long) {
        val name = nickname.trim().ifEmpty { account.nickname }
        updateAccount { it.copy(nickname = name, avatarColor = avatarColor) }
    }

    /**
     * 每日任务结算：新完成的任务奖励真加进成长值，按天防重复领取。
     * 收听时长/听完集数/加入书架变化后调用。
     */
    private fun settleDailyTasks() {
        val newly = tasks.filter { it.done && it.id !in account.claimedTaskIds }
        if (newly.isEmpty()) return
        updateAccount {
            it.copy(
                taskBonus = it.taskBonus + newly.sumOf { t -> t.reward },
                claimedTaskIds = it.claimedTaskIds + newly.map { t -> t.id },
            )
        }
    }

    // ---- 设置（DataStore 持久化，全部真生效）----
    private val settingsStore = SettingsStore(app)
    var settings by mutableStateOf(PlaybackSettings())
        private set

    /** 改设置统一入口：先更新界面状态，再落盘；缓存上限同步给 LRU 淘汰器 */
    fun updateSettings(transform: (PlaybackSettings) -> PlaybackSettings) {
        settings = transform(settings)
        PrefetchCache.setMaxCacheBytes(settings.cacheLimitMb * 1024L * 1024L)
        val snapshot = settings
        viewModelScope.launch { settingsStore.save(snapshot) }
    }

    private var settingsLoaded = false

    init {
        viewModelScope.launch {
            settingsStore.searchHistory.collect { saved ->
                if (searchHistory.toList() != saved) {
                    searchHistory.clear(); searchHistory.addAll(saved)
                }
            }
        }
        viewModelScope.launch {
            settingsStore.settings.collect { loaded ->
                settings = loaded
                PrefetchCache.setMaxCacheBytes(loaded.cacheLimitMb * 1024L * 1024L)
                if (!settingsLoaded) {
                    // 首次加载：播放器倍速跟默认倍速；之后改其他设置不覆盖临时调速
                    settingsLoaded = true
                    player = player.copy(speed = loaded.defaultSpeed)
                }
                refreshCacheUsage()
            }
        }
    }

    // ---- 缓存占用 / 清理 ----
    var cacheUsageBytes by mutableStateOf(0L)
        private set

    fun refreshCacheUsage() {
        viewModelScope.launch {
            cacheUsageBytes = withContext(Dispatchers.IO) { prefetchManager.cacheUsageBytes() }
        }
    }

    /** 真清预缓冲/下载缓存（取消下载+删文件），清后占用读回应为 0 */
    fun clearCache() {
        viewModelScope.launch {
            cacheUsageBytes = withContext(Dispatchers.IO) { prefetchManager.clearCache() }
            prefetchStates.clear()
            downloadedStates.clear()
        }
    }

    fun setCacheLimitMb(mb: Int) {
        updateSettings { it.copy(cacheLimitMb = mb) }
        // 调小已立即 LRU 修剪，占用随之变，刷新显示
        refreshCacheUsage()
    }

    // ---- 备份导出 / 导入 ----
    var backupMessage by mutableStateOf<String?>(null)
        private set

    /** 导出 JSON 文本（设置页走系统文件选择器写出） */
    fun exportBackupJson(): String = Backup.encode(
        BackupData(
            shelf = shelf.toList(),
            history = history.toList(),
            settings = settings,
            account = account,
        ),
    )

    /** 导入备份：书架/历史整体写回 Room，设置/账号落盘；格式不对报错不半恢复 */
    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = getApplication<Application>().contentResolver
                        .openInputStream(uri)?.bufferedReader()?.readText()
                        ?: throw IllegalArgumentException("读不到文件")
                    Backup.decode(text)
                }
            }
            result.onSuccess { data ->
                withContext(Dispatchers.IO) {
                    db.shelfDao().deleteAll()
                    data.shelf.forEach { db.shelfDao().upsert(it) }
                    db.historyDao().deleteAll()
                    data.history.forEach { db.historyDao().upsert(it) }
                }
                updateSettings { data.settings }
                account = data.account
                viewModelScope.launch { accountStore.save(data.account) }
                backupMessage =
                    "已恢复：书架 ${data.shelf.size} 本、历史 ${data.history.size} 条、设置与等级"
            }.onFailure {
                backupMessage = "导入失败：${it.message}"
            }
        }
    }

    /** 导出备份到用户选的文件（系统文件选择器给的 Uri），IO 线程写 */
    fun exportBackupTo(uri: Uri) {
        val json = exportBackupJson()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver
                        .openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                        ?: throw IllegalArgumentException("写不了这个文件")
                }.isSuccess
            }
            backupMessage = if (ok) {
                "备份已导出（书架 ${shelf.size} 本、历史 ${history.size} 条、设置与等级）"
            } else {
                "导出失败，换个位置再试"
            }
        }
    }

    // ---- 检查更新 / 关于 ----
    val appVersion: String by lazy {
        runCatching {
            @Suppress("DEPRECATION")
            getApplication<Application>().packageManager
                .getPackageInfo(getApplication<Application>().packageName, 0)
                .versionName ?: "未知"
        }.getOrDefault("未知")
    }

    var updateMessage by mutableStateOf<String?>(null)
        private set
    var checkingUpdate by mutableStateOf(false)
        private set

    fun checkForUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        updateMessage = "正在检查…"
        viewModelScope.launch {
            updateMessage = when (val r = UpdateCheck.check(appVersion)) {
                is UpdateCheck.Result.NotConfigured ->
                    "更新源未配置（仓库建好后接 Release 检查）"
                is UpdateCheck.Result.Latest -> "已是最新版本 ${r.currentVersion}"
                is UpdateCheck.Result.Available ->
                    "有新版本 ${r.latestVersion}（当前 ${r.currentVersion}）" +
                        (r.notes?.let { "：$it" } ?: "")
                is UpdateCheck.Result.Failed -> "检查失败：${r.message}"
            }
            checkingUpdate = false
        }
    }

    // ---- 源（导入落盘 + Room 恢复）----
    val sources = mutableStateListOf<InstalledSource>()
    var importMessage by mutableStateOf<String?>(null)
        private set

    /** 当前源 key（Room sources.isCurrent 持久化，重启恢复） */
    var currentSourceKey by mutableStateOf<String?>(null)
        private set

    /** 生效的当前源：选中的源被停用时回退到第一个启用的源 */
    val currentSource: InstalledSource?
        get() = sources.firstOrNull { it.key == currentSourceKey && it.enabled }
            ?: sources.firstOrNull { it.enabled }

    fun sourceByKey(key: String): InstalledSource? =
        sources.firstOrNull { it.key == key }

    /** 包文件解析缓存：packagePath -> 包内全部源（同包多源共用，避免 Flow 每次重解析） */
    private val parsedPackageCache = mutableMapOf<String, List<InstalledSource>>()

    init {
        viewModelScope.launch {
            db.sourceDao().observeSources().collect { entities ->
                val restored = withContext(Dispatchers.IO) {
                    entities.map { entity -> restoreSource(entity) }
                }
                sources.clear(); sources.addAll(restored)
                restored.forEach { refreshSourceAccount(it) }
                currentSourceKey = entities.firstOrNull { it.isCurrent }?.key
                    ?: currentSourceKey?.takeIf { key -> entities.any { it.key == key } }
                maybeReloadHome()
            }
        }
    }

    /**
     * 由 Room 行重建 InstalledSource：manifest/module/scriptPath 以包文件
     * 重新 parse 为准（scriptPath 随包重建，实体里也存了一份备查）；
     * 包文件丢失/损坏时退回占位源（列表里还能启停/删除，取书时报错提示重导入）。
     */
    private fun restoreSource(entity: SourceEntity): InstalledSource {
        val fromPackage = parsedPackageCache[entity.packagePath]
            ?: runCatching {
                val bytes = File(entity.packagePath).readBytes()
                YqpParser.toInstalledSources(YqpParser.parse(bytes), entity.packagePath)
            }.getOrNull()?.also { parsedPackageCache[entity.packagePath] = it }
        val match = fromPackage?.firstOrNull { it.key == entity.key }
        if (match != null) return match.copy(enabled = entity.enabled)
        return InstalledSource(
            key = entity.key,
            pluginId = entity.pluginId,
            moduleId = entity.moduleId,
            name = entity.name,
            version = entity.version,
            author = entity.author,
            isJavascript = entity.runtime == "javascript",
            enabled = entity.enabled,
            packagePath = entity.packagePath,
            manifest = YqpManifest(
                id = entity.pluginId, name = entity.name, version = entity.version,
                versionCode = null, author = entity.author, description = null,
                homepage = null, testKeyword = null, enabledByDefault = entity.enabled,
                updateManifestUrl = null, modules = emptyList(),
                rawJson = entity.manifestJson,
            ),
            module = YqpModule(
                id = entity.moduleId, name = entity.name, baseUrl = null,
                headers = emptyMap(), isJavascript = entity.runtime == "javascript",
                script = null, scriptTimeoutMs = 3000, categories = emptyList(),
                loginUrl = null, allowedHttpHosts = emptyList(),
                rawJson = entity.moduleJson,
            ),
            scriptPath = entity.scriptPath,
        )
    }

    /**
     * 导入 .yqp：读字节 -> 解析校验 -> 包落盘 filesDir/sources/<内容hash>.yqp
     * （一包多源共用同一文件，hash 命名防不同包互相覆盖）-> Room upsert
     * （同 key 覆盖更新版本/脚本，保留原 enabled 与当前源标记）。
     */
    fun importYqp(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val bytes = app.contentResolver.openInputStream(uri)?.readBytes()
                        ?: throw IllegalArgumentException("读不到文件")
                    val parsed = YqpParser.parse(bytes)
                    val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                        .joinToString("") { "%02x".format(it) }.take(24)
                    val dir = File(app.filesDir, "sources").apply { mkdirs() }
                    val file = File(dir, "$hash.yqp")
                    if (!file.exists() || file.length() != bytes.size.toLong()) {
                        file.writeBytes(bytes)
                    }
                    val installed = YqpParser.toInstalledSources(parsed, file.absolutePath)
                    val now = System.currentTimeMillis()
                    val existing = db.sourceDao().getAll().associateBy { it.key }
                    installed.forEach { s ->
                        val old = existing[s.key]
                        db.sourceDao().upsert(
                            SourceEntity(
                                key = s.key,
                                pluginId = s.pluginId,
                                moduleId = s.moduleId,
                                name = s.name,
                                version = s.version,
                                author = s.author,
                                runtime = if (s.isJavascript) "javascript" else "json",
                                enabled = old?.enabled ?: s.enabled,
                                isCurrent = old?.isCurrent ?: false,
                                packagePath = s.packagePath,
                                scriptPath = s.scriptPath,
                                manifestJson = s.manifest.rawJson,
                                moduleJson = s.module.rawJson,
                                installedAt = old?.installedAt ?: now,
                                updatedAt = now,
                            ),
                        )
                    }
                    // 还没有当前源时，把导入的第一个启用源设为当前源
                    if (db.sourceDao().getAll().none { it.isCurrent }) {
                        val first = installed.firstOrNull { s ->
                            (existing[s.key]?.enabled ?: s.enabled)
                        } ?: installed.firstOrNull()
                        first?.let { db.sourceDao().setCurrent(it.key) }
                    }
                    parsedPackageCache[file.absolutePath] = installed
                    installed
                }
            }
            result.onSuccess { installed ->
                // 导入/更新源：失效该源旧地址与章节缓存，否则更新后仍拿旧坏地址播
                installed.forEach { s ->
                    prefetchManager.invalidateResolvedForSource(s.key)
                    chaptersCache.keys.removeAll { it.startsWith("${s.key}|") }
                }
                if (playerBook?.sourceKey in installed.map { it.key }.toSet()) {
                    mediaKeyLoaded = null
                }
                importMessage =
                    "已导入 ${installed.size} 个源：${installed.joinToString("、") { it.name }}"
            }.onFailure {
                importMessage = "导入失败：${friendlyError(it)}"
            }
        }
    }

    fun setSourceEnabled(key: String, enabled: Boolean) {
        val i = sources.indexOfFirst { it.key == key }
        if (i >= 0) sources[i] = sources[i].copy(enabled = enabled)
        viewModelScope.launch(Dispatchers.IO) {
            db.sourceDao().setEnabled(key, enabled)
        }
        maybeReloadHome()
    }

    fun setCurrentSource(key: String) {
        currentSourceKey = key
        viewModelScope.launch(Dispatchers.IO) { db.sourceDao().setCurrent(key) }
        maybeReloadHome()
    }

    fun deleteSource(key: String) {
        prefetchManager.invalidateResolvedForSource(key)
        chaptersCache.keys.removeAll { it.startsWith("$key|") }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val entity = db.sourceDao().get(key) ?: return@withContext
                db.sourceDao().delete(key)
                // 该包再无其他源引用时删包文件
                if (db.sourceDao().countByPackage(entity.packagePath) == 0) {
                    runCatching { File(entity.packagePath).delete() }
                    parsedPackageCache.remove(entity.packagePath)
                }
                // 删的是当前源：顺延第一个启用的源为当前源
                if (entity.isCurrent) {
                    val remaining = db.sourceDao().getAll()
                    val next = remaining.firstOrNull { it.enabled }
                        ?: remaining.firstOrNull()
                    next?.let { db.sourceDao().setCurrent(it.key) }
                }
            }
        }
    }

    // ---- 源登录 / 源设置项（x-rumi）----
    /** 登录态展示：sourceKey -> 昵称（空串=已登录无昵称），无 key=未登录 */
    val sourceAccounts = mutableStateMapOf<String, String>()
    var loginSourceKey by mutableStateOf<String?>(null)
        private set
    var loginMessage by mutableStateOf<String?>(null)
        private set
    /** 设置项当前值展示：sourceKey|settingKey -> value */
    val sourceSettingValues = mutableStateMapOf<String, String>()

    init {
        sources.forEach { refreshSourceAccount(it) }
    }

    fun refreshSourceAccount(source: InstalledSource) {
        val (loggedIn, nickname) = SourceData.accountFor(source.key)
        if (loggedIn) {
            sourceAccounts[source.key] = nickname ?: ""
        } else {
            sourceAccounts.remove(source.key)
        }
        source.module.extensions?.settings?.forEach { setting ->
            val value = SourceData.settingValue(source.key, setting.key)
                ?: setting.defaultValue ?: ""
            sourceSettingValues["${source.key}|${setting.key}"] = value
        }
    }

    fun openSourceLogin(source: InstalledSource) {
        loginSourceKey = source.key
        loginMessage = null
        screen = Screen.SourceLogin
    }

    /**
     * 网页登录完成：从 WebView CookieManager 按声明域名提取 Cookie 落盘，
     * checkUrl 校验登录态取昵称；无 checkUrl 时有 Cookie 即视为已登录。
     */
    fun finishSourceLogin() {
        val source = loginSourceKey?.let { sourceByKey(it) } ?: return
        val login = source.module.login ?: return
        val domains = login.cookieDomains.ifEmpty {
            listOfNotNull(
                runCatching { java.net.URI(login.url).host }.getOrNull(),
            )
        }
        val cookieManager = android.webkit.CookieManager.getInstance()
        cookieManager.flush()
        val cookies = mutableListOf<okhttp3.Cookie>()
        domains.forEach { domain ->
            val host = domain.removePrefix(".")
            listOf("https://$host/", "https://www.$host/", login.url).distinct()
                .forEach { url ->
                    cookieManager.getCookie(url)?.split(';')?.forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        val value = pair.substringAfter('=', "").trim()
                        if (name.isNotEmpty()) {
                            runCatching {
                                cookies += okhttp3.Cookie.Builder()
                                    .name(name).value(value)
                                    .domain(host).path("/")
                                    .expiresAt(System.currentTimeMillis() + 180L * 24 * 3600 * 1000)
                                    .build()
                            }
                        }
                    }
                }
        }
        if (cookies.isEmpty()) {
            loginMessage = "还没检测到登录状态，在页面里登录后再点完成"
            return
        }
        SourceData.saveCookies(cookies)
        if (source.module.extensions?.loginApplyTo?.contains("audio") == true) {
            SourceData.registerAudioCookieDomains(domains)
        }
        viewModelScope.launch {
            val nickname = withContext(Dispatchers.IO) { checkSourceLogin(source) }
            if (nickname == null && login.checkUrl != null) {
                SourceData.setAccount(source.key, null)
                loginMessage = "登录校验没通过，再登录一次试试"
                refreshSourceAccount(source)
                return@launch
            }
            SourceData.setAccount(source.key, nickname ?: "")
            refreshSourceAccount(source)
            // 登录态变化：失效该源地址缓存，付费集重新取址
            prefetchManager.invalidateResolvedForSource(source.key)
            chaptersCache.keys.removeAll { it.startsWith("${source.key}|") }
            loginMessage = null
            screen = Screen.Sources
            maybeReloadHomeForce()
        }
    }

    /** checkUrl 校验：返回昵称（可空串），校验失败返回 null；无 checkUrl 返回空串 */
    private fun checkSourceLogin(source: InstalledSource): String? {
        val login = source.module.login ?: return null
        val checkUrl = login.checkUrl ?: return ""
        return runCatching {
            val response = io.github.aaa0820.audiobook.source.SourceHttp.executeOptions(
                source.module,
                org.json.JSONObject().put("url", checkUrl),
            )
            if (response.status >= 400) return null
            val json = org.json.JSONObject(response.body)
            val checkPath = login.checkJsonPath
            if (checkPath != null) {
                val value = io.github.aaa0820.audiobook.source.SourceMapping
                    .jsonPath(json, checkPath)
                val text = io.github.aaa0820.audiobook.source.SourceMapping
                    .valueToString(value)
                val expected = login.checkJsonValue
                if (expected != null) {
                    if (text != expected) return null
                } else if (text.isEmpty() || text == "0" || text == "false") {
                    return null
                }
            }
            login.nicknameJsonPath?.let { path ->
                io.github.aaa0820.audiobook.source.SourceMapping.valueToString(
                    io.github.aaa0820.audiobook.source.SourceMapping.jsonPath(json, path),
                )
            } ?: ""
        }.getOrNull()
    }

    fun logoutSource(source: InstalledSource) {
        val domains = source.module.login?.cookieDomains ?: emptyList()
        SourceData.clearCookiesFor(domains)
        SourceData.setAccount(source.key, null)
        // WebView 侧 Cookie 一并清，免得下次打开还是登录态
        val cookieManager = android.webkit.CookieManager.getInstance()
        domains.forEach { domain ->
            val host = domain.removePrefix(".")
            cookieManager.setCookie("https://$host/", "expires=Thu, 01 Jan 1970 00:00:00 GMT")
        }
        cookieManager.flush()
        prefetchManager.invalidateResolvedForSource(source.key)
        refreshSourceAccount(source)
    }

    fun setSourceSetting(source: InstalledSource, key: String, value: String) {
        SourceData.setSetting(source, key, value)
        sourceSettingValues["${source.key}|$key"] = value
    }

    private fun maybeReloadHomeForce() {
        homeSourceStamp = null
        maybeReloadHome()
    }

    /** 去「我的 -> 插件」导入源（各页空状态引导共用） */
    fun goImportSource() {
        tab = Screen.Home
        screen = Screen.Sources
    }

    /** 源报错转中文提示：引擎已给中文的原样透传，网络类异常翻成人话 */
    private fun friendlyError(e: Throwable): String {
        val msg = e.message?.takeIf { it.isNotBlank() }
        return when {
            e is java.net.UnknownHostException -> "网络不通，检查网络后重试"
            e is java.net.SocketTimeoutException -> "源请求超时，稍后重试"
            msg == null -> "源请求失败，稍后重试"
            msg.contains("403") -> "源站点拒绝访问（403），可能需要登录或换个源"
            msg.contains("404") -> "源站点找不到内容（404），源可能已失效"
            msg.contains("timeout", ignoreCase = true) -> "源请求超时，稍后重试"
            else -> msg
        }
    }

    // ---- 首页（当前源 discover 分类真数据）----
    val homeBooks = mutableStateListOf<Book>()
    var homeCategory by mutableStateOf<DiscoverCategory?>(null)
        private set
    var homeLoading by mutableStateOf(false)
        private set
    var homeLoadingMore by mutableStateOf(false)
        private set
    var homeError by mutableStateOf<String?>(null)
        private set
    var homeEndReached by mutableStateOf(false)
        private set
    private var homePage = 0
    private var homeJob: Job? = null
    /** 首页当前数据对应的源标识（key+版本+包路径），源切换/更新时重拉 */
    private var homeSourceStamp: String? = null

    val homeCategories: List<DiscoverCategory>
        get() = currentSource?.module?.categories ?: emptyList()

    private fun maybeReloadHome() {
        val source = currentSource
        val stamp = source?.let { "${it.key}|${it.version}|${it.packagePath}" }
        if (stamp == homeSourceStamp) return
        homeSourceStamp = stamp
        homeCategory = source?.module?.categories?.firstOrNull()
        homeBooks.clear()
        homeError = null
        homeEndReached = false
        homePage = 0
        loadHomeSections(source)
        if (source != null && homeCategory != null && homeSections.isEmpty()) {
            loadHomePage(reset = true)
        }
    }

    fun selectHomeCategory(category: DiscoverCategory) {
        if (category.id == homeCategory?.id && homeBooks.isNotEmpty()) return
        homeCategory = category
        loadHomePage(reset = true)
    }

    fun retryHome() = loadHomePage(reset = true)

    /** 首页「查看全部」：进当前分类全部列表（同 homeBooks 分页数据，不切分类） */
    fun openCategoryList() {
        if (homeCategory == null) return
        screen = Screen.CategoryList
    }

    fun loadMoreHome() {
        if (homeLoading || homeLoadingMore || homeEndReached) return
        loadHomePage(reset = false)
    }

    private fun loadHomePage(reset: Boolean) {
        val source = currentSource ?: return
        val category = homeCategory ?: return
        homeJob?.cancel()
        if (reset) {
            homeLoading = true
            homePage = 0
            homeEndReached = false
        } else {
            homeLoadingMore = true
        }
        homeError = null
        val page = homePage + 1
        homeJob = viewModelScope.launch {
            val result = runCatching { engine.discover(source, category.id, page) }
            // 期间切了源/分类，丢弃过期结果
            if (currentSource?.key != source.key || homeCategory?.id != category.id) {
                homeLoading = false; homeLoadingMore = false
                return@launch
            }
            result.onSuccess { books ->
                books.forEach { bookCache[it.id] = it }
                if (reset) {
                    homeBooks.clear(); homeBooks.addAll(books)
                } else {
                    val known = homeBooks.map { it.id }.toSet()
                    val fresh = books.filter { it.id !in known }
                    homeBooks.addAll(fresh)
                    if (fresh.isEmpty()) homeEndReached = true
                }
                if (books.isEmpty()) homeEndReached = true
                homePage = page
            }.onFailure {
                homeError = friendlyError(it)
                if (!reset) homeEndReached = true
            }
            homeLoading = false
            homeLoadingMore = false
        }
    }

    // ---- 首页分区（x-rumi sections；无声明走上面页签逻辑不变）----
    class SectionState(val section: HomeSection) {
        var tabIndex by mutableStateOf(0)
        val books = mutableStateListOf<Book>()
        var loading by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        val categoryId: String?
            get() = section.tabs.getOrNull(tabIndex)?.categoryId ?: section.categoryId
    }

    val homeSections = mutableStateListOf<SectionState>()
    private var sectionJobs = mutableMapOf<String, Job>()

    private fun loadHomeSections(source: InstalledSource?) {
        sectionJobs.values.forEach { it.cancel() }
        sectionJobs.clear()
        homeSections.clear()
        // banner 按用户偏好不渲染（轮播图已去掉）
        val declared = source?.module?.extensions?.sections
            ?.filter { it.style != "banner" } ?: emptyList()
        if (source == null || declared.isEmpty()) return
        declared.forEach { section ->
            val state = SectionState(section)
            homeSections += state
            loadSection(source, state)
        }
    }

    private fun loadSection(source: InstalledSource, state: SectionState) {
        val categoryId = state.categoryId ?: return
        sectionJobs[state.section.id]?.cancel()
        state.loading = true
        state.error = null
        sectionJobs[state.section.id] = viewModelScope.launch {
            val result = runCatching { engine.discover(source, categoryId, 1) }
            if (currentSource?.key != source.key || state.categoryId != categoryId) {
                state.loading = false
                return@launch
            }
            result.onSuccess { books ->
                books.forEach { bookCache[it.id] = it }
                state.books.clear()
                state.books.addAll(books.take(state.section.limit))
            }.onFailure {
                state.error = friendlyError(it)
            }
            state.loading = false
        }
    }

    fun selectSectionTab(state: SectionState, index: Int) {
        if (state.tabIndex == index && state.books.isNotEmpty()) return
        state.tabIndex = index
        state.books.clear()
        currentSource?.let { loadSection(it, state) }
    }

    fun retrySection(state: SectionState) {
        currentSource?.let { loadSection(it, state) }
    }

    /** 分区「查看全部」：进对应分类全部列表（分页 discover，返回回来处） */
    fun openSectionMore(state: SectionState) {
        val section = state.section
        val categoryId = when {
            section.moreFollowsTab -> state.categoryId
            else -> section.moreCategoryId ?: state.categoryId
        } ?: return
        val title = section.moreTitle
            ?: section.tabs.getOrNull(state.tabIndex)?.title
            ?: homeCategories.firstOrNull { it.id == categoryId }?.name
            ?: section.title
        homeCategory = DiscoverCategory(categoryId, title)
        loadHomePage(reset = true)
        screen = Screen.CategoryList
    }

    /** 当前分类排序小字（x-rumi sort 声明；未声明不显示） */
    val homeSortLabel: String?
        get() {
            val category = homeCategory ?: return null
            return currentSource?.module?.extensions?.sortLabel(category.id)
        }

    // ---- 搜索（当前源 search 分页）----
    val searchResults = mutableStateListOf<Book>()
    var searchLoading by mutableStateOf(false)
        private set
    var searchLoadingMore by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var searchEndReached by mutableStateOf(false)
        private set
    var searchedKeyword by mutableStateOf("")
        private set
    private var searchPage = 0
    private var searchJob: Job? = null

    /** 聚合搜索：true=全部启用源并发搜（按源分组），false=只搜当前源 */
    var searchAllSources by mutableStateOf(false)
        private set
    val aggGroups = mutableStateListOf<AggSearchGroup>()
    var aggLoading by mutableStateOf(false)
        private set

    fun updateSearchAllSources(all: Boolean) {
        if (searchAllSources == all) return
        searchAllSources = all
        if (searchedKeyword.isNotEmpty()) search(searchedKeyword)
    }

    // 搜索历史（本地 DataStore，最多 20 条，可删）
    val searchHistory = mutableStateListOf<String>()

    fun removeSearchHistory(word: String) {
        searchHistory.remove(word)
        viewModelScope.launch { settingsStore.saveSearchHistory(searchHistory.toList()) }
    }

    fun clearSearchHistory() {
        searchHistory.clear()
        viewModelScope.launch { settingsStore.saveSearchHistory(emptyList()) }
    }

    fun search(keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        searchedKeyword = kw
        searchHistory.remove(kw)
        searchHistory.add(0, kw)
        while (searchHistory.size > 20) searchHistory.removeAt(searchHistory.lastIndex)
        viewModelScope.launch { settingsStore.saveSearchHistory(searchHistory.toList()) }
        searchPage = 0
        searchEndReached = false
        if (searchAllSources) searchAll(kw) else loadSearchPage(reset = true)
    }

    /**
     * 聚合搜索：所有启用源并发搜第一页，按源分组出结果；
     * 单源 30 秒超时、失败只在该组显示失败，不拖垮整页；
     * 书名/作者/演播者命中关键词的排前面（源接口只搜书名的如实返回，
     * 本地按作者字段排序，不假装源支持作者搜）。
     */
    private fun searchAll(kw: String) {
        val enabled = sources.filter { it.enabled }
        searchJob?.cancel()
        aggGroups.clear()
        aggGroups.addAll(enabled.map {
            AggSearchGroup(it.key, it.name, emptyList(), null, loading = true)
        })
        if (enabled.isEmpty()) {
            searchError = "还没添加源，先点首页右上角插件图标导入"
            return
        }
        searchError = null
        aggLoading = true
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.coroutineScope {
                enabled.map { source ->
                    async {
                        val result = try {
                            val books = kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                engine.search(source, kw, 1)
                            } ?: throw IllegalStateException("这个源搜超时了")
                            Result.success(rankByKeyword(books, kw))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            Result.failure(t)
                        }
                        if (searchedKeyword != kw || !searchAllSources) return@async
                        val i = aggGroups.indexOfFirst { it.sourceKey == source.key }
                        if (i >= 0) {
                            aggGroups[i] = result.fold(
                                onSuccess = { books ->
                                    books.forEach { bookCache[it.id] = it }
                                    aggGroups[i].copy(books = books, loading = false)
                                },
                                onFailure = {
                                    aggGroups[i].copy(
                                        error = friendlyError(it), loading = false,
                                    )
                                },
                            )
                        }
                    }
                }.forEach { it.await() }
            }
            if (searchedKeyword == kw) aggLoading = false
        }
    }

    fun loadMoreSearch() {
        if (searchLoading || searchLoadingMore || searchEndReached) return
        loadSearchPage(reset = false)
    }

    private fun loadSearchPage(reset: Boolean) {
        val source = currentSource
        if (source == null) {
            searchError = "还没添加源，先点首页右上角插件图标导入"
            return
        }
        searchJob?.cancel()
        if (reset) searchLoading = true else searchLoadingMore = true
        searchError = null
        val page = searchPage + 1
        val kw = searchedKeyword
        searchJob = viewModelScope.launch {
            val result = runCatching { engine.search(source, kw, page) }
            if (searchedKeyword != kw) {
                searchLoading = false; searchLoadingMore = false
                return@launch
            }
            result.onSuccess { books ->
                val ranked = rankByKeyword(books, kw)
                ranked.forEach { bookCache[it.id] = it }
                if (reset) {
                    searchResults.clear(); searchResults.addAll(ranked)
                } else {
                    val known = searchResults.map { it.id }.toSet()
                    val fresh = ranked.filter { it.id !in known }
                    searchResults.addAll(fresh)
                    if (fresh.isEmpty()) searchEndReached = true
                }
                if (books.isEmpty()) searchEndReached = true
                searchPage = page
            }.onFailure {
                searchError = friendlyError(it)
                if (!reset) searchEndReached = true
            }
            searchLoading = false
            searchLoadingMore = false
        }
    }

    // ---- 详情（details 拉章节）----
    var detailBook by mutableStateOf<Book?>(null)
        private set
    val detailChapters = mutableStateListOf<Chapter>()
    var detailLoading by mutableStateOf(false)
        private set
    var detailError by mutableStateOf<String?>(null)
        private set
    /** 目录倒序展示（初值跟源 chapterOrderDesc，用户可切换） */
    var detailDescOrder by mutableStateOf(false)
    private var detailJob: Job? = null

    /** 章节缓存（bookId -> 正序章节），播放/预缓冲/跳片头按此解析 */
    private val chaptersCache = mutableMapOf<String, List<Chapter>>()
    /** 书目缓存（bookId -> Book），各列表出现过的书都登记 */
    private val bookCache = mutableMapOf<String, Book>()

    fun openDetail(book: Book) {
        if (screen != Screen.Detail) detailOrigin = screen
        bookCache[book.id] = book
        val sameBook = detailBook?.id == book.id
        detailBook = book
        screen = Screen.Detail
        if (sameBook && detailChapters.isNotEmpty() && detailError == null) return
        loadDetail(book)
    }

    fun retryDetail() {
        detailBook?.let { loadDetail(it) }
    }

    private fun loadDetail(book: Book) {
        detailJob?.cancel()
        detailLoading = true
        detailError = null
        detailChapters.clear()
        detailJob = viewModelScope.launch {
            // 源 details 抛任何 Throwable（含 Error）都进错误态可重试，不闪退
            val result = try {
                Result.success(fetchDetail(book))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            if (detailBook?.id != book.id) {
                detailLoading = false
                return@launch
            }
            result.onSuccess { (fullBook, chapters, desc) ->
                detailBook = fullBook
                detailChapters.clear(); detailChapters.addAll(chapters)
                detailDescOrder = desc
            }.onFailure {
                detailError = friendlyError(it)
            }
            detailLoading = false
        }
    }

    /**
     * 拉详情并规范化：章节统一正序、index 重编为正序位置，
     * 后续播放/进度/下载都按 index 对位，不受源返回顺序影响。
     * 返回 (详情书目, 正序章节, 源是否倒序)。
     */
    private suspend fun fetchDetail(book: Book): Triple<Book, List<Chapter>, Boolean> {
        val source = sourceByKey(book.sourceKey) ?: currentSource
            ?: throw IllegalStateException("这本书的源已被删除，重新导入源后再试")
        val detail = engine.details(source, book)
        val ordered = if (detail.chapterOrderDesc) {
            detail.chapters.reversed()
        } else {
            detail.chapters
        }
        val chapters = ordered.mapIndexed { i, ch -> ch.copy(index = i) }
        val fullBook = detail.book.copy(
            chapterCount = if (chapters.isNotEmpty()) chapters.size
            else detail.book.chapterCount,
        )
        bookCache[fullBook.id] = fullBook
        chaptersCache[fullBook.id] = chapters
        return Triple(fullBook, chapters, detail.chapterOrderDesc)
    }

    /** 加入/移出书架（Room 落盘；加入时带上当前播放断点） */
    fun toggleShelf(book: Book) {
        bookCache[book.id] = book
        viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) { db.shelfDao().get(book.id) }
            if (existing != null) {
                withContext(Dispatchers.IO) { db.shelfDao().delete(book.id) }
            } else {
                val isCurrent = playerBook?.id == book.id
                val chapter = if (isCurrent) currentChapter else null
                val entity = book.toShelfEntity(
                    chapterIndex = if (isCurrent) player.chapterIndex else 0,
                    chapterTitle = chapter?.title ?: "",
                    durationSec = chapter?.durationSec ?: 0,
                    positionSec = if (isCurrent) player.positionSec.toInt() else 0,
                    progress = if (isCurrent) bookProgress() else 0f,
                    updatedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) { db.shelfDao().upsert(entity) }
                updateAccount { it.copy(shelfAddedToday = it.shelfAddedToday + 1) }
                settleDailyTasks()
            }
        }
    }

    // ---- 播放（resolveAudio 直链 + MediaController 真播）----
    var player by mutableStateOf(PlayerUiState())
        private set
    var playerBook by mutableStateOf<Book?>(null)
        private set
    val playerChapters = mutableStateListOf<Chapter>()
    /** 章节列表未加载时（重启恢复断点）迷你播放器显示的章节名 */
    var playerChapterTitle by mutableStateOf("")
        private set
    var playerLoading by mutableStateOf(false)
        private set
    var playerError by mutableStateOf<String?>(null)
        private set

    /** 自动换源找到的同名书候选（播放器里可手动选） */
    val switchCandidates = mutableStateListOf<SwitchCandidate>()
    var switchingSource by mutableStateOf(false)
        private set
    private var switchJob: Job? = null
    private var switchForKey: String? = null
    private val switchTriedSources = mutableSetOf<String>()
    private var switchOriginal: SwitchSnapshot? = null

    /** 当前集字幕行（源实现 subtitles 才有；无字幕为空，播放器不占位） */
    val subtitleLines = mutableStateListOf<io.github.aaa0820.audiobook.source.SubtitleLine>()
    val currentSubtitle: String?
        get() {
            if (subtitleLines.isEmpty()) return null
            val pos = player.positionSec.toDouble()
            return subtitleLines.lastOrNull { pos >= it.startSec && pos < it.endSec }?.text
                ?: subtitleLines.lastOrNull { pos >= it.startSec }?.text
        }

    val currentBook: Book? get() = playerBook
    val currentChapters: List<Chapter> get() = playerChapters
    val currentChapter: Chapter? get() = playerChapters.getOrNull(player.chapterIndex)

    private val controller = PlayerController(app).also { it.connect() }
    /** 已装进播放器的媒体 key（"$bookId:$chapterIndex"），状态同步按此核对防串集 */
    private var mediaKeyLoaded: String? = null
    private var playJob: Job? = null
    /** 正在自动进下一集（防片尾触发与 STATE_ENDED 双重推进） */
    private var advancing = false
    private var lastFinishedKey: String? = null
    private var suppressOutroKey: String? = null
    private var pausedAtMs: Long = 0L
    private var restoredOnce = false
    /** 待落盘的实际收听秒数（每秒 tick 累加，flush 时写历史） */
    private var pendingListenedSec = 0
    private var ticksSinceFlush = 0

    init {
        controller.onPlayerEvent = { _, _, _, state, error ->
            when {
                error != null -> {
                    player = player.copy(playing = false)
                    // 回滚未验证地址：失效该集缓存并卸媒体，再点播放重新取址装载
                    playerBook?.let {
                        prefetchManager.invalidateResolved(it.id, player.chapterIndex)
                    }
                    mediaKeyLoaded = null
                    flushProgress()
                    handlePlaybackFailure(error)
                }
                state == Player.STATE_ENDED -> {
                    if (mediaKeyLoaded != null && !playerLoading && !advancing) {
                        advanceToNext(fromOutro = false)
                    }
                }
                !controller.playWhenReady && player.playing && !playerLoading -> {
                    // 通知栏/耳机等外部暂停同步回 UI
                    pausedAtMs = System.currentTimeMillis()
                    player = player.copy(playing = false)
                    flushProgress()
                }
            }
        }
        // 通知栏/锁屏/耳机上下集：服务自定义命令回调到这里解析同集直链
        PlaybackService.chapterJumpHandler = { delta -> jumpChapter(delta) }
        viewModelScope.launch { tickLoop() }
    }

    /** 重启恢复上次收听（暂停态进迷你播放器，点播放再拉章节+直链续播） */
    private fun restoreLastPlayed(rows: List<HistoryEntity>) {
        if (restoredOnce || playerBook != null) return
        val latest = rows.maxByOrNull { it.updatedAt } ?: return
        restoredOnce = true
        val book = latest.toBook()
        playerBook = book
        playerChapterTitle = latest.chapterTitle
        player = player.copy(
            bookId = book.id,
            chapterIndex = latest.chapterIndex,
            positionSec = latest.positionSec.toFloat(),
            durationSec = latest.durationSec.toFloat(),
            playing = false,
        )
    }

    /**
     * 章节音频地址提供者（真实现）：按 bookId 解析 source+book+chapter
     * -> resolveAudio -> ChapterAudio(url, headers)。预缓冲/跳片头分析/
     * 手动下载共用此入口，注入后自动生效。
     */
    val chapterAudioProvider: suspend (String, Int) -> ChapterAudio? =
        { bookId, chapterIndex -> resolveChapterAudio(bookId, chapterIndex) }

    private suspend fun resolveChapterAudio(bookId: String, chapterIndex: Int): ChapterAudio? {
        val book = bookCache[bookId]
            ?: shelf.firstOrNull { it.key == bookId }?.toBook()
            ?: history.firstOrNull { it.bookKey == bookId }?.toBook()
            ?: return null
        val chapters = chaptersCache[bookId]?.takeIf { it.isNotEmpty() }
            ?: detailChapters.takeIf { detailBook?.id == bookId && it.isNotEmpty() }
                ?.also { chaptersCache[bookId] = it.toList() }
            ?: playerChapters.takeIf { playerBook?.id == bookId && it.isNotEmpty() }
                ?.also { chaptersCache[bookId] = it.toList() }
            ?: runCatching { fetchDetail(book).second }.getOrNull()
            ?: return null
        val chapter = chapters.getOrNull(chapterIndex) ?: return null
        val source = sourceByKey(book.sourceKey) ?: currentSource ?: return null
        val audio = engine.resolveAudio(source, book, chapter)
        return ChapterAudio(
            chapterIndex = chapterIndex,
            url = audio.url,
            headers = audio.headers,
            durationSec = chapter.durationSec,
        )
    }

    /**
     * 播放一本书的某集：章节已知（详情/播放器）直接用，未知（书架/历史续播）
     * 先拉 details 再播。positionSec>0 时按续播回退设置往回退几秒接剧情。
     */
    fun playBook(
        book: Book,
        chapterIndex: Int,
        positionSec: Int,
        chapters: List<Chapter>? = null,
    ) {
        bookCache[book.id] = book
        if (screen != Screen.Player) playerOrigin = screen
        screen = Screen.Player
        playerBook = book
        playerLoading = true
        playerError = null
        launchPlay {
            val resolved = chapters?.takeIf { it.isNotEmpty() }
                ?: chaptersCache[book.id]?.takeIf { it.isNotEmpty() }
                ?: fetchDetail(book).second
            startChapter(
                book, resolved, chapterIndex, positionSec,
                applyRewind = positionSec > 0,
            )
        }
    }

    private fun launchPlay(block: suspend () -> Unit) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                playerLoading = false
                advancing = false
                player = player.copy(playing = false)
                handlePlaybackFailure(friendlyError(e))
            }
        }
    }

    /** 装载并播放一集：resolveAudio 拿直链+headers（预取地址未过期直接用） */
    private suspend fun startChapter(
        book: Book,
        chapters: List<Chapter>,
        chapterIndex: Int,
        positionSec: Int,
        applyRewind: Boolean = false,
        introNotice: Boolean = false,
    ) {
        val idx = chapterIndex.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
        val chapter = chapters.getOrNull(idx)
            ?: throw IllegalStateException("这本书还没有章节")
        if (skipBookId != book.id) {
            skipBookId = book.id
            skipDetection = null
            skipStatus = SkipStatus.Unknown
        }
        playerBook = book
        playerChapters.clear(); playerChapters.addAll(chapters)
        chaptersCache[book.id] = chapters
        bookCache[book.id] = book
        playerChapterTitle = chapter.title
        val startSec = if (applyRewind && positionSec > 0) {
            (positionSec - settings.resumeRewindSec).coerceAtLeast(0)
        } else {
            positionSec.coerceAtLeast(0)
        }
        player = player.copy(
            bookId = book.id, chapterIndex = idx,
            positionSec = startSec.toFloat(),
            durationSec = chapter.durationSec.toFloat(),
            playing = false, volume = 1f,
        )
        playerLoading = true
        playerError = null
        mediaKeyLoaded = null
        val audio = prefetchManager.freshAudio(book.id, idx, chapterAudioProvider)
            ?: throw IllegalStateException("拿不到这一集的播放地址，源可能已失效或需要登录")
        controller.play(
            mediaId = "${book.id}:$idx",
            audioUrl = audio.url,
            title = chapter.title,
            bookTitle = book.title,
            coverUrl = book.coverUrl,
            startPositionSec = startSec.toLong(),
            cacheKey = PrefetchCache.cacheKey(book.id, idx),
            headers = audio.headers,
        )
        controller.setSpeed(player.speed)
        controller.setVolume(1f)
        mediaKeyLoaded = "${book.id}:$idx"
        player = player.copy(playing = true)
        playerLoading = false
        advancing = false
        flushProgress(markPlayed = true)
        loadSubtitles(book, chapter)
        ensureSkipAnalysis()
        schedulePrefetch()
        if (introNotice && startSec > 0) {
            showSkipNotice("已跳过片头 ${fmtTime(startSec)}") {
                seek(0f)
            }
        }
    }

    private fun loadSubtitles(book: Book, chapter: Chapter) {
        subtitleLines.clear()
        val source = sourceByKey(book.sourceKey) ?: currentSource ?: return
        viewModelScope.launch {
            val lines = runCatching { engine.subtitles(source, book, chapter) }
                .getOrDefault(emptyList())
            // 期间切了集，丢弃过期字幕
            if (playerBook?.id == book.id && currentChapter?.index == chapter.index) {
                subtitleLines.clear()
                subtitleLines.addAll(lines)
            }
        }
    }

    /** 胶囊 ×：停止播放并关闭迷你播放器（进度已落盘，历史里可续播） */
    fun closeMiniPlayer() {
        flushProgress()
        playJob?.cancel()
        controller.stop()
        mediaKeyLoaded = null
        player = player.copy(playing = false)
        playerBook = null
        playerChapterTitle = ""
    }


    /**
     * 播放失败自动换源：同书名去其他启用源并发搜，匹配同名书，
     * 定位同集（集号/标题）断点续播；逐个候选试，全部失败才报中文错误。
     * 换源成功有轻提示可撤销（回原源），候选留播放器里可手动选。
     */
    private fun handlePlaybackFailure(errorText: String) {
        val book = playerBook
        if (book == null || switchingSource) {
            if (!switchingSource) playerError = errorText
            return
        }
        val chapter = currentChapter
        val contextKey = normalizeBookTitle(book.title) + "|" +
            (chapter?.title ?: playerChapterTitle) + "|" + player.chapterIndex
        if (switchForKey != contextKey) {
            // 新的一集/新书：重置尝试记录并存原快照供撤销
            switchForKey = contextKey
            switchTriedSources.clear()
            switchTriedSources.add(book.sourceKey)
            switchCandidates.clear()
            switchOriginal = SwitchSnapshot(
                book, playerChapters.toList(), player.chapterIndex,
                player.positionSec.toInt(),
            )
        }
        val others = sources.filter { it.enabled && it.key !in switchTriedSources }
        if (others.isEmpty()) {
            playerError = errorText
            playerLoading = false
            return
        }
        val original = switchOriginal ?: SwitchSnapshot(
            book, playerChapters.toList(), player.chapterIndex,
            player.positionSec.toInt(),
        )
        val failedTitle = chapter?.title ?: playerChapterTitle
        val failedIndex = player.chapterIndex
        val failedCount = playerChapters.size.takeIf { it > 0 } ?: book.chapterCount
        val resumePos = player.positionSec.toInt()
        switchingSource = true
        playerLoading = true
        playerError = "这一集播放失败，正在换源…"
        switchJob?.cancel()
        switchJob = viewModelScope.launch {
            // 并发搜其他源同名书
            val found = kotlinx.coroutines.coroutineScope {
                others.map { source ->
                    async {
                        switchTriedSources.add(source.key)
                        val books = runCatching {
                            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                engine.search(source, book.title, 1)
                            }
                        }.getOrNull().orEmpty()
                        matchSameBook(books, book)?.let {
                            SwitchCandidate(source.key, source.name, it)
                        }
                    }
                }.mapNotNull { it.await() }
            }
            if (switchForKey != contextKey) { switchingSource = false; return@launch }
            switchCandidates.clear()
            switchCandidates.addAll(found)
            var switched = false
            for (candidate in found) {
                val ok = runCatching {
                    val (fullBook, chapters, _) = fetchDetail(candidate.book)
                    val idx = matchChapterIndex(
                        chapters, failedTitle, failedIndex, failedCount,
                    )
                    if (idx < 0) return@runCatching false
                    startChapter(fullBook, chapters, idx, resumePos)
                    true
                }.getOrDefault(false)
                if (ok) {
                    switched = true
                    showSkipNotice("已换到「${candidate.sourceName}」继续播放") {
                        undoSourceSwitch()
                    }
                    break
                }
            }
            switchingSource = false
            playerLoading = false
            if (!switched) {
                // 全部失败：恢复原书原集状态，报中文错误，候选留着可手动选
                playerBook = original.book
                playerChapters.clear(); playerChapters.addAll(original.chapters)
                playerChapterTitle =
                    original.chapters.getOrNull(original.chapterIndex)?.title ?: failedTitle
                player = player.copy(
                    bookId = original.book.id,
                    chapterIndex = original.chapterIndex,
                    positionSec = original.positionSec.toFloat(),
                    playing = false,
                )
                mediaKeyLoaded = null
                playerError = errorText
            }
        }
    }

    /** 撤销换源：回原源原集断点；这次再失败不自动换（尝试记录已含全部源） */
    private fun undoSourceSwitch() {
        val original = switchOriginal ?: return
        sources.forEach { switchTriedSources.add(it.key) }
        playBook(
            original.book, original.chapterIndex, original.positionSec,
            original.chapters.ifEmpty { null },
        )
    }

    /** 手动选候选源换过去（同集定位+断点续播）；失败继续自动试其余候选 */
    fun manualSwitchSource(candidate: SwitchCandidate) {
        if (switchingSource) return
        val book = playerBook ?: return
        val failedTitle = currentChapter?.title ?: playerChapterTitle
        val failedIndex = player.chapterIndex
        val failedCount = playerChapters.size.takeIf { it > 0 } ?: book.chapterCount
        val resumePos = player.positionSec.toInt()
        if (switchOriginal == null) {
            switchOriginal = SwitchSnapshot(
                book, playerChapters.toList(), failedIndex, resumePos,
            )
        }
        switchTriedSources.add(candidate.sourceKey)
        switchingSource = true
        playerLoading = true
        playerError = "正在换到「${candidate.sourceName}」…"
        switchJob?.cancel()
        switchJob = viewModelScope.launch {
            val ok = runCatching {
                val (fullBook, chapters, _) = fetchDetail(candidate.book)
                val idx = matchChapterIndex(chapters, failedTitle, failedIndex, failedCount)
                if (idx < 0) return@runCatching false
                startChapter(fullBook, chapters, idx, resumePos)
                true
            }.getOrDefault(false)
            switchingSource = false
            playerLoading = false
            if (ok) {
                playerError = null
                showSkipNotice("已换到「${candidate.sourceName}」继续播放") {
                    undoSourceSwitch()
                }
            } else {
                handlePlaybackFailure("换到「${candidate.sourceName}」也播不了，换一集或检查网络试试")
            }
        }
    }

    fun togglePlay() {
        val book = playerBook ?: return
        if (playerLoading) return
        if (player.playing) {
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            controller.pause()
            flushProgress()
            return
        }
        val key = "${book.id}:${player.chapterIndex}"
        if (playerError != null) {
            // 手动重试：换源尝试记录清零，这次失败可再自动换一轮
            switchTriedSources.clear()
            switchForKey = null
            // 已报错：不 resume 坏媒体，重新 resolveAudio 取址+prepare 装载
            prefetchManager.invalidateResolved(book.id, player.chapterIndex)
            mediaKeyLoaded = null
            playBook(
                book, player.chapterIndex, player.positionSec.toInt(),
                playerChapters.toList().ifEmpty { null },
            )
        } else if (mediaKeyLoaded == key && controller.currentMediaId == key) {
            // 暂停 5 秒以上再续播：往回退设置秒数接上剧情
            val pausedLong = pausedAtMs > 0 &&
                System.currentTimeMillis() - pausedAtMs >= 5_000
            val pos = if (pausedLong) {
                (player.positionSec - settings.resumeRewindSec).coerceAtLeast(0f)
            } else {
                player.positionSec
            }
            player = player.copy(playing = true, positionSec = pos, volume = 1f)
            controller.setVolume(1f)
            if (pos != controller.positionMs / 1000f) controller.seekTo(pos.toLong())
            controller.resume()
        } else {
            // 媒体未装载（重启恢复/播放出错后）：重新拉直链续播
            playBook(
                book, player.chapterIndex, player.positionSec.toInt(),
                playerChapters.toList().ifEmpty { null },
            )
        }
    }

    private fun effectiveDurationSec(): Float =
        player.durationSec.takeIf { it > 0 }
            ?: currentChapter?.durationSec?.toFloat()?.takeIf { it > 0 }
            ?: 0f

    private fun bookProgress(): Float {
        val total = playerChapters.size.takeIf { it > 0 }
            ?: playerBook?.chapterCount?.takeIf { it > 0 }
            ?: return 0f
        val dur = effectiveDurationSec()
        val fraction = if (dur > 0) (player.positionSec / dur).coerceIn(0f, 1f) else 0f
        return ((player.chapterIndex + fraction) / total).coerceIn(0f, 1f)
    }

    fun seek(sec: Float) {
        val dur = effectiveDurationSec()
        val target = if (dur > 0) sec.coerceIn(0f, dur) else sec.coerceAtLeast(0f)
        player = player.copy(positionSec = target)
        if (mediaKeyLoaded != null) controller.seekTo(target.toLong())
        flushProgress()
    }

    fun jumpChapter(delta: Int) {
        val book = playerBook ?: return
        val next = player.chapterIndex + delta
        if (next !in playerChapters.indices) return
        val chapters = playerChapters.toList()
        launchPlay {
            startChapter(book, chapters, next, effectiveIntroSec())
        }
    }

    fun setSpeed(speed: Float) {
        player = player.copy(speed = speed)
        controller.setSpeed(speed)
    }

    fun setSleep(minutes: Int) {
        player = player.copy(
            sleepMinutes = minutes, sleepRemainSec = minutes * 60, volume = 1f,
        )
        controller.setVolume(1f)
    }

    /** 播完/到片尾：默认顺序连播下一集并跳片头；最后一集播完停止 */
    private fun advanceToNext(fromOutro: Boolean) {
        val book = playerBook ?: return
        if (advancing) return
        advancing = true
        countEpisodeFinished()
        val fromIndex = player.chapterIndex
        val outroSec = effectiveOutroSec()
        val fromDuration = effectiveDurationSec().toInt()
        val chapters = playerChapters.toList()
        if (fromIndex < chapters.lastIndex) {
            launchPlay {
                startChapter(
                    book, chapters, fromIndex + 1, effectiveIntroSec(),
                    introNotice = !fromOutro,
                )
                if (fromOutro && outroSec > 0) {
                    showSkipNotice("已跳过片尾 ${fmtTime(outroSec)}，自动下一集") {
                        suppressOutroKey = "${book.id}:$fromIndex"
                        launchPlay {
                            startChapter(
                                book, chapters, fromIndex,
                                (fromDuration - outroSec).coerceAtLeast(0),
                            )
                        }
                    }
                }
            }
        } else {
            advancing = false
            player = player.copy(playing = false)
            flushProgress()
        }
    }

    private fun countEpisodeFinished() {
        val key = mediaKeyLoaded ?: return
        if (key == lastFinishedKey) return
        lastFinishedKey = key
        updateAccount {
            it.copy(
                finishedEpisodes = it.finishedEpisodes + 1,
                finishedToday = it.finishedToday + 1,
            )
        }
        settleDailyTasks()
    }

    /**
     * 断点落盘：书架里有这本书就更新其进度；历史按「书+天」一行累加
     * 实际收听秒数。播放中每 5 秒、暂停/跳转/切集时调用。
     */
    private fun flushProgress(markPlayed: Boolean = false) {
        val book = playerBook ?: return
        val chapter = currentChapter
        val chapterIndex = player.chapterIndex
        val chapterTitle = chapter?.title ?: playerChapterTitle
        val durationSec = effectiveDurationSec().toInt()
        val positionSec = player.positionSec.toInt()
        val dur = effectiveDurationSec()
        val chapterProgress =
            if (dur > 0) (player.positionSec / dur).coerceIn(0f, 1f) else 0f
        val progress = bookProgress()
        val chapterCount = playerChapters.size.takeIf { it > 0 } ?: book.chapterCount
        val listenedDelta = pendingListenedSec
        pendingListenedSec = 0
        ticksSinceFlush = 0
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            db.shelfDao().get(book.id)?.let { existing ->
                db.shelfDao().upsert(
                    existing.copy(
                        chapterCount = chapterCount,
                        chapterIndex = chapterIndex,
                        chapterTitle = chapterTitle,
                        durationSec = durationSec,
                        positionSec = positionSec,
                        progress = progress,
                        updatedAt = now,
                    ),
                )
            }
            val day = LocalDate.now().toEpochDay()
            val key = "${book.id}|$day"
            val old = db.historyDao().get(key)
            if (old != null || listenedDelta > 0 || markPlayed) {
                db.historyDao().upsert(
                    HistoryEntity(
                        key = key,
                        bookKey = book.id,
                        dayEpoch = day,
                        sourceKey = book.sourceKey,
                        bookUrl = book.bookUrl,
                        urlAsIs = book.urlAsIs,
                        title = book.title,
                        author = book.author,
                        narrator = book.narrator,
                        sourceName = book.sourceName,
                        coverUrl = book.coverUrl,
                        coverColor = book.coverColor,
                        chapterCount = chapterCount,
                        chapterIndex = chapterIndex,
                        chapterTitle = chapterTitle,
                        durationSec = durationSec,
                        positionSec = positionSec,
                        progress = chapterProgress,
                        listenedSec = (old?.listenedSec ?: 0) + listenedDelta,
                        updatedAt = now,
                    ),
                )
            }
        }
    }

    /**
     * 每秒 tick：从 MediaController 同步真实位置/时长/播放态，
     * 定时关闭倒计时与淡出、到片尾自动下一集、收听秒数累加落盘。
     */
    private suspend fun tickLoop() {
        while (true) {
            delay(1000)
            if (playerBook == null) continue
            val key = mediaKeyLoaded
            if (key != null && !playerLoading && controller.currentMediaId == key) {
                var p = player
                val durMs = controller.durationMs
                if (durMs > 0) p = p.copy(durationSec = durMs / 1000f)
                val posSec = controller.positionMs / 1000f
                if (controller.playbackState == Player.STATE_READY ||
                    controller.playbackState == Player.STATE_ENDED || posSec > 0
                ) {
                    p = p.copy(positionSec = posSec)
                }
                p = p.copy(
                    playing = controller.playWhenReady &&
                        controller.playbackState != Player.STATE_ENDED,
                )
                player = p
            }
            if (!player.playing) continue
            pendingListenedSec++
            ticksSinceFlush++

            // 定时关闭：最后 30 秒淡出（设置开关），到点暂停
            if (player.sleepRemainSec > 0) {
                val remain = player.sleepRemainSec - 1
                if (remain <= 0) {
                    player = player.copy(
                        sleepRemainSec = 0, sleepMinutes = 0,
                        playing = false, volume = 1f,
                    )
                    pausedAtMs = System.currentTimeMillis()
                    controller.pause()
                    controller.setVolume(1f)
                    flushProgress()
                    continue
                }
                val vol = if (settings.sleepFadeOut && remain in 1..30) {
                    remain / 30f
                } else {
                    1f
                }
                player = player.copy(sleepRemainSec = remain, volume = vol)
                controller.setVolume(vol)
            }

            // 到片尾起点自动下一集（撤销过本集片尾则不再跳）
            val outroSec = effectiveOutroSec()
            val dur = effectiveDurationSec()
            val currentKey = "${player.bookId}:${player.chapterIndex}"
            if (outroSec > 0 && dur > outroSec &&
                player.positionSec >= dur - outroSec &&
                suppressOutroKey != currentKey && !advancing
            ) {
                flushProgress()
                advanceToNext(fromOutro = true)
                continue
            }

            if (ticksSinceFlush >= 5) {
                flushProgress()
                settleDailyTasks()
            }
        }
    }

    // ---- 自动识别跳片头/片尾 ----
    enum class SkipStatus { Unknown, Analyzing, Ready, Failed }

    var skipStatus by mutableStateOf(SkipStatus.Unknown)
        private set
    var skipDetection by mutableStateOf<SkipDetection?>(null)
        private set
    private var skipBookId: String? = null
    /** 跳过后的轻提示（可撤销），null 不显示 */
    var skipNotice by mutableStateOf<String?>(null)
        private set
    private var skipNoticeUndo: (() -> Unit)? = null
    private val skipAnalyzer = SkipAnalyzer(MediaCodecPcmExtractor())

    /** 生效的跳片头秒数：自动开且识别可信时用识别值，否则手动秒数 */
    fun effectiveIntroSec(): Int {
        val d = skipDetection
        return if (settings.autoSkipIntro && d != null &&
            skipBookId == playerBook?.id &&
            d.confidence >= CommonSegmentFinder.MIN_CONFIDENCE && d.introSec != null
        ) d.introSec else settings.skipIntroSec
    }

    fun effectiveOutroSec(): Int {
        val d = skipDetection
        return if (settings.autoSkipOutro && d != null &&
            skipBookId == playerBook?.id &&
            d.confidence >= CommonSegmentFinder.MIN_CONFIDENCE && d.outroSec != null
        ) d.outroSec else settings.skipOutroSec
    }

    fun setAutoSkipIntro(on: Boolean) {
        updateSettings { it.copy(autoSkipIntro = on) }
        if (on) ensureSkipAnalysis()
    }

    fun setAutoSkipOutro(on: Boolean) {
        updateSettings { it.copy(autoSkipOutro = on) }
        if (on) ensureSkipAnalysis()
    }

    /** 手动选秒数即切手动（关自动），一键改回手动 */
    fun setManualSkipIntro(sec: Int) {
        updateSettings { it.copy(skipIntroSec = sec, autoSkipIntro = false) }
    }

    fun setManualSkipOutro(sec: Int) {
        updateSettings { it.copy(skipOutroSec = sec, autoSkipOutro = false) }
    }

    /**
     * 后台分析当前书相邻 3 集（当前集起），不卡播放；失败只标 Failed 回退手动。
     * 先查 Room skip_cache，命中可信结果直接用；分析成功写回缓存。
     */
    fun ensureSkipAnalysis() {
        val book = playerBook ?: return
        if (skipStatus == SkipStatus.Analyzing) return
        if (skipBookId == book.id && skipDetection?.usable == true) return
        if (!settings.autoSkipIntro && !settings.autoSkipOutro) return
        val start = player.chapterIndex
        val lastIndex = playerChapters.lastIndex
        viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) {
                runCatching { db.skipCacheDao().get(book.id) }.getOrNull()
            }
            if (playerBook?.id != book.id) return@launch
            if (cached != null &&
                cached.confidence >= CommonSegmentFinder.MIN_CONFIDENCE &&
                (cached.introSec != null || cached.outroSec != null)
            ) {
                skipDetection = SkipDetection(
                    introSec = cached.introSec,
                    outroSec = cached.outroSec,
                    confidence = cached.confidence,
                    episodesUsed = cached.episodesUsed,
                    sourceChapterIndex = cached.sourceChapterIndex,
                )
                skipStatus = SkipStatus.Ready
                return@launch
            }
            skipStatus = SkipStatus.Analyzing
            val chapters = (start..minOf(start + 2, lastIndex))
                .mapNotNull { idx ->
                    runCatching { chapterAudioProvider(book.id, idx) }.getOrNull()
                }
            val result = if (chapters.size >= 2) {
                runCatching { skipAnalyzer.analyze(chapters) }.getOrNull()
            } else {
                null
            }
            if (playerBook?.id != book.id) return@launch
            if (result?.usable == true) {
                skipDetection = result
                skipStatus = SkipStatus.Ready
                withContext(Dispatchers.IO) {
                    runCatching {
                        db.skipCacheDao().upsert(
                            SkipCacheEntity(
                                bookKey = book.id,
                                introSec = result.introSec,
                                outroSec = result.outroSec,
                                confidence = result.confidence,
                                episodesUsed = result.episodesUsed,
                                sourceChapterIndex = result.sourceChapterIndex,
                                analyzedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            } else {
                skipStatus = SkipStatus.Failed
            }
        }
    }

    private fun showSkipNotice(text: String, undo: () -> Unit) {
        skipNotice = text
        skipNoticeUndo = undo
    }

    fun undoSkip() {
        skipNoticeUndo?.invoke()
        skipNotice = null
        skipNoticeUndo = null
    }

    fun dismissSkipNotice() {
        skipNotice = null
        skipNoticeUndo = null
    }

    // ---- 预缓冲后面几集 + 手动下载（同一 DownloadManager/缓存）----
    private val prefetchManager = PrefetchManager(app)
    /** key=bookId:chapterIndex，章节列表已缓冲/缓冲中标识按此显示 */
    val prefetchStates = mutableStateMapOf<String, PrefetchState>()
    /** 手动下载状态 key=bookId:chapterIndex */
    val downloadedStates = mutableStateMapOf<String, PrefetchState>()
    private val manualDownloadKeys = mutableSetOf<String>()

    init {
        prefetchManager.onStateChanged = { key, state ->
            if (state == null) {
                prefetchStates.remove(key)
                downloadedStates.remove(key)
            } else {
                prefetchStates[key] = state
                if (key in manualDownloadKeys) downloadedStates[key] = state
            }
        }
        // 恢复上次进程的下载任务状态（已完成/续下中）
        viewModelScope.launch {
            val states = withContext(Dispatchers.IO) {
                prefetchManager.currentDownloadStates()
            }
            states.forEach { (key, state) ->
                prefetchStates[key] = state
                downloadedStates[key] = state
                manualDownloadKeys.add(key)
            }
        }
    }

    fun prefetchState(bookId: String, chapterIndex: Int): PrefetchState? =
        prefetchStates["$bookId:$chapterIndex"]

    /**
     * 按当前播放位置调度预取：播放/跳集/自动进新集/改设置时调用，
     * 换书跳集自动取消无关预取（手动下载不受影响）。
     */
    fun schedulePrefetch() {
        val book = playerBook ?: return
        prefetchManager.schedule(
            bookId = book.id,
            fromChapter = player.chapterIndex,
            count = settings.prefetchCount,
            lastChapterIndex = playerChapters.lastIndex,
            wifiOnly = settings.prefetchWifiOnly,
            provider = chapterAudioProvider,
        )
    }

    fun setPrefetchCount(count: Int) {
        updateSettings { it.copy(prefetchCount = count) }
        schedulePrefetch()
    }

    fun setPrefetchWifiOnly(wifiOnly: Boolean) {
        updateSettings { it.copy(prefetchWifiOnly = wifiOnly) }
        schedulePrefetch()
    }

    fun isDownloaded(bookId: String, chapterIndex: Int): Boolean =
        downloadedStates["$bookId:$chapterIndex"]?.status == PrefetchStatus.Cached

    fun downloadState(bookId: String, chapterIndex: Int): PrefetchState? =
        downloadedStates["$bookId:$chapterIndex"]

    /** 下载被拦/失败提示（如仅 Wi-Fi 下载开着且当前是流量） */
    var downloadMessage by mutableStateOf<String?>(null)
        private set

    private fun isWifi(): Boolean {
        val cm = getApplication<Application>()
            .getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * 下载/删除一集：真走 PrefetchManager 的 DownloadManager 进同一缓存，
     * 状态真显示（下载中百分比/已下载）；仅 Wi-Fi 下载拦截保留。
     */
    fun toggleDownload(book: Book, chapter: Chapter) {
        bookCache[book.id] = book
        val key = PrefetchCache.cacheKey(book.id, chapter.index)
        val state = downloadedStates[key]
        if (state?.status == PrefetchStatus.Cached ||
            state?.status == PrefetchStatus.Downloading
        ) {
            manualDownloadKeys.remove(key)
            downloadedStates.remove(key)
            prefetchStates.remove(key)
            prefetchManager.removeDownload(book.id, chapter.index)
            downloadMessage = null
            return
        }
        // 仅 Wi-Fi 下载（设置开关）真拦截：流量下不下载并提示
        if (settings.wifiOnlyDownload && !isWifi()) {
            downloadMessage = "已开仅 Wi-Fi 下载，连上 Wi-Fi 再下"
            return
        }
        downloadMessage = null
        // 已预缓冲完：直接标已下载，不重复下
        if (prefetchStates[key]?.status == PrefetchStatus.Cached) {
            manualDownloadKeys.add(key)
            downloadedStates[key] = PrefetchState(PrefetchStatus.Cached, 100f)
            return
        }
        manualDownloadKeys.add(key)
        downloadedStates[key] = PrefetchState(PrefetchStatus.Downloading, 0f)
        viewModelScope.launch {
            val audio = runCatching {
                resolveChapterAudio(book.id, chapter.index)
            }.getOrNull()
            if (audio == null) {
                downloadedStates[key] = PrefetchState(PrefetchStatus.Failed)
                downloadMessage = "下载失败：拿不到播放地址，源可能已失效"
                return@launch
            }
            prefetchManager.downloadChapter(book.id, chapter.index, audio)
        }
    }

    // ---- 拔耳机暂停 / 连蓝牙自动播放 ----
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            if (!settings.pauseOnHeadsetUnplug || !player.playing) return
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            controller.pause()
            flushProgress()
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (!settings.autoPlayOnBluetooth || player.playing) return
            val bluetooth = addedDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
            if (bluetooth && playerBook != null) togglePlay()
        }
    }

    private val audioManager: AudioManager? =
        app.getSystemService(AudioManager::class.java)

    init {
        ContextCompat.registerReceiver(
            app,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        audioManager?.registerAudioDeviceCallback(
            audioDeviceCallback,
            Handler(Looper.getMainLooper()),
        )
    }

    override fun onCleared() {
        PlaybackService.chapterJumpHandler = null
        flushProgress()
        runCatching { getApplication<Application>().unregisterReceiver(noisyReceiver) }
        audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback)
        controller.release()
        super.onCleared()
    }
}


/** 聚合搜索按源分组：单源失败只在组内显示，不拖垮整页 */
data class AggSearchGroup(
    val sourceKey: String,
    val sourceName: String,
    val books: List<Book>,
    val error: String?,
    val loading: Boolean = false,
)

/**
 * 关键词同时匹配书名和作者：书名/作者命中排最前、演播者命中次之，
 * 其余保持源返回顺序（稳定排序）。不丢弃任何结果——源接口只搜书名时
 * 如实返回它的结果，本地只做排序不假装。
 */
fun rankByKeyword(books: List<Book>, keyword: String): List<Book> {
    val kw = keyword.trim()
    if (kw.isEmpty()) return books
    fun score(b: Book): Int = when {
        b.title.contains(kw, ignoreCase = true) -> 3
        b.author.contains(kw, ignoreCase = true) -> 3
        b.narrator.contains(kw, ignoreCase = true) -> 2
        else -> 0
    }
    return books.withIndex()
        .sortedWith(compareByDescending<IndexedValue<Book>> { score(it.value) }
            .thenBy { it.index })
        .map { it.value }
}

/** 自动换源候选：某源搜到的同名书 */
data class SwitchCandidate(
    val sourceKey: String,
    val sourceName: String,
    val book: Book,
)

private data class SwitchSnapshot(
    val book: Book,
    val chapters: List<Chapter>,
    val chapterIndex: Int,
    val positionSec: Int,
)
