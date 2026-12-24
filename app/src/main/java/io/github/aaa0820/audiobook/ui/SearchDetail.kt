package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ChevronRight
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextAlign
import io.github.aaa0820.audiobook.player.PrefetchState
import io.github.aaa0820.audiobook.player.PrefetchStatus
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookIntro
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.stripChapterBookPrefix
import io.github.aaa0820.audiobook.data.Chapter
import androidx.compose.foundation.layout.offset
import io.github.aaa0820.audiobook.data.fmtTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, padding: PaddingValues) {
    var keyword by remember { mutableStateOf(vm.searchedKeyword) }
    // 聚合搜索（照参考图双栏）：左侧选源过滤（null=全部），顶部全部/精确切换
    var aggSourceFilter by remember(vm.searchedKeyword) { mutableStateOf<String?>(null) }
    var aggExactOnly by remember(vm.searchedKeyword) { mutableStateOf(false) }
    val searched = vm.searchedKeyword.isNotEmpty() && keyword.trim() == vm.searchedKeyword
    val results = vm.searchResults
    val showAgg = vm.currentSource != null && searched && vm.searchAllSources
    Column(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp)) {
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
            // 聚合搜索切换：当前源 / 全部源；聚合结果页顶部右侧全部/精确（照参考图）
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                if (showAgg) {
                    Spacer(Modifier.weight(1f))
                    listOf(false to "全部", true to "精确").forEach { (exact, label) ->
                        val selected = aggExactOnly == exact
                        Text(
                            label,
                            color = if (selected) Palette.Primary else Palette.Muted,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clickable { aggExactOnly = exact }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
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
        if (showAgg) {
            AggSearchPane(
                vm = vm,
                exactOnly = aggExactOnly,
                selectedKey = aggSourceFilter,
                onSelect = { aggSourceFilter = it },
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                state = vm.searchListState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = UiTokens.PagePadding, end = UiTokens.PagePadding, top = 4.dp, bottom = UiTokens.BottomContentPadding),
            ) {
                if (vm.currentSource != null && !searched) {
                    if (vm.searchHistory.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { SectionHead("搜索历史") }
                                Text(
                                    "清空", color = Palette.Muted, fontSize = 12.sp,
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
                                    color = Palette.Muted, fontSize = 13.sp,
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
                    items(results.chunked(3), key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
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
                                        Text("加载中…", color = Palette.Muted, fontSize = 12.sp)
                                    }
                                    vm.searchError != null -> Text(
                                        "加载更多失败：${vm.searchError}",
                                        color = Palette.Muted, fontSize = 12.sp,
                                    )
                                    vm.searchEndReached -> Text(
                                        "已经到底了",
                                        color = Palette.Muted, fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 聚合搜索双栏（照用户参考图，浅色大圆角紧凑、无壁纸）：
 * 左侧源列表（全部 有结果源/总源、每源一行可点过滤、搜索中/失败/无结果状态），
 * 右侧结果列表（封面左、书名右、源标签、集数/演播小字，播放量永不显示）。
 * 精确=只留书名或作者含关键词的结果，左侧计数随之变。
 */
@Composable
private fun AggSearchPane(
    vm: AppViewModel,
    exactOnly: Boolean,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val kw = vm.searchedKeyword
    fun visibleBooks(group: AggSearchGroup): List<Book> =
        if (!exactOnly) {
            group.books
        } else {
            group.books.filter {
                cleanBookTitle(it.title).contains(kw, ignoreCase = true) ||
                    it.author.contains(kw, ignoreCase = true)
            }
        }
    val groups = vm.aggGroups
    val hitSources = groups.count { visibleBooks(it).isNotEmpty() }
    val totalBooks = groups.sumOf { visibleBooks(it).size }
    val shownGroups = groups.filter { selectedKey == null || it.sourceKey == selectedKey }
    val rows = shownGroups.flatMap { group -> visibleBooks(group).map { group to it } }
    // 左右双栏各自独立滚动状态、互不抢手势（2026-12-24 顺带查：
    // 左栏书源列表可上下滑、右栏结果可滑，滑动一栏不带动另一栏）
    val sourceListState = rememberLazyListState()
    val resultListState = rememberLazyListState()
    Row(
        modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LazyColumn(
            state = sourceListState,
            userScrollEnabled = true,
            modifier = Modifier.width(118.dp).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = UiTokens.BottomContentPadding),
        ) {
            item(key = "agg-all") {
                AggSourceRow(
                    label = "全部 $hitSources/${groups.size}",
                    status = if (vm.aggLoading) "搜索中…" else "$totalBooks 本",
                    selected = selectedKey == null,
                    muted = false,
                    onClick = { onSelect(null) },
                )
            }
            items(groups, key = { it.sourceKey }, contentType = { "aggSource" }) { group ->
                val count = visibleBooks(group).size
                AggSourceRow(
                    label = group.sourceName,
                    status = when {
                        group.loading -> "搜索中…"
                        group.error != null -> "失败"
                        count > 0 -> "$count 本"
                        exactOnly && group.books.isNotEmpty() -> "无精确结果"
                        else -> "无结果"
                    },
                    selected = selectedKey == group.sourceKey,
                    muted = !group.loading && count == 0,
                    onClick = { onSelect(group.sourceKey) },
                )
            }
            if (vm.aggSkippedPaidCount > 0) {
                item(key = "agg-skipped-paid") {
                    Text(
                        "省积分排除 ${vm.aggSkippedPaidCount} 个付费源",
                        color = Palette.Muted, fontSize = 11.sp, lineHeight = 15.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            val disabledCount = vm.sources.count { !it.enabled }
            if (disabledCount > 0) {
                item(key = "agg-disabled") {
                    Text(
                        "另有 $disabledCount 个源未启用",
                        color = Palette.Muted, fontSize = 11.sp, lineHeight = 15.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (rows.isEmpty()) {
                val selectedGroup = groups.firstOrNull { it.sourceKey == selectedKey }
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        selectedGroup?.loading == true || (selectedKey == null && vm.aggLoading) -> {
                            CircularProgressIndicator(color = Palette.Primary)
                            Spacer(Modifier.height(12.dp))
                            Text("正在搜索…", color = Palette.Muted, fontSize = 13.sp)
                        }
                        selectedGroup?.error != null -> Text(
                            selectedGroup.error ?: "搜索失败",
                            color = Palette.Muted, fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        exactOnly -> Text(
                            "没有精确匹配，点顶部「全部」看全部结果",
                            color = Palette.Muted, fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        else -> Text(
                            "没搜到，换个关键词试试",
                            color = Palette.Muted, fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = resultListState,
                    userScrollEnabled = true,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = UiTokens.BottomContentPadding),
                ) {
                    items(
                        rows,
                        key = { "${it.first.sourceKey}-${it.second.id}" },
                        contentType = { "aggBook" },
                    ) { (group, book) ->
                        AggResultRow(group.sourceName, book) { vm.openDetail(book) }
                    }
                }
            }
        }
    }
}

/** 左侧源行：选中浅蓝底+风格色字，未选中浅灰底，失败/无结果弱化不消失 */
@Composable
private fun AggSourceRow(
    label: String,
    status: String,
    selected: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Palette.PrimaryContainer else Palette.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(
            label,
            color = when {
                selected -> Palette.Primary
                muted -> Palette.Muted
                else -> Palette.Text
            },
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            status,
            color = if (selected) Palette.Primary else Palette.Muted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 右侧结果行：封面左、书名右，源标签在书名上方，集数/演播小字在下方 */
@Composable
private fun AggResultRow(sourceName: String, book: Book, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(book, 62.dp, 62.dp, titleSize = 13)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Box(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(Palette.PrimaryContainer)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    sourceName,
                    color = Palette.Primary, fontSize = 10.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                cleanBookTitle(book.title),
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                if (book.chapterCount > 0) "共${book.chapterCount}集" else null,
                when {
                    book.finished -> "完结"
                    book.updated == "连载中" -> "连载中"
                    else -> null
                },
                book.narrator.trim().takeIf { it.isNotEmpty() }?.let { "$it 演播" },
                book.author.trim().takeIf { it.isNotEmpty() }?.let { "$it 著" },
            ).joinToString(" · ").ifEmpty { book.category }
            if (sub.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    sub, color = Palette.Muted, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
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
    // 换源保留的集数/进度：书架断点优先，其次换源意图，再次正在播的断点
    val resume = vm.detailResume?.takeIf { it.bookId == book.id }
    val resumeIndex = shelfItem?.chapterIndex ?: resume?.chapterIndex
        ?: if (vm.player.bookId == book.id) vm.player.chapterIndex else 0
    val resumePos = shelfItem?.positionSec ?: resume?.positionSec
        ?: if (vm.player.bookId == book.id) vm.player.positionSec.toInt() else 0
    DetailContent(
        book = book,
        chapters = vm.detailChapters,
        padding = padding,
        loading = vm.detailLoading,
        error = vm.detailError,
        descOrder = vm.detailDescOrder,
        shelfAdded = shelfItem != null,
        shelfChapterIndex = resumeIndex,
        shelfPositionSec = resumePos,
        resumeChapterIndex = resumeIndex,
        hasResume = resumeIndex > 0 || resumePos > 0,
        switchOpen = vm.detailSwitchOpen,
        switchRows = vm.detailSwitchRows,
        switchSubtitle = vm.detailSwitchSubtitle,
        switchSelectingKey = vm.detailSwitchSelectingKey,
        switchError = vm.detailSwitchError,
        onOpenSwitch = { vm.openDetailSwitch() },
        onCloseSwitch = { vm.closeDetailSwitch() },
        onSearchSwitchSource = { vm.searchDetailSwitchSource(it) },
        onSelectSwitch = { vm.selectDetailSwitch(it) },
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
    /** 换源/书架保留的集（目录标「上次听到」，底部按钮继续播放） */
    resumeChapterIndex: Int = 0,
    hasResume: Boolean = false,
    switchOpen: Boolean = false,
    switchRows: List<DetailSwitchRow> = emptyList(),
    switchSubtitle: String = "",
    switchSelectingKey: String? = null,
    switchError: String? = null,
    onOpenSwitch: () -> Unit = {},
    onCloseSwitch: () -> Unit = {},
    onSearchSwitchSource: (String) -> Unit = {},
    onSelectSwitch: (DetailSwitchRow) -> Unit = {},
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
    // 大目录首帧性能：shown 只算一次；首批 60 行（约 7 屏）先出，
    // 其后每 16ms +600 补齐，5329 集约 9 批/144ms 全量可滚（旧 200/+400/32ms 约 13 批/416ms）
    val shown = remember(chapters, descOrder) {
        if (descOrder) chapters.reversed() else chapters
    }
    var revealCount by remember(book.id, descOrder) { mutableStateOf(60) }
    LaunchedEffect(shown.size, descOrder) {
        while (revealCount < shown.size) {
            kotlinx.coroutines.delay(16)
            revealCount = (revealCount + 600).coerceAtMost(shown.size)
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
                                cleanBookTitle(book.title),
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 28.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            // 演播/作者行右侧「换源」：点开其他启用源搜同名书
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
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
                                            fontSize = 13.sp,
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
                                Spacer(Modifier.width(10.dp))
                                Row(
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .border(
                                            1.dp, Color.White.copy(alpha = 0.45f),
                                            RoundedCornerShape(999.dp),
                                        )
                                        .clickable { onOpenSwitch() }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.SwapHoriz,
                                        contentDescription = "换源",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "换源", color = Color.White, fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tags.forEach { tag ->
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(tag, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("简介", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        cleanBookIntro(book.intro).ifEmpty { if (loading) "简介加载中…" else "暂无简介" },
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
                            fontSize = 12.sp,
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
                            fontSize = 13.sp,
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
                                    .height(16.dp).clip(RoundedCornerShape(8.dp))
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
                            color = Palette.Muted, fontSize = 13.sp,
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
                    bookTitle = book.title,
                    current = isCurrent && currentChapterIndex == ch.index,
                    resume = hasResume && resumeChapterIndex == ch.index &&
                        !(isCurrent && currentChapterIndex == ch.index),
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
                    msg, color = Palette.Primary, fontSize = 12.sp,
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
                    Text(
                        if (hasResume) "继续播放" else "立即播放",
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (switchOpen) {
        DetailSwitchSheet(
            bookTitle = cleanBookTitle(book.title),
            subtitle = switchSubtitle,
            rows = switchRows,
            selectingKey = switchSelectingKey,
            error = switchError,
            onClose = onCloseSwitch,
            onSearchSource = onSearchSwitchSource,
            onSelect = onSelectSwitch,
        )
    }
}

/**
 * 换源弹层：其他启用源逐行同名候选。
 * 省积分付费源不自动搜，行内「搜这个源」手动点才调用；
 * 选候选跳新源详情并保留集数/进度（VM 对集后才跳）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSwitchSheet(
    bookTitle: String,
    subtitle: String,
    rows: List<DetailSwitchRow>,
    selectingKey: String?,
    error: String?,
    onClose: () -> Unit,
    onSearchSource: (String) -> Unit,
    onSelect: (DetailSwitchRow) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Palette.Surface,
    ) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            Text(
                "换源 · $bookTitle", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, color = Palette.Muted, fontSize = 12.sp)
            }
            if (rows.any { it.status == DetailSwitchStatus.WaitingPaid }) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "省积分模式：付费源不会自动搜，点「搜这个源」才调用",
                    color = Palette.Muted, fontSize = 12.sp,
                )
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Palette.Danger, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            if (rows.isEmpty()) {
                Text(
                    "没有其他启用源，先去插件页启用或导入源",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                LazyColumn(
                    Modifier.heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(rows, key = { it.sourceKey }, contentType = { "switch" }) { row ->
                        DetailSwitchRowView(
                            row = row,
                            selecting = selectingKey == row.sourceKey,
                            selectEnabled = selectingKey == null,
                            onSearch = { onSearchSource(row.sourceKey) },
                            onSelect = { onSelect(row) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSwitchRowView(
    row: DetailSwitchRow,
    selecting: Boolean,
    selectEnabled: Boolean,
    onSearch: () -> Unit,
    onSelect: () -> Unit,
) {
    val candidate = row.book
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface2)
            .then(
                if (candidate != null && selectEnabled) {
                    Modifier.clickable { onSelect() }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (candidate != null) {
            Cover(candidate, 46.dp, 46.dp, titleSize = 11)
        } else {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(10.dp))
                    .background(Palette.Surface),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    row.sourceName.take(1).ifEmpty { "源" },
                    color = Palette.Muted, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.sourceName, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, color = Palette.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(7.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(Palette.Surface)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        if (row.paid) "付费" else "免费",
                        color = Palette.Muted, fontSize = 11.sp,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                when (row.status) {
                    DetailSwitchStatus.Found -> listOfNotNull(
                        candidate?.let { cleanBookTitle(it.title) },
                        candidate?.narrator?.takeIf { it.isNotBlank() }
                            ?.let { "$it 演播" },
                        candidate?.chapterCount?.takeIf { it > 0 }
                            ?.let { "共 $it 集" },
                    ).joinToString(" · ")
                    DetailSwitchStatus.WaitingPaid -> "省积分未搜，手动搜才扣分"
                    DetailSwitchStatus.Searching -> "正在搜同名书…"
                    DetailSwitchStatus.NotFound -> "没搜到同名书"
                    DetailSwitchStatus.Failed -> row.error ?: "搜索失败"
                },
                color = Palette.Muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        when {
            selecting -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = Palette.Primary, modifier = Modifier.size(17.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(6.dp))
                Text("切换中", color = Palette.Primary, fontSize = 12.sp)
            }
            row.status == DetailSwitchStatus.Searching ->
                CircularProgressIndicator(
                    color = Palette.Primary, modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            row.status == DetailSwitchStatus.WaitingPaid -> Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Palette.Primary)
                    .clickable { onSearch() }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
            ) {
                Text(
                    "搜这个源", color = Color.White, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            row.status == DetailSwitchStatus.Failed -> Text(
                "重试", color = Palette.Primary, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .clickable { onSearch() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            candidate != null -> Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "换到${row.sourceName}",
                tint = Palette.Muted, modifier = Modifier.size(20.dp),
            )
        }
    }
}


/** 目录行（稳定参数、父重组可跳过；大目录滚动不逐行重组） */
@Composable
private fun ChapterRow(
    chapter: Chapter,
    bookTitle: String,
    current: Boolean,
    resume: Boolean = false,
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
                stripChapterBookPrefix(bookTitle, chapter.title),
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
                    color = Palette.Muted, fontSize = 11.sp,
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
                if (resume) {
                    Spacer(Modifier.width(12.dp))
                    Text("上次听到", color = accentColor, fontSize = 12.sp)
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
