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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import kotlinx.coroutines.asCoroutineDispatcher
import androidx.media3.common.Player
import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.data.AppDatabase
import io.github.aaa0820.audiobook.data.Backup
import io.github.aaa0820.audiobook.data.BackupData
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.HistoryEntity
import io.github.aaa0820.audiobook.data.HomeCacheCodec
import io.github.aaa0820.audiobook.data.DetailCacheData
import io.github.aaa0820.audiobook.data.DetailDiskCache
import io.github.aaa0820.audiobook.data.CoverBorrowRules
import io.github.aaa0820.audiobook.data.CoverEnhanceDiskCache
import io.github.aaa0820.audiobook.data.CoverEnhanceEntry
import io.github.aaa0820.audiobook.data.CoverEnhanceKind
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.HomeCacheData
import io.github.aaa0820.audiobook.data.PlaybackSettings
import io.github.aaa0820.audiobook.data.PaidCallCounter
import io.github.aaa0820.audiobook.data.PointsCallCodec
import io.github.aaa0820.audiobook.data.PointsSaver
import io.github.aaa0820.audiobook.data.FollowCodec
import io.github.aaa0820.audiobook.data.FollowState
import io.github.aaa0820.audiobook.data.AdvanceLogic
import io.github.aaa0820.audiobook.data.PlaybackGuard
import io.github.aaa0820.audiobook.data.MusicFreeSubscription
import io.github.aaa0820.audiobook.data.SettingsStore
import io.github.aaa0820.audiobook.data.XimalayaAccount
import io.github.aaa0820.audiobook.data.XimalayaAccountStore
import io.github.aaa0820.audiobook.data.XimalayaApi
import io.github.aaa0820.audiobook.data.XimalayaAlbum
import io.github.aaa0820.audiobook.data.XimalayaAuthor
import io.github.aaa0820.audiobook.data.XimalayaCategory
import io.github.aaa0820.audiobook.data.XimalayaFavorite
import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.XimalayaUpdateEpisode
import io.github.aaa0820.audiobook.data.mergeXimalayaSubscriptions
import io.github.aaa0820.audiobook.data.normalizeEpochMs
import io.github.aaa0820.audiobook.data.startOfDayMs
import io.github.aaa0820.audiobook.data.XIMALAYA_HOME_CATEGORIES
import io.github.aaa0820.audiobook.data.ximalayaAlbumIdFromUrl
import io.github.aaa0820.audiobook.data.ximalayaUidFromCookie
import io.github.aaa0820.audiobook.data.COOKIE_SCOPE_XIMALAYA
import io.github.aaa0820.audiobook.data.SourceData
import io.github.aaa0820.audiobook.data.ShelfEntity
import io.github.aaa0820.audiobook.data.SkipCacheEntity
import io.github.aaa0820.audiobook.data.SourceEntity
import io.github.aaa0820.audiobook.data.SourceOrder
import io.github.aaa0820.audiobook.data.UpdateCheck
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.data.matchChapterIndex
import io.github.aaa0820.audiobook.data.keepOriginalDisplay
import io.github.aaa0820.audiobook.data.matchSameBook
import io.github.aaa0820.audiobook.data.normalizeBookTitle
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.data.toShelfEntity
import io.github.aaa0820.audiobook.player.AdvanceLocks
import io.github.aaa0820.audiobook.player.ChapterAudio
import io.github.aaa0820.audiobook.player.ChapterLite
import io.github.aaa0820.audiobook.player.PlaybackQueueBridge
import io.github.aaa0820.audiobook.player.QueueSnapshot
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
import io.github.aaa0820.audiobook.player.INTRO_GUARD_MAX_RESUMES
import io.github.aaa0820.audiobook.player.INTRO_GUARD_WINDOW_MS
import io.github.aaa0820.audiobook.player.adjustedSkipSec
import io.github.aaa0820.audiobook.player.introGuardDone
import io.github.aaa0820.audiobook.player.introGuardShouldResume
import io.github.aaa0820.audiobook.player.outroTriggerReady
import io.github.aaa0820.audiobook.player.safeIntroStartSec
import io.github.aaa0820.audiobook.source.DiscoverCategory
import io.github.aaa0820.audiobook.source.InstalledSource
import io.github.aaa0820.audiobook.source.JsPriority
import io.github.aaa0820.audiobook.source.MusicFreeEngine
import io.github.aaa0820.audiobook.source.guardedDns
import io.github.aaa0820.audiobook.source.PluginFileKind
import io.github.aaa0820.audiobook.source.RumiExtensions
import io.github.aaa0820.audiobook.source.SubscriptionPlugin
import io.github.aaa0820.audiobook.source.decodeUserVariables
import io.github.aaa0820.audiobook.source.encodeUserVariables
import io.github.aaa0820.audiobook.source.isDefaultDisabledPlugin
import io.github.aaa0820.audiobook.source.normalizePluginName
import io.github.aaa0820.audiobook.source.preservedUserVariableValues
import io.github.aaa0820.audiobook.source.parseSubscriptionJson
import io.github.aaa0820.audiobook.source.safeMusicFreeFileName
import io.github.aaa0820.audiobook.source.sniffPluginFile
import io.github.aaa0820.audiobook.source.subscriptionIdOf
import io.github.aaa0820.audiobook.source.yqpCapabilities
import io.github.aaa0820.audiobook.source.QuickJsSourceEngine
import io.github.aaa0820.audiobook.source.SourceEngine
import io.github.aaa0820.audiobook.source.YqpManifest
import io.github.aaa0820.audiobook.source.YqpModule
import io.github.aaa0820.audiobook.source.YqpParser
import io.github.aaa0820.audiobook.source.assignSourcesThenRecover
import io.github.aaa0820.audiobook.source.restoreEachSafely
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime

/** 底栏四入口 Home/Subscribe/Shelf/Profile（订阅页 2026-12-28 用户「单独加个订源」单独成页）；
 *  Sources 是「我的」子页，全屏带返回 */
enum class Screen { Home, Subscribe, Shelf, Profile, Search, Detail, Player, Sources, SourceLogin, DiagLog, XimalayaLogin, XimalayaList, XimalayaAuthor }

/**
 * 返回栈条目快照：详情/作者/播放页的状态原本是 VM 全局单例
 * （detailBook/ximalayaAuthor/playerBook），栈里只存页面时
 * 「详情A -> 作者 -> 详情B」返回作者再返回详情，detailBook 已是 B，
 * 串书。条目离开页面时把该页状态整份存下，返回时恢复；
 * 列表页状态本就在 VM（homeBooks/searchResults 等）不需快照。
 */
internal data class DetailPageSnapshot(
    val book: Book?,
    val chapters: List<Chapter>,
    val descOrder: Boolean,
    val loading: Boolean,
    val partialLoading: Boolean,
    val error: String?,
    val switchCandidates: List<DetailSwitchCandidate>,
    val switchError: String?,
    val switchNote: String?,
    val switchMessage: String?,
    val switchBookId: String?,
)

internal data class AuthorPageSnapshot(
    val author: XimalayaAuthor?,
    val loading: Boolean,
    val error: String?,
    /** 进作者页的那本书：快照是加载中态时返回靠它重拉，不留转圈死页 */
    val book: Book?,
)

internal data class BackStackEntry(
    val screen: Screen,
    val detail: DetailPageSnapshot? = null,
    val author: AuthorPageSnapshot? = null,
    /** 播放页条目只记当时在播的书引用；恢复时不覆盖正在播的书（见 restoreEntry） */
    val playerBook: Book? = null,
)

/**
 * 换源身份合并（纯函数可单测）：同一本书在书架/历史里可能同时有
 * 多种 key 的行——原书 id、coverKey（统一身份）、新源 id（曾在新源
 * 单独加过书架/听过）。换源时全部迁到 coverKey 一行，防身份分叉
 * 出两本「同名书」、进度各记一半。合并保留最新行（updatedAt 最大）
 * 的展示字段，源字段换新源，断点对位 matchedIndex/positionSec。
 */
internal fun mergedShelfRowForSwitch(
    rows: List<ShelfEntity>,
    identityKeys: Set<String>,
    switched: Book,
    chapterCount: Int,
    matchedIndex: Int,
    chapterTitle: String,
    durationSec: Int,
    positionSec: Int,
    nowMs: Long,
): ShelfEntity? {
    val matched = rows.filter { it.key in identityKeys }
    val base = matched.maxByOrNull { it.updatedAt } ?: return null
    val fraction = if (durationSec > 0) {
        (positionSec.toFloat() / durationSec).coerceIn(0f, 1f)
    } else {
        0f
    }
    return base.copy(
        key = switched.coverKey,
        sourceKey = switched.sourceKey,
        bookUrl = switched.bookUrl,
        urlAsIs = switched.urlAsIs,
        sourceName = switched.sourceName,
        chapterCount = chapterCount,
        chapterIndex = matchedIndex,
        chapterTitle = chapterTitle,
        durationSec = durationSec,
        positionSec = positionSec,
        progress = if (chapterCount > 0) {
            ((matchedIndex + fraction) / chapterCount).coerceIn(0f, 1f)
        } else {
            base.progress
        },
        updatedAt = nowMs,
    )
}

/**
 * 历史按「书+天」一行：全部天数、全部身份 key 的行逐天合并到
 * coverKey。同日多身份行的 listenedSec 相加（当天真实收听总量，
 * 统计不丢）；最新一行断点对位新源集号/秒数并刷新 updatedAt，
 * 旧天行保留当时的集号/秒数只换源身份字段（不改写历史记录）。
 */
internal fun mergedHistoryRowsForSwitch(
    rows: List<HistoryEntity>,
    identityKeys: Set<String>,
    switched: Book,
    chapterCount: Int,
    matchedIndex: Int,
    chapterTitle: String,
    durationSec: Int,
    positionSec: Int,
    nowMs: Long,
): List<HistoryEntity> {
    val matched = rows.filter { it.bookKey in identityKeys }
    if (matched.isEmpty()) return emptyList()
    val latestDay = matched.maxByOrNull { it.updatedAt }?.dayEpoch
    return matched.groupBy { it.dayEpoch }.map { (day, dayRows) ->
        val base = dayRows.maxByOrNull { it.updatedAt } ?: dayRows.first()
        val isLatest = day == latestDay
        base.copy(
            key = "${switched.coverKey}|$day",
            bookKey = switched.coverKey,
            sourceKey = switched.sourceKey,
            bookUrl = switched.bookUrl,
            urlAsIs = switched.urlAsIs,
            sourceName = switched.sourceName,
            chapterCount = chapterCount,
            chapterIndex = if (isLatest) matchedIndex else base.chapterIndex,
            chapterTitle = if (isLatest) chapterTitle else base.chapterTitle,
            durationSec = if (isLatest) durationSec else base.durationSec,
            positionSec = if (isLatest) positionSec else base.positionSec,
            progress = if (isLatest && durationSec > 0) {
                (positionSec.toFloat() / durationSec).coerceIn(0f, 1f)
            } else {
                base.progress
            },
            listenedSec = dayRows.sumOf { it.listenedSec },
            updatedAt = if (isLatest) nowMs else base.updatedAt,
        )
    }.sortedBy { it.dayEpoch }
}

/**
 * 历史同书身份组键：换源/认领等路径可能留下同书多身份行
 * （原书 coverKey 一行、新源 id 一行，2026-12-30 真机历史两条
 * 同书同集、点 × 无反应）。书名清洗后+演播归一作组键，
 * 同名不同演播不误并。
 */
internal fun historyIdentityGroupKey(row: HistoryEntity): String {
    val narrator = row.narrator.trim()
        .removePrefix("有声的").removeSuffix("演播").trim()
    return cleanBookTitle(row.title).lowercase() + "|" + narrator.lowercase()
}

/**
 * 历史重复身份合并计划（纯函数可单测）：同组多 bookKey 时逐天
 * 合并到统一身份一行——优先正在播书的 coverKey，其次已是
 * coverKey 身份的行（bookKey != sourceKey|bookUrl），最后最新行。
 * 返回 (合并后行, 待删旧 bookKey 集)；无重复返回空计划。
 * listenedSec 同日相加，断点取最新行。
 */
internal fun planDuplicateHistoryMerge(
    rows: List<HistoryEntity>,
    preferredBookKey: String? = null,
): Pair<List<HistoryEntity>, Set<String>> {
    val merged = mutableListOf<HistoryEntity>()
    val deleteKeys = mutableSetOf<String>()
    rows.groupBy { historyIdentityGroupKey(it) }.values.forEach { group ->
        val bookKeys = group.map { it.bookKey }.distinct()
        if (bookKeys.size < 2) return@forEach
        val canonical = when {
            preferredBookKey != null && preferredBookKey in bookKeys ->
                preferredBookKey
            else -> group.filter { it.bookKey != "${it.sourceKey}|${it.bookUrl}" }
                .maxByOrNull { it.updatedAt }?.bookKey
                ?: group.maxByOrNull { it.updatedAt }?.bookKey
                ?: return@forEach
        }
        deleteKeys += bookKeys.filter { it != canonical }
        group.groupBy { it.dayEpoch }.forEach { (day, dayRows) ->
            val base = dayRows.maxByOrNull { it.updatedAt } ?: dayRows.first()
            merged += base.copy(
                key = "$canonical|$day",
                bookKey = canonical,
                listenedSec = dayRows.sumOf { it.listenedSec },
            )
        }
    }
    return merged to deleteKeys
}

/** 历史展示去重：同组只显最新一行（DB 合并完成前也不出两条） */
internal fun dedupeHistoryForDisplay(
    rows: List<HistoryEntity>,
): List<HistoryEntity> = rows.groupBy { historyIdentityGroupKey(it) }
    .values.map { group -> group.maxByOrNull { it.updatedAt } ?: group.first() }
    .sortedByDescending { it.updatedAt }

/** 缓冲转圈延迟：已缓冲集 prepare 通常在此内 READY，不闪转圈；真等才显示 */
const val BUFFERING_SPINNER_DELAY_MS = 450L

/** 跳片头分析延迟：分析要取相邻集地址+下音频，最抢队列与带宽 */
const val SKIP_ANALYSIS_DELAY_MS = 6_000L

/** 落盘目录过期后台刷新延迟：先让用户看目录/点播，刷新低优先级垫底 */
const val DETAIL_REFRESH_DELAY_MS = 3_000L

/**
 * 封面增强延迟：借封面/超分纯装饰，排在起播、预取（3s）、
 * 跳片头分析（6s）之后。原先 LaunchedEffect 进播放页立即借搜，搜索虽是
 * JsPriority.Low，但已在单线程 JS 队列里执行的那一个打不断，点集取址
 * （High）只能排在它后面干等；缓存命中不延迟、立即应用。
 */
const val COVER_ENHANCE_DELAY_MS = 10_000L

/** 借封面单源搜索超时：装饰性后台任务，慢源直接跳过，不久占 JS 队列 */
const val COVER_BORROW_SEARCH_TIMEOUT_MS = 10_000L

/** 首页分类缓存新鲜期：看过的分类 10 分钟内切回零请求 */
const val HOME_CATEGORY_CACHE_MS = 10 * 60 * 1000L

/** 首页首批揭示行数（3 列×6 行=18 本）：滚动到哪揭示到哪，没看的不提前渲染/拉页 */
const val HOME_REVEAL_ROWS = 6

/**
 * 解析媒体 key「bookId:chapterIndex[@quality]」（bookId 自身可含冒号，
 * 取最后一个冒号）。UI 重建后靠它认领服务里还在播的媒体，
 * 解析不出返回 null 不乱认。
 */
internal fun parseMediaKey(mediaId: String?): Pair<String, Int>? {
    if (mediaId.isNullOrEmpty()) return null
    val base = mediaId.substringBefore('@')
    val sep = base.lastIndexOf(':')
    if (sep <= 0) return null
    val index = base.substring(sep + 1).toIntOrNull() ?: return null
    if (index < 0) return null
    return base.substring(0, sep) to index
}

/**
 * 续播落点只认播放器真实位置：UI 的 positionSec 在界面被清/冻结期间
 * 不再 tick 同步，服务兜底连播几集后它还停在旧集旧秒数。原先拿 UI
 * 位置与播放器比偏差、偏差 >2 秒就 seek 回 UI 位置——389 集播到
 * 480 秒点播放被拉回 50 秒（2026-12-29「听完又返回去了」日志）。
 * 暂停久了只在真实位置上回退设置秒数接剧情，绝不回旧断点。
 */
internal fun resumePositionSec(
    controllerPosSec: Float,
    pausedLong: Boolean,
    rewindSec: Int,
): Float = if (pausedLong && rewindSec > 0) {
    (controllerPosSec - rewindSec).coerceAtLeast(0f)
} else {
    controllerPosSec.coerceAtLeast(0f)
}

val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
val SLEEP_OPTIONS = listOf(0, 10, 20, 30, 45, 60, 90)

