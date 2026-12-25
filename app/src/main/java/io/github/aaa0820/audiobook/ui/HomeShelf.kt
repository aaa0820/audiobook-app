package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.toBook

/** 书架：Room shelf 真数据，点书用存的 sourceKey+bookUrl 重建 Book 进详情/续播 */
@Composable
fun ShelfScreen(vm: AppViewModel, padding: PaddingValues) {
    LazyColumn(
        state = vm.shelfListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = UiTokens.PagePadding, end = UiTokens.PagePadding, top = 18.dp, bottom = UiTokens.BottomContentPadding),
    ) {
        item {
            // 书架|历史两分区页签（用户 2026-12-24：播放历史转回书架，分开）
            Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                listOf("书架", "历史").forEachIndexed { index, label ->
                    val active = vm.shelfTab == index
                    Column(
                        Modifier.clickable { vm.shelfTab = index }.padding(bottom = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (active) Palette.Text else Palette.Muted,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier.width(20.dp).height(3.dp).clip(RoundedCornerShape(999.dp))
                                .background(if (active) Palette.Primary else Color.Transparent),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (vm.shelfTab == 1) {
            item { HistorySection(vm) }
        }
        if (vm.shelfTab == 0 && vm.shelf.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "书架还是空的",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "去首页挑一本，详情页点「加入书架」",
                        color = Palette.Muted, fontSize = 13.sp,
                    )
                }
            }
        }
        if (vm.shelfTab == 0 && vm.shelf.isNotEmpty()) {
            item { SectionHead("我的书架", "${vm.shelf.size} 本") }
            item {
                // 网格嵌在 LazyColumn 里：固定高度按行数算
                val rows = (vm.shelf.size + 2) / 3
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.height((rows * 214).dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    userScrollEnabled = false,
                ) {
                    items(vm.shelf, key = { it.key }, contentType = { "shelfBook" }) { item ->
                        val book = item.toBook()
                        Column(Modifier.clickable { vm.openDetail(book) }) {
                            Cover(book, 104.dp, 136.dp, titleSize = 15, modifier = Modifier.fillMaxWidth().aspectRatio(104f / 136f))
                            Spacer(Modifier.height(7.dp))
                            Text(cleanBookTitle(book.title), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "第 ${item.chapterIndex + 1} 集 · ${(item.progress * 100).toInt()}%",
                                color = Palette.Muted, fontSize = 11.sp,
                            )
                            val newCount = vm.followNewCount(item.key)
                            if (newCount > 0) {
                                Text(
                                    "更新 $newCount 集",
                                    color = Palette.Primary, fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 首页（照用户 2026-12-24 参考图简单干净版，数据接当前源 discover）：
 * 搜索胶囊（唯一搜索入口）-> 分类标签横滑一行（搜索框下方，用户 2026-12-24 圈处）->
 * 分区源默认「全部」看分区、点分类真过滤到该分类 3 列网格；分区标题行不再重复标签。
 * 无源/无分类时空状态引导去首页右上角插件图标导入，不显示假书。
 */
@Composable
fun HomeScreen(vm: AppViewModel, padding: PaddingValues) {
    val source = vm.currentSource
    val categories = vm.homeCategories
    val list = vm.homeBooks
    LazyColumn(
        state = vm.homeListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = UiTokens.PagePadding, end = UiTokens.PagePadding, top = 18.dp, bottom = UiTokens.BottomContentPadding),
    ) {
        item {
            // 顶栏：左头像+等级徽章（点进等级页，成就在等级页内），右插件/设置图标
            Row(verticalAlignment = Alignment.CenterVertically) {
                val level = io.github.aaa0820.audiobook.data.Levels.of(vm.growth.total)
                Row(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.Level }
                        .padding(end = 10.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(vm.account.nickname, vm.account.avatarColor, level, 34.dp)
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            vm.account.nickname, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                        )
                        Text(
                            "LV${level.lv} ${level.title}",
                            color = Palette.Muted, fontSize = 11.sp, maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.Sources },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Extension, contentDescription = "插件",
                        tint = Palette.Text, modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.PlaybackSettings },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Settings, contentDescription = "设置",
                        tint = Palette.Text, modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SearchCapsule { vm.screen = Screen.Search }
            Spacer(Modifier.height(12.dp))
            if (source == null || categories.isEmpty()) {
                HomeEmptyState(
                    title = if (source == null) "还没添加源" else "当前源没有发现分类",
                    desc = if (source == null) {
                        "软件不带内容，导入插件包后首页和搜索就能取书"
                    } else {
                        "「${source.name}」未提供分类，可以直接搜索，或换一个源"
                    },
                    onImport = { vm.goImportSource() },
                )
            } else {
                // 分类标签横滑一行（搜索框下方）：分区源首项「全部」回分区，
                // 点分类真过滤到该分类网格；选中下划线风格色
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    if (vm.homeHasSections) {
                        HomeCategoryTab("全部", active = !vm.homeCategorySelected) {
                            vm.selectHomeAll()
                        }
                    }
                    categories.forEach { cat ->
                        HomeCategoryTab(
                            cat.name,
                            active = vm.homeShowCategoryGrid &&
                                cat.id == vm.homeCategory?.id,
                        ) { vm.selectHomeCategory(cat) }
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (vm.homeShowCategoryGrid) {
                    // 分类网格只留「查看全部」，标题不与上方标签重复
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.clickable { vm.openCategoryList() },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("查看全部", color = Palette.Muted, fontSize = 12.sp)
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = Palette.Muted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
        if (source != null && vm.homeManualLoad) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "省积分模式：付费插件首页不自动加载",
                        color = Palette.Muted, fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Primary)
                            .clickable { vm.loadHomeManually() }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "加载首页", color = Color.White,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        if (source != null && vm.homeSections.isNotEmpty() && !vm.homeCategorySelected) {
            items(vm.homeSections, key = { it.section.id }, contentType = { "homeSection" }) { state ->
                HomeSectionBlock(vm, state)
            }
        }
        if (source != null && categories.isNotEmpty() && vm.homeShowCategoryGrid) {
            when {
                vm.homeLoading && list.isEmpty() -> item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = Palette.Primary)
                        Spacer(Modifier.height(12.dp))
                        Text("正在从「${source.name}」取书…", color = Palette.Muted, fontSize = 13.sp)
                    }
                }
                vm.homeError != null && list.isEmpty() -> item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            vm.homeError ?: "取书失败",
                            color = Palette.Muted, fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(Palette.Primary)
                                .clickable { vm.retryHome() }
                                .padding(horizontal = 26.dp, vertical = 10.dp),
                        ) {
                            Text("重试", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                list.isEmpty() && !vm.homeLoading && !vm.homeManualLoad -> item {
                    Text(
                        "这个分类暂时没有书，换个分类看看",
                        color = Palette.Muted, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 40.dp),
                    )
                }
            }
            // 3 列封面网格（chunked 行排，避免嵌套懒加载网格）
            items(list.chunked(3), key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowBooks.forEach { book ->
                        Column(
                            Modifier.weight(1f).clickable { vm.openDetail(book) },
                        ) {
                            Cover(
                                book, 0.dp, 0.dp, titleSize = 15,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(
                                cleanBookTitle(book.title),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp,
                                modifier = Modifier.height(36.dp),
                            )
                        }
                    }
                    repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(18.dp))
            }
            if (list.isNotEmpty()) {
                item {
                    // 滚到底自动加载下一页
                    LaunchedEffect(list.size, vm.homeEndReached) {
                        if (!vm.homeEndReached) vm.loadMoreHome()
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            vm.homeLoadingMore -> {
                                CircularProgressIndicator(
                                    color = Palette.Primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text("加载中…", color = Palette.Muted, fontSize = 12.sp)
                            }
                            vm.homeError != null -> Text(
                                "加载更多失败：${vm.homeError}",
                                color = Palette.Muted, fontSize = 12.sp,
                            )
                            vm.homeEndReached -> Text(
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

@Composable
private fun HomeCategoryTab(label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clickable(onClick = onClick).padding(bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            fontSize = 16.sp,
            color = if (active) Palette.Primary else Palette.Muted,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.width(20.dp).height(3.dp).clip(RoundedCornerShape(999.dp))
                .background(if (active) Palette.Primary else Color.Transparent),
        )
    }
}

@Composable
private fun HomeEmptyState(title: String, desc: String, onImport: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            desc,
            color = Palette.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier.clip(RoundedCornerShape(999.dp))
                .background(Palette.Primary)
                .clickable(onClick = onImport)
                .padding(horizontal = 28.dp, vertical = 11.dp),
        ) {
            Text("去导入插件", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * 分类全部列表（首页「查看全部」进）：当前分类 discover 分页全量，
 * 数据与首页同 homeBooks，滚到底自动下一页；返回回首页（BackLogic），
 * 点书进详情、详情返回回本页（detailOrigin）。
 */
@Composable
fun CategoryListScreen(vm: AppViewModel, padding: PaddingValues) {
    val list = vm.homeBooks
    LazyColumn(
        state = vm.categoryListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = UiTokens.PagePadding, end = UiTokens.PagePadding, top = 12.dp, bottom = UiTokens.BottomContentPadding),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(999.dp))
                        .clickable { vm.goBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    vm.homeCategory?.name ?: "全部",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                vm.homeSortLabel?.let { label ->
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = Palette.Muted, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        when {
            vm.homeLoading && list.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Palette.Primary)
                    Spacer(Modifier.height(12.dp))
                    Text("正在取书…", color = Palette.Muted, fontSize = 13.sp)
                }
            }
            vm.homeError != null && list.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        vm.homeError ?: "取书失败",
                        color = Palette.Muted, fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Primary)
                            .clickable { vm.retryHome() }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text("重试", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            list.isEmpty() && !vm.homeLoading -> item {
                Text(
                    "这个分类暂时没有书",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 40.dp),
                )
            }
        }
        items(list.chunked(3), key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowBooks.forEach { book ->
                    Column(Modifier.weight(1f).clickable { vm.openDetail(book) }) {
                        Cover(
                            book, 0.dp, 0.dp, titleSize = 15,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(
                            cleanBookTitle(book.title),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 18.sp,
                            modifier = Modifier.height(36.dp),
                        )
                    }
                }
                repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(18.dp))
        }
        if (list.isNotEmpty()) {
            item {
                LaunchedEffect(list.size, vm.homeEndReached) {
                    if (!vm.homeEndReached) vm.loadMoreHome()
                }
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        vm.homeLoadingMore -> {
                            CircularProgressIndicator(
                                color = Palette.Primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("加载中…", color = Palette.Muted, fontSize = 12.sp)
                        }
                        vm.homeError != null -> Text(
                            "加载更多失败：${vm.homeError}",
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                        vm.homeEndReached -> Text(
                            "已经到底了",
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

/** x-rumi 首页分区：标题行（只标题 + 查看全部，标签在搜索框下方）+ 统一三列网格渲染（rank 名次作封面角标）；失败分区内重试 */
@Composable
private fun HomeSectionBlock(vm: AppViewModel, state: AppViewModel.SectionState) {
    val section = state.section
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 分区标题行只留标题+查看全部，分类标签统一在搜索框下方一行，不重复
            Text(section.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (section.moreCategoryId != null || section.moreFollowsTab) {
                Row(
                    Modifier.clickable { vm.openSectionMore(state) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("查看全部", color = Palette.Muted, fontSize = 12.sp)
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Palette.Muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            state.loading && state.books.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Palette.Primary, modifier = Modifier.size(22.dp))
            }
            state.error != null && state.books.isEmpty() -> Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    state.error ?: "取书失败",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "重试",
                    color = Palette.Primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { vm.retrySection(state) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            state.books.isEmpty() -> Text(
                "这个分区暂时没有书",
                color = Palette.Muted, fontSize = 13.sp,
            )
            else -> state.books.withIndex().chunked(3).forEach { rowBooks ->
                // 首页全改三列网格（用户 2026-12-24）：rank/list/grid 不分样式统一三列，
                // rank 分区名次保留为封面左上角小标（前三风格色，其余深灰底）
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowBooks.forEach { (index, book) ->
                        Column(Modifier.weight(1f).clickable { vm.openDetail(book) }) {
                            Box {
                                Cover(
                                    book, 0.dp, 0.dp, titleSize = 15,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                )
                                if (section.style == "rank") {
                                    Box(
                                        Modifier.align(Alignment.TopStart).padding(6.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (index < 3) Palette.Primary
                                                else Color.Black.copy(alpha = 0.55f),
                                            )
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            "${index + 1}",
                                            color = Color.White, fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(
                                cleanBookTitle(book.title),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp,
                                modifier = Modifier.height(36.dp),
                            )
                            val sub = bookSubLine(book.author, book.narrator)
                            if (sub.isNotEmpty()) {
                                Text(
                                    sub, color = Palette.Muted, fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}
