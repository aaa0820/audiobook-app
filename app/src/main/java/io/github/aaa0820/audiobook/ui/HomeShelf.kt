package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.fmtPlays
import io.github.aaa0820.audiobook.data.fmtRelativeTime
import io.github.aaa0820.audiobook.data.fmtTime
import io.github.aaa0820.audiobook.data.toBook
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 书架：Room shelf 真数据，点书用存的 sourceKey+bookUrl 重建 Book 进详情/续播 */
@Composable
fun ShelfScreen(vm: AppViewModel, padding: PaddingValues) {
    val continueItem = vm.shelf.firstOrNull()
    LazyColumn(
        state = vm.shelfListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 132.dp),
    ) {
        item {
            Text("书架", style = MaterialTheme.typography.headlineSmall)
        }
        if (vm.shelf.isEmpty()) {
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
        if (continueItem != null) {
            val book = continueItem.toBook()
            item {
                SectionHead("继续收听", fmtRelativeTime(continueItem.updatedAt))
                Row(
                    Modifier.fillMaxWidth().clickable {
                        vm.playBook(book, continueItem.chapterIndex, continueItem.positionSec)
                    }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(book, 62.dp, 82.dp, titleSize = 13)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            book.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${continueItem.chapterTitle.ifEmpty { "第 ${continueItem.chapterIndex + 1} 集" }} · 已听 ${fmtTime(continueItem.positionSec)}",
                            color = Palette.Muted, fontSize = 12.5.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(9.dp))
                        LinearProgressIndicator(
                            progress = { continueItem.progress },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(999.dp)),
                            color = Palette.Primary,
                            trackColor = Palette.Surface2,
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Palette.Primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "继续播放", tint = Color.White)
                    }
                }
            }
        }
        if (vm.shelf.isNotEmpty()) {
            item { SectionHead("我的书架", "${vm.shelf.size} 本") }
            item {
                // 网格嵌在 LazyColumn 里：固定高度按行数算
                val rows = (vm.shelf.size + 2) / 3
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.height((rows * 196).dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    userScrollEnabled = false,
                ) {
                    items(vm.shelf.drop(1), key = { it.key }) { item ->
                        val book = item.toBook()
                        Column(Modifier.clickable { vm.openDetail(book) }) {
                            Cover(book, 104.dp, 136.dp, titleSize = 15, modifier = Modifier.fillMaxWidth().aspectRatio(104f / 136f))
                            Spacer(Modifier.height(7.dp))
                            Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "第 ${item.chapterIndex + 1} 集 · ${(item.progress * 100).toInt()}%",
                                color = Palette.Muted, fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 首页（照用户 2026-12-24 参考图简单干净版，数据接当前源 discover）：
 * 搜索胶囊（唯一搜索入口）-> 源分类页签横滑（选中下划线）-> 大横幅轮播
 * （discover 前几条）-> 分类宫格 4列x2行（点按切分类）-> 3 列封面网格。
 * 无源/无分类时空状态引导去「我的 → 插件」导入，不显示假书。
 */
@Composable
fun HomeScreen(vm: AppViewModel, padding: PaddingValues) {
    val source = vm.currentSource
    val categories = vm.homeCategories
    val list = vm.homeBooks
    LazyColumn(
        state = vm.homeListState,
        modifier = Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 132.dp),
    ) {
        item {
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
                // 分类页签横滑一行，选中下划线风格色
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    categories.forEach { cat ->
                        val active = cat.id == vm.homeCategory?.id
                        Column(
                            Modifier.clickable { vm.selectHomeCategory(cat) }
                                .padding(bottom = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                cat.name,
                                fontSize = 16.sp,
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
                Spacer(Modifier.height(14.dp))
                if (list.isNotEmpty()) {
                    HomeBanner(vm, list.take(3))
                    Spacer(Modifier.height(16.dp))
                }
                // 分类宫格 4列x2行白卡按钮（取前 8 个分类，点按切分类）
                categories.take(8).chunked(4).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowItems.forEach { cat ->
                            val active = cat.id == vm.homeCategory?.id
                            Box(
                                Modifier.weight(1f).height(46.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) Palette.PrimaryContainer else Palette.Surface)
                                    .clickable { vm.selectHomeCategory(cat) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    cat.name,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (active) Palette.Primary else Palette.Text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                // 区块标题行 + 查看全部（回到第一个分类）
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        vm.homeCategory?.name ?: "热门推荐",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        Modifier.clickable {
                            categories.firstOrNull()?.let { vm.selectHomeCategory(it) }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("查看全部", color = Palette.Muted, fontSize = 12.5.sp)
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
        if (source != null && categories.isNotEmpty()) {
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
                            color = Palette.Muted, fontSize = 13.5.sp,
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
                        "这个分类暂时没有书，换个分类看看",
                        color = Palette.Muted, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 40.dp),
                    )
                }
            }
            // 3 列封面网格（chunked 行排，避免嵌套懒加载网格）
            items(list.chunked(3)) { rowBooks ->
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
                                book.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp,
                                modifier = Modifier.height(36.dp),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Palette.Muted,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    fmtPlays(book).ifEmpty { book.updated },
                                    color = Palette.Muted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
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
                                Text("加载中…", color = Palette.Muted, fontSize = 12.5.sp)
                            }
                            vm.homeError != null -> Text(
                                "加载更多失败：${vm.homeError}",
                                color = Palette.Muted, fontSize = 12.5.sp,
                            )
                            vm.homeEndReached -> Text(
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
            Text("去导入插件", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 大横幅轮播：discover 前几条真封面，自动轮播+滑动切换，指示点可点，点横幅进详情 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeBanner(vm: AppViewModel, banners: List<Book>) {
    if (banners.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { banners.size })
    LaunchedEffect(pagerState.currentPage, banners.size) {
        if (banners.size <= 1) return@LaunchedEffect
        delay(4000)
        val next = (pagerState.currentPage + 1) % banners.size
        pagerState.animateScrollToPage(next)
    }
    val scope = rememberCoroutineScope()
    Column {
        HorizontalPager(state = pagerState) { page ->
            val book = banners[page]
            Box(
                Modifier.fillMaxWidth().aspectRatio(2.35f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(book.coverColor))
                    .clickable { vm.openDetail(book) },
            ) {
                if (book.coverUrl != null) {
                    AsyncImage(
                        model = book.coverUrl,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    Box(
                        Modifier.matchParentSize()
                            .background(Color.Black.copy(alpha = 0.42f)),
                    )
                }
                Column(
                    Modifier.align(Alignment.CenterStart)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                ) {
                    Text(
                        book.title,
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "作者：${book.author} · 主播：${book.narrator}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            "${fmtPlays(book)}播放 · ${book.updated}",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            banners.indices.forEach { i ->
                val active = pagerState.currentPage == i
                Box(
                    Modifier.size(if (active) 7.dp else 6.dp)
                        .clip(CircleShape)
                        .background(if (active) Palette.Primary else Palette.Outline)
                        .clickable { scope.launch { pagerState.animateScrollToPage(i) } },
                )
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}
