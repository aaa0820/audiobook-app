package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextAlign
import io.github.aaa0820.audiobook.player.PrefetchState
import io.github.aaa0820.audiobook.player.PrefetchStatus
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookIntro
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.cleanPersonName
import io.github.aaa0820.audiobook.data.stripChapterBookPrefix
import io.github.aaa0820.audiobook.data.Chapter
import androidx.compose.foundation.layout.offset
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.source.isMissingUserVariableError

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, padding: PaddingValues) {
    var keyword by remember { mutableStateOf(vm.searchedKeyword) }
    // 聚合搜索（照参考图双栏）：左侧选源过滤（null=全部），顶部全部/精确切换
    var aggSourceFilter by remember(vm.searchedKeyword) { mutableStateOf<String?>(null) }
    var aggExactOnly by remember(vm.searchedKeyword) { mutableStateOf(false) }
    val searched = vm.searchedKeyword.isNotEmpty() && keyword.trim() == vm.searchedKeyword
    val results = vm.searchResults
    // 行切分缓存+按 id 去重：旧写法每重组 chunked 一遍，单页重复 id 还会撞 LazyColumn key 崩
    val resultRows by remember { derivedStateOf { vm.searchResults.distinctBy { it.id }.chunked(3) } }
    val hotRows by remember { derivedStateOf { vm.homeBooks.distinctBy { it.id }.take(6).chunked(3) } }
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { vm.search(keyword) }),
                        textStyle = TextStyle(fontSize = 14.sp, color = Palette.Text),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "搜索", color = Palette.PrimaryText, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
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
                                color = if (selected) Palette.OnPrimary else Palette.Text2,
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
                            color = if (selected) Palette.PrimaryText else Palette.Muted,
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
                        Text("去导入插件", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                contentPadding = PaddingValues(start = UiTokens.PagePadding, end = UiTokens.PagePadding, top = 4.dp, bottom = UiTokens.bottomContentPadding()),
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
                    items(hotRows, key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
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
                                CircularProgressIndicator(color = Palette.PrimaryText)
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
                                if (isMissingUserVariableError(vm.searchError) &&
                                    vm.currentSource != null
                                ) {
                                    Box(
                                        Modifier.clip(RoundedCornerShape(999.dp))
                                            .background(Palette.Primary)
                                            .clickable {
                                                vm.currentSource?.let {
                                                    vm.goPluginSettings(it.key)
                                                }
                                            }
                                            .padding(horizontal = 26.dp, vertical = 10.dp),
                                    ) {
                                        Text("去填 API Key", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Spacer(Modifier.height(10.dp))
                                }
                                Box(
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(Palette.Primary)
                                        .clickable { vm.search(vm.searchedKeyword) }
                                        .padding(horizontal = 26.dp, vertical = 10.dp),
                                ) {
                                    Text("重试", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                    items(resultRows, key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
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
                                            color = Palette.PrimaryText,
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
 * 右侧结果列表（封面左、书名右、源标签、集数/演播小字；播放量只详情页显示，搜索不显）。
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
    // derivedStateOf 读 SnapshotStateList：组数据变才重算；旧写法把 groups
    // 每重组 toList 一份并逐本 equals 比较，聚合流式回填时整表反复比
    val visibleByKey by remember(exactOnly, kw) {
        derivedStateOf { groups.associate { it.sourceKey to visibleBooks(it) } }
    }
    fun visible(group: AggSearchGroup) = visibleByKey[group.sourceKey].orEmpty()
    val hitSources = groups.count { visible(it).isNotEmpty() }
    val totalBooks = groups.sumOf { visible(it).size }
    val shownGroups = groups.filter { selectedKey == null || it.sourceKey == selectedKey }
    val rows = shownGroups.flatMap { group -> visible(group).map { group to it } }
        .distinctBy { "${it.first.sourceKey}-${it.second.id}" }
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
            contentPadding = PaddingValues(bottom = UiTokens.bottomContentPadding()),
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
                val count = visible(group).size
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
                            CircularProgressIndicator(color = Palette.PrimaryText)
                            Spacer(Modifier.height(12.dp))
                            Text("正在搜索…", color = Palette.Muted, fontSize = 13.sp)
                        }
                        selectedGroup?.error != null -> {
                            Text(
                                selectedGroup.error ?: "搜索失败",
                                color = Palette.Muted, fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                            if (isMissingUserVariableError(selectedGroup.error)) {
                                Spacer(Modifier.height(14.dp))
                                Box(
                                    Modifier.clip(RoundedCornerShape(999.dp))
                                        .background(Palette.Primary)
                                        .clickable {
                                            vm.goPluginSettings(selectedGroup.sourceKey)
                                        }
                                        .padding(horizontal = 26.dp, vertical = 10.dp),
                                ) {
                                    Text("去填 API Key", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "填一次即可，更新插件不会再丢",
                                    color = Palette.Muted, fontSize = 12.sp,
                                )
                            }
                        }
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
                    contentPadding = PaddingValues(bottom = UiTokens.bottomContentPadding()),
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

/** 左侧源行：选中浅砖红底+砖红字，未选中浅灰底，失败/无结果弱化不消失 */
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
                selected -> Palette.PrimaryText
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
            color = if (selected) Palette.PrimaryText else Palette.Muted,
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
                    color = Palette.PrimaryText, fontSize = 10.sp,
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
                cleanPersonName(book.narrator).takeIf { it.isNotEmpty() }
                    ?.let { "$it 演播" },
                cleanPersonName(book.author)
                    .takeIf { it.isNotEmpty() && it != cleanPersonName(book.narrator) }
                    ?.let { "$it 著" },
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


/** 详情页标签胶囊（照 ts-agk 图：小圆角、浅底色字） */
@Composable
private fun DetailTagChip(text: String, bg: Color, fg: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(7.dp)).background(bg)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(text, color = fg, fontSize = 11.sp, maxLines = 1)
    }
}

/**
 * 源名标签兼换源入口：一颗胶囊「源名 ⇄ 换源」，点开换源弹层。
 * 源名为空时只显「⇄ 换源」，入口不丢；右上不再另放胶囊（不重复）。
 */
@Composable
private fun SourceSwitchChip(sourceName: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(7.dp))
            .background(Palette.DetailSourceChipBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sourceName.isNotBlank()) {
            Text(
                sourceName, color = Palette.DetailSourceChipFg, fontSize = 11.sp,
                maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.Rounded.SwapHoriz,
            contentDescription = "换源",
            tint = Palette.DetailSourceChipFg,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            "换源", color = Palette.DetailSourceChipFg, fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

// 标签中性灰：深色灰底浅字，浅色浅灰底深灰字
private fun detailChipBg(): Color = Palette.DetailChipBg
private fun detailChipFg(): Color = Palette.DetailChipFg

/**
 * 详情页播放量文案：源给真数据才显示（2026-12-25 用户更正「显示」，
 * 只详情页这一处，首页/搜索维持不显示）。数值优先格式化万/亿，
 * 无数值时用源文案（剥「播放量」前缀），都没有返回 null 不编造。
 */
internal fun detailPlaysText(playsCount: Long, plays: String): String? {
    if (playsCount > 0) {
        return when {
            playsCount >= 100_000_000 -> String.format("%.1f亿", playsCount / 100_000_000.0)
            playsCount >= 10_000 -> String.format("%.1f万", playsCount / 10_000.0)
            else -> playsCount.toString()
        }
    }
    val t = plays.trim().removePrefix("播放量").trim('：', ':', ' ')
    return t.takeIf { it.isNotEmpty() && it != "0" }
}

/**
 * 详情页（2026-12-25 照 ts-agk 详情图）：左竖封面、右书名/作者/标签胶囊/
 * 播放量+集数，分隔线后砖红竖条「简介」可展开收起，下接目录区+底部双按钮。
 * 播放量只在详情页显示（用户更正「显示」），首页/搜索维持不显示；
 * 标签/集数/简介只用源真数据，没有不编造。
 */
@Composable
fun DetailScreen(vm: AppViewModel, padding: PaddingValues) {
    val book = vm.detailBook
    if (book == null) {
        // 空状态也要有明确返回入口（只有系统返回键不够直观）
        Box(
            Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("没有选中的书", color = Palette.Muted, fontSize = 14.sp)
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Palette.Primary)
                        .clickable { vm.goBack() }
                        .padding(horizontal = 28.dp, vertical = 11.dp),
                ) {
                    Text(
                        "返回", color = Palette.OnPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        return
    }
    val shelfItem = vm.shelf.firstOrNull { it.key == book.id || it.key == book.coverKey }
    // 喜马源详情才有订阅按钮；进页实时核订阅状态
    val ximalayaAlbumId = vm.ximalayaAlbumId(book)
    LaunchedEffect(book.id, vm.ximalayaAccount.loggedIn) {
        vm.refreshDetailSubscription(book)
    }
    // 续播断点：书架优先，其次正在播的断点
    val resumeIndex = shelfItem?.chapterIndex
        ?: if (vm.player.bookId == book.id) vm.player.chapterIndex else 0
    val resumePos = shelfItem?.positionSec
        ?: if (vm.player.bookId == book.id) vm.player.positionSec.toInt() else 0
    DetailContent(
        book = book,
        chapters = vm.detailChapters,
        padding = padding,
        loading = vm.detailLoading,
        partialLoading = vm.detailPartialLoading,
        error = vm.detailError,
        descOrder = vm.detailDescOrder,
        shelfAdded = shelfItem != null,
        shelfChapterIndex = resumeIndex,
        shelfPositionSec = resumePos,
        resumeChapterIndex = resumeIndex,
        hasResume = resumeIndex > 0 || resumePos > 0,
        isCurrent = vm.player.bookId == book.id,
        currentPlaying = vm.player.bookId == book.id && vm.player.playing,
        currentChapterIndex = vm.player.chapterIndex,
        downloadMessage = vm.detailSwitchMessage ?: vm.downloadMessage,
        onBack = { vm.goBack() },
        onRetry = { vm.retryDetail() },
        onToggleOrder = { vm.detailDescOrder = !vm.detailDescOrder },
        onToggleShelf = { vm.toggleShelf(book) },
        showSubscribe = ximalayaAlbumId != null,
        subscribed = ximalayaAlbumId != null && vm.isXimalayaSubscribed(ximalayaAlbumId),
        subscribeBusy = ximalayaAlbumId != null && vm.ximalayaSubBusyAlbum == ximalayaAlbumId,
        onSubscribe = { vm.subscribeDetail(book) },
        onOpenAuthor = if (ximalayaAlbumId != null) ({ vm.openXimalayaAuthor(book) }) else null,
        onUnsubscribe = { vm.unsubscribeDetail(book) },
        switchCandidates = vm.detailSwitchCandidates,
        switchLoading = vm.detailSwitchLoading,
        switchError = vm.detailSwitchError,
        switchNote = vm.detailSwitchNote,
        switchingKey = vm.detailSwitchingKey,
        onOpenSwitch = { vm.openDetailSwitch() },
        onSelectSwitch = { vm.selectDetailSwitch(it) },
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
    /** 部分目录已先显、剩余补全中：尾部提示已加载集数，不遮挡已出目录 */
    partialLoading: Boolean = false,
    error: String? = null,
    descOrder: Boolean = false,
    shelfAdded: Boolean = false,
    shelfChapterIndex: Int = 0,
    shelfPositionSec: Int = 0,
    isCurrent: Boolean = false,
    /** 当前集真在出声才标「正在播放」，暂停标「已暂停」（2026-12-28 录屏对不上） */
    currentPlaying: Boolean = false,
    currentChapterIndex: Int = -1,
    downloadMessage: String? = null,
    /** 书架/正在播保留的集（目录标「上次听到」，底部按钮继续播放） */
    resumeChapterIndex: Int = 0,
    hasResume: Boolean = false,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    onToggleOrder: () -> Unit = {},
    onToggleShelf: () -> Unit = {},
    /** 喜马源详情订阅按钮（非喜马书不显示） */
    showSubscribe: Boolean = false,
    subscribed: Boolean = false,
    subscribeBusy: Boolean = false,
    onSubscribe: () -> Unit = {},
    /** 点演播进作者页（喜马书才给入口，非喜马 null 不可点） */
    onOpenAuthor: (() -> Unit)? = null,
    onUnsubscribe: () -> Unit = {},
    /** 详情换源（2026-12-28 用户重新要加）：其他源同名书候选 */
    switchCandidates: List<DetailSwitchCandidate> = emptyList(),
    switchLoading: Boolean = false,
    switchError: String? = null,
    switchNote: String? = null,
    switchingKey: String? = null,
    onOpenSwitch: () -> Unit = {},
    onSelectSwitch: (DetailSwitchCandidate) -> Unit = {},
    onPlay: (Int, Int, List<Chapter>?) -> Unit = { _, _, _ -> },
    onToggleDownload: (Chapter) -> Unit = {},
    isDownloaded: (Int) -> Boolean = { false },
    downloadState: (Int) -> PrefetchState? = { null },
    prefetchState: (Int) -> PrefetchState? = { null },
) {
    var introExpanded by remember(book.id) { mutableStateOf(false) }
    var confirmUnsubscribe by remember(book.id) { mutableStateOf(false) }
    var showSwitchSheet by remember(book.id) { mutableStateOf(false) }
    // 选集区间（2026-12-28 参考图）：大目录按 100 集分段快速定位；
    // 目录还没补全到所选段时先记 pending，补到那集自动滚过去
    var showRangeSheet by remember(book.id) { mutableStateOf(false) }
    var pendingRange by remember(book.id) { mutableStateOf<EpisodeRange?>(null) }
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
    // 纯白主题底栏别加深（2026-12-28 用户）：封面深色压暗后近纯黑，纯白下走浅灰
    val accentColor = if (Palette.isPureWhite) Palette.Accent
    else darkenForContrast(baseColor, 0.18f)
    // 详情页照 ts-agk 图：标签只拼真数据（源名/分类/付费状态/题材），没有不编造
    val paidTag = when (book.paidState) {
        "paid" -> "付费"; "vip" -> "VIP"; "vipFree" -> "VIP免费"; "free" -> "免费"; else -> null
    }
    val genreTags = remember(book) {
        book.tags.filter { it.isNotBlank() }
            .filter { it != book.sourceName && it != book.category && it != paidTag }
            .distinct()
    }
    val introText = remember(book.intro) { cleanBookIntro(book.intro) }
    // 补全中先显源报总数（不随已加载集数跳动），完整后以实际集数为准
    val episodeCount = if (partialLoading) {
        maxOf(book.chapterCount, chapters.size)
    } else if (chapters.isNotEmpty()) {
        chapters.size
    } else {
        book.chapterCount
    }
    // 播放量只在详情页显示（2026-12-25 用户更正），源给真数据才显示
    val playsText = detailPlaysText(book.playsCount, book.plays)

    // 可见目录切片缓存：大目录每次重组不再重切 5000+ 行
    val visibleChapters = remember(shown, revealCount) { shown.take(revealCount) }
    // 集号列宽按全书最大集号位数算（5329 集 4 位），各行同宽标题对齐
    val episodeIndexDigits = maxOf(
        episodeCount, chapters.size,
        (chapters.maxOfOrNull { it.index } ?: -1) + 1,
    ).coerceAtLeast(1).toString().length
    val listState = rememberLazyListState()
    // 目录定位：打开详情定位到正在播/上次听到那集（只定位一次，用户切换正倒序不抢滚动）
    var locatedChapter by remember(book.id) { mutableStateOf(false) }
    var locatedHeaderItems by remember(book.id) { mutableStateOf(-1) }
    val locateIndex = when {
        isCurrent && currentChapterIndex in chapters.indices -> currentChapterIndex
        hasResume && resumeChapterIndex in chapters.indices -> resumeChapterIndex
        else -> -1
    }
    // item 序号：头图 + 简介(有才占) + 章节列表标题，再加集行位置
    val headerItems = 2 + if (introText.isNotEmpty() || loading) 1 else 0
    LaunchedEffect(chapters.size, locateIndex, headerItems, partialLoading, descOrder) {
        // 倒序+部分加载时 lastIndex 还不是全集末尾，定位必偏，等补全再定位；
        // 简介 item 异步出现/消失改变 header 数时重新定位，不偏一行
        if (locateIndex >= 0 && !(descOrder && partialLoading) &&
            (!locatedChapter || locatedHeaderItems != headerItems)
        ) {
            val posInShown = if (descOrder) chapters.lastIndex - locateIndex else locateIndex
            if (revealCount <= posInShown) revealCount = posInShown + 1
            listState.scrollToItem(headerItems + posInShown)
            locatedChapter = true
            locatedHeaderItems = headerItems
        }
    }

    // 选集区间定位：目标段首集已加载就滚到它（倒序时滚到该段在显示序的首行=段尾集），
    // 还没补全（部分目录）就等 chapters 增长到覆盖目标再滚，不丢定位
    LaunchedEffect(pendingRange, chapters.size, descOrder, headerItems, partialLoading) {
        // 倒序+部分加载时 lastIndex 不是全集末尾，段位置会随补全漂移，等补全再滚
        if (descOrder && partialLoading) return@LaunchedEffect
        val range = pendingRange ?: return@LaunchedEffect
        val targetChapter = if (descOrder) range.endIndex else range.startIndex
        if (targetChapter !in chapters.indices) return@LaunchedEffect
        val posInShown = if (descOrder) chapters.lastIndex - targetChapter else targetChapter
        if (revealCount <= posInShown) revealCount = minOf(posInShown + 60, shown.size)
        listState.scrollToItem(headerItems + posInShown)
        pendingRange = null
    }

    Box(Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item {
                Column(
                    Modifier.fillMaxWidth().background(Palette.HomeBg)
                        .statusBarsPadding()
                        .padding(horizontal = 15.dp)
                        .padding(top = 4.dp, bottom = 18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onBack,
                            // 负 padding 会抛 IllegalArgumentException 闪退（真机已复现），左移用 offset
                            modifier = Modifier.offset(x = (-14).dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回",
                                tint = Palette.Text,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Top) {
                        // 量图对齐：封面104×148dp（参考图封面占屏宽约29%、高约1.42倍宽）
                        Cover(book, 104.dp, 148.dp, titleSize = 15, cornerRadius = 12.dp, upgrade = true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                cleanBookTitle(book.title),
                                color = Palette.Text,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 27.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val authorName = cleanPersonName(book.author)
                            val narratorName = cleanPersonName(book.narrator)
                            if (authorName.isNotEmpty() || narratorName.isNotEmpty()) {
                                Spacer(Modifier.height(5.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (authorName.isNotEmpty() && authorName != narratorName) {
                                        // 作者名可收缩省略：旧 softWrap=false 定宽会把
                                        // 演播（可点入口）挤出屏外，长名时两边都读不全
                                        Text(
                                            "$authorName 著 · ",
                                            color = Palette.Muted, fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                    }
                                    if (narratorName.isNotEmpty()) {
                                        // 点演播进作者页（2026-12-28 参考图），喜马书才可点
                                        Text(
                                            if (onOpenAuthor != null) "$narratorName 演播 ›"
                                            else "$narratorName 演播",
                                            color = if (onOpenAuthor != null) {
                                                Palette.AccentText
                                            } else Palette.Muted,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            // 演播封顶宽度给作者留位，两边长名各自省略
                                            modifier = Modifier.widthIn(max = 150.dp).then(
                                                if (onOpenAuthor != null) {
                                                    Modifier.clickable { onOpenAuthor() }
                                                        .padding(vertical = 2.dp)
                                                } else Modifier,
                                            ),
                                        )
                                    } else if (authorName.isNotEmpty()) {
                                        Text(
                                            "$authorName 著",
                                            color = Palette.Muted, fontSize = 14.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // 换源入口在源名标签上（2026-12-28 用户：放到源名
                                // 标签那里，右上胶囊去掉不重复）：点「源名 ⇄ 换源」
                                // 开弹层列其他源同名书，切换保留集数/秒数进度
                                SourceSwitchChip(book.sourceName) {
                                    showSwitchSheet = true
                                    onOpenSwitch()
                                }
                                if (book.category.isNotBlank()) {
                                    DetailTagChip(book.category, detailChipBg(), detailChipFg())
                                }
                                paidTag?.let {
                                    DetailTagChip(it, Palette.BadgeVipBg, Palette.HomeBadgeVip)
                                }
                                genreTags.forEach { tag ->
                                    DetailTagChip(tag, detailChipBg(), detailChipFg())
                                }
                            }
                            if (playsText != null || episodeCount > 0) {
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    playsText?.let {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "播放量",
                                            tint = Palette.Muted,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(it, color = Palette.Muted, fontSize = 14.sp)
                                        Spacer(Modifier.width(16.dp))
                                    }
                                    if (episodeCount > 0) {
                                        Icon(
                                            Icons.Rounded.Radio,
                                            contentDescription = "集数",
                                            tint = Palette.HomeBadgeVip,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            "${episodeCount}集",
                                            color = Palette.Muted, fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (introText.isNotEmpty() || loading) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Palette.HomeBg)
                            .padding(horizontal = 15.dp)
                            .padding(bottom = 18.dp),
                    ) {
                        HorizontalDivider(color = Palette.HomeOutline)
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.width(4.dp).height(16.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Palette.PrimaryText),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "简介", color = Palette.Text, fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            introText.ifEmpty { "简介加载中…" },
                            color = Palette.Text2,
                            // 用户 2026-12-25「简介字体小一点」：正文 15→14sp，标题/收起不变
                            fontSize = 14.sp,
                            lineHeight = 23.sp,
                            maxLines = if (introExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (introText.length > 66) {
                            Text(
                                if (introExpanded) "收起" else "展开",
                                color = Palette.AccentText,
                                fontSize = 15.sp,
                                modifier = Modifier.clickable { introExpanded = !introExpanded }
                                    .padding(top = 12.dp),
                            )
                        }
                    }
                }
            }

            item {
                // 章节列表照 ts-agk 图（2026-12-25）：与页面同底、无白卡，
                // 砖红竖条「章节列表 (N集)」+ 右侧深色胶囊正序/倒序；片头片尾框用户说不要，不加
                Column(
                    Modifier.fillMaxWidth().background(Palette.HomeBg)
                        .padding(horizontal = 15.dp)
                        .padding(bottom = 6.dp),
                ) {
                    HorizontalDivider(color = Palette.HomeOutline)
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.width(4.dp).height(16.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Palette.PrimaryText),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "章节列表 (${episodeCount}集)",
                            color = Palette.Text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(1f),
                        )
                        // 选集区间（2026-12-28 参考图）：>100 集才出，点开按
                        // 1-100/101-200… 分段快速定位；刷新收成图标给它让位
                        if (showEpisodeRangeEntry(episodeCount)) {
                            EpisodeRangeCapsule(
                                bg = Palette.Surface2,
                                fg = Palette.AccentText,
                            ) { showRangeSheet = true }
                            Spacer(Modifier.width(6.dp))
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(Palette.Surface2)
                                .clickable { onRetry() }
                                .padding(7.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "刷新目录",
                                tint = Palette.Text2,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Row(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(
                                    Palette.Surface2,
                                )
                                .clickable { onToggleOrder() }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.SwapVert,
                                contentDescription = null,
                                tint = Palette.Text2,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                // 文案是当前状态（照图正序时显「正序」），点按切换
                                if (descOrder) "倒序" else "正序",
                                color = Palette.Text2,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (loading && chapters.isEmpty()) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Palette.HomeBg)
                            .padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = if (Palette.isPureWhite) Palette.PrimaryText else accentColor)
                        Spacer(Modifier.height(12.dp))
                        Text("正在加载目录…", color = Palette.Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        repeat(6) {
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = 15.dp)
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
                        Modifier.fillMaxWidth().background(Palette.HomeBg)
                            .padding(horizontal = 15.dp, vertical = 40.dp),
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
                            Text("重试", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            // key 带位置：源目录 index 重复时不因重复 key 崩（index 只作业务标识）
            itemsIndexed(
                visibleChapters,
                key = { pos, ch -> "${ch.index}#$pos" },
                contentType = { _, _ -> "chapter" },
            ) { _, ch ->
                // 行参数全是稳定值（状态在父层算好传入），父层重组时行可跳过
                ChapterRow(
                    chapter = ch,
                    indexDigits = episodeIndexDigits,
                    bookTitle = book.title,
                    current = isCurrent && currentChapterIndex == ch.index,
                    currentPlaying = currentPlaying,
                    resume = hasResume && resumeChapterIndex == ch.index &&
                        !(isCurrent && currentChapterIndex == ch.index),
                    downloaded = isDownloaded(ch.index),
                    downloadState = downloadState(ch.index),
                    prefetchState = prefetchState(ch.index),
                    onPlay = { onPlay(ch.index, 0, chapters) },
                    onToggleDownload = { onToggleDownload(ch) },
                )
            }

            if (partialLoading) {
                item {
                    Row(
                        Modifier.fillMaxWidth().background(Palette.HomeBg)
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = if (Palette.isPureWhite) Palette.PrimaryText else accentColor,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "目录加载中，已加载 ${chapters.size} 集…",
                            color = Palette.Muted, fontSize = 13.sp,
                        )
                    }
                }
            } else if (error != null && chapters.isNotEmpty()) {
                item {
                    Box(
                        Modifier.fillMaxWidth().background(Palette.HomeBg)
                            .clickable { onRetry() }
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "剩余目录加载失败，点此重试",
                            color = Palette.Muted, fontSize = 13.sp,
                        )
                    }
                }
            }

            item {
                // 末行留白=底栏高(72)+呼吸位+导航栏 inset，滚到底不被底栏压住
                Box(
                    Modifier.fillMaxWidth().background(Palette.HomeBg)
                        .navigationBarsPadding().height(86.dp),
                )
            }
        }

        Column(
            // 底栏吃导航栏 inset：手势条/三键导航下按钮不贴边不被遮（背景仍铺满）
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Palette.HomeBg).navigationBarsPadding(),
        ) {
            downloadMessage?.let { msg ->
                Text(
                    msg, color = Palette.PrimaryText, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = Palette.HomeOutline)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onToggleShelf,
                    modifier = Modifier.weight(if (showSubscribe) 1.0f else 0.92f).height(50.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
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
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (shelfAdded) "已加入" else "加入书架",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                    )
                }
                if (showSubscribe) {
                    Button(
                        onClick = {
                            if (subscribed) confirmUnsubscribe = true else onSubscribe()
                        },
                        enabled = !subscribeBusy,
                        modifier = Modifier.weight(0.78f).height(50.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (subscribed) Palette.Surface2 else accentColor,
                            contentColor = if (subscribed) Palette.Text else Palette.OnPrimary,
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    ) {
                        Icon(
                            if (subscribed) Icons.Rounded.NotificationsActive
                            else Icons.Rounded.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when {
                                subscribeBusy -> "处理中"
                                subscribed -> "已订阅"
                                else -> "订阅"
                            },
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
                Button(
                    onClick = {
                        onPlay(shelfChapterIndex, shelfPositionSec, chapters.ifEmpty { null })
                    },
                    modifier = Modifier.weight(1.12f).height(50.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = Palette.OnPrimary,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (hasResume) "继续播放" else "立即播放",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }

    if (showSwitchSheet) {
        DetailSwitchSheet(
            currentSourceName = book.sourceName,
            resumeChapterIndex = resumeChapterIndex,
            candidates = switchCandidates,
            loading = switchLoading,
            error = switchError,
            note = switchNote,
            switchingKey = switchingKey,
            onDismiss = { showSwitchSheet = false },
            onSelect = { candidate ->
                onSelectSwitch(candidate)
            },
        )
        // 切换成功书 id 变了（remember(book.id) 重置 showSwitchSheet），弹层自动关
    }

    if (showRangeSheet) {
        EpisodeRangeSheet(
            total = episodeCount,
            currentChapterIndex = when {
                isCurrent -> currentChapterIndex
                hasResume -> resumeChapterIndex
                else -> -1
            },
            onDismiss = { showRangeSheet = false },
            onPick = { range ->
                showRangeSheet = false
                // 先记 pending，LaunchedEffect 统一滚（已加载立即滚、未补全等补到）
                pendingRange = range
            },
        )
    }

    if (confirmUnsubscribe) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text("取消订阅") },
            text = { Text("取消订阅《${cleanBookTitle(book.title)}》？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsubscribe = false
                    onUnsubscribe()
                }) { Text("取消订阅") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnsubscribe = false }) { Text("保留") }
            },
        )
    }
}

/**
 * 选集区间弹层（详情页）：按 100 集分段网格，当前/上次听到所在段高亮，
 * 点段关弹层并滚动定位到该段首集（见 DetailContent pendingRange）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodeRangeSheet(
    total: Int,
    currentChapterIndex: Int,
    onDismiss: () -> Unit,
    onPick: (EpisodeRange) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                Modifier.padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Palette.Outline),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                "选集区间", color = Palette.Text, fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "共 $total 集 · 每 100 集一段，点区间定位到该段首集",
                color = Palette.Muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(14.dp))
            EpisodeRangeGrid(
                total = total,
                currentChapterIndex = currentChapterIndex,
                chipBg = Palette.Surface2,
                chipFg = Palette.Text2,
                activeBg = Palette.Primary,
                activeFg = Palette.OnPrimary,
                onPick = onPick,
                modifier = Modifier.height(340.dp),
            )
        }
    }
}

/**
 * 目录行（照 ts-agk 图 2026-12-25）：左灰序号、集名一行截断、
 * 下方免费/VIP 徽章（源声明才有）+灰时长、右侧播放三角，行间细分隔线、无卡片底。
 * 稳定参数、父重组可跳过；大目录滚动不逐行重组。下载入口长按集行（行内不放下载图标）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: Chapter,
    /** 全书最大集号位数，集号列宽据此定（见 episodeIndexWidthDp） */
    indexDigits: Int = 2,
    bookTitle: String,
    current: Boolean,
    currentPlaying: Boolean = false,
    resume: Boolean = false,
    downloaded: Boolean,
    downloadState: PrefetchState?,
    prefetchState: PrefetchState?,
    onPlay: () -> Unit,
    onToggleDownload: () -> Unit,
) {
    var menuExpanded by remember(chapter.index) { mutableStateOf(false) }
    // 徽章只认源声明：free 绿「免费」、vip 灰「VIP」、paid 灰「付费」；未声明不显示
    val badge = when {
        chapter.paidState == "free" -> "免费"
        chapter.paidState == "vip" || chapter.paidState == "vipFree" || chapter.vip -> "VIP"
        chapter.paidState == "paid" || chapter.paid -> "付费"
        else -> null
    }
    Box(Modifier.fillMaxWidth().background(Palette.HomeBg)) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = onPlay, onLongClick = { menuExpanded = true })
                .padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${chapter.index + 1}",
                color = if (current) Palette.AccentText else Palette.Muted,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.width(episodeIndexWidthDp(indexDigits).dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    remember(bookTitle, chapter.title) {
                        stripChapterBookPrefix(bookTitle, chapter.title)
                    },
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                    color = if (current) Palette.AccentText else Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    badge?.let {
                        val free = it == "免费"
                        Box(
                            Modifier.clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (free) Palette.BadgeFreeBg else Palette.BadgeVipBg,
                                )
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                it,
                                color = if (free) Palette.BadgeFreeFg else Palette.HomeBadgeVip,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (chapter.durationSec > 0) {
                        Text(fmtTime(chapter.durationSec), color = Palette.Muted, fontSize = 13.sp)
                    }
                    if (chapter.publishedAt.isNotEmpty()) {
                        if (chapter.durationSec > 0) Spacer(Modifier.width(10.dp))
                        Text(chapter.publishedAt, color = Palette.Muted, fontSize = 12.sp)
                    }
                    if (downloaded) {
                        Spacer(Modifier.width(10.dp))
                        Text("已下载", color = Palette.AccentText, fontSize = 12.sp)
                    }
                    if (downloadState?.status == PrefetchStatus.Downloading) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (downloadState.percent >= 0) {
                                "下载中 ${downloadState.percent.toInt()}%"
                            } else {
                                "下载中"
                            },
                            color = Palette.PrimaryText, fontSize = 12.sp,
                        )
                    } else if (downloadState?.status == PrefetchStatus.Failed) {
                        Spacer(Modifier.width(10.dp))
                        Text("下载失败", color = Palette.Muted, fontSize = 12.sp)
                    }
                    if (current) {
                        Spacer(Modifier.width(10.dp))
                        Text(if (currentPlaying) "正在播放" else "已暂停", color = Palette.AccentText, fontSize = 12.sp)
                    }
                    if (resume) {
                        Spacer(Modifier.width(10.dp))
                        Text("上次听到", color = Palette.AccentText, fontSize = 12.sp)
                    }
                    when (prefetchState?.status) {
                        null -> Unit
                        PrefetchStatus.Cached -> {
                            Spacer(Modifier.width(10.dp))
                            Text("已缓冲", color = Palette.PrimaryText, fontSize = 12.sp)
                        }
                        PrefetchStatus.Downloading -> {
                            Spacer(Modifier.width(10.dp))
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
                            Spacer(Modifier.width(10.dp))
                            Text("已预取地址", color = Palette.Muted, fontSize = 12.sp)
                        }
                        PrefetchStatus.Failed -> {
                            Spacer(Modifier.width(10.dp))
                            Text("缓冲失败", color = Palette.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.PlayArrow,
                contentDescription = "播放本集",
                tint = if (current) Palette.AccentText else Palette.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text(if (downloaded) "删除下载" else "下载本集") },
                onClick = {
                    menuExpanded = false
                    onToggleDownload()
                },
            )
        }
    }
    HorizontalDivider(
        color = Palette.HomeOutline,
        modifier = Modifier.fillMaxWidth().background(Palette.HomeBg)
            .padding(horizontal = 15.dp),
    )
}

/**
 * 集号列宽（dp）：14sp 数字约 8dp/位，2 位起步 18dp（旧固定值），
 * 3 位 26dp、4 位 34dp、5 位 42dp；旧固定 18dp 时千集以上集号挤压换行。
 */
internal fun episodeIndexWidthDp(digits: Int): Int =
    maxOf(18, digits.coerceAtLeast(1) * 8 + 2)

/** 封面色压深：向黑色插值，amount 越大越深 */
internal fun darken(color: Color, amount: Float): Color {
    val f = 1f - amount.coerceIn(0f, 1f)
    return Color(color.red * f, color.green * f, color.blue * f, color.alpha)
}

/**
 * 详情换源弹层（2026-12-28 用户「加个换源」）：列其他源同名书，
 * 点选切换并保留集数/秒数进度。浅色底（纯白主题不留黑块），
 * 付费源标「付费源」，省积分跳过数在副文案明示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSwitchSheet(
    currentSourceName: String,
    resumeChapterIndex: Int,
    candidates: List<DetailSwitchCandidate>,
    loading: Boolean,
    error: String?,
    note: String?,
    switchingKey: String?,
    onDismiss: () -> Unit,
    onSelect: (DetailSwitchCandidate) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                Modifier.padding(top = 10.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Palette.Outline),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                "换源", color = Palette.Text, fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "当前源「$currentSourceName」· 切换后保留第 ${resumeChapterIndex + 1} 集进度" +
                    (note?.let { " · $it" } ?: ""),
                color = Palette.Muted, fontSize = 12.sp,
            )
            Spacer(Modifier.height(14.dp))
            when {
                loading -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = Palette.AccentText,
                        modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在找其他源同名书…", color = Palette.Text2, fontSize = 14.sp)
                }
                candidates.isEmpty() -> Text(
                    error ?: "其他源没找到同名书",
                    color = Palette.Muted, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    textAlign = TextAlign.Center,
                )
                else -> {
                    if (error != null) {
                        Text(error, color = Palette.Danger, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    LazyColumn(Modifier.fillMaxWidth().height(380.dp)) {
                        items(candidates, key = { it.sourceKey }) { candidate ->
                            val switching = switchingKey == candidate.sourceKey
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Palette.Surface2)
                                    .clickable(enabled = switchingKey == null) {
                                        onSelect(candidate)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Cover(
                                    candidate.book, 44.dp, 60.dp,
                                    titleSize = 11, cornerRadius = 8.dp,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            candidate.sourceName,
                                            color = Palette.Text, fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (candidate.paid) {
                                            Spacer(Modifier.width(6.dp))
                                            DetailTagChip(
                                                "付费源",
                                                bg = Palette.BadgeVipBg,
                                                fg = Palette.HomeBadgeVip,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    val sub = listOf(
                                        cleanBookTitle(candidate.book.title),
                                        candidate.book.narrator,
                                        candidate.book.author,
                                    ).filter { it.isNotBlank() }
                                        .distinct().joinToString(" · ")
                                    Text(
                                        sub, color = Palette.Text2, fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (candidate.book.chapterCount > 0) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            "${candidate.book.chapterCount}集",
                                            color = Palette.Muted, fontSize = 12.sp,
                                        )
                                    }
                                }
                                if (switching) {
                                    CircularProgressIndicator(
                                        color = Palette.AccentText,
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "切换到${candidate.sourceName}",
                                        tint = Palette.Muted,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
        }
    }
}