/**
 * 全局状态（第二阶段接真源）：源导入落盘 filesDir/sources/ + Room，
 * 首页/搜索/详情走当前源 discover/search/details，播放走 resolveAudio
 * 直链+请求头经 MediaController 真播，书架/历史/断点落 Room。
 * 无源时各页空状态引导导入，不再有 mock 数据。
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val screenState = mutableStateOf(Screen.Home)
    private val backStack = ArrayDeque<BackStackEntry>()
    private var suppressBackPush = false

    /**
     * 真导航栈：详情↔播放互跳不再死循环，返回逐级退回。
     * 切页前先把旧页状态快照进栈条目（详情书/目录/换源弹层、
     * 作者页、播放书引用），返回时按条目恢复，不串书。
     * 注意调用方若在切页前已覆盖旧页状态（如 openDetail 先写
     * detailBook 再切页），同页换书走 openDetail/openXimalayaAuthor
     * 里的显式压栈，setter 只负责跨页时快照未被覆盖的旧页。
     */
    var screen: Screen
        get() = screenState.value
        set(value) {
            val old = screenState.value
            if (old == value) return
            if (!suppressBackPush && old != Screen.Home) {
                pushBackEntry(captureEntry(old))
            }
            screenState.value = value
        }

    /** 离开某页时抓它的状态快照（只抓全局单例状态的页，其余页状态本就在 VM） */
    private fun captureEntry(page: Screen): BackStackEntry = when (page) {
        Screen.Detail -> BackStackEntry(
            page,
            detail = DetailPageSnapshot(
                book = detailBook,
                chapters = detailChapters,
                descOrder = detailDescOrder,
                loading = detailLoading,
                partialLoading = detailPartialLoading,
                error = detailError,
                switchCandidates = detailSwitchCandidates,
                switchError = detailSwitchError,
                switchNote = detailSwitchNote,
                switchMessage = detailSwitchMessage,
                switchBookId = detailSwitchBookId,
            ),
        )
        Screen.XimalayaAuthor -> BackStackEntry(
            page,
            author = AuthorPageSnapshot(
                author = ximalayaAuthor,
                loading = ximalayaAuthorLoading,
                error = ximalayaAuthorError,
                book = ximalayaAuthorBook,
            ),
        )
        Screen.Player -> BackStackEntry(page, playerBook = playerBook)
        else -> BackStackEntry(page)
    }

    /** 两条目是否同一页同一身份（详情同书/作者同 uid/播放同书/普通页同页） */
    private fun samePageIdentity(a: BackStackEntry, b: BackStackEntry): Boolean {
        if (a.screen != b.screen) return false
        return when (a.screen) {
            Screen.Detail -> a.detail?.book?.id == b.detail?.book?.id
            Screen.XimalayaAuthor ->
                a.author?.author?.uid == b.author?.author?.uid &&
                    a.author?.book?.id == b.author?.book?.id
            Screen.Player -> a.playerBook?.id == b.playerBook?.id
            else -> true
        }
    }

    private fun pushBackEntry(entry: BackStackEntry) {
        val top = backStack.lastOrNull()
        if (top != null && samePageIdentity(top, entry)) return
        backStack.addLast(entry)
        while (backStack.size > 12) backStack.removeFirst()
    }

    /** 返回某条目时恢复它离开时的状态（同书的活状态更新，不回滚） */
    private fun restoreEntry(entry: BackStackEntry) {
        when (entry.screen) {
            Screen.Detail -> entry.detail?.let { restoreDetailSnapshot(it) }
            Screen.XimalayaAuthor -> entry.author?.let { restoreAuthorSnapshot(it) }
            Screen.Player -> {
                // 播放是全局单例且服务可能已连播到别的书：条目里的
                // 旧书只在当前无播放书时补位，绝不把正在播的书换回去串播
                if (playerBook == null) playerBook = entry.playerBook
            }
            else -> Unit
        }
    }

    private fun restoreDetailSnapshot(snapshot: DetailPageSnapshot) {
        // 还停在同一本书的详情状态上（详情->播放->折叠回详情）：
        // 活状态比快照新（目录可能已补全/换源），不回滚、不打断在跑的加载
        if (snapshot.book != null && snapshot.book.id == detailBook?.id) return
        // 另一本书的在跑任务迟到结果靠 detailBook.id 守卫丢弃，
        // 但其收尾会写 detailLoading/detailSwitchingKey 串页，先取消
        detailJob?.cancel()
        detailRefreshJob?.cancel()
        detailSwitchJob?.cancel()
        detailBook = snapshot.book
        detailChapters = snapshot.chapters
        detailDescOrder = snapshot.descOrder
        detailError = snapshot.error
        detailSwitchCandidates = snapshot.switchCandidates
        detailSwitchError = snapshot.switchError
        detailSwitchNote = snapshot.switchNote
        detailSwitchMessage = snapshot.switchMessage
        detailSwitchBookId = snapshot.switchBookId
        // 换源搜索/切换任务已取消，忙碌态不恢复，免得弹层永远转圈
        detailSwitchLoading = false
        detailSwitchingKey = null
        detailCompletion = null
        val book = snapshot.book
        if (book != null && snapshot.chapters.isEmpty() && snapshot.error == null &&
            (snapshot.loading || snapshot.partialLoading)
        ) {
            // 离开时目录还没拉到且任务已被新详情取消：重拉，不留转圈死页
            loadDetail(book)
        } else {
            // 有目录（含部分目录）直接显；补全任务已取消不再标加载中，
            // 点到未补全的集走 fetchDetail 补目录
            detailLoading = false
            detailPartialLoading = false
        }
    }

    private fun restoreAuthorSnapshot(snapshot: AuthorPageSnapshot) {
        if (snapshot.author != null && snapshot.author.uid == ximalayaAuthor?.uid) return
        // 作废在跑的作者请求，迟到结果不覆盖恢复的作者
        ximalayaAuthorSeq++
        ximalayaAuthor = snapshot.author
        ximalayaAuthorError = snapshot.error
        ximalayaAuthorBook = snapshot.book
        if (snapshot.author == null && snapshot.error == null && snapshot.book != null) {
            // 离开时还在加载且请求已被新作者页作废：按原书重拉
            loadXimalayaAuthor(snapshot.book)
        } else {
            ximalayaAuthorLoading = false
        }
    }
    /** 当前底栏入口，搜索/详情/播放器等子页不改变它，选中态不跳 */
    var tab by mutableStateOf(Screen.Home)
    /** 详情/播放器来处，返回时回原页面（见 BackLogic） */
    private var detailOrigin: Screen? = null
    private var playerOrigin: Screen? = null
    /** 列表滚动状态放 VM，详情返回列表时保留滚动位置 */
    val homeListState = LazyListState()
    val shelfListState = LazyListState()
    /** 书架页分区：0=书架藏书 1=播放历史（用户 2026-12-24：历史转回书架分开） */
    var shelfTab by mutableStateOf(0)
    val searchListState = LazyListState()
    val profileListState = LazyListState()
    /** 订阅页两分区滚动位置，进详情返回不回位（与首页同口径） */
    val subscribeUpdatesListState = LazyListState()
    val subscribeListState = LazyListState()
    /** 首页两排分类胶囊+订阅更新横滑位置，进详情返回不回位 */
    val homeCatRow1Scroll = ScrollState(0)
    val homeCatRow2Scroll = ScrollState(0)
    val xmCatRow1Scroll = ScrollState(0)
    val xmCatRow2Scroll = ScrollState(0)
    val xmUpdatesScroll = ScrollState(0)

    /**
     * 首页揭示行数按「源|分类」/「喜马|分类」存 VM：原先 HomeShelf
     * remember(category) 存，详情返回重组即重置回首批 6 行，
     * 深滚位置的书行被收起导致跳位。切分类/换源才重置（见
     * selectHomeCategory/selectXmHomeCategory/maybeReloadHome），
     * 返回不重置，揭示窗口与 homeListState 滚动位置对齐保留。
     */
    private val homeRevealRowsByKey = mutableStateMapOf<String, Int>()

    fun homeRevealRows(key: String): Int = homeRevealRowsByKey[key] ?: HOME_REVEAL_ROWS

    fun setHomeRevealRows(key: String, rows: Int) {
        homeRevealRowsByKey[key] = rows.coerceAtLeast(HOME_REVEAL_ROWS)
    }

    fun resetHomeRevealRows(key: String) {
        homeRevealRowsByKey.remove(key)
    }

    /** 换源后源首页各分类揭示窗口作废（喜马首页揭示不受源切换影响） */
    private fun resetSourceHomeRevealRows() {
        homeRevealRowsByKey.keys.removeAll { it.startsWith("src|") }
    }

    /** 直达底栏订阅页指定分区（首页订阅更新/我的订阅计数共用，不再开第二套订阅列表） */
    fun openSubscribeTab(tabIndex: Int) {
        subscribeTab = tabIndex
        selectTab(Screen.Subscribe)
        if (tabIndex == 1 && ximalayaSubscriptions.isEmpty()) {
            refreshSubscribeUpdates(force = true)
        }
    }

    fun selectTab(target: Screen) {
        tab = target
        backStack.clear()
        suppressBackPush = true
        screen = target
        suppressBackPush = false
        if (target == Screen.Subscribe) refreshSubscribeUpdates()
    }

    /**
     * 栈折叠：目标页已在返回栈顶（详情↔播放来回跳）时直接弹回它，
     * 不再压一层——否则来回点封面/章节栈越堆越深，返回要逐层重演互跳。
     */
    private fun collapseTo(target: Screen): Boolean {
        if (screen == target) return false
        val top = backStack.lastOrNull() ?: return false
        if (top.screen != target) return false
        backStack.removeLast()
        suppressBackPush = true
        screen = target
        suppressBackPush = false
        restoreEntry(top)
        return true
    }

    /** 迷你播放器进播放器：记来处，返回回当时页面 */
    fun openPlayer() {
        if (screen != Screen.Player) playerOrigin = screen
        if (!collapseTo(Screen.Player)) screen = Screen.Player
    }

    /**
     * 播放页点书名/封面回当前书详情（2026-12-27 用户要求）：只切页面，
     * 播放服务不动不中断；openDetail 记来处=Player 且 screen 切换把
     * Player 压入返回栈，详情返回回播放页，再返回按原栈逐级退。
     */
    fun openPlayerBookDetail() {
        val book = playerBook ?: return
        if (screen == Screen.Detail && detailBook?.id == book.id) return
        // 本来就是从这本书详情进的播放页：弹回原详情，不新压一层（防互跳堆栈）；
        // 栈顶详情快照必须是这本书，否则折叠会恢复成别的书，走 openDetail 压栈
        if (detailBook?.id == book.id &&
            backStack.lastOrNull()?.detail?.book?.id == book.id &&
            collapseTo(Screen.Detail)
        ) return
        openDetail(book)
    }

    /**
     * 统一返回（系统返回键与界面返回按钮共用）。
     * 返回 true=已处理；false=在首页，调用方做双击退出。
     */
    fun goBack(): Boolean {
        var entry = backStack.removeLastOrNull()
        // 只跳过与当前页同身份的条目：详情B 返回栈顶的详情A 是
        // 不同书，必须停下恢复 A，不能按旧口径同页跳过串书
        while (entry != null && samePageIdentity(entry, captureEntry(screen))) {
            entry = backStack.removeLastOrNull()
        }
        val target: Screen
        if (entry == null) {
            target = BackLogic.target(screen, tab, detailOrigin, playerOrigin)
                ?: return false
            // 兜底来处只用一次，用完清掉，防详情↔播放来处互指反复互跳
            detailOrigin = null
            playerOrigin = null
        } else {
            target = entry.screen
        }
        suppressBackPush = true
        screen = target
        suppressBackPush = false
        if (entry != null) restoreEntry(entry)
        if (target == Screen.Home || target == Screen.Subscribe || target == Screen.Shelf || target == Screen.Profile) {
            tab = target
        }
        return true
    }

    init {
        SourceData.init(app)
        io.github.aaa0820.audiobook.player.DiagLog.init(app)
    }

    private val db = AppDatabase.get(app)
    private val engine: SourceEngine = QuickJsSourceEngine()

    // ---- 书架 / 历史（Room Flow 恢复，重启还在）----
    val shelf = mutableStateListOf<ShelfEntity>()
    /** 历史全部行（书+天一行），统计按此汇总 */
    val history = mutableStateListOf<HistoryEntity>()

    /**
     * 历史列表展示：同书去重取最新一行，updatedAt 降序。
     * 必须是 Compose 状态：原先普通 var，DB Flow 更新了缓存却
     * 不触发重组，点 × 删掉界面纹丝不动、进度也冻住
     * （2026-12-30 真机「点不了」）。
     */
    var historyBooks by mutableStateOf<List<HistoryEntity>>(emptyList())
        private set

    /**
     * 已删历史墓碑：bookKey -> 删除时集号。正在播的书删历史后，
     * flushProgress 每 5 秒会把行写回来复活；同集期间不写历史，
     * 进下一集或用户显式点播才恢复记录。
     */
    private val deletedHistoryTombstones = mutableMapOf<String, Int>()
    private var historyMergeInFlight = false

    /** 删一条播放历史：同书全部身份行一并删，正在播同集不复活 */
    fun deleteHistory(bookKey: String) {
        val group = history.filter {
            it.bookKey == bookKey ||
                historyIdentityGroupKey(it) ==
                history.firstOrNull { r -> r.bookKey == bookKey }
                    ?.let { historyIdentityGroupKey(it) }
        }
        val keys = (group.map { it.bookKey } + bookKey).distinct()
        val playingThisBook = playerBook?.let { pb ->
            group.any { historyIdentityGroupKey(it) ==
                cleanBookTitle(pb.title).lowercase() + "|" +
                pb.narrator.trim().removePrefix("有声的")
                    .removeSuffix("演播").trim().lowercase() } ||
                pb.coverKey in keys || pb.id in keys
        } == true
        val chapter = if (playingThisBook) {
            player.chapterIndex
        } else {
            group.maxByOrNull { it.updatedAt }?.chapterIndex ?: -1
        }
        keys.forEach { deletedHistoryTombstones[it] = chapter }
        playerBook?.let {
            if (playingThisBook) {
                deletedHistoryTombstones[it.coverKey] = chapter
                io.github.aaa0820.audiobook.player.PlaybackQueueBridge
                    .deletedHistoryShelfKey = it.coverKey
                io.github.aaa0820.audiobook.player.PlaybackQueueBridge
                    .deletedHistoryChapter = chapter
            }
        }
        // 界面先行移除，不等 DB Flow 回来才有反应
        historyBooks = historyBooks.filter { it.bookKey !in keys }
        viewModelScope.launch {
            keys.forEach { db.historyDao().deleteByBook(it) }
        }
    }

    /** 同书多身份行落盘合并（展示去重之外的真合并，防越积越多） */
    private fun mergeDuplicateHistory(rows: List<HistoryEntity>) {
        if (historyMergeInFlight) return
        val (merged, deleteKeys) = planDuplicateHistoryMerge(
            rows, playerBook?.coverKey,
        )
        if (merged.isEmpty() || deleteKeys.isEmpty()) return
        historyMergeInFlight = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        deleteKeys.forEach { db.historyDao().deleteByBook(it) }
                        merged.forEach { db.historyDao().upsert(it) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "historyMerge failed err=${t.message}",
                )
            } finally {
                historyMergeInFlight = false
            }
        }
    }

    fun isInShelf(bookId: String): Boolean {
        // 书架行统一 coverKey 身份，详情/播放书 id 可能是换源后的新源 id，
        // 两种 key 都认，不靠 playerBook 单例猜
        val coverKey = bookCache[bookId]?.coverKey
        return shelf.any { it.key == bookId || (coverKey != null && it.key == coverKey) }
    }

    /** MusicFree 旧式 id（整段 JSON）存量迁移已处理过的旧 key，防 collect 反复迁 */
    private val mfLegacyMigrated = mutableSetOf<String>()

    /** 迁移在途旧 key：成功才进 mfLegacyMigrated，失败清在途下轮 collect 重试 */
    private val mfLegacyMigrating = mutableSetOf<String>()

    /**
     * MusicFree 书 id 已改稳定身份（sourceKey|mf:type:...）：存量书架/历史
     * 行 key 还是旧式 "$sourceKey|<整段JSON>" 时迁到新 id，否则新搜索结果
     * 与存量对不上、书架/历史分裂两本。只迁 key 恰为旧式公式的行
     * （换源后 key=coverKey 的行不动，封面身份不破）；新 key 已有行时
     * 保留 updatedAt 新的那行，旧行删掉合并。
     */
    private fun migrateMusicFreeLegacyIds(
        shelfRows: List<ShelfEntity>,
        historyRows: List<HistoryEntity>,
    ) {
        val shelfMoves = shelfRows.mapNotNull { row ->
            if (row.key in mfLegacyMigrated || row.key in mfLegacyMigrating) {
                return@mapNotNull null
            }
            if (row.key != "${row.sourceKey}|${row.bookUrl}") return@mapNotNull null
            val newKey = MusicFreeEngine.stableIdForStoredBook(row.toBook())
                ?: return@mapNotNull null
            if (newKey == row.key) return@mapNotNull null
            row to newKey
        }
        val historyMoves = historyRows.mapNotNull { row ->
            if (row.key in mfLegacyMigrated || row.key in mfLegacyMigrating) {
                return@mapNotNull null
            }
            if (row.bookKey != "${row.sourceKey}|${row.bookUrl}") return@mapNotNull null
            val newBookKey = MusicFreeEngine.stableIdForStoredBook(row.toBook())
                ?: return@mapNotNull null
            if (newBookKey == row.bookKey) return@mapNotNull null
            row to newBookKey
        }
        if (shelfMoves.isEmpty() && historyMoves.isEmpty()) return
        val moveKeys = shelfMoves.map { it.first.key } +
            historyMoves.map { it.first.key }
        mfLegacyMigrating += moveKeys
        // 整批一个事务：中途失败整体回滚，不留迁一半的身份分叉；
        // 成功才标记已迁，失败清在途标记、下轮 collect 自动重试
        // （旧写法先标记再异步迁，失败永不重试且异常未捕获会崩）
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        shelfMoves.forEach { (row, newKey) ->
                            val existing = db.shelfDao().get(newKey)
                            if (existing == null || row.updatedAt >= existing.updatedAt) {
                                db.shelfDao().upsert(row.copy(key = newKey))
                            }
                            db.shelfDao().delete(row.key)
                        }
                        historyMoves.forEach { (row, newBookKey) ->
                            val newKey = "$newBookKey|${row.dayEpoch}"
                            val existing = db.historyDao().get(newKey)
                            if (existing == null || row.updatedAt >= existing.updatedAt) {
                                db.historyDao().upsert(
                                    row.copy(key = newKey, bookKey = newBookKey),
                                )
                            }
                            // 历史无按 key 删除的 DAO：用 deleteByBook 只删旧 bookKey 的行，
                            // 但同书多天行会一并删——故逐行迁移时先收集，见下
                        }
                        historyMoves.map { it.first.bookKey }.distinct().forEach { oldBookKey ->
                            // 旧 bookKey 全部天行已逐行迁走（或被新行合并），整组清掉旧身份
                            if (historyMoves.none {
                                    it.first.bookKey == oldBookKey &&
                                        it.second == oldBookKey
                                }
                            ) {
                                db.historyDao().deleteByBook(oldBookKey)
                            }
                        }
                    }
                }
                mfLegacyMigrated += moveKeys
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "mfLegacy migrate failed err=${t.message}",
                )
            } finally {
                mfLegacyMigrating -= moveKeys.toSet()
            }
        }
    }

    init {
        viewModelScope.launch {
            db.shelfDao().observeShelf().collect { rows ->
                shelf.clear(); shelf.addAll(rows)
                rows.forEach { bookCache[it.key] = it.toBook() }
                migrateMusicFreeLegacyIds(rows, emptyList())
                maybeCheckFollowUpdates()
            }
        }
        viewModelScope.launch {
            db.historyDao().observeHistory().collect { rows ->
                history.clear(); history.addAll(rows)
                migrateMusicFreeLegacyIds(emptyList(), rows)
                historyBooks = dedupeHistoryForDisplay(rows)
                mergeDuplicateHistory(rows)
                rows.forEach { bookCache[it.bookKey] = it.toBook() }
                restoreLastPlayed(rows)
            }
        }
    }

    // ---- 喜马拉雅账号（官方页短信登录，登录态只存本地不进备份）----
    private val ximalayaStore = XimalayaAccountStore(app)
    var ximalayaAccount by mutableStateOf(XimalayaAccount())
        private set
    var ximalayaMessage by mutableStateOf<String?>(null)
        private set
    var ximalayaBusy by mutableStateOf(false)
    /** 账号代次：登录/退出递增，旧账号异步结果回来代次对不上就丢弃，
     *  防退出后账号复活、旧账号数据写进新账号 */
    private var ximalayaSessionGen = 0
    private var ximalayaLoggedOut = false
    private val ximalayaUnsubInFlight = mutableSetOf<Long>()
    private val ximalayaUnfavInFlight = mutableSetOf<Long>()
    val ximalayaSubscriptions = mutableStateListOf<XimalayaSubscription>()
    val ximalayaFavorites = mutableStateListOf<XimalayaFavorite>()
    var ximalayaSubsHasMore by mutableStateOf(false)
        private set
    private var ximalayaSubsPage = 0
    /** 详情页订阅按钮忙碌中的专辑 id（防重复点） */
    var ximalayaSubBusyAlbum by mutableStateOf<Long?>(null)
        private set
    private var ximalayaSubCheckedAlbum = 0L
    /** 作者页（详情点演播进）：数据/加载/失败态 */
    var ximalayaAuthor by mutableStateOf<XimalayaAuthor?>(null)
        private set
    var ximalayaAuthorLoading by mutableStateOf(false)
        private set
    var ximalayaAuthorError by mutableStateOf<String?>(null)
        private set
    /** 当前作者页是从哪本书进的（返回栈快照靠它在加载中态返回时重拉） */
    private var ximalayaAuthorBook: Book? = null
    private var ximalayaFavsPage = 0
    private var ximalayaFavsMaxPage = 0
    /** 订阅页分区：0=听更新 1=订阅（2026-12-28 用户：历史收藏书签去了） */
    var subscribeTab by mutableStateOf(0)
    /** 订阅页顶部筛选词（筛更新/订阅） */
    var subscribeQuery by mutableStateOf("")
    /** 听更新时间线：订阅专辑近 14 天新集，发布时间降序 */
    val ximalayaUpdates = mutableStateListOf<XimalayaUpdateEpisode>()
    var ximalayaUpdatesBusy by mutableStateOf(false)
        private set
    private var ximalayaUpdatesAt = 0L
    /** 刷新中又点强制刷新：记一笔，当前轮结束立即再刷，不吞点击 */
    private var ximalayaUpdatesForcePending = false
    /** 作者页请求序号：慢的旧请求回来不覆盖新作者 */
    private var ximalayaAuthorSeq = 0

    /**
     * 刷新听更新：拉订阅第一页，未听/最近更新的前 8 本并发拉最新集，
     * 只留近 14 天（接口没给发布时间的用订阅更新时间兜底留最新 1 集）。
     * 10 分钟内不重复拉（force 除外）；未登录清空。
     */
    fun refreshSubscribeUpdates(force: Boolean = false) {
        val current = ximalayaAccount
        val gen = ximalayaSessionGen
        if (!current.loggedIn) {
            ximalayaUpdates.clear()
            return
        }
        if (ximalayaUpdatesBusy) {
            if (force) ximalayaUpdatesForcePending = true
            return
        }
        // 空结果也走缓存：近两周没新集时每次进订阅页不再重拉 1+16 个请求
        if (!force && System.currentTimeMillis() - ximalayaUpdatesAt < HOME_CATEGORY_CACHE_MS &&
            ximalayaUpdatesAt > 0
        ) return
        ximalayaUpdatesBusy = true
        viewModelScope.launch {
            // 首页刚拉过订阅第一页（10 分钟内）直接复用，少 1 个请求
            val reused = if (!force && xmHomeUpdates.isNotEmpty() &&
                System.currentTimeMillis() - xmHomeUpdatesAt < HOME_CATEGORY_CACHE_MS
            ) {
                xmHomeUpdates.toList() to ximalayaSubsHasMore
            } else {
                withContext(Dispatchers.IO) {
                    XimalayaApi.fetchSubscriptions(current.cookie, 1)
                }
            }
            // 退出/换账号后旧账号在途结果不许写回（busy/pending 已由
            // logout 清、新会话可能已置位，这里不许动）
            if (gen != ximalayaSessionGen) return@launch
            if (reused == null) {
                ximalayaUpdatesBusy = false
                if (force) toast("订阅更新拉取失败，检查网络或重新登录")
                if (ximalayaUpdatesForcePending) {
                    ximalayaUpdatesForcePending = false
                    refreshSubscribeUpdates(force = true)
                }
                return@launch
            }
            val (subs, hasMore) = reused
            val sorted = subs.sortedWith(
                compareByDescending<XimalayaSubscription> { it.unreadNum > 0 }
                    .thenByDescending { normalizeEpochMs(it.lastUpdateAt) },
            )
            // 与订阅列表/首页更新共用一份数据：存量行字段刷新、后续页保留，
            // 分页状态同步（旧实现不写 hasMore/page，订阅页「加载更多」永不出现）
            val merged = mergeXimalayaSubscriptions(ximalayaSubscriptions, sorted)
            ximalayaSubscriptions.clear(); ximalayaSubscriptions.addAll(merged)
            if (ximalayaSubsPage < 1) ximalayaSubsPage = 1
            ximalayaSubsHasMore = hasMore
            xmHomeUpdates.clear(); xmHomeUpdates.addAll(sorted)
            xmHomeUpdatesAt = System.currentTimeMillis()
            val now = System.currentTimeMillis()
            val windowStart = startOfDayMs(now) - 13L * 24 * 3600 * 1000
            val candidates = sorted.filter {
                it.unreadNum > 0 || normalizeEpochMs(it.lastUpdateAt) >= windowStart ||
                    it.lastUpdateAt == 0L
            }.take(8)
            val episodes = kotlinx.coroutines.coroutineScope {
                candidates.map { sub ->
                    async(Dispatchers.IO) {
                        XimalayaApi.fetchAlbumLatestEpisodes(current.cookie, sub)
                    }
                }.flatMap { it.await() }
            }
            // 拉最新集期间退出/换账号：整批丢弃，不写回旧账号时间线
            if (gen != ximalayaSessionGen) return@launch
            val fresh = episodes
                .filter { it.publishedAt >= windowStart }
                .sortedByDescending { it.publishedAt }
                .distinctBy { it.albumId to it.trackId }
                .take(60)
            ximalayaUpdates.clear()
            if (fresh.isNotEmpty()) {
                ximalayaUpdates.addAll(fresh)
            } else if (candidates.isNotEmpty() && episodes.isEmpty()) {
                // 最新集接口全失败时用订阅行最新集名兜底（点开进详情，不假播）；
                // 接口成功但近两周确无新集时如实为空，不拿旧集冒充更新
                ximalayaUpdates.addAll(
                    sorted.filter { it.latestTrackTitle.isNotBlank() }.take(20).map { sub ->
                        XimalayaUpdateEpisode(
                            albumId = sub.albumId, trackId = 0,
                            albumTitle = sub.title, narrator = sub.narrator,
                            coverUrl = sub.coverUrl, intro = sub.intro,
                            episodeTitle = sub.latestTrackTitle,
                            publishedAt = normalizeEpochMs(sub.lastUpdateAt),
                        )
                    },
                )
            }
            ximalayaUpdatesAt = System.currentTimeMillis()
            ximalayaUpdatesBusy = false
            if (ximalayaUpdatesForcePending) {
                ximalayaUpdatesForcePending = false
                refreshSubscribeUpdates(force = true)
            }
        }
    }

    /** 听更新点集播放：集下标已知直接播该集，未知进详情 */
    fun playXimalayaUpdate(ep: XimalayaUpdateEpisode) {
        val source = sources.firstOrNull {
            it.enabled && it.pluginId == "com.rumi.ximalaya"
        } ?: sources.firstOrNull { it.enabled && it.name.contains("喜马") }
        if (source == null) {
            toast("还没装喜马拉雅源，先在插件管理导入源包")
            return
        }
        val book = XimalayaSubscription(
            albumId = ep.albumId, title = ep.albumTitle, intro = ep.intro,
            narrator = ep.narrator, coverUrl = ep.coverUrl,
        ).toBook(source.key, source.name)
        if (ep.chapterIndex >= 0) playBook(book, ep.chapterIndex, 0) else openDetail(book)
    }

    // 必须在上面字段声明之后再订阅：viewModelScope 是 Main.immediate，
    // init 里 launch 会在构造期立即执行，字段还没赋值就是 null，
    // v1.0.125 真机启动闪退就是 collect 写在了声明之前（桌面单测测不出）。
    init {
        viewModelScope.launch {
            ximalayaStore.account.collect { saved ->
                if (!ximalayaLoggedOut && ximalayaAccount.cookie.isEmpty()) ximalayaAccount = saved
            }
        }
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(
            getApplication<Application>(), text, android.widget.Toast.LENGTH_SHORT,
        ).show()
    }

    private fun saveXimalaya(account: XimalayaAccount) {
        ximalayaAccount = account.copy(updatedAt = System.currentTimeMillis())
        val snapshot = ximalayaAccount
        viewModelScope.launch { ximalayaStore.save(snapshot) }
    }

    /**
     * 官方登录页点「完成」：提取 .ximalaya.com Cookie，拉资料校验，
     * 成功才落盘；同一 Cookie 同步给已装喜马源（已购付费集可播）。
     */
    fun finishXimalayaLogin() {
        if (ximalayaBusy) return
        val cookieManager = android.webkit.CookieManager.getInstance()
        cookieManager.flush()
        val pairs = linkedMapOf<String, String>()
        listOf(
            "https://www.ximalaya.com/",
            "https://passport.ximalaya.com/",
            "https://mobile.ximalaya.com/",
        ).forEach { url ->
            cookieManager.getCookie(url)?.split(';')?.forEach { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isNotEmpty() && value.isNotEmpty()) pairs[name] = value
            }
        }
        if (pairs.isEmpty()) {
            ximalayaMessage = "还没检测到登录状态，用喜马拉雅App扫码登录后再点完成"
            return
        }
        val cookie = pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val uidFromCookie = ximalayaUidFromCookie(cookie)
        ximalayaBusy = true
        ximalayaMessage = "正在校验登录…"
        val genAtStart = ximalayaSessionGen
        viewModelScope.launch {
            val profile = withContext(Dispatchers.IO) {
                XimalayaApi.fetchProfile(cookie, uidFromCookie)
                    ?: uidFromCookie.takeIf { it > 0 }
                        ?.takeIf { XimalayaApi.fetchCounts(cookie, it) != null }
                        ?.let { XimalayaAccount(uid = it) }
            }
            // 校验期间已退出/换账号：旧校验结果不许把账号复活写回
            if (genAtStart != ximalayaSessionGen) return@launch
            ximalayaBusy = false
            if (profile == null || profile.uid <= 0) {
                ximalayaMessage = "登录校验没通过，再登录一次试试"
                return@launch
            }
            ximalayaSessionGen++
            ximalayaLoggedOut = false
            saveXimalaya(profile.copy(cookie = cookie))
            // 同步 Cookie 给喜马源：源请求/音频带登录态，已购集可播
            runCatching {
                val cookies = pairs.map { (name, value) ->
                    okhttp3.Cookie.Builder().name(name).value(value)
                        .domain("ximalaya.com").path("/")
                        // 登录 Cookie 只走 https，明文请求不带（防降级泄露）
                        .secure()
                        .expiresAt(System.currentTimeMillis() + 180L * 24 * 3600 * 1000)
                        .build()
                }
                SourceData.saveCookies(COOKIE_SCOPE_XIMALAYA, cookies)
                SourceData.registerAudioCookieDomains(
                    COOKIE_SCOPE_XIMALAYA, listOf(".ximalaya.com"),
                )
            }
            ximalayaMessage = null
            toast("喜马拉雅登录成功")
            refreshXimalayaAccount()
            // 校验期间用户已离开登录页：只更新账号，不把人拽回去/多退一页
            if (screen == Screen.XimalayaLogin) goBack()
        }
    }

    /** 刷新账号卡：资料+四计数（收藏数拉第一页估算，接口无总数） */
    fun refreshXimalayaAccount() {
        val current = ximalayaAccount
        if (!current.loggedIn || ximalayaBusy) return
        ximalayaBusy = true
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                val profile = XimalayaApi.fetchProfile(current.cookie, current.uid)
                val counts = XimalayaApi.fetchCounts(current.cookie, current.uid)
                val favs = XimalayaApi.fetchFavorites(current.cookie, 1)
                current.copy(
                    nickname = profile?.nickname?.ifEmpty { current.nickname }
                        ?: current.nickname,
                    avatarUrl = profile?.avatarUrl?.ifEmpty { current.avatarUrl }
                        ?: current.avatarUrl,
                    followingCount = counts?.getOrNull(0) ?: current.followingCount,
                    fansCount = counts?.getOrNull(1) ?: current.fansCount,
                    subscriptionCount = counts?.getOrNull(2) ?: current.subscriptionCount,
                    favoriteCount = favs?.let { (rows, maxPage) ->
                        if (maxPage <= 1) rows.size else maxPage * 30
                    } ?: current.favoriteCount,
                )
            }
            if (gen != ximalayaSessionGen) return@launch
            ximalayaBusy = false
            if (ximalayaAccount.uid == current.uid) {
                saveXimalaya(updated)
            }
        }
    }

    fun logoutXimalaya() {
        ximalayaSessionGen++
        ximalayaLoggedOut = true
        ximalayaAccount = XimalayaAccount()
        // 账号相关状态全清：旧实现只清订阅/收藏，首页订阅更新与听更新
        // 时间线还留着上一账号的数据，退出后仍可见
        ximalayaSubscriptions.clear()
        ximalayaFavorites.clear()
        ximalayaUpdates.clear()
        xmHomeUpdates.clear()
        ximalayaAuthor = null
        ximalayaAuthorError = null
        ximalayaAuthorLoading = false
        ximalayaAuthorSeq++
        ximalayaSubsHasMore = false
        ximalayaSubsPage = 0
        ximalayaFavsPage = 0
        ximalayaFavsMaxPage = 0
        ximalayaSubCheckedAlbum = 0
        ximalayaSubBusyAlbum = null
        // 忙碌态一并清：在途旧请求回来靠代次丢弃且不再动 busy，
        // 这里不清会把新会话的刷新/分页永久堵死
        ximalayaBusy = false
        ximalayaUpdatesBusy = false
        ximalayaUpdatesForcePending = false
        ximalayaUpdatesAt = 0
        xmHomeUpdatesAt = 0
        ximalayaMessage = null
        viewModelScope.launch { ximalayaStore.clear() }
        // 同步给喜马源的 Cookie 与 WebView 登录态一并清，
        // 否则源仍带旧账号、再进登录页会被旧 token 自动登回
        runCatching {
            SourceData.clearCookies(COOKIE_SCOPE_XIMALAYA, listOf("ximalaya.com"))
        }
        runCatching {
            android.webkit.CookieManager.getInstance()
                .removeAllCookies(null)
        }
        toast("已退出喜马拉雅登录")
    }

    /** 打开收藏列表并拉第一页（订阅已统一到底栏订阅页，不再双入口） */
    fun openXimalayaFavorites() {
        screen = Screen.XimalayaList
        loadXimalayaList(reset = true)
    }

    /** 底栏订阅页「订阅」分区加载下一页 */
    fun loadMoreXimalayaSubscriptions() {
        val current = ximalayaAccount
        if (!current.loggedIn || ximalayaBusy || !ximalayaSubsHasMore) return
        ximalayaBusy = true
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val page = ximalayaSubsPage + 1
            val result = withContext(Dispatchers.IO) {
                XimalayaApi.fetchSubscriptions(current.cookie, page)
            }
            if (gen != ximalayaSessionGen) return@launch
            if (result == null) {
                toast("订阅列表拉取失败，检查网络或重新登录")
            } else {
                val merged = mergeXimalayaSubscriptions(ximalayaSubscriptions, result.first)
                ximalayaSubscriptions.clear(); ximalayaSubscriptions.addAll(merged)
                ximalayaSubsPage = page
                ximalayaSubsHasMore = result.second
            }
            ximalayaBusy = false
        }
    }

    /** 收藏列表分页（订阅分区已并入底栏订阅页，此页只剩收藏） */
    fun loadXimalayaList(reset: Boolean) {
        val current = ximalayaAccount
        if (!current.loggedIn || ximalayaBusy) return
        ximalayaBusy = true
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val page = if (reset) 1 else ximalayaFavsPage + 1
            if (!reset && ximalayaFavsMaxPage in 1 until page) {
                ximalayaBusy = false
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                XimalayaApi.fetchFavorites(current.cookie, page)
            }
            if (gen != ximalayaSessionGen) return@launch
            if (result == null) {
                toast("收藏列表拉取失败，检查网络或重新登录")
            } else {
                val mergedFavs = io.github.aaa0820.audiobook.data
                    .mergeXimalayaFavorites(
                        if (reset) emptyList() else ximalayaFavorites.toList(),
                        result.first,
                    )
                ximalayaFavorites.clear(); ximalayaFavorites.addAll(mergedFavs)
                ximalayaFavsPage = page
                ximalayaFavsMaxPage = result.second
            }
            ximalayaBusy = false
        }
    }

    val ximalayaFavsHasMore: Boolean
        get() = ximalayaFavsMaxPage > ximalayaFavsPage

    fun unsubscribeXimalaya(sub: XimalayaSubscription) {
        val current = ximalayaAccount
        if (!current.loggedIn || !ximalayaUnsubInFlight.add(sub.albumId)) return
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                XimalayaApi.unsubscribe(current.cookie, sub.albumId)
            }
            ximalayaUnsubInFlight.remove(sub.albumId)
            if (gen != ximalayaSessionGen) return@launch
            if (ok) {
                ximalayaSubscriptions.removeAll { it.albumId == sub.albumId }
                xmHomeUpdates.removeAll { it.albumId == sub.albumId }
                ximalayaUpdates.removeAll { it.albumId == sub.albumId }
                saveXimalaya(
                    ximalayaAccount.copy(
                        subscriptionCount = (ximalayaAccount.subscriptionCount - 1)
                            .coerceAtLeast(0),
                    ),
                )
                toast("已取消订阅")
            } else {
                toast("取消订阅失败，再试一次")
            }
        }
    }

    fun unfavoriteXimalaya(fav: XimalayaFavorite) {
        val current = ximalayaAccount
        if (!current.loggedIn || !ximalayaUnfavInFlight.add(fav.trackId)) return
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                XimalayaApi.unfavorite(current.cookie, fav.trackId, fav.albumId)
            }
            ximalayaUnfavInFlight.remove(fav.trackId)
            if (gen != ximalayaSessionGen) return@launch
            if (ok) {
                ximalayaFavorites.removeAll { it.trackId == fav.trackId }
                toast("已取消收藏")
            } else {
                toast("取消收藏失败，再试一次")
            }
        }
    }

    /** 详情书是不是喜马专辑：喜马源 + bookUrl 能解析出专辑 id */
    fun ximalayaAlbumId(book: Book): Long? {
        val source = sources.firstOrNull { it.key == book.sourceKey }
        val isXimalaya = source?.pluginId == "com.rumi.ximalaya" ||
            source?.name?.contains("喜马") == true || book.sourceName.contains("喜马")
        if (!isXimalaya) return null
        return ximalayaAlbumIdFromUrl(book.bookUrl)
    }

    fun isXimalayaSubscribed(albumId: Long): Boolean =
        ximalayaSubscriptions.any { it.albumId == albumId }

    /** 进喜马详情实时核订阅状态：翻订阅列表找这本（封顶 20 页），找到即停 */
    fun refreshDetailSubscription(book: Book) {
        val albumId = ximalayaAlbumId(book) ?: return
        val current = ximalayaAccount
        val gen = ximalayaSessionGen
        if (!current.loggedIn || ximalayaSubCheckedAlbum == albumId) return
        ximalayaSubCheckedAlbum = albumId
        viewModelScope.launch {
            var page = 1
            var scanned = false
            while (page <= 20) {
                val result = withContext(Dispatchers.IO) {
                    XimalayaApi.fetchSubscriptions(current.cookie, page)
                }
                // 退出/换账号后旧账号订阅页不许合并写回新会话列表
                if (gen != ximalayaSessionGen) return@launch
                if (result == null) break
                scanned = true
                val merged = mergeXimalayaSubscriptions(ximalayaSubscriptions, result.first)
                ximalayaSubscriptions.clear(); ximalayaSubscriptions.addAll(merged)
                if (result.first.any { it.albumId == albumId } || !result.second) break
                page++
            }
            // 一页都没拉到（网络失败）：清已查标记，下次进详情可重试，
            // 不许因失败永久跳过这本的订阅核对
            if (!scanned && ximalayaSubCheckedAlbum == albumId) {
                ximalayaSubCheckedAlbum = 0
            }
        }
    }

    /** 详情页点订阅：未登录引导登录；已订阅走取消（界面先确认） */
    fun subscribeDetail(book: Book) {
        val albumId = ximalayaAlbumId(book) ?: return
        val current = ximalayaAccount
        if (!current.loggedIn) {
            toast("先登录喜马拉雅再订阅")
            screen = Screen.XimalayaLogin
            return
        }
        if (ximalayaSubBusyAlbum != null || isXimalayaSubscribed(albumId)) return
        ximalayaSubBusyAlbum = albumId
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                XimalayaApi.subscribe(current.cookie, albumId)
            }
            // 退出/换账号后旧结果不写回订阅列表/账号计数（busy 已由
            // logout 清、新会话可能已置位，不许动）
            if (gen != ximalayaSessionGen) return@launch
            ximalayaSubBusyAlbum = null
            if (ok) {
                ximalayaSubscriptions.removeAll { it.albumId == albumId }
                ximalayaSubscriptions.add(
                    0,
                    XimalayaSubscription(
                        albumId = albumId, title = book.title, intro = book.intro,
                        narrator = book.narrator, coverUrl = book.coverUrl ?: "",
                    ),
                )
                saveXimalaya(
                    ximalayaAccount.copy(
                        subscriptionCount = ximalayaAccount.subscriptionCount + 1,
                    ),
                )
                toast("已订阅")
            } else {
                toast("订阅失败，再试一次")
            }
        }
    }

    /** 详情页取消订阅（界面已确认） */
    fun unsubscribeDetail(book: Book) {
        val albumId = ximalayaAlbumId(book) ?: return
        val current = ximalayaAccount
        if (!current.loggedIn || ximalayaSubBusyAlbum != null) return
        ximalayaSubBusyAlbum = albumId
        val gen = ximalayaSessionGen
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                XimalayaApi.unsubscribe(current.cookie, albumId)
            }
            if (gen != ximalayaSessionGen) return@launch
            ximalayaSubBusyAlbum = null
            if (ok) {
                ximalayaSubscriptions.removeAll { it.albumId == albumId }
                saveXimalaya(
                    ximalayaAccount.copy(
                        subscriptionCount = (ximalayaAccount.subscriptionCount - 1)
                            .coerceAtLeast(0),
                    ),
                )
                toast("已取消订阅")
            } else {
                toast("取消订阅失败，再试一次")
            }
        }
    }

    /** 点订阅/收藏书进详情：优先已装喜马源，没装提示先导入源 */
    fun openXimalayaAlbum(
        albumId: Long, title: String, narrator: String, coverUrl: String, intro: String,
        narratorUid: Long = 0,
    ) {
        val source = sources.firstOrNull {
            it.enabled && it.pluginId == "com.rumi.ximalaya"
        } ?: sources.firstOrNull { it.enabled && it.name.contains("喜马") }
        if (source == null) {
            toast("还没装喜马拉雅源，先在插件管理导入源包")
            return
        }
        openDetail(
            XimalayaSubscription(
                albumId = albumId, title = title, intro = intro,
                narrator = narrator, coverUrl = coverUrl,
            ).toBook(source.key, source.name).copy(narratorUid = narratorUid),
        )
    }

    /**
     * 详情点演播进作者页（2026-12-28 参考图）：书带 uid 直接拉作者页；
     * 没带（源搜索进的详情）先按专辑反查 uid。非喜马书不进（界面不给入口）。
     */
    fun openXimalayaAuthor(book: Book) {
        if (ximalayaAlbumId(book) == null) return
        // 作者页里再进另一作者（同页换人）：setter 同页不压栈，
        // 覆盖作者状态前先把当前作者页快照压栈，返回能恢复
        if (screen == Screen.XimalayaAuthor && ximalayaAuthorBook?.id != book.id) {
            pushBackEntry(captureEntry(Screen.XimalayaAuthor))
        }
        ximalayaAuthor = null
        ximalayaAuthorBook = book
        screen = Screen.XimalayaAuthor
        loadXimalayaAuthor(book)
    }

    /** 拉作者页数据（进作者页与返回栈恢复加载中态共用；序号防迟到覆盖） */
    private fun loadXimalayaAuthor(book: Book) {
        val albumId = ximalayaAlbumId(book) ?: return
        val seq = ++ximalayaAuthorSeq
        ximalayaAuthorError = null
        ximalayaAuthorLoading = true
        val cookie = ximalayaAccount.cookie
        viewModelScope.launch {
            val uid = book.narratorUid.takeIf { it > 0 }
                ?: withContext(Dispatchers.IO) { XimalayaApi.fetchAlbumAnchor(albumId) }?.first
                ?: 0
            val author = if (uid > 0) {
                withContext(Dispatchers.IO) { XimalayaApi.fetchAuthor(cookie, uid) }
            } else null
            if (seq != ximalayaAuthorSeq) return@launch
            ximalayaAuthorLoading = false
            if (author == null) {
                ximalayaAuthorError = "作者页拉取失败，检查网络再试"
            } else {
                ximalayaAuthor = author.copy(
                    nickname = author.nickname.ifEmpty { book.narrator },
                    avatarUrl = author.avatarUrl.ifEmpty { book.coverUrl ?: "" },
                )
            }
        }
    }

    /** 作者页点专辑进详情（走喜马源播放，带作者 uid 详情可再点演播回来） */
    fun openAuthorAlbum(album: XimalayaAlbum) {
        openXimalayaAlbum(
            album.albumId, album.title, album.narrator, album.coverUrl, album.intro,
            narratorUid = album.anchorId,
        )
    }

    // ---- 设置（DataStore 持久化，全部真生效）----
    private val settingsStore = SettingsStore(app)
    var settings by mutableStateOf(PlaybackSettings())
        private set

    /**
     * 设置读写锁：updateSettings 的读-改-写与 DataStore 回流 collect
     * 共用，防并发改设置互相覆盖、旧落盘值回流顶掉新值。
     * pending>0 表示有本地改动还没落盘确认，回流值先暂存不应用。
     */
    private val settingsLock = Any()
    private var settingsPendingSaves = 0
    private var settingsPendingLoaded: PlaybackSettings? = null

    /**
     * 改设置统一入口：先更新界面状态，再落盘；缓存上限同步给 LRU 淘汰器。
     * 落盘走 SettingsStore.update(transform)：DataStore edit 内对最新
     * 落盘值原子应用 transform（旧写法整表 snapshot 异步 save，快速连改
     * 时旧 snapshot 可能后落盘覆盖新值；首次加载完成前改设置还会拿
     * 默认值整表覆盖已存设置）。transform 须为纯函数（本地与落盘各
     * 应用一次），现有调用全是 copy 式纯变换。
     */
    fun updateSettings(transform: (PlaybackSettings) -> PlaybackSettings) {
        var before = settings
        synchronized(settingsLock) {
            before = settings
            settings = transform(settings)
            settingsPendingSaves++
        }
        if (before.pointsSaver != settings.pointsSaver) {
            // 省积分开关变化：首页自动/手动加载形态随之切换
            maybeReloadHomeForce()
        }
        if (before.coverBorrow != settings.coverBorrow ||
            before.coverSuperRes != settings.coverSuperRes
        ) {
            // 借封面/超分开关即时生效：关了立即撤增强图，开了立即触发，
            // 不等下次进播放页 LaunchedEffect(coverKey) 才撞上
            playerBook?.let { ensureCoverEnhanced(it) }
        }
        PrefetchCache.setMaxCacheBytes(settings.cacheLimitMb * 1024L * 1024L)
        viewModelScope.launch {
            try {
                settingsStore.update(transform)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "updateSettings save failed err=${t.message}",
                )
            } finally {
                // 落盘确认后应用暂存的回流值（落盘真值）：首次加载前
                // 改设置时本地是默认值+变换，靠它把已存字段补回来
                val loaded = synchronized(settingsLock) {
                    settingsPendingSaves--
                    if (settingsPendingSaves <= 0) {
                        settingsPendingSaves = 0
                        settingsPendingLoaded.also { settingsPendingLoaded = null }
                    } else {
                        null
                    }
                }
                if (loaded != null) applyLoadedSettings(loaded)
            }
        }
    }

    /** DataStore 回流值应用到界面状态（collect 与落盘确认共用） */
    private fun applyLoadedSettings(loaded: PlaybackSettings) {
        var saverChanged = false
        synchronized(settingsLock) {
            saverChanged = settings.pointsSaver != loaded.pointsSaver
            settings = loaded
        }
        if (saverChanged) maybeReloadHomeForce()
        PrefetchCache.setMaxCacheBytes(loaded.cacheLimitMb * 1024L * 1024L)
        if (!settingsLoaded) {
            // 首次加载：播放器倍速跟默认倍速；之后改其他设置不覆盖临时调速
            settingsLoaded = true
            player = player.copy(speed = loaded.defaultSpeed)
        }
    }

    /** 当前集实际音质显示名（源回退后如实标，如 高清/源默认/缓存） */
    var currentActualQuality by mutableStateOf("源默认")
        private set

    /**
     * 切换音质：持久化后当前集按新档重新取址续播（保持进度/播放态）。
     * 地址与音频缓存按档分开，切回旧档命中旧缓存不重复取址；
     * 付费源只重取当前一集（预缓冲仍关），积分消耗最小化。
     */
    fun setAudioQuality(quality: AudioQuality) {
        if (settings.audioQuality == quality) return
        val previous = settings.audioQuality
        updateSettings { it.copy(audioQuality = quality) }
        val book = playerBook ?: return
        if (playerChapters.isEmpty() || mediaKeyLoaded == null) return
        val wasPlaying = player.playing
        val pos = player.positionSec.toInt()
        val index = player.chapterIndex
        val chapters = playerChapters.toList()
        launchPlay {
            try {
                startChapter(book, chapters, index, pos)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 新档取址失败不许停播：回滚旧档同集断点续播，
                // 旧档也失败才抛给 launchPlay 走换源/延迟重试
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "qualitySwitch failed revert=$previous err=${e.message}",
                )
                updateSettings { it.copy(audioQuality = previous) }
                startChapter(book, chapters, index, pos)
                showSkipNotice("音质切换失败，已保持原音质继续播放")
            }
            if (!wasPlaying) {
                controller.pause()
                player = player.copy(playing = false)
            }
        }
    }

    /** 当前是否 Wi-Fi（音质流量提示用，不强制拦截） */
    fun isOnWifi(): Boolean = isWifi()

    private var settingsLoaded = false
    /** 夜间暂停已触发日期（落盘恢复，声明须在 init 收集之前） */
    private var nightPauseFiredDate: String? = null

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
                // 本地改动未落盘确认时回流的是旧值：先暂存不应用，
                // 防快速连改时界面被旧值顶回去、后续 transform 基于旧值；
                // 落盘确认后由 updateSettings 应用最新暂存值
                val applyNow = synchronized(settingsLock) {
                    if (settingsPendingSaves > 0) {
                        settingsPendingLoaded = loaded
                        false
                    } else {
                        true
                    }
                }
                if (applyNow) applyLoadedSettings(loaded)
            }
        }
    }

    // ---- 省积分模式（只影响付费 vsaa 插件，见 data/PointsSaver）----
    /** 付费插件今日调用次数（插件页展示；真实调用才计，缓存命中不计） */
    val pointsCallsToday = mutableStateMapOf<String, Int>()
    private var pointsCallsLoaded = false
    // 声明在注册 listener 的 init 之前：回调可能在构造未完成时就到，
    // recordPaidCall 摸到的字段必须已初始化
    private var pointsCallsDate: String = LocalDate.now().toString()
    private val pointsCallsLock = Any()

    /**
     * HTTP 层付费请求回调（data/PaidCallCounter）：每发一个
     * api.vsaa.cn 请求回调一次，含后台服务取址/预取——原先只在
     * VM 入口计数，后台集少记、一次操作多请求也只记 1。
     * 回调在 HTTP 线程触发，recordPaidCall 内加锁串行。
     */
    private val paidCallListener: (String) -> Unit = { sourceKey ->
        recordPaidCall(sourceKey)
    }

    init {
        // 注册在计数状态字段声明之后：更早注册时若已有请求在飞，
        // 回调会摸到未初始化的 pointsCallsToday/settingsStore
        PaidCallCounter.listener = paidCallListener
        viewModelScope.launch {
            settingsStore.nightPauseFiredDate.collect { date ->
                if (date != null) nightPauseFiredDate = date
            }
        }
        viewModelScope.launch {
            settingsStore.pointsCallsRaw.collect { raw ->
                if (pointsCallsLoaded) return@collect
                pointsCallsLoaded = true
                val decoded = PointsCallCodec.decode(raw, LocalDate.now().toString())
                var hadPreLoadCalls = false
                var snapshot: Pair<String, Map<String, Int>> =
                    pointsCallsDate to emptyMap()
                synchronized(pointsCallsLock) {
                    // 落盘值加载完成前 HTTP 回调可能已记了几笔，
                    // 与落盘值相加合并，不整表覆盖丢计数
                    hadPreLoadCalls = pointsCallsToday.isNotEmpty()
                    val merged = decoded.toMutableMap()
                    pointsCallsToday.forEach { (k, v) ->
                        merged[k] = (merged[k] ?: 0) + v
                    }
                    pointsCallsToday.clear()
                    pointsCallsToday.putAll(merged)
                    snapshot = pointsCallsDate to pointsCallsToday.toMap()
                }
                // 加载前记的几笔此前没落盘（防覆盖已存计数），
                // 合并后整表补落盘一次
                if (hadPreLoadCalls) {
                    settingsStore.savePointsCalls(
                        PointsCallCodec.encode(snapshot.first, snapshot.second),
                    )
                }
            }
        }
    }

    /** 该源是否被省积分模式管住（开关开 + 付费标记） */
    fun pointsSaverApplies(source: InstalledSource?): Boolean =
        source != null && PointsSaver.applies(settings.pointsSaver, source.paid)

    /**
     * 付费计数落盘（跨天自动清零）：HTTP 层每发一个 vsaa 请求
     * 经 PaidCallCounter 回调到这里按源 +1，真实扣分口径。
     * 保存时读最新整表再写，多笔并发回调的落盘不互相覆盖回退。
     */
    private fun recordPaidCall(sourceKey: String) {
        if (sourceKey.isBlank()) return
        synchronized(pointsCallsLock) {
            val today = LocalDate.now().toString()
            // 日期已变（跨天未重启）：整表清零再计
            if (pointsCallsDate != today) {
                pointsCallsDate = today
                pointsCallsToday.clear()
            }
            pointsCallsToday[sourceKey] = (pointsCallsToday[sourceKey] ?: 0) + 1
        }
        viewModelScope.launch {
            // 初始落盘值还没加载合并前不落盘：此时内存只有本次启动后
            // 的几笔，整表写回会把已存计数覆盖丢掉；合并时统一补落盘
            if (!pointsCallsLoaded) return@launch
            val (date, snapshot) = synchronized(pointsCallsLock) {
                pointsCallsDate to pointsCallsToday.toMap()
            }
            settingsStore.savePointsCalls(PointsCallCodec.encode(date, snapshot))
        }
    }

    /**
     * VM 入口计数只留给「手动标记付费但脚本不走 vsaa」的源：
     * 这类源 HTTP 层不会回调，仍按一次操作记 1（旧口径）。
     * autoPaid 源（脚本调 vsaa）入口不再计数，避免与 HTTP 层
     * 按请求计数双计；其缓存命中/未发请求的操作也不再误记。
     * 例外：autoPaid 判定漏检（混淆域名没扫到）又手动标付费的
     * 源会入口+HTTP 双计，属判定漏检的已知代价，好过漏记。
     */
    private fun countPaidCall(source: InstalledSource) {
        if (!source.paid || source.autoPaid) return
        recordPaidCall(source.key)
    }

    /** 插件页手动改付费/免费标记（优先于脚本自动判定） */
    fun setSourcePaid(source: InstalledSource, paid: Boolean) {
        val override = if (paid) PointsSaver.OVERRIDE_PAID else PointsSaver.OVERRIDE_FREE
        val i = sources.indexOfFirst { it.key == source.key }
        if (i >= 0) {
            sources[i] = sources[i].copy(paid = paid, paidOverride = override)
        }
        viewModelScope.launch(Dispatchers.IO) {
            db.sourceDao().setPaidOverride(source.key, override)
        }
        maybeReloadHomeForce()
    }

    // ---- 追更（每天刷新书架前 N 本，书架显示更新集数）----
    val followStates = mutableStateMapOf<String, FollowState>()
    private var followLoaded = false
    private var followCheckedDate: String? = null
    private var followChecking = false

    init {
        viewModelScope.launch {
            settingsStore.followStateRaw.collect { raw ->
                if (followLoaded) return@collect
                followLoaded = true
                val (date, states) = FollowCodec.decode(raw)
                followCheckedDate = date
                followStates.clear(); followStates.putAll(states)
                maybeCheckFollowUpdates()
            }
        }
    }

    fun setFollowUpdateCount(count: Int) {
        updateSettings { it.copy(followUpdateCount = count) }
        // 改大数量当天可再刷一次新纳入的书
        followCheckedDate = null
        maybeCheckFollowUpdates()
    }

    /** 书架某本更新集数（0 不显示） */
    fun followNewCount(bookKey: String): Int = followStates[bookKey]?.newCount ?: 0

    fun maybeCheckFollowUpdates() {
        val count = settings.followUpdateCount
        if (count <= 0 || followChecking || !followLoaded) return
        val today = LocalDate.now().toString()
        if (followCheckedDate == today) return
        if (shelf.isEmpty() || sources.isEmpty()) return
        followChecking = true
        val targets = shelf.take(count)
        viewModelScope.launch {
            try {
                val next = followStates.toMutableMap()
                var anyChecked = false
                for (item in targets) {
                    val source = sourceByKey(item.sourceKey) ?: continue
                    if (!source.enabled) continue
                    // 省积分：付费插件不自动追更扣分
                    if (pointsSaverApplies(source)) continue
                    val known = next[item.key]?.knownCount
                        ?: item.chapterCount.takeIf { it > 0 } ?: 0
                    chaptersCache.remove(item.key)
                    val total = runCatching {
                        fetchDetail(item.toBook(), forceNetwork = true, priority = JsPriority.Low).second.size
                    }
                        .getOrNull() ?: continue
                    if (total > 0) { next[item.key] = FollowCodec.refreshed(known, total); anyChecked = true }
                }
                followStates.clear(); followStates.putAll(next)
                // 全被跳过/失败不算今日已查，启用源或联网恢复后可重试
                if (anyChecked) {
                    followCheckedDate = today
                    settingsStore.saveFollowState(FollowCodec.encode(today, next))
                }
            } finally {
                followChecking = false
            }
        }
    }

    // ---- 夜间暂停 / 儿童锁守卫 ----

    private fun nowMinuteOfDay(): Int {
        val t = LocalTime.now()
        return PlaybackGuard.minuteOfDay(t.hour, t.minute)
    }

    fun childLockedNow(): Boolean = settings.childLockEnabled &&
        PlaybackGuard.isChildLocked(
            nowMinuteOfDay(),
            PlaybackGuard.minuteOfDay(settings.childLockStartHour, settings.childLockStartMinute),
            PlaybackGuard.minuteOfDay(settings.childLockEndHour, settings.childLockEndMinute),
        )

    private fun childLockText(): String =
        "儿童锁时段（" + PlaybackGuard.fmtClock(
            settings.childLockStartHour, settings.childLockStartMinute,
        ) + " 至次日 " + PlaybackGuard.fmtClock(
            settings.childLockEndHour, settings.childLockEndMinute,
        ) + "）禁止播放"

    /** tick 里查夜间暂停到点/进入儿童锁：正在播就强制暂停并提示 */
    private fun checkPlaybackGuards() {
        if (!player.playing) return
        if (childLockedNow()) {
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            cancelPendingIntroSeek()
            controller.pause(); flushProgress()
            showSkipNotice(childLockText())
            return
        }
        if (settings.nightPauseEnabled) {
            val today = LocalDate.now().toString()
            val target = PlaybackGuard.minuteOfDay(
                settings.nightPauseHour, settings.nightPauseMinute,
            )
            if (nightPauseFiredDate != today &&
                PlaybackGuard.isNightPauseMinute(nowMinuteOfDay(), target)
            ) {
                nightPauseFiredDate = today
                viewModelScope.launch { settingsStore.saveNightPauseFiredDate(today) }
                pausedAtMs = System.currentTimeMillis()
                player = player.copy(playing = false)
                cancelPendingIntroSeek()
                controller.pause(); flushProgress()
                showSkipNotice(
                    "夜间暂停：已到 " + PlaybackGuard.fmtClock(
                        settings.nightPauseHour, settings.nightPauseMinute,
                    ),
                )
            }
        }
    }

    /** 付费源搜索结果缓存：key=sourceKey|关键词|页 -> (存入时刻, 结果) */
    private val paidSearchCache = mutableMapOf<String, Pair<Long, List<Book>>>()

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
        // 清缓存不删正在播的集：删了播放器读缓存 span 出错停播
        val keepKey = controller.currentMediaId ?: mediaKeyLoaded
        viewModelScope.launch {
            cacheUsageBytes = withContext(Dispatchers.IO) {
                prefetchManager.clearCache(keepKey)
            }
            prefetchStates.clear()
            downloadedStates.clear()
            manualDownloadKeys.clear()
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
        ),
    )

    /** 导入备份：书架/历史整体写回 Room，设置落盘；格式不对报错不半恢复（旧备份账号/等级字段忽略） */
    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val input = getApplication<Application>().contentResolver
                        .openInputStream(uri)
                        ?: throw IllegalArgumentException("读不到文件")
                    val text = String(
                        readBoundedBytes(input, 16 * 1024 * 1024, "备份文件过大，不像本软件的备份"),
                        Charsets.UTF_8,
                    )
                    Backup.decode(text)
                }
            }
            result.onSuccess { data ->
                // 事务恢复：中途失败整体回滚，不半毁现有书架/历史
                val restored = runCatching {
                    withContext(Dispatchers.IO) {
                        db.withTransaction {
                            db.shelfDao().deleteAll()
                            data.shelf.forEach { db.shelfDao().upsert(it) }
                            db.historyDao().deleteAll()
                            data.history.forEach { db.historyDao().upsert(it) }
                        }
                    }
                }
                if (restored.isFailure) {
                    backupMessage = "导入失败：${restored.exceptionOrNull()?.message}，原数据未动"
                    return@onSuccess
                }
                updateSettings { data.settings }
                backupMessage =
                    "已恢复：书架 ${data.shelf.size} 本、历史 ${data.history.size} 条、设置"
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
                "备份已导出（书架 ${shelf.size} 本、历史 ${history.size} 条、设置）"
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
    var updateApkUrl by mutableStateOf<String?>(null)
        private set
    var downloadingUpdate by mutableStateOf(false)
        private set
    private var updateAvailable: UpdateCheck.Result.Available? = null

    fun checkForUpdate() {
        if (checkingUpdate) return
        checkingUpdate = true
        updateMessage = "正在检查…"
        viewModelScope.launch {
            val result = UpdateCheck.check(appVersion)
            updateAvailable = result as? UpdateCheck.Result.Available
            updateApkUrl = updateAvailable?.apkUrl
            updateMessage = when (val r = result) {
                is UpdateCheck.Result.NotConfigured ->
                    "更新源未配置（仓库建好后接 Release 检查）"
                is UpdateCheck.Result.Latest -> "已是最新版本 ${r.currentVersion}"
                is UpdateCheck.Result.Available ->
                    "有新版本 ${r.latestVersion}（当前 ${r.currentVersion}）" +
                        (r.notes?.let { "：$it" } ?: "") +
                        if (r.apkUrl == null) "（更新源缺少校验信息，暂不能下载）" else ""
                is UpdateCheck.Result.Failed -> "检查失败：${r.message}"
            }
            checkingUpdate = false
        }
    }

    /**
     * 下载新版：App 内下载并校验 SHA-256/包名/版本/签名者（见
     * UpdateCheck.downloadAndVerify），全过才交系统安装器；
     * 不再把链接交浏览器下载（下完无从校验）。
     */
    fun downloadUpdate() {
        val available = updateAvailable ?: return
        if (downloadingUpdate) return
        downloadingUpdate = true
        updateMessage = "正在下载新版 ${available.latestVersion}…"
        viewModelScope.launch {
            val app = getApplication<Application>()
            when (val r = UpdateCheck.downloadAndVerify(app, available)) {
                is UpdateCheck.DownloadResult.Verified -> {
                    updateMessage = "校验通过，正在打开安装…"
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            app, "${app.packageName}.fileprovider", r.file,
                        )
                        app.startActivity(
                            Intent(Intent.ACTION_VIEW)
                                .setDataAndType(
                                    uri,
                                    "application/vnd.android.package-archive",
                                )
                                .addFlags(
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_ACTIVITY_NEW_TASK,
                                ),
                        )
                    }.onFailure {
                        updateMessage = "打开安装失败，允许本应用安装应用后重试"
                    }
                }
                is UpdateCheck.DownloadResult.Failed -> updateMessage = r.message
            }
            downloadingUpdate = false
        }
    }

    // ---- 源（导入落盘 + Room 恢复）----
    val sources = mutableStateListOf<InstalledSource>()

    /** Room 源列表是否已恢复完：未完首页显示加载中，不误报「还没添加源」 */
    var sourcesLoaded by mutableStateOf(false)
        private set
    var importMessage by mutableStateOf<String?>(null)
        private set

    /** 插件导入/更新/同步进行中（批量时防重复点，界面禁用入口并显示进度） */
    var importingPlugins by mutableStateOf(false)
        private set

    /** 已保存的 MusicFree 订阅（只有名称/域名/同步时间，完整链接在 SourceData 加密区） */
    val subscriptions = mutableStateListOf<MusicFreeSubscription>()

    fun refreshSubscriptions() {
        subscriptions.clear()
        subscriptions.addAll(SourceData.subscriptions())
    }

    init {
        refreshSubscriptions()
    }

    /** 当前源 key（Room sources.isCurrent 持久化，重启恢复） */
    var currentSourceKey by mutableStateOf<String?>(null)
        private set

    /** 生效的当前源：选中的源被停用时回退到第一个启用的源 */
    val currentSource: InstalledSource?
        get() = sources.firstOrNull { it.key == currentSourceKey && it.enabled && !it.isRadio }
            ?: sources.firstOrNull { it.enabled && !it.isRadio }

    fun sourceByKey(key: String): InstalledSource? =
        sources.firstOrNull { it.key == key }

    /**
     * 插件拖动排序落盘（插件管理页长按拖动松手时调用）：
     * 先按新序更新内存列表（聚合搜索/换源候选立即跟随），
     * 再逐行写 Room sortOrder，重启后 observeSources 按 sortOrder 恢复。
     */
    fun reorderSources(keysInOrder: List<String>) {
        val orderedKeys = SourceOrder.applyOrder(sources.map { it.key }, keysInOrder)
        if (orderedKeys == sources.map { it.key }) return
        val byKey = sources.associateBy { it.key }
        val reordered = orderedKeys.mapIndexed { index, key ->
            byKey.getValue(key).copy(sortOrder = index)
        }
        sources.clear()
        sources.addAll(reordered)
        viewModelScope.launch(Dispatchers.IO) {
            reordered.forEach { db.sourceDao().setSortOrder(it.key, it.sortOrder) }
        }
    }

    /** 包文件解析缓存：packagePath -> 包内全部源（同包多源共用，避免 Flow 每次重解析） */
    private val parsedPackageCache = mutableMapOf<String, List<InstalledSource>>()

    init {
        viewModelScope.launch {
            db.sourceDao().observeSources().collect { entities ->
                // 快路径：只是启停/当前源/排序/付费标记变了（插件页点开关
                // 就走这条），原地补丁现有源，不全量恢复+clear/addAll
                // 整表重组——此前每点一次开关全表重建，插件页卡、开关
                // 像点不动（2026-12-28 用户「卡，点不了关闭」）。
                if (sourcesLoaded && sources.size == entities.size &&
                    sources.map { it.key }.toSet() == entities.map { it.key }.toSet() &&
                    entities.all { e ->
                        val cur = sources.first { it.key == e.key }
                        cur.version == e.version && cur.packagePath == e.packagePath &&
                            cur.name == e.name && cur.format == e.format &&
                            cur.srcUrl == e.srcUrl
                    }
                ) {
                    entities.forEach { e ->
                        val i = sources.indexOfFirst { it.key == e.key }
                        val cur = sources[i]
                        val patched = cur.copy(
                            enabled = e.enabled,
                            sortOrder = e.sortOrder,
                            autoPaid = e.autoPaid,
                            paidOverride = e.paidOverride,
                            paid = PointsSaver.effectivePaid(e.autoPaid, e.paidOverride),
                        )
                        if (patched != cur) sources[i] = patched
                    }
                    // 排序变化才重排顺序（拖动落盘），启停不动列表结构
                    val ordered = entities.sortedBy { it.sortOrder }.map { it.key }
                    if (ordered != sources.map { it.key }) {
                        val byKey = sources.associateBy { it.key }
                        sources.clear()
                        sources.addAll(ordered.mapNotNull { byKey[it] })
                    }
                    currentSourceKey = entities.firstOrNull { it.isCurrent }?.key
                        ?: currentSourceKey
                    maybeReloadHome()
                    return@collect
                }
                // 单源恢复失败只退占位源；先赋值源列表再找回用户变量，
                // 找回整体兜底——任何一步异常都不许杀进程/清空源列表
                // （v1.0.78：找回在赋值前抛错，首页空源后闪退）。
                val restored = withContext(Dispatchers.IO) {
                    restoreEachSafely(entities, ::restoreSource, ::placeholderSource)
                }
                assignSourcesThenRecover(
                    restored,
                    assign = { list ->
                        sources.clear(); sources.addAll(list)
                        sourcesLoaded = true
                        currentSourceKey = entities.firstOrNull { it.isCurrent }?.key
                            ?: currentSourceKey?.takeIf { key ->
                                entities.any { it.key == key }
                            }
                    },
                    recover = { restored -> recoverLostUserVariables(restored) },
                )
                restored.forEach { runCatching { refreshSourceAccount(it) } }
                maybeReloadHome()
                maybeCheckFollowUpdates()
            }
        }
    }

    /**
     * 由 Room 行重建 InstalledSource：manifest/module/scriptPath 以包文件
     * 重新 parse 为准（scriptPath 随包重建，实体里也存了一份备查）；
     * 包文件丢失/损坏时退回占位源（列表里还能启停/删除，取书时报错提示重导入）。
     */
    /**
     * 已更新丢变量的找回：只认同 sourceKey 自己的旧变量名，
     * 启动时迁回当前声明；同名其他插件不找回（防冒名继承密钥）。
     */
    private fun recoverLostUserVariables(restored: List<InstalledSource>) {
        restored.filter { it.format == "musicfree" }.forEach { source ->
            val declared = source.module.extensions?.settings ?: return@forEach
            if (declared.isEmpty()) return@forEach
            val own = SourceData.settingValuesFor(source.key)
            if (declared.all { !own[it.key].isNullOrBlank() }) return@forEach
            // 同源旧变量名（变量改名）
            val candidates = mutableListOf<Pair<List<io.github.aaa0820.audiobook.source.SourceSetting>, Map<String, String>>>()
            candidates += declared.map {
                it.copy(key = it.key)
            } to own
            candidates += own.keys.map { k ->
                io.github.aaa0820.audiobook.source.SourceSetting(
                    key = k, title = k, type = "text",
                    secret = k.lowercase().contains("key"),
                )
            } to own
            // 安全口径：只找回同 sourceKey 自己的旧变量（变量改名）。
            // 同名其他插件/孤儿存储按名字找回会让冒名插件静默继承
            // API Key/Cookie，不再做（2026-12-29 逻辑审计）。
            candidates.forEach { (oldDeclared, oldStored) ->
                preservedUserVariableValues(
                    oldDeclared, oldStored, declared,
                    SourceData.settingValuesFor(source.key),
                ).forEach { (settingKey, value) ->
                    val d = declared.firstOrNull { it.key == settingKey }
                    SourceData.setSettingValue(
                        source.key, settingKey, value,
                        secret = d?.secret == true || d?.type == "password",
                    )
                }
            }
        }
    }

    private fun restoreSource(entity: SourceEntity): InstalledSource {
        if (entity.format == "musicfree") return restoreMusicFreeSource(entity)
        val fromPackage = parsedPackageCache[entity.packagePath]
            ?: runCatching {
                val bytes = File(entity.packagePath).readBytes()
                YqpParser.toInstalledSources(YqpParser.parse(bytes), entity.packagePath)
            }.getOrNull()?.also { parsedPackageCache[entity.packagePath] = it }
        val match = fromPackage?.firstOrNull { it.key == entity.key }
        if (match != null) {
            val autoPaid = entity.autoPaid || detectPaidInPackage(entity.packagePath)
            return match.copy(
                enabled = entity.enabled,
                format = entity.format,
                capabilities = yqpCapabilities(
                    hasCategories = match.module.categories.isNotEmpty(),
                ),
                description = entity.description ?: match.manifest.description,
                srcUrl = entity.srcUrl,
                paid = PointsSaver.effectivePaid(autoPaid, entity.paidOverride),
                autoPaid = autoPaid,
                paidOverride = entity.paidOverride,
                sortOrder = entity.sortOrder,
            )
        }
        return placeholderSource(entity)
    }

    /**
     * 占位源：包文件丢失/损坏或单源恢复异常时退回此源（列表里还能
     * 启停/删除/填用户变量，取书时报错提示重导入），不拖死全部源。
     * MusicFree 保留 format/能力/用户变量声明，与正常恢复口径一致。
     */
    private fun placeholderSource(entity: SourceEntity): InstalledSource {
        return InstalledSource(
            key = entity.key,
            pluginId = entity.pluginId,
            moduleId = entity.moduleId,
            name = entity.name,
            version = entity.version,
            author = entity.author,
            isJavascript = entity.format == "musicfree" || entity.runtime == "javascript",
            enabled = entity.enabled,
            packagePath = entity.packagePath,
            manifest = YqpManifest(
                id = entity.pluginId, name = entity.name, version = entity.version,
                author = entity.author,
                description = entity.description,
                enabledByDefault = entity.enabled,
                updateManifestUrl = if (entity.format == "musicfree") {
                    entity.srcUrl
                } else {
                    null
                },
                modules = if (entity.format == "musicfree") {
                    listOf(entity.moduleId)
                } else {
                    emptyList()
                },
                rawJson = entity.manifestJson,
                // 包文件丢了也保留 type/capabilities 约束（电台不进听书链路等）
                type = YqpParser.manifestMetaFromJson(entity.manifestJson).type,
                downloadAllowed = YqpParser.manifestMetaFromJson(entity.manifestJson)
                    .downloadAllowed,
                prefetchAllowed = YqpParser.manifestMetaFromJson(entity.manifestJson)
                    .prefetchAllowed,
            ),
            module = YqpModule(
                id = entity.moduleId, name = entity.name, baseUrl = null,
                headers = emptyMap(),
                isJavascript = entity.format == "musicfree" ||
                    entity.runtime == "javascript",
                script = null,
                categories = if (entity.format == "musicfree" &&
                    "推荐" in entity.capabilities.split(',')
                ) {
                    listOf(DiscoverCategory("recommend", "推荐"))
                } else {
                    emptyList()
                },
                allowedHttpHosts = emptyList(),
                rawJson = entity.moduleJson,
                extensions = if (entity.format == "musicfree") {
                    RumiExtensions(
                        settings = runCatching {
                            decodeUserVariables(entity.moduleJson)
                        }.getOrDefault(emptyList()),
                    )
                } else {
                    null
                },
            ),
            scriptPath = if (entity.format == "musicfree") null else entity.scriptPath,
            format = entity.format,
            capabilities = entity.capabilities.split(',')
                .filter { it.isNotEmpty() && it != "字幕" && it != "歌词" }
                .ifEmpty {
                    if (entity.format == "musicfree") {
                        emptyList()
                    } else {
                        yqpCapabilities(hasCategories = false)
                    }
                },
            description = entity.description,
            srcUrl = entity.srcUrl,
            paid = PointsSaver.effectivePaid(entity.autoPaid, entity.paidOverride),
            autoPaid = entity.autoPaid,
            paidOverride = entity.paidOverride,
            sortOrder = entity.sortOrder,
        )
    }

    /**
     * 扫描插件包/脚本是否调用 vsaa 付费接口（只匹配域名标记，
     * 不读不存密钥；.yqp 为 zip，脚本明文可直接扫字节串）。
     * 旧装插件 autoPaid 未落库时靠此补判定，文件读不到按免费。
     */
    private val paidDetectCache = mutableMapOf<String, Boolean>()
    private fun detectPaidInPackage(packagePath: String): Boolean {
        val file = File(packagePath)
        val stamp = "$packagePath|${file.lastModified()}|${file.length()}"
        paidDetectCache[stamp]?.let { return it }
        val result = runCatching {
            PointsSaver.detectPaidPlugin(String(file.readBytes(), Charsets.ISO_8859_1))
        }.getOrDefault(false)
        paidDetectCache[stamp] = result
        return result
    }

    /**
     * MusicFree 源恢复：不重跑 probe（贵），capabilities/description/srcUrl
     * 取实体列，userVariables 从 moduleJson（JSON 数组）重建 settings，
     * manifest/module 合成（有推荐能力才给「推荐」分类；allowedHttpHosts
     * 放行由运行时处理）。脚本本体在 packagePath（filesDir/musicfree/ 下的 .js 文件）。
     */
    private fun restoreMusicFreeSource(entity: SourceEntity): InstalledSource {
        val capabilities = entity.capabilities.split(',')
            .filter { it.isNotEmpty() && it != "歌词" }
        val userVariables = decodeUserVariables(entity.moduleJson)
        val autoPaid = entity.autoPaid || detectPaidInPackage(entity.packagePath)
        return InstalledSource(
            key = entity.key,
            pluginId = entity.pluginId,
            moduleId = entity.moduleId,
            name = entity.name,
            version = entity.version,
            author = entity.author,
            isJavascript = true,
            enabled = entity.enabled,
            packagePath = entity.packagePath,
            scriptPath = null,
            manifest = YqpManifest(
                id = entity.pluginId, name = entity.name, version = entity.version,
                author = entity.author,
                description = entity.description,
                enabledByDefault = entity.enabled,
                updateManifestUrl = entity.srcUrl,
                modules = listOf(entity.moduleId),
                rawJson = entity.manifestJson,
            ),
            module = YqpModule(
                id = entity.moduleId, name = entity.name, baseUrl = null,
                headers = emptyMap(), isJavascript = true,
                script = null,
                categories = if ("推荐" in capabilities) {
                    listOf(DiscoverCategory("recommend", "推荐"))
                } else {
                    emptyList()
                },
                allowedHttpHosts = emptyList(),
                rawJson = entity.moduleJson,
                extensions = RumiExtensions(settings = userVariables),
            ),
            format = "musicfree",
            capabilities = capabilities,
            description = entity.description,
            srcUrl = entity.srcUrl,
            paid = PointsSaver.effectivePaid(autoPaid, entity.paidOverride),
            autoPaid = autoPaid,
            paidOverride = entity.paidOverride,
            sortOrder = entity.sortOrder,
        )
    }

    /**
     * 导入 .yqp：读字节 -> 解析校验 -> 包落盘 filesDir/sources/<内容hash>.yqp
     * （一包多源共用同一文件，hash 命名防不同包互相覆盖）-> Room upsert
     * （同 key 覆盖更新版本/脚本，保留原 enabled 与当前源标记）。
     */
    fun importYqp(uri: Uri) {
        if (importingPlugins) return
        importingPlugins = true
        importMessage = "正在导入插件…"
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val input = app.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("读不到文件")
                    val bytes = readBoundedBytes(
                        input, 32 * 1024 * 1024, "插件包过大，不像 .yqp 文件",
                    )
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
                    // 新源缀在现有顺序后面，更新已有源保留用户拖好的位置
                    var nextSortOrder =
                        (existing.values.maxOfOrNull { it.sortOrder } ?: -1) + 1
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
                                format = "yqp",
                                capabilities = yqpCapabilities(
                                    hasCategories = s.module.categories.isNotEmpty(),
                                ).joinToString(","),
                                description = s.manifest.description,
                                srcUrl = s.manifest.updateManifestUrl,
                                // 按模块判定：合包一个付费模块不连累免费模块
                                autoPaid = s.autoPaid,
                                paidOverride = old?.paidOverride
                                    ?: PointsSaver.OVERRIDE_AUTO,
                                sortOrder = old?.sortOrder ?: nextSortOrder++,
                                installedAt = old?.installedAt ?: now,
                                updatedAt = now,
                            ),
                        )
                    }
                    // 合包对账：同 pluginId 旧模块不在新包里 = 上游已移除
                    // （如听友移出 v1.1.2），删行防旧源残留可用
                    val installedKeys = installed.map { it.key }.toSet()
                    val installedPluginIds = installed.map { it.pluginId }.toSet()
                    existing.values.filter {
                        it.pluginId in installedPluginIds && it.key !in installedKeys
                    }.forEach { stale -> db.sourceDao().delete(stale.key) }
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
            importingPlugins = false
            result.onSuccess { installed ->
                // 导入/更新源：失效该源旧地址与章节缓存，否则更新后仍拿旧坏地址播
                installed.forEach { s ->
                    prefetchManager.invalidateResolvedForSource(s.key)
                    chaptersCache.keys.removeAll { it.startsWith("${s.key}|") }
                    viewModelScope.launch(Dispatchers.IO) { detailDiskCache.removeBySource(s.key) }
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
        // 电台插件不进听书链路，不能设为当前听书源
        if (sources.firstOrNull { it.key == key }?.isRadio == true) return
        // 选了其他源：首页切回该源发现（内置喜马让位，源胶囊可切回）
        homeBuiltinXimalaya = false
        val i = sources.indexOfFirst { it.key == key }
        if (i >= 0 && !sources[i].enabled) setSourceEnabled(key, true)
        currentSourceKey = key
        viewModelScope.launch(Dispatchers.IO) { db.sourceDao().setCurrent(key) }
        maybeReloadHome()
    }

    fun deleteSource(key: String) {
        invalidateSourceCaches(key)
        viewModelScope.launch { withContext(Dispatchers.IO) { deleteSourceInternal(key) } }
    }

    private fun invalidateSourceCaches(key: String) {
        prefetchManager.invalidateResolvedForSource(key)
        chaptersCache.keys.removeAll { it.startsWith("$key|") }
        viewModelScope.launch(Dispatchers.IO) { detailDiskCache.removeBySource(key) }
    }

    /** 批量管理：多选启停 */
    fun setSourcesEnabled(keys: Collection<String>, enabled: Boolean) {
        keys.forEach { key ->
            val i = sources.indexOfFirst { it.key == key }
            if (i >= 0) sources[i] = sources[i].copy(enabled = enabled)
        }
        viewModelScope.launch(Dispatchers.IO) {
            keys.forEach { db.sourceDao().setEnabled(it, enabled) }
        }
        maybeReloadHome()
    }

    /** 批量管理：多选删除 */
    fun deleteSources(keys: Collection<String>) {
        keys.forEach { invalidateSourceCaches(it) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { keys.forEach { deleteSourceInternal(it) } }
        }
    }

    private suspend fun deleteSourceInternal(key: String) {
        val entity = db.sourceDao().get(key) ?: return
        db.sourceDao().delete(key)
        // 该文件再无其他源引用时删文件（.yqp 包多源共用；MusicFree .js 一源一文件）
        if (db.sourceDao().countByPackage(entity.packagePath) == 0) {
            runCatching { File(entity.packagePath).delete() }
            if (entity.format != "musicfree") {
                parsedPackageCache.remove(entity.packagePath)
            }
        }
        // 删的是当前源：顺延第一个启用的源为当前源
        if (entity.isCurrent) {
            val remaining = db.sourceDao().getAll()
            val next = remaining.firstOrNull { it.enabled }
                ?: remaining.firstOrNull()
            next?.let { db.sourceDao().setCurrent(it.key) }
        }
    }

    // ---- MusicFree 插件（订阅 / 单链接 / 本地 .js·.json，运行时见 MusicFreeEngine）----

    private val pluginHttpClient by lazy {
        okhttp3.OkHttpClient.Builder()
            // 内网阻断 DNS：订阅/插件链接不许打局域网（DNS 重绑定同样拦）；
            // 明文 http 保留（现有订阅可能还是 http，用户未拍板禁明文）
            .dns(guardedDns())
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** 导入类任务统一入口：防重复点、进度/结果走 importMessage、失败转中文 */
    private fun runPluginTask(startMessage: String, block: suspend () -> String) {
        if (importingPlugins) return
        importingPlugins = true
        importMessage = startMessage
        viewModelScope.launch {
            try {
                importMessage = withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                importMessage = "操作失败：${pluginErrorText(e)}"
            } finally {
                importingPlugins = false
                refreshSubscriptions()
            }
        }
    }

    /** 导入失败文案：中文原样，英文/网络异常翻成人话，不透传英文、不带链接 */
    private fun pluginErrorText(e: Throwable): String {
        val msg = e.message?.takeIf { it.isNotBlank() }
        return when {
            e is java.net.UnknownHostException -> "网络不通，检查网络后重试"
            e is java.net.SocketTimeoutException -> "请求超时，稍后重试"
            e is javax.net.ssl.SSLException -> "链接安全校验失败，检查链接后重试"
            msg == null -> "请求失败，稍后重试"
            // 异常信息可能带完整链接（订阅链接含密钥），一律不透传
            msg.contains("http://") || msg.contains("https://") ->
                "请求失败，检查网络或链接后重试"
            msg.any { it.code in 0x4E00..0x9FFF } -> msg
            msg.contains("403") -> "站点拒绝访问（403），检查链接后重试"
            msg.contains("404") -> "找不到内容（404），链接可能已失效"
            else -> "请求失败，检查网络或链接后重试"
        }
    }

    /**
     * 有界读流：超过 [maxBytes] 立即抛中文错，不全量读入内存
     * （导入文件/备份/封面共用，防异常大文件撑爆）。
     */
    private fun readBoundedBytes(
        input: java.io.InputStream,
        maxBytes: Int,
        tooLargeMessage: String,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        input.use {
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > maxBytes) {
                    throw IllegalStateException(tooLargeMessage)
                }
            }
        }
        return out.toByteArray()
    }

    /**
     * 同步下载文本（IO 线程调用）：移动端 UA、限大小、失败抛中文错。
     * 报错不带完整链接（订阅链接可能含密钥）。
     */
    private fun downloadPluginText(url: String, maxBytes: Int = 4 * 1024 * 1024): String {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            throw IllegalArgumentException("链接不对，要以 http:// 或 https:// 开头")
        }
        val request = okhttp3.Request.Builder()
            .url(clean)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
            )
            .header("Accept", "*/*")
            .build()
        pluginHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(
                    "下载失败（HTTP ${response.code}），检查链接后重试",
                )
            }
            val body = response.body
                ?: throw IllegalStateException("下载内容为空，检查链接后重试")
            val bytes = body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > maxBytes) {
                        throw IllegalStateException("下载内容太大，不像插件文件")
                    }
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) {
                throw IllegalStateException("下载内容为空，检查链接后重试")
            }
            return String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        }
    }

    private data class MusicFreeInstallResult(
        val key: String,
        val name: String,
        val enabled: Boolean,
        val isUpdate: Boolean,
    )

    /**
     * 安装一个 MusicFree 插件脚本（IO 线程）：probe 探测元信息 -> 落盘
     * filesDir/musicfree/<platform 安全文件名>.js -> Room upsert。
     * 同 platform 覆盖更新，保留 enabled/isCurrent；新装按偏好默认关
     * 央视/百家/新闻联播。fallbackSrcUrl 只在插件没声明 srcUrl 且链接
     * 不带查询参数时存（带参数的链接可能含密钥，不进 Room 明文）。
     */
    private suspend fun installMusicFreeScript(
        script: String,
        fallbackSrcUrl: String?,
        displayNameHint: String?,
        expectedPlatform: String? = null,
    ): MusicFreeInstallResult {
        val meta = MusicFreeEngine.probe(script)
        val platform = meta.platform.trim()
        if (platform.isEmpty()) {
            throw IllegalStateException("插件没声明 platform，无法导入")
        }
        if (expectedPlatform != null && platform != expectedPlatform) {
            throw IllegalStateException("更新的插件与原插件不一致，已跳过")
        }
        val app = getApplication<Application>()
        val dir = File(app.filesDir, "musicfree").apply { mkdirs() }
        val file = File(dir, "${safeMusicFreeFileName(platform)}.js")
        file.writeText(script, Charsets.UTF_8)
        val key = "musicfree/$platform"
        // 更新保留用户变量：同 platform 优先；platform 改名时按同更新地址/
        // 同名（去「卍-」等前缀）兜底找旧插件，否则已填的 API Key 会丢
        val allExisting = db.sourceDao().getAll()
            .filter { it.format == "musicfree" }
        val old = allExisting.firstOrNull { it.key == key }
            ?: allExisting.firstOrNull { entity ->
                val url = meta.srcUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: fallbackSrcUrl?.trim()?.takeIf { it.isNotEmpty() }
                url != null && entity.srcUrl == url
            }
            ?: allExisting.firstOrNull { entity ->
                val names = listOfNotNull(displayNameHint, platform)
                    .map(::normalizePluginName).filter { it.isNotEmpty() }
                normalizePluginName(entity.name) in names ||
                    normalizePluginName(entity.pluginId) in names
            }
        val oldDeclared = old?.let { decodeUserVariables(it.moduleJson) }
            ?: emptyList()
        val oldStored = old?.let { SourceData.settingValuesFor(it.key) }
            ?: emptyMap()
        val enabled = old?.enabled
            ?: !isDefaultDisabledPlugin(displayNameHint ?: platform, platform)
        val now = System.currentTimeMillis()
        val srcUrl = meta.srcUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackSrcUrl?.trim()?.takeIf {
                it.isNotEmpty() && !it.contains('?')
            }
            ?: old?.srcUrl
        val metaJson = org.json.JSONObject()
            .put("platform", platform)
            .put("version", meta.version)
            .put("author", meta.author ?: org.json.JSONObject.NULL)
            .put("description", meta.description ?: org.json.JSONObject.NULL)
            .put("srcUrl", srcUrl ?: org.json.JSONObject.NULL)
            .put(
                "capabilities",
                org.json.JSONArray(meta.capabilities),
            )
            .put(
                "supportedSearchType",
                org.json.JSONArray(meta.supportedSearchType ?: emptyList<String>()),
            )
            .put(
                "defaultSearchType",
                meta.defaultSearchType ?: org.json.JSONObject.NULL,
            )
            .toString()
        db.sourceDao().upsert(
            SourceEntity(
                key = key,
                pluginId = platform,
                moduleId = platform,
                name = platform,
                version = meta.version?.takeIf { it.isNotBlank() } ?: "未知版本",
                author = meta.author?.takeIf { it.isNotBlank() },
                runtime = "javascript",
                enabled = enabled,
                isCurrent = old?.isCurrent ?: false,
                packagePath = file.absolutePath,
                scriptPath = null,
                manifestJson = metaJson,
                moduleJson = encodeUserVariables(meta.userVariables),
                format = "musicfree",
                capabilities = meta.capabilities.joinToString(","),
                description = meta.description?.takeIf { it.isNotBlank() },
                srcUrl = srcUrl,
                autoPaid = PointsSaver.detectPaidPlugin(script),
                paidOverride = old?.paidOverride ?: PointsSaver.OVERRIDE_AUTO,
                // 更新保留用户拖好的位置，新装缀在最后
                sortOrder = old?.sortOrder ?: (db.sourceDao().maxSortOrder() + 1),
                installedAt = old?.installedAt ?: now,
                updatedAt = now,
            ),
        )
        // 覆盖声明后把旧用户变量迁回来（同key/同标题/唯一密钥变量，
        // 含旧版声明默认值）；已填的新值不覆盖，密钥加密落盘
        if (old != null) {
            val preserved = preservedUserVariableValues(
                oldDeclared = oldDeclared,
                oldStored = oldStored,
                newDeclared = meta.userVariables,
                newStored = SourceData.settingValuesFor(key),
            )
            preserved.forEach { (settingKey, value) ->
                val declared = meta.userVariables.firstOrNull { it.key == settingKey }
                SourceData.setSettingValue(
                    key, settingKey, value,
                    secret = declared?.secret == true ||
                        declared?.type == "password",
                )
            }
            // platform 改名：旧行已被新行取代，删旧行免得列表留重复源
            if (old.key != key) {
                db.sourceDao().delete(old.key)
                if (db.sourceDao().countByPackage(old.packagePath) == 0 &&
                    old.packagePath != file.absolutePath
                ) {
                    runCatching { File(old.packagePath).delete() }
                }
            }
        }
        return MusicFreeInstallResult(
            key = key, name = platform, enabled = enabled, isUpdate = old != null,
        )
    }

    /** 批量安装后收尾：失效缓存、没当前源时选第一个启用源（主线程调用） */
    private suspend fun finishPluginInstalls(results: List<MusicFreeInstallResult>) {
        results.forEach { invalidateSourceCaches(it.key) }
        if (playerBook?.sourceKey in results.map { it.key }.toSet()) {
            mediaKeyLoaded = null
        }
        val all = db.sourceDao().getAll()
        if (all.none { it.isCurrent }) {
            // 只把启用中的插件设为当前源（默认关的央视类不抢当前源）
            results.firstOrNull { it.enabled }
                ?.let { db.sourceDao().setCurrent(it.key) }
        }
    }

    private data class BatchInstallOutcome(
        val successes: List<MusicFreeInstallResult>,
        /** 失败名单：插件名（原因） */
        val failures: List<String>,
    )

    /** 逐个下载+安装订阅里的插件，单失败不拖垮整批（IO 线程） */
    private suspend fun installSubscriptionPlugins(
        plugins: List<SubscriptionPlugin>,
        progressLabel: String,
    ): BatchInstallOutcome {
        val successes = mutableListOf<MusicFreeInstallResult>()
        val failures = mutableListOf<String>()
        plugins.forEachIndexed { index, plugin ->
            importMessage = "$progressLabel（${index + 1}/${plugins.size}）：${plugin.name}"
            try {
                val script = downloadPluginText(plugin.url)
                successes += installMusicFreeScript(
                    script = script,
                    fallbackSrcUrl = plugin.url,
                    displayNameHint = plugin.name,
                )
            } catch (e: Exception) {
                failures += "${plugin.name}（${pluginErrorText(e)}）"
            }
        }
        return BatchInstallOutcome(successes, failures)
    }

    private fun batchResultText(
        action: String,
        outcome: BatchInstallOutcome,
    ): String = buildString {
        append("${action}完成：成功 ${outcome.successes.size} 个")
        if (outcome.failures.isNotEmpty()) {
            append("，失败 ${outcome.failures.size} 个")
        }
        val disabled = outcome.successes.filter { !it.enabled }
        if (disabled.isNotEmpty()) {
            append("；默认未启用：${disabled.joinToString("、") { it.name }}")
        }
        if (outcome.failures.isNotEmpty()) {
            append("；失败名单：${outcome.failures.joinToString("、")}")
        }
    }

    /**
     * 订阅链接批量导入：下载订阅 JSON -> 逐个下载 .js 安装 -> 报数。
     * 订阅链接加密保存（SourceData）供同步，不进 Room/日志/界面。
     */
    fun importMusicFreeSubscription(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) {
            importMessage = "先粘贴订阅链接"
            return
        }
        runPluginTask("正在下载订阅…") {
            val plugins = parseSubscriptionJson(downloadPluginText(clean))
            // 先加密保存再批量装：中途失败也能在订阅源管理里同步重试
            SourceData.saveSubscription(clean)
            val outcome = installSubscriptionPlugins(plugins, "正在导入插件")
            SourceData.touchSubscription(
                subscriptionIdOf(clean), System.currentTimeMillis(),
            )
            withContext(Dispatchers.Main) { finishPluginInstalls(outcome.successes) }
            batchResultText("订阅导入", outcome)
        }
    }

    /** 单个插件 .js 链接导入 */
    fun importMusicFreeUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) {
            importMessage = "先粘贴插件链接"
            return
        }
        runPluginTask("正在下载插件…") {
            val script = downloadPluginText(clean)
            val result = installMusicFreeScript(
                script = script, fallbackSrcUrl = clean, displayNameHint = null,
            )
            withContext(Dispatchers.Main) { finishPluginInstalls(listOf(result)) }
            if (result.isUpdate) {
                "已更新插件：${result.name}"
            } else {
                "已导入插件：${result.name}" +
                    if (result.enabled) "" else "（默认未启用，可在列表里打开）"
            }
        }
    }

    /** 本地文件入口：按扩展名/内容嗅探分流 .yqp / .js / .json 订阅 */
    fun importPluginFile(uri: Uri) {
        if (importingPlugins) return
        viewModelScope.launch {
            val kind = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val head = app.contentResolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(8192)
                        val read = input.read(buffer)
                        if (read <= 0) ByteArray(0) else buffer.copyOf(read)
                    } ?: ByteArray(0)
                    sniffPluginFile(displayNameOf(uri), head)
                }.getOrDefault(PluginFileKind.Unknown)
            }
            when (kind) {
                PluginFileKind.Yqp -> importYqp(uri)
                PluginFileKind.MusicFreeJs, PluginFileKind.SubscriptionJson ->
                    importMusicFreeFile(uri)
                PluginFileKind.Unknown ->
                    importMessage = "认不出这个文件，只支持 .yqp / .js / .json 订阅文件"
            }
        }
    }

    /** 本地 MusicFree 文件：.js 单插件；.json 订阅文件按订阅批量（插件仍下载） */
    fun importMusicFreeFile(uri: Uri) {
        runPluginTask("正在读取文件…") {
            val app = getApplication<Application>()
            val input = app.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("读不到文件")
            val bytes = readBoundedBytes(
                input, 4 * 1024 * 1024, "文件太大，不像插件文件",
            )
            val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            when (sniffPluginFile(displayNameOf(uri), bytes)) {
                PluginFileKind.SubscriptionJson -> {
                    val plugins = parseSubscriptionJson(text)
                    val outcome = installSubscriptionPlugins(plugins, "正在导入插件")
                    withContext(Dispatchers.Main) {
                        finishPluginInstalls(outcome.successes)
                    }
                    batchResultText("订阅文件导入", outcome)
                }
                else -> {
                    val result = installMusicFreeScript(
                        script = text, fallbackSrcUrl = null, displayNameHint = null,
                    )
                    withContext(Dispatchers.Main) { finishPluginInstalls(listOf(result)) }
                    if (result.isUpdate) {
                        "已更新插件：${result.name}"
                    } else {
                        "已导入插件：${result.name}" +
                            if (result.enabled) "" else "（默认未启用，可在列表里打开）"
                    }
                }
            }
        }
    }

    private fun displayNameOf(uri: Uri): String? {
        val app = getApplication<Application>()
        return runCatching {
            app.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    /** 更新全部有 srcUrl 的 MusicFree 插件（逐个重拉，报数） */
    fun updatePlugins() {
        val targets = sources.filter {
            it.format == "musicfree" && !it.srcUrl.isNullOrBlank()
        }
        if (targets.isEmpty()) {
            importMessage = "没有可更新的插件（插件没声明更新地址）"
            return
        }
        runPluginTask("正在更新插件…") {
            val successes = mutableListOf<MusicFreeInstallResult>()
            val failures = mutableListOf<String>()
            targets.forEachIndexed { index, source ->
                importMessage =
                    "正在更新插件（${index + 1}/${targets.size}）：${source.name}"
                try {
                    val script = downloadPluginText(source.srcUrl!!)
                    successes += installMusicFreeScript(
                        script = script,
                        fallbackSrcUrl = source.srcUrl,
                        displayNameHint = source.name,
                        expectedPlatform = source.pluginId,
                    )
                } catch (e: Exception) {
                    failures += "${source.name}（${pluginErrorText(e)}）"
                }
            }
            withContext(Dispatchers.Main) { finishPluginInstalls(successes) }
            batchResultText("插件更新", BatchInstallOutcome(successes, failures))
        }
    }

    /** 更新单个插件（详情区「更新」） */
    fun updatePlugin(key: String) {
        val source = sourceByKey(key) ?: return
        val srcUrl = source.srcUrl?.takeIf { it.isNotBlank() }
        if (source.format != "musicfree" || srcUrl == null) {
            importMessage = "这个插件没声明更新地址，无法更新"
            return
        }
        runPluginTask("正在更新插件：${source.name}…") {
            val script = downloadPluginText(srcUrl)
            val result = installMusicFreeScript(
                script = script,
                fallbackSrcUrl = srcUrl,
                displayNameHint = source.name,
                expectedPlatform = source.pluginId,
            )
            withContext(Dispatchers.Main) { finishPluginInstalls(listOf(result)) }
            "已更新插件：${result.name}"
        }
    }

    /** 同步全部订阅（逐个重拉订阅并批量更新插件，报数） */
    fun syncSubscriptions() {
        val subs = SourceData.subscriptions()
        if (subs.isEmpty()) {
            importMessage = "还没有订阅，先用订阅链接导入一次"
            return
        }
        runPluginTask("正在同步订阅…") {
            var successCount = 0
            val failures = mutableListOf<String>()
            val allSuccesses = mutableListOf<MusicFreeInstallResult>()
            subs.forEachIndexed { index, sub ->
                try {
                    val outcome = syncOneSubscription(
                        sub.id, "正在同步订阅（${index + 1}/${subs.size}）",
                    )
                    successCount += outcome.successes.size
                    allSuccesses += outcome.successes
                    failures += outcome.failures
                } catch (e: Exception) {
                    failures += "${sub.host}（${pluginErrorText(e)}）"
                }
            }
            withContext(Dispatchers.Main) { finishPluginInstalls(allSuccesses) }
            buildString {
                append("订阅同步完成：成功 $successCount 个")
                if (failures.isNotEmpty()) {
                    append("，失败 ${failures.size} 个；失败名单：")
                    append(failures.joinToString("、"))
                }
            }
        }
    }

    /** 同步单个订阅（订阅源管理页） */
    fun syncSubscription(id: String) {
        runPluginTask("正在同步订阅…") {
            val outcome = syncOneSubscription(id, "正在同步订阅")
            withContext(Dispatchers.Main) { finishPluginInstalls(outcome.successes) }
            batchResultText("订阅同步", outcome)
        }
    }

    private suspend fun syncOneSubscription(
        id: String,
        progressLabel: String,
    ): BatchInstallOutcome {
        val url = SourceData.subscriptionUrl(id)
            ?: throw IllegalStateException("订阅链接读不出来，删掉重新导入一次")
        val plugins = parseSubscriptionJson(downloadPluginText(url))
        val outcome = installSubscriptionPlugins(plugins, progressLabel)
        SourceData.touchSubscription(id, System.currentTimeMillis())
        return outcome
    }

    /** 删除订阅（只删订阅记录，已导入的插件保留） */
    fun deleteSubscription(id: String) {
        SourceData.deleteSubscription(id)
        refreshSubscriptions()
        importMessage = "已删除订阅（已导入的插件还在）"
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
    private var sourceLoginBusy = false
    fun finishSourceLogin() {
        if (sourceLoginBusy) return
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
                                    .apply {
                                        // https 登录页提取的 Cookie 只走 https，
                                        // 不随明文源请求外发；http 登录页保持原样
                                        if (login.url.startsWith("https://")) secure()
                                    }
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
        sourceLoginBusy = true
        viewModelScope.launch {
            // 先校验后落盘：校验失败不留 Cookie，UI 未登录但请求
            // 带登录态的口径矛盾（checkUrl 请求本身走 WebView Cookie）
            val nickname = withContext(Dispatchers.IO) {
                SourceData.saveCookies(source.key, cookies)
                checkSourceLogin(source)
            }
            sourceLoginBusy = false
            if (nickname == null && login.checkUrl != null) {
                SourceData.clearCookies(source.key, domains)
                SourceData.setAccount(source.key, null)
                if (screen == Screen.SourceLogin) {
                    loginMessage = "登录校验没通过，再登录一次试试"
                }
                refreshSourceAccount(source)
                return@launch
            }
            if (source.module.extensions?.loginApplyTo?.contains("audio") == true) {
                SourceData.registerAudioCookieDomains(source.key, domains)
            }
            SourceData.setAccount(source.key, nickname ?: "")
            refreshSourceAccount(source)
            // 登录态变化：失效该源地址缓存，付费集重新取址
            prefetchManager.invalidateResolvedForSource(source.key)
            chaptersCache.keys.removeAll { it.startsWith("${source.key}|") }
            viewModelScope.launch(Dispatchers.IO) { detailDiskCache.removeBySource(source.key) }
            loginMessage = null
            // 返回走 goBack 不压栈：直接赋值会把登录页压栈，
            // 插件页按返回又进登录页绕一圈；已离开登录页不拽回
            if (screen == Screen.SourceLogin) goBack()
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
                sourceKey = source.key,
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
        val login = source.module.login
        val domains = login?.cookieDomains?.ifEmpty {
            listOfNotNull(runCatching { java.net.URI(login.url).host }.getOrNull())
        } ?: emptyList()
        SourceData.clearCookies(source.key, domains)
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
        screen = Screen.Sources
    }

    /** 插件页要直达展开的源（缺 API Key 时从搜索报错跳过去填） */
    var pluginFocusKey by mutableStateOf<String?>(null)
        private set

    fun goPluginSettings(sourceKey: String) {
        pluginFocusKey = sourceKey
        screen = Screen.Sources
    }

    fun consumePluginFocusKey(): String? =
        pluginFocusKey.also { pluginFocusKey = null }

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

    /**
     * 分区懒加载（2026-12-25 用户「分区先加载一部分，看的话再缓冲」）：
     * 首页只拉当前看的分类，没点开的分类零请求；看过的分类缓存 10 分钟，
     * 切回去直接显不重复拉源，过期才后台静默刷新。key=源标识|分类id。
     */
    private data class HomeCategoryCache(
        val books: List<Book>,
        val page: Int,
        val endReached: Boolean,
        val savedAtMs: Long,
    )

    private val homeCategoryCache = mutableMapOf<String, HomeCategoryCache>()

    private fun homeCategoryCacheKey(source: InstalledSource, categoryId: String): String =
        "${homeStampOf(source)}|$categoryId"

    private fun stashHomeCategoryCache() {
        val source = currentSource ?: return
        val category = homeCategory ?: return
        if (homeBooks.isEmpty()) return
        homeCategoryCache[homeCategoryCacheKey(source, category.id)] = HomeCategoryCache(
            books = homeBooks.toList(),
            page = homePage.coerceAtLeast(1),
            endReached = homeEndReached,
            savedAtMs = System.currentTimeMillis(),
        )
    }
    /** 首页当前数据对应的源标识（key+版本+包路径），源切换/更新时重拉 */
    private var homeSourceStamp: String? = null

    /** 落盘首页缓存：冷启动先显上次书目，后台刷新（2026-12-25） */
    private var homeCache: HomeCacheData? = null
    private var homeCacheLoaded = false

    init {
        viewModelScope.launch {
            settingsStore.homeCacheRaw.collect { raw ->
                if (homeCacheLoaded) return@collect
                homeCacheLoaded = true
                homeCache = withContext(Dispatchers.IO) { HomeCacheCodec.decode(raw) }
                // 源先恢复、缓存后到：首页还空着/加载中就先把缓存顶上
                if (homeBooks.isEmpty()) {
                    applyHomeCache()
                }
            }
        }
    }

    /** 缓存与当前源对上才显（切源不串书）；返回是否已显缓存 */
    private fun applyHomeCache(): Boolean {
        val cache = homeCache ?: return false
        val source = currentSource ?: return false
        if (cache.stamp != homeStampOf(source)) return false
        var shown = false
        if (cache.books.isNotEmpty() &&
            (homeCategory == null || cache.categoryId == homeCategory?.id)
        ) {
            homeBooks.clear(); homeBooks.addAll(cache.books)
            cache.books.forEach { bookCache[it.id] = it }
            homePage = 1
            shown = true
        }
        if (!shown) {
            // 旧版缓存只有分区书目：拿第一分区先顶上首帧，刷新后换成单网格数据
            cache.sections.values.firstOrNull { it.isNotEmpty() }?.let { books ->
                homeBooks.clear(); homeBooks.addAll(books)
                books.forEach { bookCache[it.id] = it }
                homePage = 1
                shown = true
            }
        }
        if (shown) {
            homeLoading = false
            homeError = null
        }
        return shown
    }

    private fun homeStampOf(source: InstalledSource): String =
        "${source.key}|${source.version}|${source.packagePath}"

    /** 首页取书成功后落盘（单网格分类书目，下次冷启动先显） */
    private fun saveHomeCache() {
        val source = currentSource ?: return
        if (homeBooks.isEmpty()) return
        val data = HomeCacheData(
            stamp = homeStampOf(source),
            savedAtMs = System.currentTimeMillis(),
            categoryId = homeCategory?.id,
            books = homeBooks.toList(),
            sections = emptyMap(),
        )
        homeCache = data
        viewModelScope.launch(Dispatchers.IO) { settingsStore.saveHomeCache(HomeCacheCodec.encode(data)) }
    }

    val homeCategories: List<DiscoverCategory>
        get() = currentSource?.module?.categories ?: emptyList()

    /** 首页默认分类（「热门推荐」胶囊对应它）：优先推荐/热门类真分类，否则第一个 */
    val homeDefaultCategory: DiscoverCategory?
        get() = homeDefaultCategoryOf(homeCategories)

    /** 当前是否停在默认分类（热门推荐选中态） */
    val homeOnDefaultCategory: Boolean
        get() = homeCategory?.id != null && homeCategory?.id == homeDefaultCategory?.id

    /** 省积分：当前源是付费插件时首页不自动取书，等用户点「加载首页」 */
    var homeManualLoad by mutableStateOf(false)
        private set

    private fun maybeReloadHome() {
        val source = currentSource
        val stamp = source?.let {
            "${it.key}|${it.version}|${it.packagePath}|${it.paid}|${settings.pointsSaver}"
        }
        if (stamp == homeSourceStamp) return
        homeSourceStamp = stamp
        // 换源/源更新：源首页揭示窗口重置回首批，不停在旧源深滚揭示量
        resetSourceHomeRevealRows()
        // 换源/源更新后旧分类缓存作废，不串书
        homeCategoryCache.keys.retainAll { key ->
            source != null && key.startsWith(homeStampOf(source) + "|")
        }
        homeCategory = homeDefaultCategoryOf(source?.module?.categories ?: emptyList())
        homeBooks.clear()
        homeError = null
        homeEndReached = false
        homePage = 0
        // 先显落盘缓存（同源才显），首帧有书不等网络
        val shownCache = source != null && applyHomeCache()
        if (pointsSaverApplies(source)) {
            // 付费插件不自动 discover 扣分；有缓存先看缓存，手动点才刷新
            homeManualLoad = !shownCache
            return
        }
        homeManualLoad = false
        // 缓存新鲜（10 分钟内）不取书；过期后台刷新替换，界面不转圈
        if (shownCache && homeCache?.isFresh(System.currentTimeMillis()) == true) return
        if (source != null && homeCategory != null) {
            loadHomePage(reset = true, silent = shownCache)
        }
    }

    /** 用户明确点加载（付费插件首页手动取书，计一次调用） */
    fun loadHomeManually() {
        val source = currentSource ?: return
        homeManualLoad = false
        if (homeCategory != null) loadHomePage(reset = true)
    }

    fun selectHomeCategory(category: DiscoverCategory) {
        val already = category.id == homeCategory?.id
        if (!already) {
            stashHomeCategoryCache()
            // 切分类揭示窗口重置回首批（滚动已回顶部）；进详情返回不走这里不重置
            currentSource?.let { resetHomeRevealRows("src|${it.key}|${category.id}") }
        }
        homeCategory = category
        homeManualLoad = false
        if (already && homeBooks.isNotEmpty()) return
        // 切分类回顶部看新网格，不停在旧分类的深滚动位置
        viewModelScope.launch { runCatching { homeListState.scrollToItem(0) } }
        // 看过的分类先显缓存：10 分钟内零请求，过期后台静默刷新替换
        val source = currentSource
        val cached = source?.let {
            homeCategoryCache[homeCategoryCacheKey(it, category.id)]
        }
        if (cached != null && cached.books.isNotEmpty()) {
            homeJob?.cancel()
            homeBooks.clear(); homeBooks.addAll(cached.books)
            cached.books.forEach { bookCache[it.id] = it }
            homePage = cached.page
            homeEndReached = cached.endReached
            homeLoading = false
            homeLoadingMore = false
            homeError = null
            val fresh = System.currentTimeMillis() - cached.savedAtMs < HOME_CATEGORY_CACHE_MS
            if (!fresh && !pointsSaverApplies(source)) {
                loadHomePage(reset = true, silent = true)
            }
            return
        }
        loadHomePage(reset = true)
    }

    /** 「热门推荐」胶囊：回默认分类单网格（已在该分类且有书不重复取） */
    fun selectHomeAll() {
        val def = homeDefaultCategory ?: return
        selectHomeCategory(def)
    }

    fun retryHome() = loadHomePage(reset = true)

    fun loadMoreHome() {
        if (homeLoading || homeLoadingMore || homeEndReached) return
        // 省积分：付费插件不滚到底自动翻页扣分（手动切分类/查看全部仍可）
        if (pointsSaverApplies(currentSource)) return
        loadHomePage(reset = false)
    }

    private fun loadHomePage(reset: Boolean, silent: Boolean = false) {
        val source = currentSource ?: return
        val category = homeCategory ?: return
        homeJob?.cancel()
        if (reset) {
            // 后台刷新（已有缓存书目）不转圈、不清屏
            homeLoading = !silent
            if (!silent) homePage = 0
            homeEndReached = false
        } else {
            homeLoadingMore = true
        }
        homeError = null
        val page = if (reset) 1 else homePage + 1
        homeJob = viewModelScope.launch {
            countPaidCall(source)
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
                // 有缓存书目时刷新失败不盖屏报错，继续看缓存
                if (homeBooks.isEmpty()) homeError = friendlyError(it)
                if (!reset) homeEndReached = true
            }
            homeLoading = false
            homeLoadingMore = false
            if (result.isSuccess) stashHomeCategoryCache()
            if (result.isSuccess && reset) saveHomeCache()
        }
    }

    // ---- 内置喜马首页（2026-12-28 用户定：首页喜马发现、其他源保留切换，源只播放）----
    /** true=首页显内置喜马发现（默认）；选其他源切回源首页，源胶囊可切回内置 */
    var homeBuiltinXimalaya by mutableStateOf(true)
        private set
    val xmHomeCategories: List<XimalayaCategory> = XIMALAYA_HOME_CATEGORIES
    var xmHomeCategory by mutableStateOf(XIMALAYA_HOME_CATEGORIES.first())
        private set
    val xmHomeBooks = mutableStateListOf<XimalayaAlbum>()
    var xmHomeLoading by mutableStateOf(false)
        private set
    var xmHomeLoadingMore by mutableStateOf(false)
        private set
    var xmHomeError by mutableStateOf<String?>(null)
        private set
    var xmHomeEndReached by mutableStateOf(false)
        private set
    private var xmHomePage = 0
    private var xmHomeJob: Job? = null
    private val xmHomeCache = mutableMapOf<String, Pair<List<XimalayaAlbum>, Long>>()
    /** 订阅更新（登录后真数据，未听数>0 在前）；未登录为空不冒充 */
    val xmHomeUpdates = mutableStateListOf<XimalayaSubscription>()
    private var xmHomeUpdatesAt = 0L

    fun selectBuiltinHome() {
        homeBuiltinXimalaya = true
        ensureXmHomeLoaded()
    }

    /** 首页首显/切回内置时懒加载（不在构造期发请求，避开初始化顺序坑） */
    fun ensureXmHomeLoaded() {
        if (xmHomeBooks.isEmpty() && !xmHomeLoading) loadXmHomePage(reset = true)
        refreshXmHomeUpdates()
    }

    fun selectXmHomeCategory(category: XimalayaCategory) {
        if (category.id == xmHomeCategory.id && xmHomeBooks.isNotEmpty()) return
        if (category.id != xmHomeCategory.id) {
            // 切分类揭示窗口重置回首批；进详情返回不走这里不重置
            resetHomeRevealRows("xm|${category.id}")
        }
        xmHomeCategory = category
        viewModelScope.launch { runCatching { homeListState.scrollToItem(0) } }
        val cached = xmHomeCache[category.id]
        if (cached != null && cached.first.isNotEmpty()) {
            xmHomeJob?.cancel()
            xmHomeBooks.clear(); xmHomeBooks.addAll(cached.first)
            xmHomePage = 1
            xmHomeEndReached = false
            xmHomeLoading = false; xmHomeLoadingMore = false; xmHomeError = null
            if (System.currentTimeMillis() - cached.second >= HOME_CATEGORY_CACHE_MS) {
                loadXmHomePage(reset = true, silent = true)
            }
            return
        }
        loadXmHomePage(reset = true)
    }

    fun retryXmHome() = loadXmHomePage(reset = true)

    fun loadMoreXmHome() {
        if (xmHomeLoading || xmHomeLoadingMore || xmHomeEndReached) return
        loadXmHomePage(reset = false)
    }

    private fun loadXmHomePage(reset: Boolean, silent: Boolean = false) {
        val category = xmHomeCategory
        val cookie = ximalayaAccount.cookie
        xmHomeJob?.cancel()
        if (reset) {
            xmHomeLoading = !silent
            if (!silent) xmHomePage = 0
            xmHomeEndReached = false
        } else {
            xmHomeLoadingMore = true
        }
        xmHomeError = null
        val page = if (reset) 1 else xmHomePage + 1
        xmHomeJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                XimalayaApi.fetchDiscover(cookie, category, page)
            }
            if (xmHomeCategory.id != category.id) {
                xmHomeLoading = false; xmHomeLoadingMore = false
                return@launch
            }
            if (result == null) {
                if (xmHomeBooks.isEmpty()) xmHomeError = "喜马拉雅发现加载失败，稍后重试"
                if (!reset) xmHomeEndReached = true
            } else {
                if (reset) {
                    xmHomeBooks.clear(); xmHomeBooks.addAll(result)
                    xmHomeCache[category.id] = result to System.currentTimeMillis()
                } else {
                    val known = xmHomeBooks.map { it.albumId }.toSet()
                    val fresh = result.filter { it.albumId !in known }
                    xmHomeBooks.addAll(fresh)
                    if (fresh.isEmpty()) xmHomeEndReached = true
                }
                if (result.isEmpty()) xmHomeEndReached = true
                xmHomePage = page
            }
            xmHomeLoading = false
            xmHomeLoadingMore = false
        }
    }

    /** 订阅更新：登录后拉第一页订阅，未听在前；10 分钟内不重复拉 */
    fun refreshXmHomeUpdates(force: Boolean = false) {
        val current = ximalayaAccount
        val gen = ximalayaSessionGen
        if (!current.loggedIn) {
            xmHomeUpdates.clear()
            return
        }
        if (!force && xmHomeUpdatesAt > 0 &&
            System.currentTimeMillis() - xmHomeUpdatesAt < HOME_CATEGORY_CACHE_MS
        ) return
        val startedAt = System.currentTimeMillis()
        xmHomeUpdatesAt = startedAt
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                XimalayaApi.fetchSubscriptions(current.cookie, 1)
            }
            // 退出/换账号后旧账号订阅不许写回首页更新/订阅列表
            if (gen != ximalayaSessionGen) return@launch
            if (result == null) {
                // 拉取失败不占 10 分钟缓存窗：下次进首页可立即重试
                // （只清自己这轮的时间戳，不动更新一轮的）
                if (xmHomeUpdatesAt == startedAt) xmHomeUpdatesAt = 0
                return@launch
            }
            val sorted = result.first.sortedWith(
                compareByDescending<XimalayaSubscription> { it.unreadNum > 0 }
                    .thenByDescending { it.lastUpdateAt },
            )
            xmHomeUpdates.clear(); xmHomeUpdates.addAll(sorted)
            // 与订阅列表共用一份数据，详情订阅状态判定不重复拉；存量行字段刷新
            val merged = mergeXimalayaSubscriptions(ximalayaSubscriptions, sorted)
            ximalayaSubscriptions.clear(); ximalayaSubscriptions.addAll(merged)
            if (ximalayaSubsPage < 1) ximalayaSubsPage = 1
            ximalayaSubsHasMore = result.second
        }
    }

    /** 内置发现点书：走已装喜马源详情/播放（源只播放），没装提示导入 */
    fun openXmHomeAlbum(album: XimalayaAlbum) {
        openXimalayaAlbum(
            album.albumId, album.title, album.narrator, album.coverUrl, album.intro,
            narratorUid = album.anchorId,
        )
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
        searchResults.clear() // 新词不拿旧结果冒充
        if (searchAllSources) searchAll(kw) else loadSearchPage(reset = true)
    }

    /**
     * 聚合搜索：所有启用源并发搜第一页，按源分组出结果；
     * 单源 30 秒超时、失败只在该组显示失败，不拖垮整页；
     * 书名/作者/演播者命中关键词的排前面（源接口只搜书名的如实返回，
     * 本地按作者字段排序，不假装源支持作者搜）。
     */
    /** 聚合搜索被省积分排除的付费源数（汇总行如实标注，不静默消失） */
    var aggSkippedPaidCount by mutableStateOf(0)
        private set

    private fun searchAll(kw: String) {
        val (enabled, skippedPaid) = PointsSaver.filterAutoCandidates(
            settings.pointsSaver, sources.filter { it.enabled && !it.isRadio },
        ) { it.paid }
        aggSkippedPaidCount = skippedPaid
        searchJob?.cancel()
        aggGroups.clear()
        aggGroups.addAll(enabled.map {
            AggSearchGroup(it.key, it.name, emptyList(), null, loading = true)
        })
        if (enabled.isEmpty()) {
            searchError = if (skippedPaid > 0) {
                "省积分模式：付费插件不参与全部源搜索，切到当前源单独搜"
            } else {
                "还没添加源，先点首页右上角插件图标导入"
            }
            return
        }
        searchError = null
        aggLoading = true
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.coroutineScope {
                enabled.map { source ->
                    async {
                        val result = try {
                            countPaidCall(source)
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
        // 省积分：付费插件搜索不滚到底自动翻页（同词结果已缓存 30 分钟）
        if (pointsSaverApplies(currentSource)) return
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
            // 省积分：付费插件同词同页 30 分钟内命中缓存，不重复调用扣分
            val cacheKey = "${source.key}|$kw|$page"
            val cachedSearch = if (pointsSaverApplies(source)) {
                paidSearchCache[cacheKey]?.takeIf { (at, _) ->
                    PointsSaver.isFresh(
                        at, System.currentTimeMillis(),
                        PointsSaver.SEARCH_CACHE_TTL_MS,
                    )
                }?.second
            } else {
                null
            }
            val result = if (cachedSearch != null) {
                Result.success(cachedSearch)
            } else {
                countPaidCall(source)
                runCatching { engine.search(source, kw, page) }.also { r ->
                    if (pointsSaverApplies(source)) {
                        r.onSuccess { books ->
                            paidSearchCache[cacheKey] =
                                System.currentTimeMillis() to books
                        }
                    }
                }
            }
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
    /** 不可变列表整体替换：1501 集 addAll 进 SnapshotStateList 会逐条通知重组 */
    var detailChapters by mutableStateOf<List<Chapter>>(emptyList())
        private set
    var detailLoading by mutableStateOf(false)
        private set
    /** 部分目录已先显、剩余补全中（真分页续块/全量映射剩余） */
    var detailPartialLoading by mutableStateOf(false)
        private set
    /** 本次详情完整目录的等待句柄：点到未补全的集/续播超界时等它，不重复拉源 */
    private var detailCompletion: CompletableDeferred<Triple<Book, List<Chapter>, Boolean>>? = null
    var detailError by mutableStateOf<String?>(null)
        private set
    /** 目录倒序展示（初值跟源 chapterOrderDesc，用户可切换） */
    var detailDescOrder by mutableStateOf(false)
    private var detailJob: Job? = null

    // ---- 详情页手动换源（2026-12-28 用户「加个换源」，推翻 12-25 删入口）----
    /** 其他源同名书候选（详情换源弹层列表） */
    var detailSwitchCandidates by mutableStateOf<List<DetailSwitchCandidate>>(emptyList())
        private set
    var detailSwitchLoading by mutableStateOf(false)
        private set
    var detailSwitchError by mutableStateOf<String?>(null)
        private set
    /** 省积分跳过付费源等提示（弹层副文案） */
    var detailSwitchNote by mutableStateOf<String?>(null)
        private set
    /** 正在切换到的候选源 key（弹层行转圈、防重复点） */
    var detailSwitchingKey by mutableStateOf<String?>(null)
        private set
    /** 换源结果提示（详情底栏上方短暂显示） */
    var detailSwitchMessage by mutableStateOf<String?>(null)
        private set
    private var detailSwitchJob: Job? = null
    private var detailSwitchBookId: String? = null

    /**
     * 章节缓存（bookId -> 正序章节），播放/预缓冲/跳片头按此解析。
     * 主线程 openDetail/loadDetail 与 IO 线程 PrefetchManager/
     * chapterAudioProvider/resolveChapterAudioInternal 并发读写，
     * 普通 HashMap 并发写会损坏/迭代抛 ConcurrentModificationException，
     * 四个缓存统一 ConcurrentHashMap（keys.removeAll 弱一致迭代安全）。
     */
    private val chaptersCache = ConcurrentHashMap<String, List<Chapter>>()

    /** 源声明倒序标记缓存（bookId -> desc）：只决定详情初始展示方向，缓存命中也不丢 */
    private val detailDescCache = ConcurrentHashMap<String, Boolean>()
    private val chaptersCacheAt = ConcurrentHashMap<String, Long>()
    /** 书目缓存（bookId -> Book），各列表出现过的书都登记 */
    private val bookCache = ConcurrentHashMap<String, Book>()

    /** 目录落盘缓存：重启/隔天再进同书先显缓存，不再干等源多页抓章 */
    private val detailDiskCache by lazy {
        DetailDiskCache(File(getApplication<Application>().filesDir, "detail-cache"))
    }
    private var detailRefreshJob: Job? = null

    // ---- 封面增强：借封面 + 本地超分（2026-12-26 用户拍板都加）----
    // 优先级链：原图升大图 > 借封面 > 超分 > 锐化。播放页原图短边 <600
    // 才后台跑，先显原图/锐化图，借到/处理完再换；按书缓存一次几千章复用。
    private val coverEnhanceCache by lazy {
        CoverEnhanceDiskCache(File(getApplication<Application>().filesDir, "cover-enhance"))
    }

    /** 当前播放书的增强封面（借来的 URL 或超分本地文件），null=用原图 */
    var enhancedCover by mutableStateOf<CoverEnhanceEntry?>(null)
        private set

    /**
     * 在跑的封面增强 job（coverKey -> Job）。点集取消时同步摘登记，
     * 之后 ensure 能立即重触发；被取消的旧 job 里同步 JS/HTTP 打不断、
     * 可能晚 unwind，其 finally 只清自己那条登记，不误清新 job 的。
     */
    private val coverEnhanceJobs = mutableMapOf<String, Job>()

    /** 超分图本地文件（播放页 AsyncImage 直接吃 File） */
    fun enhancedCoverFile(entry: CoverEnhanceEntry): File =
        coverEnhanceCache.superResFile(entry.bookId)

    /**
     * 进播放页时触发（LaunchedEffect 按 book.coverKey），startChapter
     * 起播后也会补触发：查缓存（命中立即应用）→未命中延迟到起播后
     * [COVER_ENHANCE_DELAY_MS] 再探原图尺寸→借封面（只搜免费源不耗
     * 积分，JS 低优先级不抢取址）→借不到超分。
     * 全程后台异步，失败静默回退锐化图，不阻塞播放、不弹错。
     */
    fun ensureCoverEnhanced(book: Book) {
        if (book.coverUrl.isNullOrBlank()) return
        if (!settings.coverBorrow && !settings.coverSuperRes) {
            if (enhancedCover?.bookId == book.coverKey) enhancedCover = null
            return
        }
        // 已应用的增强与当前开关不符（关了借封面却显示借图）立即撤下
        enhancedCover?.let { e ->
            if (e.bookId == book.coverKey &&
                ((e.kind == CoverEnhanceKind.Borrowed && !settings.coverBorrow) ||
                    (e.kind == CoverEnhanceKind.SuperRes && !settings.coverSuperRes))
            ) enhancedCover = null
        }
        if (enhancedCover?.bookId == book.coverKey) return
        synchronized(coverEnhanceJobs) {
            if (coverEnhanceJobs[book.coverKey]?.isActive == true) return
        }
        var self: Job? = null
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                runCoverEnhance(book)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                // 封面增强失败不影响播放，原图+锐化照常显示
            } finally {
                synchronized(coverEnhanceJobs) {
                    if (coverEnhanceJobs[book.coverKey] === self) {
                        coverEnhanceJobs.remove(book.coverKey)
                    }
                }
            }
        }
        self = job
        synchronized(coverEnhanceJobs) { coverEnhanceJobs[book.coverKey] = job }
    }

    /**
     * 点集取址让路：取消排队中/延迟中/正在借搜的封面增强。
     * 登记同步摘掉，起播后 startChapter 补触发（或再进播放页
     * LaunchedEffect）能重跑；正在同步执行的那个 JS 搜索打不断，
     * 但 borrowCover 每源前 ensureActive，它一结束就停、不再搜下一源。
     */
    private fun cancelCoverEnhanceForPlayback() {
        val jobs = synchronized(coverEnhanceJobs) {
            coverEnhanceJobs.values.toList().also { coverEnhanceJobs.clear() }
        }
        jobs.forEach { it.cancel() }
    }

    private suspend fun runCoverEnhance(book: Book) {
        val now = System.currentTimeMillis()
        val cached = coverEnhanceCache.load(book.coverKey)
        if (cached != null && cached.isFresh(now) &&
            !(cached.kind == CoverEnhanceKind.Borrowed && !settings.coverBorrow) &&
            !(cached.kind == CoverEnhanceKind.SuperRes && !settings.coverSuperRes)
        ) {
            // 缓存命中立即应用，不延迟（不走 JS 队列、不抢带宽）；开关关了不绕过
            applyEnhancedCover(cached)
            return
        }
        // 未命中让路起播：等取址装载完再延迟数秒，预取/跳片头
        // 分析先走；延迟期间点新集会被 cancelCoverEnhanceForPlayback
        // 取消，起播后 startChapter 重新触发。取址慢时 playerLoading
        // 一直真，借搜不会在起播中途插进来抢 JS 队列。
        // 等待有界：playerLoading 若因异常路径长期不清，旧写法
        // while(playerLoading) delay 无限转、job 登记永不释放，
        // 这本书的封面增强再也触发不了。最多等 2 分钟放弃本轮，
        // 登记释放后下次进播放页/起播可重触发；换书立即退出。
        var waitedMs = 0L
        while (true) {
            while (playerLoading) {
                if (playerBook?.coverKey != book.coverKey) return
                if (waitedMs >= 120_000L) return
                delay(500)
                waitedMs += 500
            }
            delay(COVER_ENHANCE_DELAY_MS)
            waitedMs += COVER_ENHANCE_DELAY_MS
            if (!playerLoading) break
            if (waitedMs >= 120_000L) return
        }
        currentCoroutineContext().ensureActive()
        // 已换书/关播放器：旧书不抢队列，新书 ensure 自会跑，
        // 回旧书进播放页 LaunchedEffect 重触发
        if (playerBook?.coverKey != book.coverKey) return
        // 探原图（升大图后）真实尺寸：够大直接负缓存，不借不超分
        // （coverUrl 入口已判非空，这里仍安全取，不用 !! 赌调用方）
        val coverUrl = book.coverUrl?.takeIf { it.isNotBlank() } ?: return
        val upgradedUrl = upgradeCoverUrl(coverUrl)
        val originalBytes = fetchCoverBytes(book, upgradedUrl)
        // 同步 HTTP 打不断，取消后到这里立即停，不写负缓存毒化 7 天
        currentCoroutineContext().ensureActive()
        val originalSize = originalBytes?.let { decodeImageBounds(it) }
        if (originalSize != null &&
            minOf(originalSize.first, originalSize.second) >= CoverBorrowRules.TRIGGER_MIN_SIDE
        ) {
            coverEnhanceCache.save(
                CoverEnhanceEntry(book.coverKey, CoverEnhanceKind.None, savedAtMs = now),
            )
            return
        }
        // 借封面：只搜启用+免费+非本源（无条件免费，省积分关了也不借付费，
        // 借封面是后台自动行为不许扣积分）；逐个顺序搜、合格即停
        if (settings.coverBorrow) {
            val borrowed = borrowCover(book)
            currentCoroutineContext().ensureActive()
            if (borrowed != null) {
                coverEnhanceCache.save(borrowed)
                applyEnhancedCover(borrowed)
                return
            }
        }
        // 超分：借不到且原图小，本地处理一次存 WebP
        if (settings.coverSuperRes && originalBytes != null) {
            currentCoroutineContext().ensureActive()
            val entry = superResCover(book, originalBytes)
            currentCoroutineContext().ensureActive()
            if (entry != null) {
                coverEnhanceCache.save(entry)
                applyEnhancedCover(entry)
                return
            }
        }
        // 无果负缓存 7 天，免得每进播放页全源搜一遍；被点集取消的
        // 不算无果，不许写负缓存（ensureActive 已在上面各步拦住）
        currentCoroutineContext().ensureActive()
        coverEnhanceCache.save(
            CoverEnhanceEntry(book.coverKey, CoverEnhanceKind.None, savedAtMs = now),
        )
    }

    private fun applyEnhancedCover(entry: CoverEnhanceEntry) {
        if (entry.kind == CoverEnhanceKind.None) return
        if (entry.kind == CoverEnhanceKind.SuperRes &&
            !coverEnhanceCache.superResFile(entry.bookId).isFile
        ) {
            return
        }
        // 只应用到当前播放的书，换书后旧结果不串图
        if (playerBook?.coverKey == entry.bookId) {
            enhancedCover = entry
        }
    }

    private suspend fun borrowCover(book: Book): CoverEnhanceEntry? {
        val freeSources = sources.filter {
            it.enabled && !it.paid && !it.isRadio && it.key != book.sourceKey
        }
        if (freeSources.isEmpty()) return null
        val ordered = CoverBorrowRules.orderSourcesForBorrow(freeSources.map { it.name })
            .map { freeSources[it] }
            .take(CoverBorrowRules.MAX_SOURCES_TO_TRY)
        var best: Pair<Int, CoverEnhanceEntry>? = null
        for (source in ordered) {
            // 点集取消后不再搜下一源：原先 runCatching 把
            // CancellationException 也吞了，取消后还会逐个源搜下去
            currentCoroutineContext().ensureActive()
            val results = try {
                withContext(JsPriority.Low) {
                    kotlinx.coroutines.withTimeoutOrNull(COVER_BORROW_SEARCH_TIMEOUT_MS) {
                        engine.search(source, cleanBookTitle(book.title), 1)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                null
            }.orEmpty()
            currentCoroutineContext().ensureActive()
            for (candidate in results) {
                currentCoroutineContext().ensureActive()
                if (!CoverBorrowRules.isBorrowCandidate(book, candidate)) continue
                val candidateCover = candidate.coverUrl
                    ?.takeIf { it.isNotBlank() } ?: continue
                val url = upgradeCoverUrl(candidateCover)
                val size = probeCoverSize(candidate, url) ?: continue
                val score = CoverBorrowRules.borrowScore(
                    book, candidate, size.first, size.second,
                )
                if (score < 0) continue
                val entry = CoverEnhanceEntry(
                    bookId = book.coverKey,
                    kind = CoverEnhanceKind.Borrowed,
                    url = url,
                    refererBookUrl = candidate.bookUrl,
                    fromSourceName = source.name,
                    width = size.first,
                    height = size.second,
                    savedAtMs = System.currentTimeMillis(),
                )
                if (best == null || score > best.first) best = score to entry
                if (CoverBorrowRules.isIdeal(book, candidate, size.first, size.second)) {
                    return entry
                }
            }
            // 已借到合格大图就不继续搜更多源（省流量），除非还没找到
            if (best != null) break
        }
        return best?.second
    }

    private fun superResCover(book: Book, originalBytes: ByteArray): CoverEnhanceEntry? {
        val bitmap = runCatching {
            android.graphics.BitmapFactory.decodeByteArray(
                originalBytes, 0, originalBytes.size,
            )
        }.getOrNull() ?: return null
        if (minOf(bitmap.width, bitmap.height) >= CoverBorrowRules.TRIGGER_MIN_SIDE) {
            return null
        }
        val upscaled = CoverSuperRes.upscale(getApplication(), bitmap) ?: return null
        val file = coverEnhanceCache.superResFile(book.coverKey)
        val written = runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().use { out ->
                // WebP 有损 90：封面约 44KB/本，100 本 4.3MB 可忽略
                @Suppress("DEPRECATION")
                upscaled.compress(android.graphics.Bitmap.CompressFormat.WEBP, 90, out)
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            file.isFile && file.length() > 0
        }.getOrDefault(false)
        if (!written) return null
        return CoverEnhanceEntry(
            bookId = book.coverKey,
            kind = CoverEnhanceKind.SuperRes,
            fileName = file.name,
            width = upscaled.width,
            height = upscaled.height,
            savedAtMs = System.currentTimeMillis(),
        )
    }

    private val coverHttpClient by lazy {
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** 拉封面字节（带防盗链请求头）；上限 4MB 防异常大图吃内存 */
    private fun fetchCoverBytes(book: Book, url: String): ByteArray? = runCatching {
        val request = okhttp3.Request.Builder().url(url).apply {
            coverHeaders(book).forEach { (k, v) -> header(k, v) }
        }.build()
        // 整调用 10s 封顶：同步 HTTP 取消打不断，慢图不长期占起播带宽
        coverHttpClient.newCall(request).apply {
            timeout().timeout(10, java.util.concurrent.TimeUnit.SECONDS)
        }.execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > 4L * 1024 * 1024) return null
            // 有界读：chunked 无 Content-Length 的大图也不全量读入
            readBoundedBytes(body.byteStream(), 4 * 1024 * 1024, "封面过大")
        }
    }.getOrNull()

    /** 只探尺寸：拉前 256KB 解码 bounds（JPEG/PNG/WebP 头都在前面），不下整图 */
    private fun probeCoverSize(book: Book, url: String): Pair<Int, Int>? = runCatching {
        val request = okhttp3.Request.Builder().url(url).apply {
            coverHeaders(book).forEach { (k, v) -> header(k, v) }
            header("Range", "bytes=0-262143")
        }.build()
        // 只探 256KB 头，整调用 5s 封顶，慢候选图不拖借搜/占带宽
        coverHttpClient.newCall(request).apply {
            timeout().timeout(5, java.util.concurrent.TimeUnit.SECONDS)
        }.execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            // 服务器忽略 Range 时只读前 1MB 截断（bounds 头在前面），
            // 不把整图读入内存
            val bytes = body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() < 1024 * 1024) {
                    val read = input.read(
                        buffer, 0,
                        minOf(buffer.size, 1024 * 1024 - out.size()),
                    )
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
            decodeImageBounds(bytes)
        }
    }.getOrNull()

    private fun decodeImageBounds(bytes: ByteArray): Pair<Int, Int>? {
        val options = android.graphics.BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return if (options.outWidth > 0 && options.outHeight > 0) {
            options.outWidth to options.outHeight
        } else {
            null
        }
    }

    fun openDetail(book: Book) {
        if (screen != Screen.Detail) detailOrigin = screen
        // 详情页里再进另一本书详情（作者专辑/相关书/播放页回详情）：
        // setter 同页不压栈，且下方先覆盖 detailBook 再切页，
        // 必须在覆盖前把当前详情整份快照压栈，返回逐级恢复不串书
        if (screen == Screen.Detail && detailBook != null && detailBook?.id != book.id) {
            pushBackEntry(captureEntry(Screen.Detail))
        }
        // 换源状态按书隔离：A 书候选/消息不串到 B 书详情
        if (detailSwitchBookId != null && detailSwitchBookId != book.id) {
            detailSwitchJob?.cancel()
            detailSwitchCandidates = emptyList()
            detailSwitchError = null
            detailSwitchNote = null
            detailSwitchMessage = null
            detailSwitchLoading = false
            detailSwitchingKey = null
            detailSwitchBookId = null
        }
        // 详情缓存复用（首帧优化）：已拉过的书同步显完整书目+目录，不再走网络；
        // 卡片书目不覆盖缓存里的完整详情（简介/标签不丢），手动重试才刷新
        val cachedBook = bookCache[book.id]
        val cachedChapters = chaptersCache[book.id]?.takeIf { it.isNotEmpty() }
        if (cachedBook == null) bookCache[book.id] = book
        detailBook = cachedBook ?: book
        screen = Screen.Detail
        if (cachedChapters != null) {
            detailJob?.cancel()
            // 旧 loadDetail 的等待句柄作废：其 invokeOnCompletion 会
            // completeExceptionally 唤醒已捕获它的点播走 fallback，
            // 这里摘掉引用防后续误等已取消的旧目录
            detailCompletion = null
            detailChapters = cachedChapters
            detailDescOrder = detailDescCache[book.id] ?: false
            if (playerBook?.id == book.id && playerChapters.size < cachedChapters.size) {
                playerChapters = cachedChapters
            }
            detailLoading = false
            detailPartialLoading = false
            detailError = null
            preResolveDetailChapter(detailBook ?: book, cachedChapters)
            // 缓存超6小时后台刷新目录（付费源省积分不自动拉，详情页有手动刷新）
            val age = System.currentTimeMillis() - (chaptersCacheAt[book.id] ?: 0L)
            val src = sourceByKey(book.sourceKey)
            if (age > 6 * 3600_000L && src != null && !pointsSaverApplies(src)) {
                detailRefreshJob?.cancel()
                detailRefreshJob = viewModelScope.launch {
                    runCatching { fetchDetail(book, forceNetwork = true, priority = JsPriority.Low) }
                        .getOrNull()?.let { (full, chapters, _) ->
                            if (detailBook?.id == book.id && chapters.isNotEmpty()) {
                                detailBook = full; detailChapters = chapters
                                // 正在听这本书：播放列表同步新目录，
                                // 防旧目录末尾误认最后一集、连播停下
                                if (playerBook?.id == book.id &&
                                    playerChapters.size < chapters.size
                                ) {
                                    playerChapters = chapters
                                }
                            }
                        }
                }
            }
            return
        }
        loadDetail(book)
    }

    private var preResolveJob: Job? = null

    /**
     * 详情打开即后台预取址（免费源）：用户看简介/目录的几秒里把
     * 第一集（或上次听到的集）地址取好缓存，点播放直接命中免等源。
     * 省积分：付费插件不预取（没点播就扣分不值），点播再取。
     */
    private fun preResolveDetailChapter(book: Book, chapters: List<Chapter>) {
        if (chapters.isEmpty()) return
        val source = sourceByKey(book.sourceKey) ?: return
        if (pointsSaverApplies(source)) return
        // capabilities.prefetch=false：连地址都不预取，点播时再解析
        if (!source.prefetchAllowed) return
        val index = history.firstOrNull { it.bookKey == book.id }
            ?.chapterIndex?.takeIf { it in chapters.indices } ?: 0
        if (prefetchManager.peekResolved(
                book.id, index, PrefetchManager.ADDRESS_TTL_MS, settings.audioQuality,
            ) != null
        ) return
        preResolveJob?.cancel()
        preResolveJob = viewModelScope.launch {
            // 后台预取垫底：用户点播放/进详情的高优先级任务先跑
            runCatching { withContext(JsPriority.Low) { resolveChapterAudio(book.id, index) } }
        }
    }

    fun retryDetail() {
        // 手动重试明确要新数据：清内存+落盘缓存再拉
        detailBook?.let {
            chaptersCache.remove(it.id)
            viewModelScope.launch(Dispatchers.IO) { detailDiskCache.remove(it.id) }
            loadDetail(it, forceNetwork = true)
        }
    }

    /**
     * 打开详情换源：去其他启用源并发搜同名书，列候选给用户选。
     * 省积分开时跳过付费源（不自动扣分），跳过数明示在弹层里；
     * 电台插件不参与。候选按插件排序（sources 顺序）稳定展示。
     */
    fun openDetailSwitch() {
        val book = detailBook ?: return
        if ((detailSwitchLoading || detailSwitchingKey != null) &&
            detailSwitchBookId == book.id
        ) return
        detailSwitchBookId = book.id
        detailSwitchCandidates = emptyList()
        detailSwitchError = null
        detailSwitchNote = null
        detailSwitchMessage = null
        val othersAll = sources.filter {
            it.enabled && !it.isRadio && it.key != book.sourceKey
        }
        if (othersAll.isEmpty()) {
            detailSwitchError = "没有其他启用的源，先去插件管理启用或导入"
            return
        }
        val (others, skippedPaid) = PointsSaver.filterAutoCandidates(
            settings.pointsSaver, othersAll,
        ) { it.paid }
        if (skippedPaid > 0) {
            detailSwitchNote = "省积分已跳过 $skippedPaid 个付费源"
        }
        if (others.isEmpty()) {
            detailSwitchError = "其他源都是付费源，关省积分后再换"
            return
        }
        detailSwitchLoading = true
        detailSwitchJob?.cancel()
        detailSwitchJob = viewModelScope.launch {
            val found = kotlinx.coroutines.coroutineScope {
                others.map { source ->
                    async {
                        countPaidCall(source)
                        val books = try {
                            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                engine.search(source, cleanBookTitle(book.title), 1)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            null
                        }.orEmpty()
                        matchSameBook(books, book)?.let {
                            DetailSwitchCandidate(source.key, source.name, it, source.paid)
                        }
                    }
                }.mapNotNull { it.await() }
            }
            // 搜索期间用户已离开/换了书：迟到结果不串页，
            // 也不许把新书正在跑的换源搜索转圈关掉
            if (detailBook?.id != book.id) {
                if (detailSwitchBookId == book.id) detailSwitchLoading = false
                return@launch
            }
            detailSwitchCandidates = found
            detailSwitchLoading = false
            if (found.isEmpty()) {
                detailSwitchError = "其他源没找到同名书"
            }
        }
    }

    /**
     * 选定候选换源：拉新源目录，按集号/标题定位原来听到的那集，
     * 集数+秒数进度保留；书架/历史断点迁到新源（coverKey 不变，
     * 封面不换）；正在播这本则同集断点续播（不跳页），暂停中则
     * 卸掉旧源媒体等用户点播放。失败保留原详情并报错。
     */
    fun selectDetailSwitch(candidate: DetailSwitchCandidate) {
        val original = detailBook ?: return
        if (detailSwitchingKey != null) return
        val shelfItem = shelf.firstOrNull {
            it.key == original.id || it.key == original.coverKey
        }
        val histItem = history
            .filter { it.bookKey == original.id || it.bookKey == original.coverKey }
            .maxByOrNull { it.updatedAt }
        val isCurrent = playerBook?.id == original.id
        var resumeIndex = when {
            isCurrent -> player.chapterIndex
            shelfItem != null -> shelfItem.chapterIndex
            histItem != null -> histItem.chapterIndex
            else -> 0
        }
        var resumePos = when {
            isCurrent -> player.positionSec.toInt()
            shelfItem != null -> shelfItem.positionSec
            histItem != null -> histItem.positionSec
            else -> 0
        }
        var resumeTitle = detailChapters.getOrNull(resumeIndex)?.title
            ?: shelfItem?.chapterTitle?.takeIf { it.isNotEmpty() }
            ?: histItem?.chapterTitle ?: ""
        val originalCount = detailChapters.size.takeIf { it > 0 }
            ?: original.chapterCount
        val wasPlaying = isCurrent && player.playing
        detailSwitchingKey = candidate.sourceKey
        detailSwitchError = null
        detailSwitchJob?.cancel()
        detailSwitchJob = viewModelScope.launch {
            val result = try {
                val (fullBook, chapters, desc) = fetchDetail(candidate.book)
                require(chapters.isNotEmpty()) { "新源这本书还没有章节" }
                val matched = matchChapterIndex(
                    chapters, resumeTitle, resumeIndex, originalCount,
                ).takeIf { it >= 0 }
                    ?: resumeIndex.coerceIn(0, chapters.lastIndex)
                Result.success(Triple(fullBook, chapters, desc) to matched)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 被取消（切书/新一轮换源）：只清自己这轮的忙碌标记
                if (detailSwitchingKey == candidate.sourceKey) {
                    detailSwitchingKey = null
                }
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            // 只清自己这轮的标记：迟到结果不许把新书/新一轮的防重入关掉
            if (detailSwitchingKey == candidate.sourceKey) {
                detailSwitchingKey = null
            }
            if (detailBook?.id != original.id) return@launch
            result.onSuccess { (detail, matched0) ->
                var matched = matched0
                // 拉目录期间进度可能已推进（连播下一集/拖动/断点落盘）：
                // 以此刻真实进度重新对位，不拿发起时的旧集号/秒数
                // 覆盖迁移与续播，防进度被换源拉回去
                val freshIndex: Int?
                val freshPos: Int?
                val freshTitle: String?
                if (isCurrent && playerBook?.id == original.id) {
                    freshIndex = player.chapterIndex
                    freshPos = player.positionSec.toInt()
                    freshTitle = playerChapters.getOrNull(freshIndex)?.title
                        ?: detailChapters.getOrNull(freshIndex)?.title
                } else {
                    val freshShelf = shelf.firstOrNull {
                        it.key == original.id || it.key == original.coverKey
                    }
                    val freshHist = history
                        .filter {
                            it.bookKey == original.id ||
                                it.bookKey == original.coverKey
                        }
                        .maxByOrNull { it.updatedAt }
                    freshIndex = freshShelf?.chapterIndex
                        ?: freshHist?.chapterIndex
                    freshPos = freshShelf?.positionSec
                        ?: freshHist?.positionSec
                    freshTitle = freshShelf?.chapterTitle
                        ?.takeIf { it.isNotEmpty() }
                        ?: freshHist?.chapterTitle
                }
                if (freshIndex != null && freshPos != null &&
                    (freshIndex != resumeIndex || freshPos != resumePos)
                ) {
                    resumeIndex = freshIndex
                    resumePos = freshPos
                    if (!freshTitle.isNullOrEmpty()) resumeTitle = freshTitle
                    matched = matchChapterIndex(
                        detail.second, resumeTitle, resumeIndex, originalCount,
                    ).takeIf { it >= 0 }
                        ?: resumeIndex.coerceIn(0, detail.second.lastIndex)
                }
                val (fullBook, chapters, desc) = detail
                // 只换音频来源不换封面（同自动换源口径），源名显示新源
                val switched = keepOriginalDisplay(original, fullBook)
                bookCache[switched.id] = switched
                detailBook = switched
                detailChapters = chapters
                detailDescOrder = desc
                detailLoading = false
                detailPartialLoading = false
                detailError = null
                detailSwitchCandidates = emptyList()
                detailSwitchMessage =
                    "已换到「${candidate.sourceName}」，保留第 ${matched + 1} 集进度"
                // 书架/历史全部身份行迁新源并统一 coverKey（见 migrateSwitchIdentity）
                val chapter = chapters[matched]
                migrateSwitchIdentity(original, switched, chapters, matched, resumePos)
                // 拉目录期间用户可能已暂停/切书：以此刻状态为准，
                // 不许按发起时的 wasPlaying 把已暂停的播放顶起来
                if (isCurrent && playerBook?.id == original.id &&
                    player.chapterIndex == resumeIndex
                ) {
                    if (wasPlaying && player.playing) {
                        // 同集断点续播新源，不跳播放页
                        launchPlay {
                            startChapter(switched, chapters, matched, resumePos)
                        }
                    } else {
                        // 暂停中：卸旧源媒体，点播放走新源同集断点；
                        // 旧源队列快照/取址闭包一并作废，服务不兜底旧源
                        PlaybackQueueBridge.clear()
                        controller.stop()
                        mediaKeyLoaded = null
                        playerBook = switched
                        playerChapters = chapters
                        playerChapterTitle = chapter.title
                        player = player.copy(
                            bookId = switched.id,
                            chapterIndex = matched,
                            positionSec = resumePos.toFloat(),
                            playing = false,
                        )
                    }
                }
            }.onFailure {
                detailSwitchError = "换源失败：${friendlyError(it)}"
            }
        }
    }

    /**
     * 换源身份迁移（手动/自动/撤销换源共用）：书架与历史里原书 id、
     * coverKey、新源 id 三种 key 的行全部合并迁到 coverKey 一行
     * （历史逐天合并、全部天数），旧 key 行删除，防身份分叉。
     * 与 flushProgress 共用 flushMutex 串行，迁移中途的断点落盘
     * 不会把旧身份行写回来或覆盖合并结果；整批在一个事务里。
     */
    private fun migrateSwitchIdentity(
        original: Book,
        switched: Book,
        chapters: List<Chapter>,
        matchedIndex: Int,
        positionSec: Int,
    ) {
        val chapter = chapters.getOrNull(matchedIndex) ?: return
        val identityKeys = setOf(original.id, original.coverKey, switched.id)
        // 目录按统一身份也缓存一份：从书架（id=coverKey）进详情直接命中
        chaptersCache[switched.coverKey] = chapters
        chaptersCacheAt[switched.coverKey] = System.currentTimeMillis()
        bookCache[switched.id] = switched
        // 追更状态跟随统一身份：旧 key 作废，新源集数为已知基线
        val hadFollow = identityKeys.any { followStates.containsKey(it) }
        identityKeys.forEach { followStates.remove(it) }
        if (hadFollow) {
            followStates[switched.coverKey] = FollowState(chapters.size, 0)
            val snapshot = followStates.toMap()
            // 日期为空（今日还没查过追更）不落盘，免得把空日期写成已查；
            // 下次 maybeCheckFollowUpdates 会整表落盘
            followCheckedDate?.let { date ->
                viewModelScope.launch {
                    settingsStore.saveFollowState(FollowCodec.encode(date, snapshot))
                }
            }
        }
        val shelfSnapshot = shelf.toList()
        val historySnapshot = history.toList()
        viewModelScope.launch(Dispatchers.IO) {
            // DB 事务内失败整体回滚（不留半迁）；但界面/播放已切新源，
            // 强行回滚 UI 会打断已起播的新源，故失败退避重试整批迁移，
            // 仍失败明确提示（旧写法异常未捕获直接崩、身份永久分叉）
            var attempt = 0
            while (true) {
                try {
                    flushMutex.lock()
                    try {
                        db.withTransaction {
                            val nowMs = System.currentTimeMillis()
                            // 内存快照可能落后刚落盘的 flush：书架各 key 与
                            // 历史今日各 key 再从 DB 取最新，DB 版优先
                            val shelfRows = (
                                identityKeys.mapNotNull { db.shelfDao().get(it) } +
                                    shelfSnapshot.filter { it.key in identityKeys }
                                ).distinctBy { it.key }
                            val today = LocalDate.now().toEpochDay()
                            val historyRows = (
                                identityKeys.mapNotNull { db.historyDao().get("$it|$today") } +
                                    historySnapshot.filter { it.bookKey in identityKeys }
                                ).distinctBy { it.key }
                            mergedShelfRowForSwitch(
                                shelfRows, identityKeys, switched, chapters.size,
                                matchedIndex, chapter.title, chapter.durationSec,
                                positionSec, nowMs,
                            )?.let { merged ->
                                identityKeys.filter { it != switched.coverKey }
                                    .forEach { db.shelfDao().delete(it) }
                                db.shelfDao().upsert(merged)
                            }
                            val mergedHistory = mergedHistoryRowsForSwitch(
                                historyRows, identityKeys, switched, chapters.size,
                                matchedIndex, chapter.title, chapter.durationSec,
                                positionSec, nowMs,
                            )
                            if (mergedHistory.isNotEmpty()) {
                                identityKeys.filter { it != switched.coverKey }
                                    .forEach { db.historyDao().deleteByBook(it) }
                                mergedHistory.forEach { db.historyDao().upsert(it) }
                            }
                        }
                    } finally {
                        flushMutex.unlock()
                    }
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    attempt++
                    io.github.aaa0820.audiobook.player.DiagLog.log(
                        "migrateSwitchIdentity failed attempt=$attempt err=${t.message}",
                    )
                    if (attempt >= 3) {
                        withContext(Dispatchers.Main) {
                            toast("换源进度迁移失败，书架/历史可能还停在旧源")
                        }
                        break
                    }
                    delay(1_000L * attempt)
                }
            }
        }
    }

    private fun loadDetail(book: Book, forceNetwork: Boolean = false) {
        detailJob?.cancel()
        detailRefreshJob?.cancel()
        detailLoading = true
        detailPartialLoading = false
        detailError = null
        detailChapters = emptyList()
        val completion = CompletableDeferred<Triple<Book, List<Chapter>, Boolean>>()
        detailCompletion = completion
        val job = viewModelScope.launch {
            // 落盘缓存先显：重启/隔天再进同书，目录秒出不等源抓章；
            // 过期且免费源后台低优先级静默刷新，付费源不自动刷新扣分
            if (!forceNetwork) {
                val disk = withContext(Dispatchers.IO) { detailDiskCache.load(book.id) }
                if (disk != null && detailBook?.id != book.id) {
                    // 已切到别的书：不再白拉网络，等待者立即走 fallback
                    completion.completeExceptionally(
                        IllegalStateException("详情已切换"),
                    )
                    return@launch
                }
                if (disk != null && detailBook?.id == book.id) {
                    detailBook = disk.book
                    detailChapters = disk.chapters
                    detailDescOrder = disk.chapterOrderDesc
                    detailLoading = false
                    detailPartialLoading = false
                    completion.complete(Triple(disk.book, disk.chapters, disk.chapterOrderDesc))
                    detailError = null
                    bookCache[disk.book.id] = disk.book
                    chaptersCache[disk.book.id] = disk.chapters; chaptersCacheAt[disk.book.id] = disk.savedAtMs
                    detailDescCache[disk.book.id] = disk.chapterOrderDesc
                    preResolveDetailChapter(disk.book, disk.chapters)
                    if (!disk.isFresh(System.currentTimeMillis()) &&
                        !pointsSaverApplies(sourceByKey(book.sourceKey))
                    ) {
                        scheduleDetailRefresh(book)
                    }
                    return@launch
                }
            }
            // 源 details 抛任何 Throwable（含 Error）都进错误态可重试，不闪退
            val result = try {
                Result.success(
                    fetchDetail(
                        book,
                        forceNetwork = forceNetwork,
                        onPartial = { (fullBook, chapters, desc) ->
                            // 部分目录先显（详情头+首批集），补全后整表替换；
                            // 回调在源线程，切主线程改状态，且只增不减防乱序覆盖
                            viewModelScope.launch(Dispatchers.Main) {
                                // 只认本轮 loadDetail 的部分目录：已取消的
                                // 旧轮迟到回调不许写进新一轮同书详情
                                if (detailCompletion === completion &&
                                    detailBook?.id == book.id && detailLoading &&
                                    chapters.size > detailChapters.size
                                ) {
                                    detailBook = fullBook
                                    detailChapters = chapters
                                    detailDescOrder = desc
                                    detailPartialLoading = true
                                }
                            }
                        },
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            if (detailBook?.id != book.id) {
                // 等待者必须被唤醒走 fallback，不许永久 await；
                // loading 只在本轮仍是当前轮时清，防把新书的转圈关掉
                completion.completeExceptionally(
                    IllegalStateException("详情已切换"),
                )
                if (detailCompletion === completion) {
                    detailLoading = false
                    detailPartialLoading = false
                }
                return@launch
            }
            result.onSuccess { (fullBook, chapters, desc) ->
                detailBook = fullBook
                detailChapters = chapters
                detailDescOrder = desc
                completion.complete(Triple(fullBook, chapters, desc))
                // 补全前已点播：播放列表从部分前缀换成完整目录，当前集 index 不变
                if (playerBook?.id == book.id && playerChapters.size < chapters.size) {
                    playerChapters = chapters
                    chaptersCache[book.id] = chapters; chaptersCacheAt[book.id] = System.currentTimeMillis()
                    schedulePrefetch()
                }
                preResolveDetailChapter(fullBook, chapters)
            }.onFailure {
                detailError = friendlyError(it)
                completion.completeExceptionally(it)
            }
            if (detailCompletion === completion) {
                detailLoading = false
                detailPartialLoading = false
            }
        }
        detailJob = job
        // 兜底：detailJob 被切书/点播/返回取消时 completion 永不
        // complete，pending.await() 的点播/取址会永久挂起。job 无论
        // 怎么结束，未 complete 的一律异常完成唤醒等待者走 fallback；
        // 本轮仍是当前轮时顺带清 loading，不留转圈死页。
        job.invokeOnCompletion { cause ->
            if (!completion.isCompleted) {
                completion.completeExceptionally(
                    cause?.takeIf {
                        it !is kotlinx.coroutines.CancellationException
                    } ?: IllegalStateException("详情加载已取消"),
                )
            }
            if (detailCompletion === completion) {
                detailLoading = false
                detailPartialLoading = false
            }
        }
    }

    /**
     * 落盘目录过期后的后台刷新：延迟几秒+低优先级，不抢用户点播/翻目录；
     * 刷新成功且还停在该书详情才替换（集数变了目录自动更新），失败保留缓存不报错。
     */
    private fun scheduleDetailRefresh(book: Book) {
        detailRefreshJob?.cancel()
        detailRefreshJob = viewModelScope.launch {
            delay(DETAIL_REFRESH_DELAY_MS)
            if (detailBook?.id != book.id || screen != Screen.Detail) return@launch
            val result = try {
                Result.success(
                    fetchDetail(book, forceNetwork = true, priority = JsPriority.Low),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            // 刷新期间被取消（切书/点播）：迟到结果不写详情/播放列表
            currentCoroutineContext().ensureActive()
            result.onSuccess { (fullBook, chapters, desc) ->
                if (detailBook?.id == book.id && screen == Screen.Detail) {
                    detailBook = fullBook
                    detailChapters = chapters
                    detailDescOrder = desc
                    if (playerBook?.id == book.id &&
                        playerChapters.size < chapters.size
                    ) {
                        playerChapters = chapters
                    }
                }
            }
        }
    }

    /**
     * 拉详情：章节规范化（去重/desc 反转/0 起 index）在源层
     * SourceMapping.buildDetail 统一完成，这里拿到的已是早→新正序，
     * 后续播放/进度/下载都按 index 对位，不受源返回顺序影响；
     * 本层只补总集数口径，不再二次反转。
     * 返回 (详情书目, 正序章节, 源是否声明倒序——只决定详情初始展示)。
     * 映射/解析在 Default 线程（1501 集 JSON 解析+标题清洗不堵主线程），
     * JS 执行走优先级队列（详情默认高优先级插队，后台刷新/追更低优先级）。
     */
    /** 落盘目录过期后台刷新去重（bookId 集）：同一本书只跑一轮 */
    private val diskDetailRefreshing = mutableSetOf<String>()

    private suspend fun fetchDetail(
        book: Book,
        forceNetwork: Boolean = false,
        priority: JsPriority? = null,
        onPartial: ((Triple<Book, List<Chapter>, Boolean>) -> Unit)? = null,
        /** 需要的最小集数（点播/取址的集下标+1）：缓存目录不够长就走网络补全 */
        minChapters: Int = 0,
        /** false 时只吃缓存不走网络（付费源省积分的后台补目录） */
        allowNetwork: Boolean = true,
    ): Triple<Book, List<Chapter>, Boolean> {
        // 未显式指定时继承调用方优先级（预取/追更的低优先级不被详情顶成高），
        // 都没有才默认高（用户正在等目录）
        val effectivePriority = priority ?: currentCoroutineContext()[JsPriority]
            ?: JsPriority.High
        // 源已删不回退当前无关源取数（串台+泄漏书目给无关插件）；
        // 仅显式无源书（sourceKey 空）才用当前源
        val source = sourceByKey(book.sourceKey)
            ?: (if (book.sourceKey.isBlank()) currentSource else null)
            ?: throw IllegalStateException("这本书的源已被删除，重新导入源或换源后再试")
        // 详情缓存全源复用（付费不重复扣分、免费重复进详情零等待），
        // 手动重试/后台刷新/追更走 forceNetwork 拉新
        if (!forceNetwork) {
            val cachedChapters = chaptersCache[book.id]?.takeIf { it.isNotEmpty() }
            val cachedBook = bookCache[book.id]
            if (cachedChapters != null && cachedBook != null &&
                cachedChapters.size >= minChapters
            ) {
                return Triple(cachedBook, cachedChapters, detailDescCache[book.id] ?: false)
            }
            // 落盘目录复用到播放链（2026-12-28 用户「详情已加载、到播放页
            // 还要加载」）：此前只有详情页 loadDetail 吃落盘缓存，书架/历史
            // 续播、重启恢复、播放页目录 sheet 走 fetchDetail 直接重拉源
            // details（多页抓章几秒到几十秒）。现在先吃落盘（读盘+解析
            // 千集约几十毫秒），过期且免费源后台低优先级刷新替换，
            // 付费源不自动刷新扣分；目录不够长（新集超出落盘）才走网络。
            val disk = withContext(Dispatchers.IO) { detailDiskCache.load(book.id) }
            if (disk != null && disk.chapters.size >= minChapters &&
                disk.chapters.isNotEmpty()
            ) {
                bookCache[disk.book.id] = disk.book
                chaptersCache[disk.book.id] = disk.chapters
                chaptersCacheAt[disk.book.id] = disk.savedAtMs
                detailDescCache[disk.book.id] = disk.chapterOrderDesc
                if (!disk.isFresh(System.currentTimeMillis()) &&
                    !pointsSaverApplies(source)
                ) {
                    refreshDiskDetailInBackground(book)
                }
                return Triple(disk.book, disk.chapters, disk.chapterOrderDesc)
            }
            if (!allowNetwork) {
                throw IllegalStateException("目录还没缓存，打开详情页加载一次")
            }
        }
        countPaidCall(source)
        // 章节已在源层规范化为正序；这里只补总集数（部分目录保留已知总数，详情头不跳动）
        fun normalize(detail: io.github.aaa0820.audiobook.source.BookDetail): Triple<Book, List<Chapter>, Boolean> {
            val mapped = detail.chapters
            val full = detail.book.copy(
                chapterCount = when {
                    !detail.complete -> maxOf(mapped.size, detail.book.chapterCount, book.chapterCount)
                    mapped.isNotEmpty() -> mapped.size
                    else -> detail.book.chapterCount
                },
            )
            return Triple(full, mapped, detail.chapterOrderDesc)
        }
        val (fullBook, chapters, desc) = withContext(Dispatchers.Default + effectivePriority) {
            val detail = engine.details(
                source = source,
                book = book,
                // 部分只转发正序前缀；不进 chaptersCache/落盘，完整返回才缓存
                onPartial = onPartial?.let { callback ->
                    { partial: io.github.aaa0820.audiobook.source.BookDetail ->
                        if (!partial.complete && !partial.chapterOrderDesc &&
                            partial.chapters.isNotEmpty()
                        ) {
                            callback(normalize(partial))
                        }
                    }
                },
                // 付费源禁止真分页增加请求次数（省积分）：一次全量+增量映射
                allowPaging = !source.paid,
            )
            normalize(detail)
        }
        // 调用方已取消（切书/点播取消详情加载）：迟到目录不写缓存/
        // 落盘，防旧轮结果覆盖新一轮同书目录与时间戳
        currentCoroutineContext().ensureActive()
        bookCache[fullBook.id] = fullBook
        detailDescCache[fullBook.id] = desc
        // 残缺目录不进完整缓存/落盘：否则被当完整永不刷新、集数错误
        if (chapters.isNotEmpty() && chapters.size >= fullBook.chapterCount) {
            chaptersCache[fullBook.id] = chapters
            chaptersCacheAt[fullBook.id] = System.currentTimeMillis()
            viewModelScope.launch(Dispatchers.IO) {
                detailDiskCache.save(
                    DetailCacheData(fullBook, chapters, desc, System.currentTimeMillis(), complete = true),
                )
            }
        }
        return Triple(fullBook, chapters, desc)
    }

    /**
     * 落盘目录过期后的后台刷新（播放链触发）：低优先级拉新目录，
     * 成功后更新内存/落盘缓存，正在播/正在看这本书时同步播放列表与
     * 详情目录（只增不减）；失败保留旧缓存不报错、不打断播放。
     */
    private fun refreshDiskDetailInBackground(book: Book) {
        synchronized(diskDetailRefreshing) {
            if (!diskDetailRefreshing.add(book.id)) return
        }
        viewModelScope.launch {
            try {
                delay(DETAIL_REFRESH_DELAY_MS)
                val (fullBook, chapters, desc) = try {
                    fetchDetail(book, forceNetwork = true, priority = JsPriority.Low)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    return@launch
                }
                currentCoroutineContext().ensureActive()
                if (chapters.isEmpty()) return@launch
                if (playerBook?.id == book.id && playerChapters.size < chapters.size) {
                    playerChapters = chapters
                }
                if (detailBook?.id == book.id && detailChapters.size < chapters.size) {
                    detailBook = fullBook
                    detailChapters = chapters
                    detailDescOrder = desc
                }
            } finally {
                synchronized(diskDetailRefreshing) { diskDetailRefreshing.remove(book.id) }
            }
        }
    }

    /** 加入/移出书架（Room 落盘；加入时带上当前播放断点） */
    fun toggleShelf(book: Book) {
        bookCache[book.id] = book
        viewModelScope.launch {
            // 旧行可能以原书 id 为 key（统一 coverKey 前的存量）：
            // 两种 key 都查，移出时一并删，加入时不与旧行并存分叉
            val existing = withContext(Dispatchers.IO) {
                db.shelfDao().get(book.coverKey) ?: db.shelfDao().get(book.id)
            }
            if (existing != null) {
                withContext(Dispatchers.IO) {
                    db.shelfDao().delete(book.coverKey)
                    if (book.id != book.coverKey) db.shelfDao().delete(book.id)
                }
            } else {
                val isCurrent = playerBook?.id == book.id
                val chapter = if (isCurrent) currentChapter else null
                // 非当前书加入书架带历史断点，不清零续播
                val hist = if (isCurrent) null else history
                    .filter { it.bookKey == book.coverKey || it.bookKey == book.id }
                    .maxByOrNull { it.updatedAt }
                val entity = book.copy(id = book.coverKey).toShelfEntity(
                    chapterIndex = if (isCurrent) player.chapterIndex else hist?.chapterIndex ?: 0,
                    chapterTitle = chapter?.title ?: hist?.chapterTitle ?: "",
                    durationSec = chapter?.durationSec ?: hist?.durationSec ?: 0,
                    positionSec = if (isCurrent) player.positionSec.toInt() else hist?.positionSec ?: 0,
                    progress = if (isCurrent) bookProgress() else hist?.progress ?: 0f,
                    updatedAt = System.currentTimeMillis(),
                )
                withContext(Dispatchers.IO) { db.shelfDao().upsert(entity) }
            }
        }
    }

    // ---- 播放（resolveAudio 直链 + MediaController 真播）----
    var player by mutableStateOf(PlayerUiState())
        private set
    var playerBook by mutableStateOf<Book?>(null)
        private set
    var playerChapters by mutableStateOf<List<Chapter>>(emptyList())
    /** playerChapters 属于哪本书（起播/认领时写，防换书残留旧目录） */
    private var playerChaptersBookId: String? = null
        private set
    /** 章节列表未加载时（重启恢复断点）迷你播放器显示的章节名 */
    var playerChapterTitle by mutableStateOf("")
        private set
    var playerLoading by mutableStateOf(false)
        private set
    /**
     * 转圈是否显示：缓冲持续超过 [BUFFERING_SPINNER_DELAY_MS] 才显示。
     * 已缓冲的集 prepare 到 READY 通常几百毫秒内，无条件立即转圈
     * 只会闪一下像没缓冲；图标先翻播放态即时反馈，真等才转圈。
     */
    var playerBuffering by mutableStateOf(false)
        private set
    private var bufferingSpinnerJob: Job? = null

    private fun scheduleBufferingSpinner() {
        if (playerBuffering || bufferingSpinnerJob?.isActive == true) return
        bufferingSpinnerJob = viewModelScope.launch {
            delay(BUFFERING_SPINNER_DELAY_MS)
            if (playerLoading || controller.playbackState == Player.STATE_BUFFERING) {
                playerBuffering = true
            }
        }
    }

    private fun clearBufferingSpinner() {
        bufferingSpinnerJob?.cancel()
        bufferingSpinnerJob = null
        playerBuffering = false
    }
    var playerError by mutableStateOf<String?>(null)
        private set

    /** 正在后台自动换源（内部防重入，播放页不显示候选行） */
    private var switchingSource = false
    /** 播放失败延迟重试轮次（网络恢复自愈）：同集失败清零 */
    private var failureRetryRounds = 0
    private var failureRetryJob: Job? = null
    private var switchJob: Job? = null
    private var switchForKey: String? = null
    private val switchTriedSources = mutableSetOf<String>()
    private var switchOriginal: SwitchSnapshot? = null

    val currentBook: Book? get() = playerBook
    val currentChapters: List<Chapter> get() = playerChapters
    val currentChapter: Chapter? get() = playerChapters.getOrNull(player.chapterIndex)

    private val controller = PlayerController(app).also { it.connect() }
    /** 已装进播放器的媒体 key（bookId:chapterIndex[@quality]），状态同步按此核对防串集/串音质 */
    private var mediaKeyLoaded: String? = null
    /** 出错自愈重试过的集 key：同集只重试一次，成功起播后清零 */
    private var errorRetryKey: String? = null

    private fun mediaKey(bookId: String, chapterIndex: Int): String =
        PrefetchCache.cacheKey(bookId, chapterIndex, settings.audioQuality)
    private var playJob: Job? = null
    /** 起播代次：连续切集时旧任务作废，迟到结果/异常不得覆盖新集状态（切上一集再切下一集会暂停的竞态修复） */
    private var playGeneration = 0
    /** 假播放看门狗计数：显示播放中但实际没出声的连续 tick 数 */
    private var fakePlayingTicks = 0
    /** 最近一次装载起播时刻：切集后短窗内的迟到 ENDED/外部暂停事件是旧集的，不许打停新集 */
    private var lastStartAtMs = 0L
    /** 缓冲卡死看门狗：BUFFERING 且位置不前进的连续 tick 数 */
    private var bufferingStuckTicks = 0
    private var bufferingStuckPosSec = -1f
    /**
     * 延迟跳片头（2026-12-27「跳到20秒就不播放了」）：起播前带位置装载
     * （setMediaItem(item, 20_000)）时，渐进式音频要先 Range 拉未缓冲区间，
     * 不支持 Range/无 seek 表的源会卡在落点 BUFFERING 不出声。
     * 改为 0 秒静音起播、真出声（isPlaying）后再 seek 到落点，
     * 位置到位恢复音量——听不到片头，也不在未缓冲区间冷启动。
     */
    private var pendingIntroSeekSec = 0
    private var pendingIntroSeekKey: String? = null
    private var pendingIntroSeekAtMs = 0L
    /** 已 seek 待恢复音量的落点秒数，0=无 */
    private var pendingVolumeRestoreSec = 0
    private var pendingVolumeRestoreAtMs = 0L
    /**
     * 跳片头守卫（2026-12-28「跳完了，片头也不播放」第360集落点00:23
     * 暂停）：seek 落点后 playWhenReady 被外部打停（音频焦点/耳机/
     * 系统面）时旧逻辑只同步 UI 暂停、无人恢复。守卫窗内自动 resume
     * （封顶次数见 introGuardShouldResume），真出声到落点即完成；
     * 用户点暂停/手动 seek/定时/拔耳机/切集走 cancelPendingIntroSeek
     * 清守卫，主动暂停不被顶起来。
     */
    private var introGuardKey: String? = null
    private var introGuardTargetSec = 0
    private var introGuardSinceMs = 0L
    private var introGuardResumeAttempts = 0
    private var introGuardLastResumeMs = 0L

    /** 取消延迟跳片头并恢复音量（用户暂停/手动 seek/切集/关闭时） */
    private fun cancelPendingIntroSeek() {
        if (pendingIntroSeekSec > 0 || pendingVolumeRestoreSec > 0) {
            controller.setVolume(1f)
        }
        pendingIntroSeekSec = 0
        pendingIntroSeekKey = null
        pendingVolumeRestoreSec = 0
        introGuardKey = null
        introGuardTargetSec = 0
        introGuardResumeAttempts = 0
        io.github.aaa0820.audiobook.player.PlaybackService.disarmIntroGuard()
    }

    /**
     * 延迟跳片头推进：真出声后 seek 落点；5 秒还没出声也 seek 兜底
     * （不无限静音等）。seek 后位置到位（≥落点-2 秒）或再过 5 秒恢复音量。
     * 由播放事件与每秒 tick 双路调用。
     */
    private fun maybeApplyPendingIntroSeek() {
        // 跳片头守卫：落点后被外部打停自动恢复，真出声到落点完成，
        // 窗口过期/恢复次数封顶仍停就放弃并恢复音量（不与来电死磕）
        val guardKey = introGuardKey
        if (guardKey != null) {
            val nowMs = System.currentTimeMillis()
            val elapsedMs = nowMs - introGuardSinceMs
            when {
                controller.currentMediaId != guardKey -> {
                    introGuardKey = null
                    introGuardTargetSec = 0
                }
                introGuardDone(
                    controller.isPlaying,
                    controller.positionMs / 1000f,
                    introGuardTargetSec,
                ) -> {
                    io.github.aaa0820.audiobook.player.DiagLog.log("introGuard done target=$introGuardTargetSec " +
                            "attempts=$introGuardResumeAttempts",
                    )
                    if (PlaybackService.introGuardTargetSec == introGuardTargetSec) {
                        PlaybackService.disarmIntroGuard()
                    }
                    introGuardKey = null
                    introGuardTargetSec = 0
                    introGuardResumeAttempts = 0
                }
                // 用户/耳机键暂停：守卫立即解除不顶起（原先通知栏
                // 暂停在守卫窗内会被恢复一次）
                !controller.playWhenReady &&
                    io.github.aaa0820.audiobook.player.KeepPlaying
                        .isUserPauseReason(controller.lastPlayWhenReadyReason) -> {
                    introGuardKey = null
                    introGuardTargetSec = 0
                    introGuardResumeAttempts = 0
                    PlaybackService.disarmIntroGuard()
                    if (pendingVolumeRestoreSec > 0) {
                        pendingVolumeRestoreSec = 0
                        controller.setVolume(1f)
                    }
                }
                introGuardShouldResume(
                    elapsedMs, controller.playWhenReady, introGuardResumeAttempts,
                ) && nowMs - introGuardLastResumeMs >= 1_000 -> {
                    introGuardResumeAttempts++
                    introGuardLastResumeMs = nowMs
                    io.github.aaa0820.audiobook.player.DiagLog.log("introGuard resume attempt=$introGuardResumeAttempts " +
                            "target=$introGuardTargetSec state=${controller.playbackState}",
                    )
                    controller.resume()
                    player = player.copy(playing = true)
                }
                elapsedMs >= INTRO_GUARD_WINDOW_MS ||
                    (!controller.playWhenReady &&
                        introGuardResumeAttempts >= INTRO_GUARD_MAX_RESUMES) -> {
                    io.github.aaa0820.audiobook.player.DiagLog.log("introGuard giveUp target=$introGuardTargetSec " +
                            "attempts=$introGuardResumeAttempts elapsedMs=$elapsedMs",
                    )
                    if (PlaybackService.introGuardTargetSec == introGuardTargetSec) {
                        PlaybackService.disarmIntroGuard()
                    }
                    introGuardKey = null
                    introGuardTargetSec = 0
                    introGuardResumeAttempts = 0
                    if (pendingVolumeRestoreSec > 0) {
                        pendingVolumeRestoreSec = 0
                        controller.setVolume(1f)
                    }
                }
            }
        }
        if (pendingVolumeRestoreSec > 0) {
            val posSec = controller.positionMs / 1000f
            if (posSec >= pendingVolumeRestoreSec - 2f ||
                System.currentTimeMillis() - pendingVolumeRestoreAtMs >= 5_000
            ) {
                pendingVolumeRestoreSec = 0
                controller.setVolume(1f)
            }
            return
        }
        if (pendingIntroSeekSec <= 0) return
        if (mediaKeyLoaded == null || controller.currentMediaId != pendingIntroSeekKey) return
        // 静音等待期用户在通知栏/耳机暂停：取消跳片头恢复音量，
        // 缓冲追上后不许 resume 顶起用户暂停；焦点打停则原地等
        if (!controller.playWhenReady) {
            if (io.github.aaa0820.audiobook.player.KeepPlaying
                    .isUserPauseReason(controller.lastPlayWhenReadyReason)
            ) {
                cancelPendingIntroSeek()
                player = player.copy(playing = false)
            }
            return
        }
        // 缓冲没追上落点不 seek：374集日志 introSeek 后无 pwr=false，
        // 不是被打停，是 seek 进未缓冲区间 BUFFERING 停在落点。
        // 静音继续播等缓冲；位置自然到落点直接恢复音量（不 seek 不卡）。
        // 旧「5秒没出声也 seek 兜底」正是把慢源推进未缓冲区的元凶，删掉。
        when (io.github.aaa0820.audiobook.player.introSeekDecision(
            controller.positionMs / 1000f,
            controller.bufferedPositionMs / 1000f,
            pendingIntroSeekSec,
        )) {
            io.github.aaa0820.audiobook.player.IntroSeekDecision.Wait -> return
            io.github.aaa0820.audiobook.player.IntroSeekDecision.Unmute -> {
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "introSeek unmute pos=${controller.positionMs / 1000} " +
                        "target=$pendingIntroSeekSec",
                )
                pendingIntroSeekSec = 0
                pendingIntroSeekKey = null
                controller.setVolume(1f)
                controller.resume()
                player = player.copy(playing = true)
                return
            }
            io.github.aaa0820.audiobook.player.IntroSeekDecision.Seek -> Unit
        }
        if (!controller.isPlaying &&
            controller.playbackState == Player.STATE_BUFFERING
        ) return
        val target = pendingIntroSeekSec
        val targetKey = pendingIntroSeekKey
        pendingIntroSeekSec = 0
        pendingIntroSeekKey = null
        // 先立守卫再 seek：日志实证 pwr 事件发生在武装前(guardLeft=0)，
        // seek 途中被打停时守卫还没立、事件错过就停在落点
        introGuardKey = targetKey
        introGuardTargetSec = target
        introGuardSinceMs = System.currentTimeMillis()
        introGuardResumeAttempts = 0
        introGuardLastResumeMs = 0L
        io.github.aaa0820.audiobook.player.PlaybackService.armIntroGuard(target)
        controller.seekTo(target.toLong())
        controller.resume()
        player = player.copy(playing = true)
        pendingVolumeRestoreSec = target
        pendingVolumeRestoreAtMs = System.currentTimeMillis()
        io.github.aaa0820.audiobook.player.DiagLog.log("introSeek applied target=$target buffered=${controller.bufferedPositionMs / 1000} key=$targetKey")
    }
    /** 正在自动进下一集（防片尾触发与 STATE_ENDED 双重推进） */
    private var advancing = false
    private var advancingSinceMs = 0L
    /** 上次连播推进时刻（防误跳锁③：2 秒内不重复推进，服务/界面共用口径） */
    private var lastAdvanceAtMs = 0L
    /** 本集播完已处理（连播/定时停/真末尾停）：tick ENDED 兜底不重复推进，
     *  防定时停下后 tick 又把下一集顶起来。装载新集/重点本集时清掉 */
    private var endedHandledKey: String? = null
    /** 已在列表末尾刷新过目录的集 key：同集只刷新一次，仍末尾就真停 */
    private var endRefreshKey: String? = null
    /** 末尾目录刷新 30 秒延迟重试 job（只留一轮，防匿名 delay 叠加重复推进） */
    private var endRefreshRetryJob: Job? = null
    /** 末尾刷新失败重试计数（key=bookId:chapterIndex）：拉目录失败/超时
     *  不算确认末尾，清标记让 tick 兜底重试，封顶 3 次防死循环刷源 */
    private val endRefreshAttempts = mutableMapOf<String, Int>()
    private var suppressOutroKey: String? = null
    private var pausedAtMs: Long = 0L
    private var restoredOnce = false
    /** 待落盘的实际收听秒数（每秒 tick 累加，flush 时写历史） */
    private var pendingListenedSec = 0
    private var ticksSinceFlush = 0
    /** 进度落盘串行锁：并发 flush 的读改写会互相覆盖 listenedSec/位置 */
    private val flushMutex = kotlinx.coroutines.sync.Mutex()
    private val flushDispatcher =
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "flush-progress").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    private var ensureChaptersJob: Job? = null
    /** 本 VM 注册的服务回调引用：onCleared 只注销自己的，不误清新 VM 的 */
    private var chapterJumpHandlerRef: ((Int) -> Unit)? = null
    private var endedHandlerRef: ((String) -> Boolean)? = null

    /**
     * 播放列表为空时补拉目录（重启恢复断点/UI 重建认领服务媒体后
     * playerChapters 没跟着回来，目录弹层空白、下一集置灰）。
     * 先吃内存/详情缓存；要走网络时付费源默认不自动拉（省积分），
     * 用户打开目录弹层传 allowPaidFetch=true 才拉。
     */
    fun ensurePlayerChapters(allowPaidFetch: Boolean = false) {
        val book = playerBook ?: return
        // 目录带书标记：认领换书后旧书目录残留会用错目录推进/取址
        if (playerChapters.isNotEmpty() &&
            (playerChaptersBookId == null || playerChaptersBookId == book.id)
        ) return
        if (playerChaptersBookId != null && playerChaptersBookId != book.id) {
            playerChapters = emptyList()
            playerChaptersBookId = null
        }
        val cached = chaptersCache[book.id]?.takeIf { it.isNotEmpty() }
            ?: detailChapters.takeIf { detailBook?.id == book.id && it.isNotEmpty() }
        if (cached != null) {
            playerChapters = cached
            return
        }
        if (ensureChaptersJob?.isActive == true) return
        // 付费省积分：落盘/内存缓存照吃（不扣分），只是不走网络拉新目录；
        // 用户打开目录 sheet 传 allowPaidFetch=true 才允许网络
        val allowNetwork = allowPaidFetch ||
            !pointsSaverApplies(sourceByKey(book.sourceKey))
        ensureChaptersJob = viewModelScope.launch {
            val chapters = runCatching {
                fetchDetail(book, allowNetwork = allowNetwork).second
            }.getOrNull()
            if (!chapters.isNullOrEmpty() && playerBook?.id == book.id &&
                playerChapters.size < chapters.size
            ) {
                playerChapters = chapters
                if (playerChapterTitle.isEmpty()) {
                    playerChapterTitle =
                        chapters.getOrNull(player.chapterIndex)?.title ?: ""
                }
            }
        }
    }

    /**
     * 认领服务里已装载的媒体：UI 进程重建/重启恢复时服务可能还在播，
     * 但 mediaKeyLoaded 是空的，tick 同步被它挡住——明明在出声，
     * 播放键却显示暂停态、进度不动。按 mediaId 解析书+集，
     * 对得上当前书（或能从书架/历史找回书）就接管状态同步并补目录。
     */
    private fun reconcileServicePlayback(force: Boolean = false) {
        if ((mediaKeyLoaded != null && !force) || playerLoading) return
        val mediaId = controller.currentMediaId ?: return
        if (mediaKeyLoaded == mediaId) return
        val (bookId, chapterIndex) = parseMediaKey(mediaId) ?: return
        // 身份对齐：自动换源后历史 bookKey 存的是原书 coverKey，
        // 服务 mediaId 里的 bookId 是新源 id，两者对不上时原先认领
        // 直接失败，界面停在旧集旧断点，点播放就把听完的进度拉回去
        // （2026-12-29 日志：服务已连播到 389 集 480 秒，点播放回 50 秒）。
        // 按 sourceKey|bookUrl 重建 id 也算同一本书，认领后把 book.id
        // 对齐 mediaId、原 coverKey 留作封面身份，mediaKey 才对得上。
        val found = playerBook?.takeIf { it.id == bookId || it.coverKey == bookId }
            ?: bookCache[bookId]
            ?: bookCache.values.firstOrNull { it.coverKey == bookId }
            ?: shelf.firstOrNull {
                it.key == bookId || "${it.sourceKey}|${it.bookUrl}" == bookId
            }?.toBook()
            ?: history.firstOrNull {
                it.bookKey == bookId || "${it.sourceKey}|${it.bookUrl}" == bookId
            }?.toBook()
            // 书架/历史/缓存都找不到（换源后新 id 没落盘等）：凭队列
            // 快照拼书认领，集号/位置先对齐服务，目录随后补拉；
            // 原先直接 return，界面永远认旧集、ENDED 无人接管停死
            ?: PlaybackQueueBridge.snapshot
                ?.takeIf { it.bookId == bookId }
                ?.let { snap ->
                    if (playerChapters.isEmpty()) {
                        playerChapters = snap.chapters.mapIndexed { i, c ->
                            Chapter(i, c.title, c.durationSec)
                        }
                    }
                    Book(
                        id = bookId,
                        title = snap.bookTitle,
                        author = "",
                        narrator = "",
                        sourceName = "",
                        category = "",
                        chapterCount = maxOf(
                            snap.knownTotal, snap.chapters.size,
                        ),
                        coverColor = 0xFF8A8A8AL,
                        coverUrl = snap.coverUrl,
                        intro = "",
                        plays = "",
                        rating = "",
                        updated = "",
                        sourceKey = bookId.substringBefore('|', ""),
                        bookUrl = bookId.substringAfter('|', ""),
                    )
                }
            ?: return
        val book = if (found.id == bookId) {
            found
        } else {
            found.copy(id = bookId, coverBookId = found.coverKey)
        }
        playerBook = book
        mediaKeyLoaded = mediaId
        playerChapterTitle =
            playerChapters.getOrNull(chapterIndex)?.title ?: ""
        val durMs = controller.durationMs
        player = player.copy(
            bookId = book.id,
            chapterIndex = chapterIndex,
            positionSec = controller.positionMs / 1000f,
            durationSec = if (durMs > 0) durMs / 1000f else player.durationSec,
            playing = controller.playWhenReady &&
                controller.playbackState != Player.STATE_ENDED,
        )
        io.github.aaa0820.audiobook.player.DiagLog.log(
            "reconcile claim idx=$chapterIndex pos=${controller.positionMs / 1000} " +
                "force=$force key=$mediaId",
        )
        ensurePlayerChapters()
        // 服务兜底连播期间历史断点没跟着走：认领后立即落盘当前集/位置，
        // 下次重启恢复不再拿旧断点把进度拉回去
        flushProgress()
    }

    init {
        controller.onPlayerEvent = { _, _, _, state, error, eventMediaId ->
            maybeApplyPendingIntroSeek()
            if (state == Player.STATE_BUFFERING) scheduleBufferingSpinner()
            else clearBufferingSpinner()
            when {
                error != null && eventMediaId != null &&
                    mediaKeyLoaded != null && eventMediaId != mediaKeyLoaded -> {
                    // 旧集迟到错误：不许归到新集头上触发重试/换源
                    io.github.aaa0820.audiobook.player.DiagLog.log(
                        "staleError ignored event=$eventMediaId loaded=$mediaKeyLoaded",
                    )
                }
                error != null && playerLoading && eventMediaId != mediaKeyLoaded -> {
                    // 新集装载中（mediaKeyLoaded 已清）的错误只能是旧媒体
                    // 或同集重复报错，等装载结果，不提前换源
                    io.github.aaa0820.audiobook.player.DiagLog.log(
                        "loadingError ignored event=$eventMediaId loaded=$mediaKeyLoaded",
                    )
                }
                error != null -> {
                    player = player.copy(playing = false)
                    val errBook = playerBook
                    val errIdx = player.chapterIndex
                    val errPos = (controller.positionMs / 1000).toInt()
                        .takeIf { it > 0 } ?: player.positionSec.toInt()
                    val errKey = errBook?.let { mediaKey(it.id, errIdx) }
                    // 旧地址过期播到缓存区间尾出错：同集先自愈重试一次——
                    // 只失效地址、保留已缓冲音频，重新取址后命中缓存续播；
                    // 还失败才走自动换源。不重试的话部分缓冲免取址
                    // 一遇旧地址过期就整集清缓存+换源，越播越卡。
                    if (errBook != null && errKey != null &&
                        playerChapters.isNotEmpty() &&
                        errorRetryKey != errKey
                    ) {
                        errorRetryKey = errKey
                        prefetchManager.invalidateResolved(
                            errBook.id, errIdx, settings.audioQuality,
                            keepAudioCache = true,
                        )
                        mediaKeyLoaded = null
                        flushProgress()
                        val chapters = playerChapters.toList()
                        launchPlay {
                            startChapter(errBook, chapters, errIdx, errPos)
                        }
                    } else {
                        // 回滚未验证地址：失效该集缓存并卸媒体，再点播放重新取址装载
                        errBook?.let {
                            prefetchManager.invalidateResolved(it.id, errIdx, settings.audioQuality)
                        }
                        mediaKeyLoaded = null
                        flushProgress()
                        handlePlaybackFailure(error)
                    }
                }
                state == Player.STATE_ENDED -> {
                    // 切集迟到 ENDED 守卫：刚装载新集（跳完片头）2.5 秒内、
                    // 位置远离集尾的 ENDED 是上一集的迟到事件，忽略，
                    // 不许把新集当播完推进/停下（2026-12-27 跳完片头自动停止）
                    val staleEnded = System.currentTimeMillis() - lastStartAtMs < 2_500 &&
                        controller.durationMs > 0 &&
                        controller.positionMs < controller.durationMs - 3_000
                    io.github.aaa0820.audiobook.player.DiagLog.log("ENDED idx=${player.chapterIndex} loaded=${playerChapters.size} " +
                            "known=${playerBook?.chapterCount} stale=$staleEnded " +
                            "key=$mediaKeyLoaded loading=$playerLoading advancing=$advancing " +
                            "sleepEp=${player.sleepEpisodes} pwr=${controller.playWhenReady}",
                    )
                    // 防误跳三道锁：集ID对上、起播1.5秒内不算播完、
                    // 2秒内不重复推进（与服务兜底同一判定不打架；
                    // 宽限内被拒的真播完由 tick ENDED 兜底补推进）
                    val locksOk = AdvanceLocks.endedAccepted(
                        mediaKeyLoaded, controller.currentMediaId,
                        System.currentTimeMillis() - lastStartAtMs,
                        lastAdvanceAtMs, System.currentTimeMillis(),
                    )
                    if (!staleEnded && locksOk && mediaKeyLoaded != null &&
                        !playerLoading && !advancing && controller.playWhenReady
                    ) {
                        advanceToNext(fromOutro = false)
                    }
                }
                !controller.playWhenReady && player.playing && !playerLoading &&
                    introGuardKey == null &&
                    System.currentTimeMillis() - lastStartAtMs >= 2_500 &&
                    mediaKeyLoaded != null && controller.currentMediaId == mediaKeyLoaded -> {
                    // 通知栏/耳机等外部暂停同步回 UI
                    pausedAtMs = System.currentTimeMillis()
                    player = player.copy(playing = false)
                    flushProgress()
                }
                controller.playWhenReady && !player.playing && !playerLoading &&
                    mediaKeyLoaded != null &&
                    controller.currentMediaId == mediaKeyLoaded &&
                    state != Player.STATE_ENDED -> {
                    // 通知栏/耳机等外部恢复播放同步回 UI（图标翻暂停态）
                    player = player.copy(playing = true)
                }
            }
        }
        // 通知栏/锁屏/耳机上下集：服务自定义命令回调到这里解析同集直链
        PlaybackService.chapterJumpHandler = { delta -> jumpChapter(delta) }
        chapterJumpHandlerRef = PlaybackService.chapterJumpHandler
        // 服务先接 ENDED 后交回界面：本集归界面管就接下（推进中/加载中
        // 也算接，tick 兜底会补），服务不抢；VM 被清时 onCleared 注销，
        // 服务凭队列快照兜底连播
        PlaybackQueueBridge.endedHandler = { mediaId ->
            if (mediaId != mediaKeyLoaded) {
                // 界面状态与服务集对不上（认领失败/服务兜底连播后
                // UI 还认旧集）：先强制认领再判，不直接回 false
                // 让这集 ENDED 无人接管停死在集尾
                if (!playerLoading && !advancing) {
                    reconcileServicePlayback(force = true)
                }
                if (mediaId == mediaKeyLoaded) {
                    if (!playerLoading && !advancing) {
                        advanceToNext(fromOutro = false)
                    }
                    true
                } else {
                    false
                }
            } else {
                if (!playerLoading && !advancing) advanceToNext(fromOutro = false)
                true
            }
        }
        endedHandlerRef = PlaybackQueueBridge.endedHandler
        // 连上服务先认领已装载媒体（UI 重建时服务可能还在播）
        viewModelScope.launch {
            controller.connected.collect { if (it) reconcileServicePlayback() }
        }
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
        // 服务里若还在播同一集，立即认领同步播放态；目录后台补拉，
        // 打开目录/点下一集不再空白置灰
        reconcileServicePlayback()
        ensurePlayerChapters()
    }

    /**
     * 章节音频地址提供者（真实现）：按 bookId 解析 source+book+chapter
     * -> resolveAudio -> ChapterAudio(url, headers)。预缓冲/跳片头分析/
     * 手动下载共用此入口，注入后自动生效。
     */
    val chapterAudioProvider: suspend (String, Int) -> ChapterAudio? =
        { bookId, chapterIndex -> resolveChapterAudio(bookId, chapterIndex) }

    /**
     * 在途取址去重（bookId:集:音质 -> Deferred）：详情预取址/预缓冲
     * 正在解析的集用户点播时直接共享同一次 resolveAudio，不再先取消
     * 后台任务、排在它后面再解析一遍（源 JS 单线程，两遍就是两倍等待，
     * 付费源还可能重复扣分）。共享任务挂 viewModelScope，单个调用方
     * 取消（切集/取消预取调度）不连带取消共享解析。
     */
    private val inFlightResolve = mutableMapOf<String, Deferred<ChapterAudio?>>()

    private suspend fun resolveChapterAudio(bookId: String, chapterIndex: Int): ChapterAudio? {
        val key = "$bookId:$chapterIndex:${settings.audioQuality.name}"
        val priority = currentCoroutineContext()[JsPriority]
        val deferred = synchronized(inFlightResolve) {
            inFlightResolve[key] ?: viewModelScope.async(
                // 继承首个调用方优先级：点播 High 插队，预取 Low 垫底
                priority ?: JsPriority.Normal,
            ) {
                try {
                    resolveChapterAudioInternal(bookId, chapterIndex)
                } finally {
                    synchronized(inFlightResolve) { inFlightResolve.remove(key) }
                }
            }.also { inFlightResolve[key] = it }
        }
        return deferred.await()
    }

    private suspend fun resolveChapterAudioInternal(
        bookId: String,
        chapterIndex: Int,
    ): ChapterAudio? {
        val book = bookCache[bookId]
            ?: shelf.firstOrNull { it.key == bookId }?.toBook()
            ?: history.firstOrNull { it.bookKey == bookId }?.toBook()
            ?: return null
        val partialHere = detailPartialLoading && detailBook?.id == bookId
        var chapters = chaptersCache[bookId]?.takeIf { it.isNotEmpty() }
            ?: detailChapters.takeIf { detailBook?.id == bookId && it.isNotEmpty() }
                // 部分前缀不进完整缓存，否则后续误认目录已全
                ?.also { if (!partialHere) chaptersCache[bookId] = it.toList() }
            ?: playerChapters.takeIf { playerBook?.id == bookId && it.isNotEmpty() }
                ?.also { if (!partialHere) chaptersCache[bookId] = it.toList() }
        if (chapters == null || chapterIndex >= chapters.size) {
            // 补全中且集还没到：等完整目录，不重复拉源（付费不重复扣分）
            val pending = detailCompletion?.takeIf {
                detailLoading && detailBook?.id == bookId
            }
            chapters = pending?.let {
                runCatching { it.await().second }.getOrNull()
            } ?: chapters ?: runCatching {
                fetchDetail(book, minChapters = chapterIndex + 1).second
            }.getOrNull()
        }
        chapters ?: return null
        val chapter = chapters.getOrNull(chapterIndex) ?: return null
        val source = sourceByKey(book.sourceKey)
            ?: (if (book.sourceKey.isBlank()) currentSource else null)
            ?: return null
        // 已解析地址复用：付费插件 2 小时（省积分，下载/重播不重复扣分），
        // 免费源 10 分钟。原先免费源不复用，预取/跳片头分析/重播每回都
        // 重新走源 JS 取址，单线程队列被后台任务堵住、点集排队等。
        // 播放失败会失效该集缓存，下次重新取址
        prefetchManager.peekResolved(
            bookId, chapterIndex,
            if (pointsSaverApplies(source)) {
                PointsSaver.PAID_ADDRESS_TTL_MS
            } else {
                PrefetchManager.ADDRESS_TTL_MS
            },
            settings.audioQuality,
        )?.let { return it }
        countPaidCall(source)
        val audio = engine.resolveAudio(source, book, chapter, settings.audioQuality)
        val chapterAudio = ChapterAudio(
            chapterIndex = chapterIndex,
            url = audio.url,
            headers = audio.headers,
            durationSec = chapter.durationSec,
            actualQuality = audio.actualQuality,
        )
        prefetchManager.storeResolved(bookId, chapterIndex, chapterAudio, settings.audioQuality)
        return chapterAudio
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
        failureRetryJob?.cancel()
        // 用户显式点播：解除删历史墓碑，重新记录
        deletedHistoryTombstones.remove(book.coverKey)
        deletedHistoryTombstones.remove(book.id)
        io.github.aaa0820.audiobook.player.PlaybackQueueBridge
            .deletedHistoryShelfKey = null
        bookCache[book.id] = book
        if (childLockedNow()) {
            // 先停正在播的旧书并按旧书落盘，再切到点的书，
            // 否则 tick 守卫会把旧集位置写进新书进度
            if (player.playing || playerLoading) {
                cancelPendingIntroSeek()
                playJob?.cancel()
                controller.pause()
                flushProgress()
                player = player.copy(playing = false)
                advancing = false
            }
            playerBook = book
            playerLoading = false
            playerError = childLockText()
            if (screen != Screen.Player) playerOrigin = screen
            if (!collapseTo(Screen.Player)) screen = Screen.Player
            return
        }
        if (screen != Screen.Player) playerOrigin = screen
        if (!collapseTo(Screen.Player)) screen = Screen.Player
        val previousPlayerBookId = playerBook?.id
        val previousCoverKey = playerBook?.coverKey
        val previousPlayerBook = playerBook
        playerBook = book
        // 服务里有未认领的媒体（界面被清期间兜底连播）：先认领落盘
        // 真实进度，再按用户点的集决策，不拿旧断点覆盖已听完的进度
        if (!playerLoading && controller.currentMediaId != null &&
            mediaKeyLoaded != controller.currentMediaId
        ) {
            reconcileServicePlayback(force = true)
            playerBook = book
        }
        // 同一集已装在播放器里（暂停/播完后重点）：直接 seek+resume，
        // 不重走取址+setMediaItem+prepare 把已缓冲的内存缓冲全丢掉重攒
        // 同书异身份（历史行 id=coverKey、正在播 id=新源 id）：
        // 已装载的就是这集，走快路径不重走取址像点不了
        val sameBookLoaded = mediaKeyLoaded != null &&
            player.chapterIndex == chapterIndex &&
            (book.id == previousPlayerBookId ||
                book.coverKey == previousCoverKey ||
                book.id == previousCoverKey)
        val sameKey = if (sameBookLoaded) {
            mediaKeyLoaded!!
        } else {
            mediaKey(book.id, chapterIndex)
        }
        if (playerError == null && !playerLoading &&
            mediaKeyLoaded == sameKey && controller.currentMediaId == sameKey
        ) {
            // 同书异身份快路径保留正在播的书身份，tick/mediaKey 不串
            if (sameBookLoaded && previousPlayerBook != null) {
                playerBook = previousPlayerBook
            }
            val controllerPosSec = (controller.positionMs / 1000).toInt()
            val startSec = when {
                // 书架/历史断点比播放器真实位置旧一大截（服务连播后
                // 历史没跟上）：以真实位置续播，不拉回旧断点重听
                positionSec > 0 && controllerPosSec > positionSec + 30 ->
                    (controllerPosSec - settings.resumeRewindSec)
                        .coerceAtLeast(0)
                positionSec > 0 ->
                    (positionSec - settings.resumeRewindSec).coerceAtLeast(0)
                else -> positionSec.coerceAtLeast(0)
            }
            clearBufferingSpinner()
            cancelPendingIntroSeek()
            endedHandledKey = null
            // 快路径也要补目录：认领服务媒体后章节可能还没回来
            if (!chapters.isNullOrEmpty() && playerChapters.size < chapters.size) {
                playerChapters = chapters
            } else if (playerChapters.isEmpty()) {
                ensurePlayerChapters()
            }
            player = player.copy(
                bookId = playerBook?.id ?: book.id,
                chapterIndex = chapterIndex,
                positionSec = startSec.toFloat(), playing = true, volume = 1f,
            )
            controller.setVolume(1f)
            controller.seekTo(startSec.toLong())
            controller.resume()
            schedulePrefetch()
            return
        }
        // 点集取址优先：取消排队中的预取/跳片头分析/详情加载/
        // 封面借搜/详情预取址，源 JS 单线程串行，后台任务不取消会
        // 堵在取址前面排队（正在执行的那一个打不断，排队中的清掉）
        prefetchManager.cancelSchedule()
        skipJob?.cancel()
        // 切集作废进行中的自动换源，防换源迟到把新集覆盖/打暂停
        switchJob?.cancel(); switchingSource = false
        cancelCoverEnhanceForPlayback()
        preResolveJob?.cancel()
        if (skipStatus == SkipStatus.Analyzing) skipStatus = SkipStatus.Unknown
        // 同书目录补全中不取消：部分前缀先播，补全后播放列表自动换完整目录；
        // 续块低优先级，取址高优先级可插队到块间
        if (detailBook?.id != book.id) detailJob?.cancel()
        detailRefreshJob?.cancel()
        playerLoading = true
        scheduleBufferingSpinner()
        playerError = null
        // 目录同步复用：详情已加载的目录立即进播放列表，播放页目录
        // sheet 打开即有、不等 startChapter 协程更不重拉（换书才替换，
        // 同书只增不减防部分前缀把完整目录顶掉）
        if (!chapters.isNullOrEmpty() &&
            (previousPlayerBookId != book.id || playerChapters.size < chapters.size)
        ) {
            playerChapters = chapters
            chapters.getOrNull(chapterIndex)?.let { playerChapterTitle = it.title }
        }
        // 点播立即响应：图标先翻暂停态，取址/缓冲在后台，真等超 450ms 才转圈
        player = player.copy(playing = true)
        launchPlay {
            val partialHere = detailPartialLoading && detailBook?.id == book.id
            val pending = detailCompletion?.takeIf {
                detailLoading && detailBook?.id == book.id
            }
            val resolved = when {
                // 点的集在已加载前缀内：立即播，不等补全
                !chapters.isNullOrEmpty() && chapterIndex < chapters.size -> chapters
                // 续播集还没补全到/目录未到：等完整目录，不重复拉源
                pending != null -> runCatching { pending.await().second }.getOrNull()
                    ?: chapters?.takeIf { it.isNotEmpty() }
                    ?: fetchDetail(book, minChapters = chapterIndex + 1).second
                !chapters.isNullOrEmpty() -> chapters
                else -> chaptersCache[book.id]?.takeIf { it.size > chapterIndex }
                    ?: fetchDetail(book, minChapters = chapterIndex + 1).second
            }
            startChapter(
                book, resolved, chapterIndex,
                if (positionSec == 0) effectiveIntroSec() else positionSec,
                applyRewind = positionSec > 0,
                introNotice = positionSec == 0,
                introSkip = positionSec == 0,
            )
        }
    }

    private fun launchPlay(block: suspend () -> Unit) {
        playJob?.cancel()
        val generation = ++playGeneration
        playJob = viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // 已被更新的切集取代：旧集迟到异常（取消被 runCatching 吞掉后
                // 抛的取址失败等）不许把新集打成暂停/触发换源
                if (generation != playGeneration) return@launch
                io.github.aaa0820.audiobook.player.DiagLog.log("launchPlay failed idx=${player.chapterIndex} err=${e.message}",
                )
                playerLoading = false
                if (controller.playbackState != Player.STATE_BUFFERING) {
                    clearBufferingSpinner()
                }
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
        introSkip: Boolean = false,
    ) {
        // 已被切集/暂停取消的旧任务：即使上游 runCatching 吞了
        // CancellationException 进到这里，也不许改状态/装载旧集
        currentCoroutineContext().ensureActive()
        val generation = playGeneration
        // 所有起播路径（点集/上下集/自动连播/换源重试）的共同入口：
        // 封面借搜先让路，起播后在下面补触发延迟跑
        cancelCoverEnhanceForPlayback()
        val idx = chapterIndex.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
        val chapter = chapters.getOrNull(idx)
            ?: throw IllegalStateException("这本书还没有章节")
        if (skipBookId != book.id) {
            skipBookId = book.id
            skipDetection = null
            skipStatus = SkipStatus.Unknown
        }
        playerBook = book
        playerChapters = chapters
        playerChaptersBookId = book.id
        // 部分前缀不进完整缓存；补全完成时 loadDetail 会换完整目录并缓存。
        // 时间戳只在真拉目录时写（fetchDetail/loadDetail）：起播每集刷新
        // 时间戳会让目录年龄永远只有一集时长，末尾刷新判定失效播完就停
        if (!(detailPartialLoading && detailBook?.id == book.id)) {
            chaptersCache[book.id] = chapters
            if (chaptersCacheAt[book.id] == null) {
                chaptersCacheAt[book.id] = System.currentTimeMillis()
            }
        }
        bookCache[book.id] = book
        playerChapterTitle = chapter.title
        val startSec = when {
            // 跳片头落点安全化：落点进片尾区/越集尾就不跳，
            // 防跳完片头直接 ENDED 或被片尾判定推进停下
            introSkip -> safeIntroStartSec(
                positionSec, chapter.durationSec, outroSecForBook(book.id),
            )
            applyRewind && positionSec > 0 ->
                (positionSec - settings.resumeRewindSec).coerceAtLeast(0)
            else -> positionSec.coerceAtLeast(0).let { pos ->
                if (chapter.durationSec > 0) pos.coerceAtMost(chapter.durationSec) else pos
            }
        }
        player = player.copy(
            bookId = book.id, chapterIndex = idx,
            positionSec = startSec.toFloat(),
            durationSec = chapter.durationSec.toFloat(),
            playing = true, volume = 1f,
        )
        playerLoading = true
        scheduleBufferingSpinner()
        playerError = null
        mediaKeyLoaded = null
        endedHandledKey = null
        val addressTtlMs = if (pointsSaverApplies(sourceByKey(book.sourceKey))) {
            PointsSaver.PAID_ADDRESS_TTL_MS
        } else {
            PrefetchManager.ADDRESS_TTL_MS
        }
        // 地址缓存命中（内存，预取/刚解析过）直接播：跳过 cachedAudio
        // 的磁盘元数据+DownloadManager 查询，全缓冲集靠 cacheKey 命中
        // SimpleCache、不必先证明全缓冲。地址过期/没有才查全缓冲
        // （免取址直接 prepare，重启也不等源），最后才高优先级取址。
        // 跳片头实际从 0 秒装载，覆盖判定按装载落点算
        val loadStartSec = if (introSkip && startSec > 0) 0 else startSec
        val audio = prefetchManager.peekResolved(
            book.id, idx, addressTtlMs, settings.audioQuality,
        ) ?: withContext(Dispatchers.IO) {
            // 全缓冲免取址；部分缓冲（播过一段）落点被缓存覆盖也免取址，
            // 用落盘旧地址起播续拉，不再每次点进去干等源取址重新缓冲
            prefetchManager.cachedAudio(book.id, idx, settings.audioQuality)
                ?: prefetchManager.partiallyCachedAudio(
                    book.id, idx, loadStartSec, chapter.durationSec,
                    settings.audioQuality,
                )
        } ?: withContext(JsPriority.High) {
            prefetchManager.freshAudio(
                book.id, idx, chapterAudioProvider,
                ttlMs = addressTtlMs,
                quality = settings.audioQuality,
            )
        }
            ?: throw IllegalStateException("拿不到这一集的播放地址，源可能已失效或需要登录")
        // 取址期间用户又切了集：本任务已作废，不许把旧集装进播放器覆盖新集
        if (generation != playGeneration) return
        currentCoroutineContext().ensureActive()
        // 跳片头不带位置冷启动：0 秒静音起播，出声后再 seek 落点
        // （maybeApplyPendingIntroSeek），防未缓冲区间卡死不出声。
        // 续播位置（非跳片头）保持带位置装载，断点续播不回退到头。
        val deferIntroSeek = introSkip && startSec > 0
        cancelPendingIntroSeek()
        val started = controller.play(
            mediaId = mediaKey(book.id, idx),
            audioUrl = audio.url,
            title = chapter.title,
            bookTitle = book.title,
            // 通知/锁屏/vivo 原子听书封面升大图，不拿 290 小图糊系统面
            coverUrl = book.coverUrl?.let { upgradeCoverUrl(it) },
            startPositionSec = if (deferIntroSeek) 0L else startSec.toLong(),
            cacheKey = PrefetchCache.cacheKey(book.id, idx, settings.audioQuality),
            headers = audio.headers,
        )
        if (!started) throw IllegalStateException("播放服务未连接，请稍后重试")
        lastStartAtMs = System.currentTimeMillis()
        bufferingStuckTicks = 0
        currentActualQuality = audio.actualQuality
        controller.setSpeed(player.speed)
        if (deferIntroSeek) {
            pendingIntroSeekSec = startSec
            pendingIntroSeekKey = mediaKey(book.id, idx)
            pendingIntroSeekAtMs = System.currentTimeMillis()
            controller.setVolume(0f)
        } else {
            controller.setVolume(1f)
        }
        mediaKeyLoaded = mediaKey(book.id, idx)
        publishQueueSnapshot()
        // 起播成功清重试标记（重试装载本身不清，防同集连环重试）：
        // 延迟清，错误紧跟装载时标记还在
        viewModelScope.launch {
            delay(60_000)
            // 只认本轮起播：期间切集又切回同集时旧计时不许清掉
            // 新一轮的失败重试计数
            if (generation == playGeneration &&
                mediaKeyLoaded == mediaKey(book.id, idx) && controller.isPlaying
            ) {
                errorRetryKey = null
                failureRetryRounds = 0
            }
        }
        player = player.copy(playing = true)
        playerLoading = false
        advancing = false
        // 以下全在 controller.play() 之后：落盘异步 IO，
        // 跳片头分析延迟 6s、预取延迟 3s、封面增强延迟 10s，
        // 且 JS 调用全是 Low，不抢起播与下一集取址
        flushProgress(markPlayed = true)
        ensureSkipAnalysis()
        schedulePrefetch()
        ensureCoverEnhanced(book)
        if (introNotice && startSec > 0) {
            showSkipNotice("已跳过片头 ${fmtTime(startSec)}") {
                seek(0f)
            }
        }
    }

    /**
     * 发布连播队列快照给播放服务：界面被系统清掉后服务凭它兜底连播
     * 下一集。起播成功/定时集数变化/跳头尾锁定后调用，快照里的
     * 跳片头秒数与定时剩余保持最新。
     *
     * 同时注册服务兜底取址闭包（2026-12-29 日志：预取窗口只在界面
     * 在时滚动，界面被清后服务连播几集耗尽预取、399 集 giveUp
     * noAddress 停集尾）：闭包只捕获下面取出的局部独立对象
     * （引擎/源/书/目录副本/预取管理器），绝不引用 VM 成员，
     * VM 被清后仍可用；onCleared 不注销它，关胶囊随快照一并作废。
     */
    private fun publishQueueSnapshot() {
        val book = playerBook ?: return
        val key = mediaKeyLoaded ?: return
        if (playerChapters.isEmpty()) return
        val source = sourceByKey(book.sourceKey)
        val prefetchOff = pointsSaverApplies(source) ||
            source?.prefetchAllowed == false
        PlaybackQueueBridge.publish(
            QueueSnapshot(
                currentMediaId = key,
                bookId = book.id,
                chapterIndex = player.chapterIndex,
                chapters = playerChapters.map { ChapterLite(it.title, it.durationSec) },
                bookTitle = book.title,
                coverUrl = book.coverUrl?.let { upgradeCoverUrl(it) },
                introSec = effectiveIntroSec(),
                quality = settings.audioQuality,
                sleepLeft = player.sleepEpisodes,
                startedAtMs = lastStartAtMs,
                prefetchAllowed = !prefetchOff,
                // 已知总集数：已加载是部分前缀时服务到末尾先拉
                // 新目录确认，不误认真末尾停播
                knownTotal = maxOf(book.chapterCount, playerChapters.size),
                // 分钟定时截止时刻：界面被清服务看门狗到点停播
                sleepDeadlineMs = if (player.sleepRemainSec > 0) {
                    System.currentTimeMillis() +
                        player.sleepRemainSec * 1_000L
                } else {
                    0L
                },
                // 服务端断点落盘字段：界面被清后服务凭它写 shelf/history
                shelfKey = book.coverKey,
                sourceKey = book.sourceKey,
                bookUrl = book.bookUrl,
                urlAsIs = book.urlAsIs,
                author = book.author,
                narrator = book.narrator,
                sourceName = book.sourceName,
                coverColor = book.coverColor,
            ),
        )
        // 以下全取局部变量再进闭包：闭包内出现任何 VM 成员引用都会
        // 把整个 VM 钉在桥上（界面被清也回收不掉），改这里先查捕获。
        // 付费源后台真解析的计数走 HTTP 层 PaidCallCounter 回调
        // （不捕获 VM、不钉 VM）：后台集取址的 vsaa 请求同样计入
        // 今日调用，不再少记
        val eng = engine
        val src = source
        val bk = book
        // var：已加载目录之外取址时拉新目录后替换，后续集直接用新目录
        var chs = playerChapters.toList()
        // 拉新目录确认末尾的口径与界面 refreshAtEnd 一致：免费源
        // 一律可拉，付费源只在已知还有更多集时拉（不白扣积分）
        val mayFetchDetail = !pointsSaverApplies(source) ||
            book.chapterCount > chs.size
        val pm = prefetchManager
        val quality = settings.audioQuality
        val ttlMs = if (pointsSaverApplies(source)) {
            PointsSaver.PAID_ADDRESS_TTL_MS
        } else {
            PrefetchManager.ADDRESS_TTL_MS
        }
        PlaybackQueueBridge.addressResolver = if (src == null) {
            null
        } else {
            { bookId, chapterIndex ->
                if (bookId != bk.id) {
                    null
                } else {
                    var chapter = chs.getOrNull(chapterIndex)
                    if (chapter == null && mayFetchDetail) {
                        // 部分前缀/旧缓存到末尾：拉完整目录确认有没有
                        // 这集（新集发布/补全），有就更新闭包目录续播，
                        // 没有才算真末尾。原先直接 null 服务 giveUp 停播。
                        val detail = eng.details(src, bk)
                        if (detail.chapters.isNotEmpty()) {
                            chs = detail.chapters
                            chapter = chs.getOrNull(chapterIndex)
                        }
                    }
                    if (chapter == null) {
                        null
                    } else {
                        pm.peekResolved(bookId, chapterIndex, ttlMs, quality)
                            ?: run {
                                val audio = eng.resolveAudio(
                                    src, bk, chapter, quality,
                                )
                                ChapterAudio(
                                    chapterIndex = chapterIndex,
                                    url = audio.url,
                                    headers = audio.headers,
                                    durationSec = chapter.durationSec,
                                    actualQuality = audio.actualQuality,
                                ).also {
                                    pm.storeResolved(
                                        bookId, chapterIndex, it, quality,
                                    )
                                }
                            }
                    }
                }
            }
        }
    }

    /**
     * 播放失败自动换源：同书名去其他启用源并发搜，匹配同名书，
     * 定位同集（集号/标题）断点续播；逐个候选试，全部失败才报中文错误。
     * 后台直接换、不显示候选行（2026-12-26 用户指令）；
     * 换源成功只有短暂轻提示可撤销（回原源）。
     */
    /**
     * 播放失败延迟重试：自愈重试+自动换源都失败多半是网络/源站
     * 暂时问题，原先直接报错停播等用户点。退避 15/30/60 秒自动
     * 重试原集（清换源尝试记录可再换一轮），用户切集/
     * 已恢复播放即取消；3 轮仍失败才停下报错。
     */
    private fun scheduleFailureRetry(errorText: String) {
        val book = playerBook ?: return
        val index = player.chapterIndex
        if (failureRetryRounds >= 3) return
        val delaySec = listOf(15L, 30L, 60L)[failureRetryRounds]
        failureRetryRounds++
        io.github.aaa0820.audiobook.player.DiagLog.log(
            "failureRetry round=$failureRetryRounds delaySec=$delaySec idx=$index",
        )
        playerError = "$errorText，${delaySec}秒后自动重试"
        failureRetryJob?.cancel()
        failureRetryJob = viewModelScope.launch {
            delay(delaySec * 1_000L)
            if (playerBook?.id != book.id ||
                player.chapterIndex != index || player.playing ||
                playerLoading || switchingSource
            ) return@launch
            switchTriedSources.clear()
            switchForKey = null
            prefetchManager.invalidateResolved(
                book.id, index, settings.audioQuality,
            )
            mediaKeyLoaded = null
            playBook(
                book, index, player.positionSec.toInt(),
                playerChapters.toList().ifEmpty { null },
            )
        }
    }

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
            switchOriginal = SwitchSnapshot(
                book, playerChapters.toList(), player.chapterIndex,
                player.positionSec.toInt(),
            )
        }
        // 省积分：自动换源只去免费源搜，不自动扣付费插件积分
        val (others, _) = PointsSaver.filterAutoCandidates(
            settings.pointsSaver,
            sources.filter { it.enabled && !it.isRadio && it.key !in switchTriedSources },
        ) { it.paid }
        if (others.isEmpty()) {
            playerLoading = false
            scheduleFailureRetry(errorText)
            if (failureRetryRounds >= 3) playerError = errorText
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
        scheduleBufferingSpinner()
        playerError = "这一集播放失败，正在换源…"
        switchJob?.cancel()
        switchJob = viewModelScope.launch {
            // 并发搜其他源同名书，搜到一个试一个（竞速到达）：
            // 原先等全部源搜完才逐个试，源 JS 单线程串行、慢源
            // 搜索要等满 30s 超时，已搜到的候选也干等
            // （2026-12-30 428 集取址失败后换源又等 35s 才出声）。
            // 候选试播的详情/取址是 High 优先级，插队到排队中的
            // 搜索前面；换成后取消剩余搜索，不再白占 JS 队列
            val arrivals =
                kotlinx.coroutines.channels.Channel<SwitchCandidate?>(
                    kotlinx.coroutines.channels.Channel.UNLIMITED,
                )
            others.forEach { switchTriedSources.add(it.key) }
            val searchJobs = others.map { source ->
                async {
                    countPaidCall(source)
                    val books = try {
                        kotlinx.coroutines.withTimeoutOrNull(30_000) {
                            engine.search(source, book.title, 1)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        null
                    }.orEmpty()
                    arrivals.trySend(
                        matchSameBook(books, book)?.let {
                            SwitchCandidate(source.key, source.name, it)
                        },
                    )
                }
            }
            var switched = false
            var remaining = others.size
            while (remaining > 0 && !switched) {
                val candidate = arrivals.receive()
                remaining--
                if (candidate == null) continue
                if (switchForKey != contextKey) break
                currentCoroutineContext().ensureActive()
                io.github.aaa0820.audiobook.player.DiagLog.log(
                    "autoSwitch try source=${candidate.sourceName} " +
                        "remaining=$remaining",
                )
                val ok = try {
                    val (fullBook, chapters, _) = fetchDetail(candidate.book)
                    val idx = matchChapterIndex(
                        chapters, failedTitle, failedIndex, failedCount,
                    )
                    if (idx < 0) {
                        false
                    } else {
                        // 只换音频来源：封面/书名保留原书，借封面/超分缓存不重置
                        val switchedBook =
                            keepOriginalDisplay(original.book, fullBook)
                        startChapter(switchedBook, chapters, idx, resumePos)
                        // 书架/历史身份随自动换源一并迁移统一 coverKey，
                        // 否则书架源字段停在旧源、旧 id 行与 coverKey 行分叉
                        migrateSwitchIdentity(
                            original.book, switchedBook, chapters, idx, resumePos,
                        )
                        true
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    false
                }
                if (ok) {
                    switched = true
                    showSkipNotice("已换到「${candidate.sourceName}」继续播放") {
                        undoSourceSwitch()
                    }
                }
            }
            searchJobs.forEach { it.cancel() }
            if (switchForKey != contextKey) { switchingSource = false; return@launch }
            // 已被用户切集取消：不许把原书状态恢复覆盖新集
            currentCoroutineContext().ensureActive()
            switchingSource = false
            playerLoading = false
            if (!switched) {
                // 全部失败：恢复原书原集状态，报中文错误
                playerBook = original.book
                playerChapters = original.chapters
                playerChapterTitle =
                    original.chapters.getOrNull(original.chapterIndex)?.title ?: failedTitle
                player = player.copy(
                    bookId = original.book.id,
                    chapterIndex = original.chapterIndex,
                    positionSec = original.positionSec.toFloat(),
                    playing = false,
                )
                mediaKeyLoaded = null
                scheduleFailureRetry(errorText)
                if (failureRetryRounds >= 3) playerError = errorText
            }
        }
    }

    /** 撤销换源：回原源原集断点；这次再失败不自动换（尝试记录已含全部源） */
    private fun undoSourceSwitch() {
        val original = switchOriginal ?: return
        sources.forEach { switchTriedSources.add(it.key) }
        // 身份迁回原源（coverKey 不变）：书架/历史源字段不留在被撤销的新源上
        playerBook?.takeIf { it.id != original.book.id }?.let { current ->
            migrateSwitchIdentity(
                current, original.book,
                original.chapters.ifEmpty { playerChapters },
                original.chapterIndex, original.positionSec,
            )
        }
        playBook(
            original.book, original.chapterIndex, original.positionSec,
            original.chapters.ifEmpty { null },
        )
    }

    fun togglePlay() {
        var book = playerBook ?: return
        if (playerLoading) {
            // 加载中点按立即响应：取消取址/装载与换源，不许后台复活出声
            playJob?.cancel()
            switchJob?.cancel(); switchingSource = false
            playerLoading = false
            advancing = false
            clearBufferingSpinner()
            player = player.copy(playing = false)
            controller.pause()
            return
        }
        if (player.playing) {
            pausedByBluetoothDisconnect = false
            cancelPendingIntroSeek()
            // 先停声再刷 UI/落盘：点按立即响应，不等重组与 IO（2026-12-27 顿挫修复）
            controller.pause()
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            clearBufferingSpinner()
            flushProgress()
            // 分钟定时暂停冻结倒计时：重发快照顺延服务截止时刻，
            // 防暂停久了恢复被服务按旧墙钟截止立即停
            publishQueueSnapshot()
            return
        }
        if (childLockedNow()) {
            playerError = childLockText()
            return
        }
        // 点播放前先认领服务当前媒体：界面被清期间服务兜底连播了
        // 几集，UI 还停在旧集旧断点时直接 playBook 会把听完的进度
        // 拉回去重播（2026-12-29「听完又返回去了」）。显式点播放
        // 认领后 book/集/位置以服务为准再决策。
        if (mediaKeyLoaded == null ||
            mediaKeyLoaded != controller.currentMediaId
        ) {
            reconcileServicePlayback(force = true)
            book = playerBook ?: return
        }
        val key = mediaKey(book.id, player.chapterIndex)
        if (playerError != null) {
            // 手动重试：换源尝试记录清零，这次失败可再自动换一轮
            switchTriedSources.clear()
            switchForKey = null
            // 已报错：不 resume 坏媒体，重新 resolveAudio 取址+prepare 装载
            prefetchManager.invalidateResolved(book.id, player.chapterIndex, settings.audioQuality)
            mediaKeyLoaded = null
            playBook(
                book, player.chapterIndex, player.positionSec.toInt(),
                playerChapters.toList().ifEmpty { null },
            )
        } else if (mediaKeyLoaded == key && controller.currentMediaId == key) {
            // 暂停 5 秒以上再续播：往回退设置秒数接上剧情。
            // 落点只认播放器真实位置（见 resumePositionSec）：UI 位置
            // 在界面被清/冻结期间是旧的，拿它比偏差再 seek 回去会把
            // 听完的进度拉回旧断点（389 集 480 秒点播放回 50 秒）。
            val pausedLong = pausedAtMs > 0 &&
                System.currentTimeMillis() - pausedAtMs >= 5_000
            val controllerPosSec = controller.positionMs / 1000f
            val pos = resumePositionSec(
                controllerPosSec, pausedLong, settings.resumeRewindSec,
            )
            if (controller.playbackState == Player.STATE_BUFFERING) {
                scheduleBufferingSpinner()
            } else {
                clearBufferingSpinner()
            }
            // 先出声再刷 UI。只在真要回退几秒接剧情时才 seek，
            // 其余情况原地 resume，不触发重新缓冲顿一下。
            if (player.volume < 1f) controller.setVolume(1f)
            if (pos < controllerPosSec - 0.5f) {
                controller.seekTo(pos.toLong())
            }
            io.github.aaa0820.audiobook.player.DiagLog.log(
                "toggleResume idx=${player.chapterIndex} " +
                    "controllerPos=${controllerPosSec.toInt()} pos=${pos.toInt()}",
            )
            controller.resume()
            player = player.copy(playing = true, positionSec = pos, volume = 1f)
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
        cancelPendingIntroSeek()
        val dur = effectiveDurationSec()
        val target = if (dur > 0) sec.coerceIn(0f, dur) else sec.coerceAtLeast(0f)
        player = player.copy(positionSec = target)
        if (mediaKeyLoaded != null) controller.seekTo(target.toLong())
        flushProgress()
    }

    /** 下一集按钮放行：已加载列表有下一集，或已知总集数还没听完
     *  （旧目录缓存/部分前缀时列表末尾不是真末尾，按钮不许灰死） */
    fun hasNextChapter(): Boolean = AdvanceLogic.hasNext(
        player.chapterIndex, playerChapters.size, playerBook?.chapterCount ?: 0,
    )

    fun jumpChapter(delta: Int) {
        if (childLockedNow()) {
            playerError = childLockText()
            showSkipNotice(childLockText())
            return
        }
        val book = playerBook ?: return
        val next = player.chapterIndex + delta
        if (next !in playerChapters.indices) {
            // 列表末尾再点下一集：先刷新目录确认有没有新集，有就直接播
            if (delta > 0 && next == playerChapters.size) {
                refreshChaptersThenPlay(book, next)
            }
            return
        }
        prefetchManager.cancelSchedule()
        skipJob?.cancel()
        switchJob?.cancel(); switchingSource = false
        cancelCoverEnhanceForPlayback()
        preResolveJob?.cancel()
        if (skipStatus == SkipStatus.Analyzing) skipStatus = SkipStatus.Unknown
        val chapters = playerChapters.toList()
        launchPlay {
            startChapter(book, chapters, next, effectiveIntroSec(), introSkip = true)
        }
    }

    fun setSpeed(speed: Float) {
        player = player.copy(speed = speed)
        controller.setSpeed(speed)
    }

    fun setSleep(minutes: Int) {
        player = player.copy(
            sleepMinutes = minutes, sleepRemainSec = minutes * 60,
            sleepEpisodes = 0, volume = 1f,
        )
        if (pendingIntroSeekSec == 0 && pendingVolumeRestoreSec == 0) {
            controller.setVolume(1f)
        }
        // 截止时刻同步给服务：界面被清分钟定时也到点停
        publishQueueSnapshot()
    }

    /** 定时按集数：播完 N 集停（N=1 即播完本集）；与分钟定时互斥，0=关闭 */
    fun setSleepEpisodes(episodes: Int) {
        player = player.copy(
            sleepEpisodes = episodes.coerceAtLeast(0),
            sleepMinutes = 0, sleepRemainSec = 0, volume = 1f,
        )
        if (pendingIntroSeekSec == 0 && pendingVolumeRestoreSec == 0) {
            controller.setVolume(1f)
        }
        publishQueueSnapshot()
    }

    /**
     * 列表末尾刷新目录再播目标集：旧缓存/部分前缀把当前集误认成
     * 最后一集时（下一集灰色、播完暂停），拉完整目录，目标集存在
     * 就连播；刷新完仍没有才停。返回是否已发起刷新。
     */
    private fun refreshChaptersThenPlay(book: Book, targetIndex: Int): Boolean {
        val key = "${book.id}:${player.chapterIndex}"
        val cacheAgeMs = System.currentTimeMillis() - (chaptersCacheAt[book.id] ?: 0L)
        // 已知总集数取最新：playerBook 的 chapterCount 是起播时旧值，
        // 详情刷新回来的全集数在 bookCache 里，只看旧值会误判真末尾
        val knownTotal = maxOf(
            book.chapterCount, bookCache[book.id]?.chapterCount ?: 0,
        )
        val should = AdvanceLogic.shouldRefreshAtEnd(
            loadedCount = playerChapters.size,
            knownTotal = knownTotal,
            paidSource = pointsSaverApplies(sourceByKey(book.sourceKey)),
            alreadyRefreshed = endRefreshKey == key,
        )
        io.github.aaa0820.audiobook.player.DiagLog.log("refreshAtEnd should=$should target=$targetIndex loaded=${playerChapters.size} " +
                "known=$knownTotal cacheAgeMs=$cacheAgeMs attempts=${endRefreshAttempts[key] ?: 0}",
        )
        if (!should) return false
        endRefreshKey = key
        playerLoading = true
        scheduleBufferingSpinner()
        launchPlay {
            // 拉目录设超时：JS 单线程队列被后台任务堵住时无超时会
            // 永久停在集尾转圈，ENDED/tick 兜底又被 playerLoading 挡住
            val fetched = runCatching {
                kotlinx.coroutines.withTimeoutOrNull(25_000) {
                    fetchDetail(book, forceNetwork = true)
                }
            }.getOrNull()
            val chapters = fetched?.second
            io.github.aaa0820.audiobook.player.DiagLog.log("refreshAtEnd result chapters=${chapters?.size} target=$targetIndex " +
                    "state=${controller.playbackState}",
            )
            if (!chapters.isNullOrEmpty() && playerBook?.id == book.id) {
                playerChapters = chapters
                fetched?.first?.let { full ->
                    if (full.chapterCount > (playerBook?.chapterCount ?: 0)) {
                        playerBook = playerBook?.copy(chapterCount = full.chapterCount)
                    }
                }
            }
            if (!chapters.isNullOrEmpty() && targetIndex in chapters.indices &&
                playerBook?.id == book.id
            ) {
                endRefreshAttempts.remove(key)
                startChapter(
                    book, chapters, targetIndex, effectiveIntroSec(),
                    introSkip = true,
                )
            } else if (chapters.isNullOrEmpty()) {
                // 拉目录失败/超时不算确认末尾：清标记+handled，
                // tick ENDED 兜底会重试推进（封顶 3 次），不静默停
                val attempts = (endRefreshAttempts[key] ?: 0) + 1
                endRefreshAttempts[key] = attempts
                advancing = false
                playerLoading = false
                clearBufferingSpinner()
                if (attempts < 3 && controller.playbackState == Player.STATE_ENDED) {
                    endRefreshKey = null
                    endedHandledKey = null
                    player = player.copy(playing = true)
                } else if (attempts < 10 &&
                    controller.playbackState == Player.STATE_ENDED
                ) {
                    // 3 次快重试仍失败多半网络/源站暂时问题：原先直接
                    // 停播等用户点。30 秒一轮延迟重试（共 10 轮），
                    // 网络恢复自动续播；用户切集/暂停后状态变了不顶起
                    player = player.copy(playing = true)
                    showSkipNotice("目录刷新失败，30秒后自动重试") {
                        endRefreshKey = null
                        endRefreshAttempts.remove(key)
                        endedHandledKey = null
                        advanceToNext(fromOutro = false)
                    }
                    endRefreshRetryJob?.cancel()
                    endRefreshRetryJob = viewModelScope.launch {
                        delay(30_000)
                        if (controller.playbackState ==
                            Player.STATE_ENDED &&
                            playerBook?.id == book.id && !advancing &&
                            !playerLoading
                        ) {
                            endRefreshKey = null
                            endedHandledKey = null
                            advanceToNext(fromOutro = false)
                        }
                    }
                } else {
                    if (controller.playbackState == Player.STATE_ENDED) {
                        player = player.copy(playing = false, sleepEpisodes = 0)
                        controller.pause()
                        PlaybackService.notifyAdvanceStopped()
                        showSkipNotice("目录刷新失败，已停在本集，点下一集重试") {
                            endRefreshKey = null
                            endRefreshAttempts.remove(key)
                            endedHandledKey = null
                            advanceToNext(fromOutro = false)
                        }
                    } else {
                        player = player.copy(playing = controller.playWhenReady)
                    }
                }
                flushProgress()
            } else {
                // 刷新成功仍无下一集：真末尾。已播完才停下并明示原因；
                // 片尾触发/手动点下一集时本集还在播，让它播到真结尾
                // 再由 ENDED 停，不直接掐断
                endRefreshAttempts.remove(key)
                advancing = false
                playerLoading = false
                clearBufferingSpinner()
                if (controller.playbackState == Player.STATE_ENDED) {
                    player = player.copy(playing = false, sleepEpisodes = 0)
                    controller.pause()
                    PlaybackService.notifyAdvanceStopped()
                    showSkipNotice("已是最后一集（共${chapters.size}集）") { togglePlay() }
                } else {
                    player = player.copy(playing = controller.playWhenReady)
                }
                flushProgress()
            }
        }
        return true
    }

    /** 播完/到片尾：默认顺序连播下一集并跳片头；最后一集播完停止 */
    private fun advanceToNext(fromOutro: Boolean) {
        val book = playerBook ?: return
        if (advancing) return
        // 暂停态拖到集尾/片尾判定不自动连播下一集
        if (!controller.playWhenReady && !player.playing) return
        // 防误跳锁③：片尾触发与 ENDED 双路/事件重发 2 秒内只推进一次
        val nowMs = System.currentTimeMillis()
        if (lastAdvanceAtMs > 0 && nowMs - lastAdvanceAtMs < AdvanceLocks.DEDUP_MS) {
            return
        }
        lastAdvanceAtMs = nowMs
        advancing = true
        advancingSinceMs = System.currentTimeMillis()
        endedHandledKey = mediaKeyLoaded
        // 定时按集数：播完这一集后计数，剩 0 集就停下不连播
        val (episodesLeft, stopAfterThis) =
            io.github.aaa0820.audiobook.player.SleepEpisodes
                .onEpisodeFinished(player.sleepEpisodes)
        if (player.sleepEpisodes > 0) {
            player = player.copy(sleepEpisodes = episodesLeft)
        }
        if (stopAfterThis) {
            advancing = false
            player = player.copy(playing = false)
            controller.pause()
            flushProgress()
            PlaybackService.notifyAdvanceStopped()
            showSkipNotice("定时到，已播完本集停下") { togglePlay() }
            return
        }
        val fromIndex = player.chapterIndex
        io.github.aaa0820.audiobook.player.DiagLog.log("advance fromOutro=$fromOutro idx=$fromIndex loaded=${playerChapters.size} " +
                "known=${book.chapterCount} sleepEp=${player.sleepEpisodes}",
        )
        val outroSec = effectiveOutroSec()
        val fromDuration = effectiveDurationSec().toInt()
        val chapters = playerChapters.toList()
        if (fromIndex < chapters.lastIndex) {
            launchPlay {
                startChapter(
                    book, chapters, fromIndex + 1, effectiveIntroSec(),
                    introNotice = !fromOutro,
                    introSkip = true,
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
        } else if (!refreshChaptersThenPlay(book, fromIndex + 1)) {
            // 不刷新就停只剩两种：付费源确定无更多集、或本集已刷新确认过。
            // 明示原因，不再静默暂停让用户以为连播坏了
            io.github.aaa0820.audiobook.player.DiagLog.log("advance stop no-refresh idx=$fromIndex")
            advancing = false
            player = player.copy(playing = false, sleepEpisodes = 0)
            controller.pause()
            flushProgress()
            PlaybackService.notifyAdvanceStopped()
            showSkipNotice("已是最后一集（共${chapters.size}集）") { togglePlay() }
        }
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
        // 独立作用域：onCleared 里 flush 时 viewModelScope 已取消，
        // 挂它上面断点落盘根本不执行、重启恢复旧进度
        // 单线程串行队列保序：多 IO 协程+Mutex 只串行不保序，
        // 旧位置 flush 后执行会覆盖新集进度
        kotlinx.coroutines.CoroutineScope(flushDispatcher).launch {
            runCatching {
            flushMutex.lock()
            try {
            db.shelfDao().get(book.coverKey)?.let { existing ->
                db.shelfDao().upsert(
                    existing.copy(
                        // 源字段跟当前播放书走：换源后书架行自愈到新源，
                        // 不停在旧源（迁移漏掉的路径也对齐）
                        sourceKey = book.sourceKey,
                        bookUrl = book.bookUrl,
                        urlAsIs = book.urlAsIs,
                        sourceName = book.sourceName,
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
            val key = "${book.coverKey}|$day"
            val old = db.historyDao().get(key)
            // 删历史墓碑：同集不写回（删了又复活像点不了），
            // 进下一集解除、恢复记录
            val tombstoneChapter = deletedHistoryTombstones[book.coverKey]
            val historyDeleted = tombstoneChapter != null &&
                tombstoneChapter == chapterIndex
            if (tombstoneChapter != null && !historyDeleted) {
                deletedHistoryTombstones.remove(book.coverKey)
            }
            if (!historyDeleted &&
                (old != null || listenedDelta > 0 || markPlayed)
            ) {
                db.historyDao().upsert(
                    HistoryEntity(
                        key = key,
                        bookKey = book.coverKey,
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
            } finally {
                flushMutex.unlock()
            }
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
            // 单轮异常不许杀死 tick（认领/推进抛错后状态同步停死像暂停）
            try {
                tickOnce()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                io.github.aaa0820.audiobook.player.DiagLog.log("tick error ${e.message}")
            }
        }
    }

    private suspend fun tickOnce() {
            // MediaController 断开（服务进程重启等）：重连，否则
            // resume/pause 全是空操作、状态同步停死像暂停
            if (!controller.connected.value) controller.connect()
            // 服务还在播但 UI 没认领（重建/恢复顺序竞态）：每秒兜底认领一次
            if (mediaKeyLoaded == null) reconcileServicePlayback()
            // 服务已兜底连播到后面的集、UI 还认着旧集：tick 同步被
            // key 不等挡住，位置/集号永远停在旧集，点播放就拉回去。
            // 发现服务集号在 UI 前面就强制重新认领（加载/推进中不抢）。
            if (mediaKeyLoaded != null && !playerLoading && !advancing &&
                controller.currentMediaId != null &&
                controller.currentMediaId != mediaKeyLoaded
            ) {
                val serviceIdx =
                    parseMediaKey(controller.currentMediaId)?.second
                if (serviceIdx != null && serviceIdx > player.chapterIndex) {
                    reconcileServicePlayback(force = true)
                }
            }
            maybeApplyPendingIntroSeek()
            if (playerBook == null) return
            val key = mediaKeyLoaded
            if (key != null && !playerLoading && controller.currentMediaId == key) {
                var p = player
                val durMs = controller.durationMs
                if (durMs > 0) p = p.copy(durationSec = durMs / 1000f)
                val posSec = controller.positionMs / 1000f
                // 延迟跳片头未落点前位置保持落点显示，不被 0 秒起播拉回去跳变
                if (pendingIntroSeekSec == 0 &&
                    (controller.playbackState == Player.STATE_READY ||
                        controller.playbackState == Player.STATE_ENDED || posSec > 0)
                ) {
                    p = p.copy(positionSec = posSec)
                }
                p = p.copy(
                    // 跳片头守卫期内被打停正自动恢复，UI 不先闪成暂停
                    playing = (controller.playWhenReady || introGuardKey == key) &&
                        controller.playbackState != Player.STATE_ENDED,
                )
                player = p
            }
            // 假播放看门狗（2026-12-27 证据图：切到338集通知显示暂停键
            // 即播放中、实际没出声）：playWhenReady=true 但 READY 且 isPlaying
            // 持续为假，或媒体已装载却 IDLE，连续 3 秒判定假播放并自愈一次
            if (player.playing && !playerLoading && mediaKeyLoaded != null &&
                controller.currentMediaId == mediaKeyLoaded &&
                controller.playWhenReady && !controller.isPlaying &&
                controller.playbackState != Player.STATE_BUFFERING
            ) {
                fakePlayingTicks++
                if (fakePlayingTicks >= 3) {
                    fakePlayingTicks = 0
                    if (controller.playbackState == Player.STATE_IDLE) {
                        // 媒体丢了：重新取址装载当前集续播
                        val book = playerBook
                        if (book != null) {
                            mediaKeyLoaded = null
                            playBook(
                                book, player.chapterIndex, player.positionSec.toInt(),
                                playerChapters.toList().ifEmpty { null },
                            )
                        }
                    } else {
                        controller.resume()
                    }
                }
            } else {
                fakePlayingTicks = 0
            }
            // 缓冲卡死看门狗：跳完片头落到未缓冲区间后 BUFFERING
            // 位置 6 秒不前进（假播放看门狗排除 BUFFERING，管不到这）：
            // 原地 seek+resume 重新拉流自愈，不让它停在片头落点不出声
            if (player.playing && !playerLoading && mediaKeyLoaded != null &&
                controller.currentMediaId == mediaKeyLoaded &&
                controller.playWhenReady &&
                controller.playbackState == Player.STATE_BUFFERING
            ) {
                val posNow = controller.positionMs / 1000f
                if (kotlin.math.abs(posNow - bufferingStuckPosSec) < 0.5f) {
                    bufferingStuckTicks++
                } else {
                    bufferingStuckTicks = 0
                    bufferingStuckPosSec = posNow
                }
                if (bufferingStuckTicks >= 6) {
                    bufferingStuckTicks = 0
                    // 不许原地 seek：seek 会重置正在进行的加载，
                    // 每6秒 seek 一次慢源永远缓冲不完、停在落点像暂停
                    // （374集）。只 resume 让 ExoPlayer 把这一段拉完，
                    // 真失败会走 error 自愈重试/换源。
                    io.github.aaa0820.audiobook.player.DiagLog.log(
                        "bufferingStuck pos=${posNow.toInt()} " +
                            "buffered=${controller.bufferedPositionMs / 1000} resumeOnly",
                    )
                    controller.resume()
                }
            } else {
                bufferingStuckTicks = 0
                bufferingStuckPosSec = -1f
            }
            checkPlaybackGuards()
            // 连播兜底（2026-12-28 播完一集暂停在集尾）：ENDED 事件那一刻
            // 若 playerLoading/advancing 挡住推进，事件不重发就永久停在集尾；
            // advancing 若被旧集迟到结果卡住也先自愈。tick 里状态仍 ENDED、
            // 位置在集尾、本集未处理、用户没暂停才补推进（定时停/真末尾
            // 已标记 handled，不会被顶起来）
            if (advancing && !playerLoading &&
                System.currentTimeMillis() - advancingSinceMs > 20_000
            ) {
                advancing = false
            }
            // 推进中加载卡死自愈：末尾刷新/取址挂住时 playerLoading 一直
            // true，ENDED 事件与上面兜底全被挡，集尾永久暂停。状态仍
            // ENDED 且旧集媒体还在（新集装载会先清 mediaKeyLoaded，
            // 不会误伤正常切集）、推进超 30 秒，就重置标记让兜底重试
            if (advancing && playerLoading && mediaKeyLoaded != null &&
                controller.currentMediaId == mediaKeyLoaded &&
                controller.playbackState == Player.STATE_ENDED &&
                System.currentTimeMillis() - advancingSinceMs > 30_000
            ) {
                io.github.aaa0820.audiobook.player.DiagLog.log("watchdog reset stuck advance idx=${player.chapterIndex}")
                advancing = false
                playerLoading = false
                clearBufferingSpinner()
                endedHandledKey = null
                endRefreshKey = null
            }
            if (!advancing && !playerLoading && mediaKeyLoaded != null &&
                controller.currentMediaId == mediaKeyLoaded &&
                controller.playbackState == Player.STATE_ENDED &&
                AdvanceLocks.endedAccepted(
                    mediaKeyLoaded, controller.currentMediaId,
                    System.currentTimeMillis() - lastStartAtMs,
                    lastAdvanceAtMs, System.currentTimeMillis(),
                ) &&
                AdvanceLogic.endedWatchdogReady(
                    positionMs = controller.positionMs,
                    durationMs = controller.durationMs,
                    sinceStartMs = System.currentTimeMillis() - lastStartAtMs,
                    playWhenReady = controller.playWhenReady,
                    alreadyHandled = endedHandledKey == mediaKeyLoaded,
                )
            ) {
                advanceToNext(fromOutro = false)
                return
            }
            if (!player.playing) return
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
                    cancelPendingIntroSeek()
                    controller.pause()
                    controller.setVolume(1f)
                    flushProgress()
                    return
                }
                val vol = if (settings.sleepFadeOut && remain in 1..30) {
                    remain / 30f
                } else {
                    1f
                }
                player = player.copy(sleepRemainSec = remain, volume = vol)
                // 跳片头静音期不许淡出音量把片头放出来
                if (pendingIntroSeekSec == 0 && pendingVolumeRestoreSec == 0) {
                    controller.setVolume(vol)
                }
            }

            // 到片尾起点自动下一集（撤销过本集片尾则不再跳）
            val outroSec = effectiveOutroSec()
            val dur = effectiveDurationSec()
            val currentKey = "${player.bookId}:${player.chapterIndex}"
            // 定时剩最后 1 集：不跳片尾，播到真结尾再停。
            // outroTriggerReady 守卫：真出声+头尾不重叠才推进，
            // 防刚跳完片头（乐观位置/元数据时长）被误判到片尾停下
            if (player.sleepEpisodes != 1 &&
                outroTriggerReady(
                    player.positionSec, dur, effectiveIntroSec(), outroSec,
                    controller.isPlaying,
                ) &&
                suppressOutroKey != currentKey && !advancing
            ) {
                flushProgress()
                advanceToNext(fromOutro = true)
                return
            }

            if (ticksSinceFlush >= 5) {
                flushProgress()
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
    var skipNoticeUndoable by mutableStateOf(false)
        private set
    private var skipNoticeUndo: (() -> Unit)? = null
    private val skipAnalyzer = SkipAnalyzer(MediaCodecPcmExtractor())

    /**
     * 生效的跳片头秒数：自动开且识别可信时用识别值，用户 −1/+1 微调过
     * 本书则按微调值（复验不覆盖），否则手动秒数。
     */
    fun effectiveIntroSec(): Int {
        val d = skipDetection
        return if (settings.autoSkipIntro && d != null &&
            skipBookId == playerBook?.id &&
            d.introUsable
        ) d.userIntroSec ?: d.introSec!! else settings.skipIntroSec
    }

    fun effectiveOutroSec(): Int {
        val d = skipDetection
        return if (settings.autoSkipOutro && d != null &&
            skipBookId == playerBook?.id &&
            d.outroUsable
        ) d.userOutroSec ?: d.outroSec!! else settings.skipOutroSec
    }

    /** 按书取生效片尾秒数（起播时 playerBook 可能还没切到本书，不能走 effectiveOutroSec） */
    private fun outroSecForBook(bookId: String): Int {
        val d = skipDetection
        return if (settings.autoSkipOutro && d != null &&
            skipBookId == bookId &&
            d.outroUsable
        ) d.userOutroSec ?: d.outroSec!! else settings.skipOutroSec
    }

    /**
     * −1/+1 微调片头（长按连加由 UI 重复调用）：本书已自动锁定时微调值
     * 存本书（skip_cache.userIntroSec），即时生效、复验不覆盖；未锁定时
     * 调手动秒数（不关自动识别，识别锁定后以锁定值为准再微调）。
     */
    fun adjustSkipIntro(delta: Int) {
        val book = playerBook
        val d = skipDetection
        if (settings.autoSkipIntro && book != null && d != null &&
            skipBookId == book.id &&
            d.introUsable
        ) {
            val updated = d.copy(
                userIntroSec = adjustedSkipSec(d.userIntroSec ?: d.introSec!!, delta),
            )
            skipDetection = updated
            persistSkipDetection(book.id, updated)
        } else {
            updateSettings {
                it.copy(skipIntroSec = adjustedSkipSec(it.skipIntroSec, delta))
            }
        }
    }

    fun adjustSkipOutro(delta: Int) {
        val book = playerBook
        val d = skipDetection
        if (settings.autoSkipOutro && book != null && d != null &&
            skipBookId == book.id &&
            d.outroUsable
        ) {
            val updated = d.copy(
                userOutroSec = adjustedSkipSec(d.userOutroSec ?: d.outroSec!!, delta),
            )
            skipDetection = updated
            persistSkipDetection(book.id, updated)
        } else {
            updateSettings {
                it.copy(skipOutroSec = adjustedSkipSec(it.skipOutroSec, delta))
            }
        }
    }

    /** 识别/微调落盘（按书一行，含用户微调值） */
    private fun persistSkipDetection(bookId: String, result: SkipDetection) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                db.skipCacheDao().upsert(
                    SkipCacheEntity(
                        bookKey = bookId,
                        introSec = result.introSec,
                        outroSec = result.outroSec,
                        confidence = result.persistConfidence,
                        episodesUsed = result.episodesUsed,
                        sourceChapterIndex = result.sourceChapterIndex,
                        analyzedAt = System.currentTimeMillis(),
                        userIntroSec = result.userIntroSec,
                        userOutroSec = result.userOutroSec,
                    ),
                )
            }
        }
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
     * 后台分析当前书相邻集（当前集起），不卡播放；失败只标 Failed 回退手动。
     * 2026-12-27 智能化：播第一集时并行分析本集+下一集，两集可信立即锁定
     * （听完第一集、进第二集前已锁定跳），第三集随后验证修正；
     * 缓存命中直接用，识别集距当前 >50 集（可能换演播）后台复验更新；
     * 付费源省积分只用已解析/已缓存地址（已播集），不为分析新取址扣分；
     * 手动秒数不被识别覆盖（手动选秒即关自动，见 setManualSkipIntro）。
     */
    private var skipJob: Job? = null
    private var skipFailedAtMs = 0L
    private var skipFailedBookId: String? = null

    private fun lockSkipDetection(bookId: String, result: SkipDetection) {
        if (playerBook?.id != bookId) return
        // 复验/两集先锁定只更新识别值，用户微调值透传保留不被覆盖
        val prev = skipDetection?.takeIf { skipBookId == bookId }
        val merged = result.copy(
            userIntroSec = result.userIntroSec ?: prev?.userIntroSec,
            userOutroSec = result.userOutroSec ?: prev?.userOutroSec,
        )
        skipDetection = merged
        skipStatus = SkipStatus.Ready
        persistSkipDetection(bookId, merged)
        publishQueueSnapshot()
    }

    fun ensureSkipAnalysis() {
        val book = playerBook ?: return
        if (skipStatus == SkipStatus.Analyzing) return
        if (!settings.autoSkipIntro && !settings.autoSkipOutro) return
        val start = player.chapterIndex
        // 已锁定且识别集不远：直接用；太远可能换演播，落到下面后台复验
        val locked = skipDetection?.takeIf { skipBookId == book.id && it.usable }
        if (locked != null && kotlin.math.abs(start - locked.sourceChapterIndex) <= 50) return
        // 失败冷却：同一本书 5 分钟内不重复全量分析抢带宽
        if (locked == null && skipFailedBookId == book.id &&
            System.currentTimeMillis() - skipFailedAtMs < 5 * 60_000L
        ) return
        val lastIndex = playerChapters.lastIndex
        val paidSaver = pointsSaverApplies(sourceByKey(book.sourceKey))
        skipJob?.cancel()
        skipJob = viewModelScope.launch {
            // 晚 6 秒分析：先让起播和预取下一集走完，分析要下头尾音频指纹，
            // 最容易抢 JS 队列与带宽；第一集时长内完成锁定即可
            delay(SKIP_ANALYSIS_DELAY_MS)
            if (locked == null) {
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
                        userIntroSec = cached.userIntroSec,
                        userOutroSec = cached.userOutroSec,
                    )
                    skipStatus = SkipStatus.Ready
                    // 缓存识别集不远直接用；太远继续往下复验（旧值先用着）
                    if (kotlin.math.abs(start - cached.sourceChapterIndex) <= 50) return@launch
                }
            }
            if (playerBook?.id != book.id) return@launch
            if (skipDetection?.usable != true) skipStatus = SkipStatus.Analyzing
            val chapters = (start..minOf(start + 2, lastIndex)).mapNotNull { idx ->
                if (paidSaver) {
                    // 付费省积分：只用已解析地址/已缓存音频，不新取址扣分
                    prefetchManager.peekResolved(
                        book.id, idx, PointsSaver.PAID_ADDRESS_TTL_MS, settings.audioQuality,
                    ) ?: withContext(Dispatchers.IO) {
                        prefetchManager.cachedAudio(book.id, idx, settings.audioQuality)
                    }
                } else {
                    try {
                        withContext(JsPriority.Low) { chapterAudioProvider(book.id, idx) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        null
                    }
                }
            }
            val result = if (chapters.size >= 2) {
                try {
                    skipAnalyzer.analyze(chapters) { partial ->
                        // 两集先锁定：第二集开始前就能跳，不等第三集验证
                        lockSkipDetection(book.id, partial)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    null
                }
            } else {
                null
            }
            currentCoroutineContext().ensureActive()
            if (playerBook?.id != book.id) return@launch
            if (result?.usable == true) {
                lockSkipDetection(book.id, result)
            } else if (skipDetection?.usable != true) {
                skipStatus = SkipStatus.Failed
                skipFailedAtMs = System.currentTimeMillis()
                skipFailedBookId = book.id
            }
        }
    }

    private fun showSkipNotice(text: String, undo: (() -> Unit)? = null) {
        skipNotice = text
        skipNoticeUndo = undo
        skipNoticeUndoable = undo != null
    }

    fun undoSkip() {
        skipNoticeUndo?.invoke()
        skipNotice = null
        skipNoticeUndo = null
        skipNoticeUndoable = false
    }

    fun dismissSkipNotice() {
        skipNotice = null
        skipNoticeUndo = null
        skipNoticeUndoable = false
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
                // 预热地址表/DownloadManager/SimpleCache，首播缓存集不付初始化
                prefetchManager.warmUp()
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
        prefetchStates[PrefetchCache.cacheKey(bookId, chapterIndex, settings.audioQuality)]

    /**
     * 按当前播放位置调度预取：播放/跳集/自动进新集/改设置时调用，
     * 换书跳集自动取消无关预取（手动下载不受影响）。
     */
    fun schedulePrefetch() {
        val book = playerBook ?: return
        // 省积分：付费插件关预缓冲（后面每集预取地址都扣分），下一集手动播再取；
        // capabilities.prefetch=false 的源同样禁止预缓存（元气约定，与 download 独立）
        val source = sourceByKey(book.sourceKey)
        val prefetchOff = pointsSaverApplies(source) ||
            source?.prefetchAllowed == false
        prefetchManager.schedule(
            bookId = book.id,
            fromChapter = player.chapterIndex,
            count = if (prefetchOff) 0 else settings.prefetchCount,
            lastChapterIndex = playerChapters.lastIndex,
            wifiOnly = settings.prefetchWifiOnly,
            // JsPriority.Low 在 PrefetchManager.schedule 调用 provider
            // 处统一加（只此一处，不重复包装）
            provider = chapterAudioProvider,
            quality = settings.audioQuality,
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
        downloadedStates[PrefetchCache.cacheKey(bookId, chapterIndex, settings.audioQuality)]
            ?.status == PrefetchStatus.Cached

    fun downloadState(bookId: String, chapterIndex: Int): PrefetchState? =
        downloadedStates[PrefetchCache.cacheKey(bookId, chapterIndex, settings.audioQuality)]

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
        val key = PrefetchCache.cacheKey(book.id, chapter.index, settings.audioQuality)
        val state = downloadedStates[key]
        if (state?.status == PrefetchStatus.Cached ||
            state?.status == PrefetchStatus.Downloading
        ) {
            manualDownloadKeys.remove(key)
            downloadedStates.remove(key)
            prefetchStates.remove(key)
            prefetchManager.removeDownload(book.id, chapter.index, settings.audioQuality)
            downloadMessage = null
            return
        }
        // capabilities.download=false：该来源不支持下载（与 prefetch 独立，
        // 禁下载但允许预缓存的源预缓冲照常）；已下载的删除在上面分支不受影响
        if (sourceByKey(book.sourceKey)?.downloadAllowed == false) {
            downloadMessage = "该来源不支持下载"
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
        val quality = settings.audioQuality
        viewModelScope.launch {
            val audio = runCatching {
                resolveChapterAudio(book.id, chapter.index)
            }.getOrNull()
            // 取址期间用户已取消下载/清缓存：不许把下载复活
            if (key !in manualDownloadKeys) return@launch
            if (audio == null) {
                downloadedStates[key] = PrefetchState(PrefetchStatus.Failed)
                downloadMessage = "下载失败：拿不到播放地址，源可能已失效"
                return@launch
            }
            prefetchManager.downloadChapter(book.id, chapter.index, audio, quality)
        }
    }

    // ---- 拔耳机暂停 / 连蓝牙自动播放 ----
    @Volatile private var lastBluetoothRemovedAt: Long = 0L
    /** 本次暂停是蓝牙断开造成的：重连自动播放只认这个标记，
     *  手动暂停后连蓝牙不顶起（togglePlay 手动暂停时清） */
    @Volatile private var pausedByBluetoothDisconnect = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            if (settings.simultaneousEnhanced) return
            // 蓝牙刚断开触发的 noisy 按蓝牙开关管，有线拔出按拔耳机开关管
            val fromBluetooth =
                System.currentTimeMillis() - lastBluetoothRemovedAt < 3_000
            val shouldPause = if (fromBluetooth) {
                settings.pauseOnBluetoothDisconnect
            } else {
                settings.pauseOnHeadsetUnplug
            }
            if (!shouldPause || !player.playing) return
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            cancelPendingIntroSeek()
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
            if (bluetooth && playerBook != null && !childLockedNow() &&
                pausedByBluetoothDisconnect
            ) {
                pausedByBluetoothDisconnect = false
                togglePlay()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val bluetooth = removedDevices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
            if (!bluetooth) return
            lastBluetoothRemovedAt = System.currentTimeMillis()
            if (settings.simultaneousEnhanced) return
            if (!settings.pauseOnBluetoothDisconnect || !player.playing) return
            pausedByBluetoothDisconnect = true
            pausedAtMs = System.currentTimeMillis()
            player = player.copy(playing = false)
            cancelPendingIntroSeek()
            controller.pause()
            flushProgress()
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
        // 只注销自己注册的付费计数回调，不误清新 VM 的
        if (PaidCallCounter.listener === paidCallListener) {
            PaidCallCounter.listener = null
        }
        if (PlaybackService.chapterJumpHandler === chapterJumpHandlerRef) {
            PlaybackService.chapterJumpHandler = null
        }
        // 界面没人接 ENDED 了：注销接管回调，服务凭队列快照兜底连播
        // （只注销自己注册的：新 VM 已注册时旧 VM 清除不许误清）
        if (PlaybackQueueBridge.endedHandler === endedHandlerRef) {
            PlaybackQueueBridge.endedHandler = null
        }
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

/** 后台自动换源候选：某源搜到的同名书（不进 UI） */
private data class SwitchCandidate(
    val sourceKey: String,
    val sourceName: String,
    val book: Book,
)

/** 详情页手动换源候选：某源搜到的同名书（弹层展示） */
data class DetailSwitchCandidate(
    val sourceKey: String,
    val sourceName: String,
    val book: Book,
    val paid: Boolean = false,
)

private data class SwitchSnapshot(
    val book: Book,
    val chapters: List<Chapter>,
    val chapterIndex: Int,
    val positionSec: Int,
)
