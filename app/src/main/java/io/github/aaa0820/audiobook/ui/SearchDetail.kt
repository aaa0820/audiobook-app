package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextAlign
import io.github.aaa0820.audiobook.player.PrefetchState
import io.github.aaa0820.audiobook.player.PrefetchStatus
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookIntro
import io.github.aaa0820.audiobook.data.Chapter
import androidx.compose.foundation.layout.offset
import io.github.aaa0820.audiobook.data.fmtTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, padding: PaddingValues) {
    var keyword by remember { mutableStateOf(vm.searchedKeyword) }
    // 聚合搜索每源默认只露前 3 条，展开看全部（换关键词重置）
    var expandedGroups by remember(vm.searchedKeyword) { mutableStateOf<Set<String>>(emptySet()) }
    val searched = vm.searchedKeyword.isNotEmpty() && keyword.trim() == vm.searchedKeyword
    val results = vm.searchResults
    LazyColumn(
        state = vm.searchListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 232.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.goBack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                }
                Box(
                    Modifier.weight(1f).height(42.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface2)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (keyword.isEmpty()) Text("搜书名、作者、演播者", color = Palette.Muted, fontSize = 14.sp)
                    BasicTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 14.sp, color = Palette.Text),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "搜索", color = Palette.Primary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    modifier = Modifier.clickable { vm.search(keyword) }.padding(4.dp),
                )
            }
            // 聚合搜索切换：当前源 / 全部源（并发搜所有启用源，按源分组）
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "当前源", true to "全部源").forEach { (all, label) ->
                    val selected = vm.searchAllSources == all
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(if (selected) Palette.Primary else Palette.Surface2)
                            .clickable { vm.updateSearchAllSources(all) }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        Text(
                            if (all) "$label · ${vm.sources.count { it.enabled && !(vm.settings.pointsSaver && it.paid) }} 个" else label,
                            color = if (selected) Color.White else Palette.Text2,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            if (vm.currentSource == null) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("还没添加源", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "导入插件包后就能搜书",
                        color = Palette.Muted, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Primary)
                            .clickable { vm.goImportSource() }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text("去导入插件", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (vm.currentSource != null && !searched) {
            if (vm.searchHistory.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionHead("搜索历史") }
                        Text(
                            "清空", color = Palette.Muted, fontSize = 12.5.sp,
                            modifier = Modifier.clickable { vm.clearSearchHistory() }
                                .padding(4.dp),
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        vm.searchHistory.forEach { w ->
                            Row(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Palette.Surface2)
                                    .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    w, fontSize = 13.sp, color = Palette.Text2,
                                    modifier = Modifier.clickable { keyword = w; vm.search(w) },
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "✕", fontSize = 11.sp, color = Palette.Muted,
                                    modifier = Modifier.clickable { vm.removeSearchHistory(w) }
                                        .padding(4.dp),
                                )
                            }
                        }
                    }
                }
            }
            item {
                SectionHead("热门搜索")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HOT_WORDS.forEach { w ->
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.Surface2)
                                .clickable { keyword = w; vm.search(w) }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) { Text(w, fontSize = 13.sp, color = Palette.Text2) }
                    }
                }
                if (vm.homeBooks.isNotEmpty()) SectionHead("大家都在听")
            }
            items(vm.homeBooks.take(6).chunked(3), key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
                BookGridRow(rowBooks) { vm.openDetail(it) }
            }
        } else if (vm.currentSource != null && vm.searchAllSources) {
            item {
                SectionHead(
                    "“${vm.searchedKeyword}”的结果 · 全部源",
                    if (vm.aggLoading) "搜索中…" else "${vm.aggGroups.sumOf { it.books.size }} 本",
                )
                // 每个启用源的状态一眼可见：失败/无结果不静默消失，未启用的也点明
                val disabledCount = vm.sources.count { !it.enabled }
                val summary = vm.aggGroups.joinToString(" · ") { g ->
                    when {
                        g.loading -> "${g.sourceName} 搜索中"
                        g.error != null -> "${g.sourceName} 失败"
                        g.books.isEmpty() -> "${g.sourceName} 无结果"
                        else -> "${g.sourceName} ${g.books.size}本"
                    }
                } + if (disabledCount > 0) " · 另有 $disabledCount 个源未启用" else "" +
                    if (vm.aggSkippedPaidCount > 0) {
                        " · 省积分排除 ${vm.aggSkippedPaidCount} 个付费插件"
                    } else {
                        ""
                    }
                if (summary.isNotEmpty()) {
                    Text(
                        summary, color = Palette.Muted, fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            vm.aggGroups.forEach { group ->
                item(key = "agg-head-${group.sourceKey}") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            group.sourceName, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            group.loading -> Text(
                                "搜索中…", color = Palette.Muted, fontSize = 12.sp,
                            )
                            group.error != null -> Text(
                                "这个源搜失败", color = Palette.Muted, fontSize = 12.sp,
                            )
                            else -> Text(
                                "${group.books.size} 本",
                                color = Palette.Muted, fontSize = 12.sp,
                            )
                        }
                    }
                    if (group.error != null) {
                        Text(
                            group.error, color = Palette.Muted, fontSize = 12.5.sp,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    } else if (!group.loading && group.books.isEmpty()) {
                        Text(
                            "没搜到", color = Palette.Muted, fontSize = 12.5.sp,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
                val expanded = group.sourceKey in expandedGroups
                val visibleBooks = if (expanded) group.books else group.books.take(3)
                items(
                    visibleBooks.chunked(3),
                    key = { row -> "agg-${group.sourceKey}-${row.first().id}" },
                ) { rowBooks ->
                    BookGridRow(rowBooks) { vm.openDetail(it) }
                }
                if (group.books.size > 3) {
                    item(key = "agg-expand-${group.sourceKey}") {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    expandedGroups = if (expanded) {
                                        expandedGroups - group.sourceKey
                                    } else {
                                        expandedGroups + group.sourceKey
                                    }
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (expanded) "收起" else "展开 ${group.sourceName} 全部 ${group.books.size} 本",
                                color = Palette.Primary, fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Icon(
                                if (expanded) Icons.Rounded.KeyboardArrowUp
                                else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = Palette.Primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        } else if (vm.currentSource != null) {
            item {
                SectionHead(
                    "“${vm.searchedKeyword}”的结果 · ${vm.currentSource?.name ?: ""}",
                    "${results.size} 本",
                )
            }
            when {
                vm.searchLoading && results.isEmpty() -> item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = Palette.Primary)
                        Spacer(Modifier.height(12.dp))
                        Text("正在搜索…", color = Palette.Muted, fontSize = 13.sp)
                    }
                }
                vm.searchError != null && results.isEmpty() -> item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            vm.searchError ?: "搜索失败",
                            color = Palette.Muted, fontSize = 13.5.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(Palette.Primary)
                                .clickable { vm.search(vm.searchedKeyword) }
                                .padding(horizontal = 26.dp, vertical = 10.dp),
                        ) {
                            Text("重试", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                results.isEmpty() && !vm.searchLoading -> item {
                    Text(
                        "没搜到，换个关键词，或切换到全部源试试。",
                        color = Palette.Muted, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 40.dp),
                    )
                }
            }
            items(results.chunked(3), key = { row -> row.first().id }) { rowBooks ->
                BookGridRow(rowBooks) { vm.openDetail(it) }
            }
            if (results.isNotEmpty()) {
                item {
                    LaunchedEffect(results.size, vm.searchEndReached) {
                        if (!vm.searchEndReached) vm.loadMoreSearch()
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            vm.searchLoadingMore -> {
                                CircularProgressIndicator(
                                    color = Palette.Primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text("加载中…", color = Palette.Muted, fontSize = 12.5.sp)
                            }
                            vm.searchError != null -> Text(
                                "加载更多失败：${vm.searchError}",
                                color = Palette.Muted, fontSize = 12.5.sp,
                            )
                            vm.searchEndReached -> Text(
                                "已经到底了",
                                color = Palette.Muted, fontSize = 12.5.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val HOT_WORDS = listOf("三体", "江湖", "睡前故事", "相声", "历史", "悬疑推理", "武侠", "都市")

/**
 * 详情页（照用户参考图：喜马拉雅风，简单干净版）：
 * 封面取色压深头图（左封面、右书名+主播、标签胶囊、简介可展开）+
 * 白底圆角上沿目录区（只留「目录」页签）+ 底部固定双按钮。
 * 参考图里的会员条、月票、更多主播版本、分享、书评/找相似不做。
 */
@Composable
fun DetailScreen(vm: AppViewModel, padding: PaddingValues) {
    val book = vm.detailBook
    if (book == null) {
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("没有选中的书", color = Palette.Muted, fontSize = 14.sp)
        }
        return
    }
    val shelfItem = vm.shelf.firstOrNull { it.key == book.id }
    DetailContent(
        book = book,
        chapters = vm.detailChapters,
        padding = padding,
        loading = vm.detailLoading,
        error = vm.detailError,
        descOrder = vm.detailDescOrder,
        shelfAdded = shelfItem != null,
        shelfChapterIndex = shelfItem?.chapterIndex ?: 0,
        shelfPositionSec = shelfItem?.positionSec ?: 0,
        isCurrent = vm.player.bookId == book.id,
        currentChapterIndex = vm.player.chapterIndex,
        downloadMessage = vm.downloadMessage,
        onBack = { vm.goBack() },
        onRetry = { vm.retryDetail() },
        onToggleOrder = { vm.detailDescOrder = !vm.detailDescOrder },
        onToggleShelf = { vm.toggleShelf(book) },
        onPlay = { idx, pos, chs -> vm.playBook(book, idx, pos, chs) },
        onToggleDownload = { ch -> vm.toggleDownload(book, ch) },
        isDownloaded = { idx -> vm.isDownloaded(book.id, idx) },
        downloadState = { idx -> vm.downloadState(book.id, idx) },
        prefetchState = { idx -> vm.prefetchState(book.id, idx) },
    )
}

/**
 * 详情内容（纯参数、无 ViewModel 依赖，可 Robolectric 渲染测试）。
 * 数据可能来自源的异常返回：空字段/空标签/超长标题都要能渲染不崩。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailContent(
    book: Book,
    chapters: List<Chapter>,
    padding: PaddingValues,
    loading: Boolean = false,
    error: String? = null,
    descOrder: Boolean = false,
    shelfAdded: Boolean = false,
    shelfChapterIndex: Int = 0,
    shelfPositionSec: Int = 0,
    isCurrent: Boolean = false,
    currentChapterIndex: Int = -1,
    downloadMessage: String? = null,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    onToggleOrder: () -> Unit = {},
    onToggleShelf: () -> Unit = {},
    onPlay: (Int, Int, List<Chapter>?) -> Unit = { _, _, _ -> },
    onToggleDownload: (Chapter) -> Unit = {},
    isDownloaded: (Int) -> Boolean = { false },
    downloadState: (Int) -> PrefetchState? = { null },
    prefetchState: (Int) -> PrefetchState? = { null },
) {
    var introExpanded by remember(book.id) { mutableStateOf(false) }
    // 大目录性能（1394 集真机滚动卡，2026-12-24）：shown 只算一次不随重组复制；
    // 章节分批上屏（首批 200、每 32ms +400），首帧不一次挂上千行 item
    val shown = remember(chapters, descOrder) {
        if (descOrder) chapters.reversed() else chapters
    }
    var revealCount by remember(book.id, descOrder) { mutableStateOf(200) }
    LaunchedEffect(shown.size, descOrder) {
        while (revealCount < shown.size) {
            kotlinx.coroutines.delay(32)
            revealCount = (revealCount + 400).coerceAtMost(shown.size)
        }
    }
    // 取色只跑一遍派生头图/点缀两色：原来两遍 Coil+Palette+动画每帧重组整页
    val baseColor = rememberCoverBaseColor(book)
    val headerColor = darkenForContrast(baseColor, 0.42f)
    val accentColor = darkenForContrast(baseColor, 0.18f)
    val paidTag = when (book.paidState) {
        "paid" -> "付费"; "vip" -> "会员"; "vipFree" -> "会员免费"; "free" -> "免费"; else -> null
    }
    val tags = (listOfNotNull(paidTag) + book.tags).filter { it.isNotBlank() }.distinct()
        .ifEmpty { listOf(book.category).filter { it.isNotBlank() } }

    Box(Modifier.fillMaxSize().padding(padding).background(headerColor)) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(
                    Modifier.fillMaxWidth().background(headerColor)
                        .statusBarsPadding()
                        .padding(horizontal = 18.dp)
                        .padding(top = 4.dp, bottom = 26.dp),
                ) {
                    IconButton(
                        onClick = onBack,
                        // 负 padding 会抛 IllegalArgumentException 闪退（真机已复现），左移用 offset
                        modifier = Modifier.offset(x = (-14).dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(book, 104.dp, 104.dp, titleSize = 15)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                book.title,
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 28.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(24.dp).clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        book.narrator.take(1).ifEmpty { "听" },
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    "${book.narrator.ifEmpty { "未知主播" }} 演播",
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "${book.author.ifEmpty { "未知作者" }} 著 · ${book.sourceName}",
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tags.forEach { tag ->
                            Box(
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(tag, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("简介", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        cleanBookIntro(book.intro).ifEmpty { "暂无简介" },
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        maxLines = if (introExpanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.fillMaxWidth().clickable { introExpanded = !introExpanded }
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (introExpanded) "收起" else "展开",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 12.5.sp,
                        )
                        Icon(
                            if (introExpanded) Icons.Rounded.KeyboardArrowUp
                            else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (introExpanded) "收起简介" else "展开简介",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            item {
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .background(Palette.Surface)
                        .padding(horizontal = 18.dp)
                        .padding(top = 18.dp, bottom = 4.dp),
                ) {
                    Column {
                        Text("目录", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(30.dp).height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(accentColor),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            book.updated.ifEmpty { if (book.finished) "已完结" else "连载中" },
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "共${if (chapters.isNotEmpty()) chapters.size else book.chapterCount}集",
                            color = Palette.Muted,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .clickable { onToggleOrder() }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.SwapVert,
                                contentDescription = null,
                                tint = Palette.Text2,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                if (descOrder) "正序" else "倒序",
                                color = Palette.Text2,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }

            if (loading) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Palette.Surface)
                            .padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = accentColor)
                        Spacer(Modifier.height(12.dp))
                        Text("正在加载目录…", color = Palette.Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        repeat(6) {
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp)
                                    .height(16.dp).clip(RoundedCornerShape(6.dp))
                                    .background(Palette.Surface2),
                            )
                            Spacer(Modifier.height(14.dp))
                        }
                    }
                }
            }
            if (error != null && chapters.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Palette.Surface)
                            .padding(horizontal = 18.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            error ?: "目录加载失败",
                            color = Palette.Muted, fontSize = 13.5.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(accentColor)
                                .clickable { onRetry() }
                                .padding(horizontal = 26.dp, vertical = 10.dp),
                        ) {
                            Text("重试", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            items(shown.take(revealCount), key = { it.index }, contentType = { "chapter" }) { ch ->
                // 行参数全是稳定值（状态在父层算好传入），父层重组时行可跳过
                ChapterRow(
                    chapter = ch,
                    current = isCurrent && currentChapterIndex == ch.index,
                    downloaded = isDownloaded(ch.index),
                    accentColor = accentColor,
                    downloadState = downloadState(ch.index),
                    prefetchState = prefetchState(ch.index),
                    onPlay = { onPlay(ch.index, 0, chapters) },
                    onToggleDownload = { onToggleDownload(ch) },
                )
            }

            item {
                Box(Modifier.fillMaxWidth().height(86.dp).background(Palette.Surface))
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Palette.Surface),
        ) {
            downloadMessage?.let { msg ->
                Text(
                    msg, color = Palette.Primary, fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = Palette.Outline)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onToggleShelf,
                    modifier = Modifier.weight(0.92f).height(50.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.Surface2,
                        contentColor = Palette.Text,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) {
                    Icon(
                        if (shelfAdded) Icons.Rounded.LibraryAddCheck else Icons.Rounded.LibraryAdd,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (shelfAdded) "已加入" else "加入书架",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Button(
                    onClick = {
                        onPlay(
                            shelfChapterIndex,
                            shelfPositionSec,
                            chapters.ifEmpty { null },
                        )
                    },
                    modifier = Modifier.weight(1.08f).height(50.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("立即播放", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}


/** 目录行（稳定参数、父重组可跳过；大目录滚动不逐行重组） */
@Composable
private fun ChapterRow(
    chapter: Chapter,
    current: Boolean,
    downloaded: Boolean,
    accentColor: Color,
    downloadState: PrefetchState?,
    prefetchState: PrefetchState?,
    onPlay: () -> Unit,
    onToggleDownload: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Surface)
            .clickable(onClick = onPlay)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                io.github.aaa0820.audiobook.data.cleanChapterTitle(chapter.title),
                fontSize = 15.sp,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                color = if (current) accentColor else Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (chapter.paid || chapter.vip) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    Icons.Rounded.Lock, contentDescription = if (chapter.vip) "会员集" else "付费集",
                    tint = Palette.Muted, modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    if (chapter.vip) "会员" else "付费",
                    color = Palette.Muted, fontSize = 11.5.sp,
                )
            }
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (chapter.publishedAt.isNotEmpty()) {
                    Text(chapter.publishedAt, color = Palette.Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(14.dp))
                }
                if (chapter.durationSec > 0) {
                    Icon(
                        Icons.Rounded.Schedule, contentDescription = null,
                        tint = Palette.Muted, modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(fmtTime(chapter.durationSec), color = Palette.Muted, fontSize = 12.sp)
                }
                if (downloadState?.status == PrefetchStatus.Downloading) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (downloadState.percent >= 0) {
                            "下载中 ${downloadState.percent.toInt()}%"
                        } else {
                            "下载中"
                        },
                        color = Palette.Primary, fontSize = 12.sp,
                    )
                } else if (downloadState?.status == PrefetchStatus.Failed) {
                    Spacer(Modifier.width(12.dp))
                    Text("下载失败", color = Palette.Muted, fontSize = 12.sp)
                }
                if (current) {
                    Spacer(Modifier.width(12.dp))
                    Text("正在播放", color = accentColor, fontSize = 12.sp)
                }
                when (prefetchState?.status) {
                    null -> Unit
                    PrefetchStatus.Cached -> {
                        Spacer(Modifier.width(12.dp))
                        Text("已缓冲", color = Palette.Primary, fontSize = 12.sp)
                    }
                    PrefetchStatus.Downloading -> {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (prefetchState.percent >= 0) {
                                "缓冲中 ${prefetchState.percent.toInt()}%"
                            } else {
                                "缓冲中"
                            },
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                    }
                    PrefetchStatus.AddressOnly -> {
                        Spacer(Modifier.width(12.dp))
                        Text("已预取地址", color = Palette.Muted, fontSize = 12.sp)
                    }
                    PrefetchStatus.Failed -> {
                        Spacer(Modifier.width(12.dp))
                        Text("缓冲失败", color = Palette.Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        IconButton(onClick = onToggleDownload) {
            Icon(
                if (downloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                contentDescription = if (downloaded) "已下载，点击删除" else "下载本集",
                tint = if (downloaded) Palette.Primary else Palette.Muted,
                modifier = Modifier.size(22.dp),
            )
        }
    }
    HorizontalDivider(
        color = Palette.Outline,
        modifier = Modifier.fillMaxWidth().background(Palette.Surface)
            .padding(horizontal = 18.dp),
    )
}

/** 封面色压深：向黑色插值，amount 越大越深 */
internal fun darken(color: Color, amount: Float): Color {
    val f = 1f - amount.coerceIn(0f, 1f)
    return Color(color.red * f, color.green * f, color.blue * f, color.alpha)
}
