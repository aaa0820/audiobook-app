package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.source.DiscoverCategory
import io.github.aaa0820.audiobook.source.InstalledSource

/** 书架：Room shelf 真数据，点书用存的 sourceKey+bookUrl 重建 Book 进详情/续播 */
@Composable
fun ShelfScreen(vm: AppViewModel, padding: PaddingValues) {
    val shelfRows by remember { derivedStateOf { vm.shelf.distinctBy { it.key }.chunked(3) } }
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
                                .background(if (active) Palette.PrimaryText else Color.Transparent),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (vm.shelfTab == 1) {
            historyItems(vm)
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
            // 真懒加载：一行3本为一个item，100本首帧只组合可见行（旧假网格全量组合）
            items(shelfRows, key = { row -> row.first().key }, contentType = { "shelfRow" }) { rowItems ->
                Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    rowItems.forEach { item ->
                        val book = item.toBook()
                        val cardModifier = Modifier.weight(1f)
                        key(item.key) {
                        Column(cardModifier.clickable { vm.openDetail(book) }) {
                            Cover(book, 104.dp, 136.dp, titleSize = 15, modifier = Modifier.fillMaxWidth().aspectRatio(104f / 136f))
                            Spacer(Modifier.height(7.dp))
                            Text(cleanBookTitle(book.title), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("第 ${item.chapterIndex + 1} 集 · ${(item.progress * 100).toInt()}%", color = Palette.Muted, fontSize = 11.sp)
                            val newCount = vm.followNewCount(item.key)
                            if (newCount > 0) Text("更新 $newCount 集", color = Palette.PrimaryText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * 首页（2026-12-25 照用户发的 ts-agk 网页版听书截图复刻）：
 * 浅灰底+砖红强调；顶行左白色胶囊站源切换（当前源短名，点开「选择站源」弹窗直接换源，
 * 2026-12-25 用户照 ts-agk 弹窗图要求，插件管理入口在弹窗底部）、
 * 中间大圆角搜索框、右白色设置钮（齿轮，设置唯一入口，点进设置页；
 * 2026-12-25 用户拍板「喜马挪左边，右边改设置」，原左耳机等级钮去掉，
 * 等级走「我的」头像行）；
 * 搜索下两排横滑分类胶囊（白底、选中浅砖红底砖红字）：第一排「热门推荐」
 * （源默认分类）+频道类真分类，第二排题材类真分类，两排不重复、不编造二级分类，
 * 源分类太少时第二排自动隐藏；下方单个灰色竖条标题+三列长网格连续滚动分页
 * （2026-12-25 用户长截图定版：不再小编精选/排行榜等重复分区）
 * （2026-12-25 用户「小说紧凑一点」：封面宽高比 0.78->0.95、书名 15->14sp、
 * 间距全面收紧，360dp 宽单项约 196->160dp），
 * 封面左上 VIP/免费徽章只在源声明 paidState 时显示。
 * 2026-12-25 用户「上面字体再小，照图比例」：量参考图（921px 宽）换算到 360dp——
 * 顶行高约 34dp、搜索字约 13sp、分类胶囊高约 28dp/字约 12sp、
 * 分区标题约 15sp；据此顶行 42->34dp、搜索 13->12sp、
 * 源胶囊与下方「热门推荐」胶囊同宽（76dp）同字号（12sp）、内容居中（用户指出左列参差后对齐），
 * 分类胶囊 13->12sp（高约 32->28dp）、分区标题 17->15sp、查看全部 12->11sp，
 * 行间距亦按量图：顶行->胶囊约 16dp、两排胶囊间约 14dp、胶囊->标题约 24dp、标题->网格约 24dp。播放量永不显示，
 * 底栏首页/书架/我的三入口（2026-12-25 用户加「我的」），省积分模式不变（付费插件不自动加载）。
 * 点分类真过滤分页，「热门推荐」回默认分类；无源/无分类空状态引导导入。
 */
@Composable
fun HomeScreen(vm: AppViewModel, padding: PaddingValues) {
    var showSourceSheet by remember { mutableStateOf(false) }
    // 内置喜马首页（默认）：发现/分类/订阅更新走内置接口，源只播放；
    // 源胶囊选其他源切回源首页（下方原逻辑不变）
    if (vm.homeBuiltinXimalaya) {
        BuiltinXimalayaHome(vm, padding) { showSourceSheet = true }
        if (showSourceSheet) {
            SourceSwitchSheet(
                vm = vm,
                onClose = { showSourceSheet = false },
                onManage = {
                    showSourceSheet = false
                    vm.screen = Screen.Sources
                },
            )
        }
        return
    }
    val source = vm.currentSource
    val categories = vm.homeCategories
    val list = vm.homeBooks
    // 分区懒加载（2026-12-25 用户「先加载一部分，看的话再缓冲」）：
    // 首批只揭示 6 行（18 本），滚动接近揭示尾部才多揭示 6 行；
    // 揭示完当前页且滚近底部才拉下一页。短页时脚部在首屏露头
    // 不再自动拉第二页，没看的内容零请求、零封面加载。
    var revealRows by remember(source?.key, vm.homeCategory?.id) {
        mutableStateOf(HOME_REVEAL_ROWS)
    }
    val homeRows by remember(source?.key, vm.homeCategory?.id) { derivedStateOf { vm.homeBooks.distinctBy { it.id }.chunked(3).take(revealRows) } }
    LaunchedEffect(vm.homeListState, source?.key, vm.homeCategory?.id) {
        snapshotFlow {
            vm.homeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        }.collect { lastVisible ->
            // item0 是顶栏+分类头，其后是书行；lastVisible-1≈最后可见书行
            val lastRow = lastVisible - 1
            val totalRows = (vm.homeBooks.size + 2) / 3
            if (lastRow >= revealRows - 2 && revealRows < totalRows) {
                revealRows = minOf(revealRows + HOME_REVEAL_ROWS, totalRows)
            } else if (revealRows >= totalRows && totalRows > 0 &&
                lastRow >= totalRows - 2 && !vm.homeEndReached
            ) {
                vm.loadMoreHome()
            }
        }
    }
    LazyColumn(
        state = vm.homeListState,
        modifier = Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg),
        contentPadding = PaddingValues(start = 15.dp, end = 15.dp, top = 10.dp, bottom = UiTokens.BottomContentPadding),
    ) {
        item {
            // 顶行：左站源胶囊（弹窗直接换源）、中搜索框、右设置钮（设置唯一入口）
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 左胶囊：当前源短名 ⇄（文字在前符号在后，用户指出反了），点开选择站源弹窗直接换源。
                // 宽度与下方第一排「热门推荐」胶囊对齐（14dp 内边距×2+4字×12sp≈76dp），
                // 字号与分类胶囊同为 12sp、内容居中，长源名时自适应变宽不截断
                Row(
                    Modifier.widthIn(min = 76.dp).height(34.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable { showSourceSheet = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        if (vm.sourcesLoaded) homeSourceShortName(source?.name) else "加载中",
                        color = Palette.AccentText, fontSize = 12.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.SwapHoriz, contentDescription = "切换站源",
                        tint = Palette.AccentText, modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                SearchCapsule(Modifier.weight(1f)) { vm.screen = Screen.Search }
                Spacer(Modifier.width(8.dp))
                // 右设置钮：白胶囊与顶行同高，设置唯一入口
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.PlaybackSettings },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Settings, contentDescription = "设置",
                        tint = Palette.AccentText, modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            if (!vm.sourcesLoaded) {
                // 源还没从 Room 恢复完：显示加载中，不误报「还没添加源」
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Palette.AccentText)
                    Spacer(Modifier.height(12.dp))
                    Text("正在恢复已安装的源…", color = Palette.Muted, fontSize = 13.sp)
                }
            } else if (source == null || categories.isEmpty()) {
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
                // 两排分类胶囊：第一排热门推荐（默认分类）+频道类、第二排题材类；
                // 默认分类只以「热门推荐」出现一次，其余真分类各出现一次
                val (channelCats, genreCats) = homeCategoryRows(categories)
                val defaultId = vm.homeDefaultCategory?.id
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HomeCategoryPill("热门推荐", active = vm.homeOnDefaultCategory) {
                        vm.selectHomeAll()
                    }
                    channelCats.filter { it.id != defaultId }.forEach { cat ->
                        HomeCategoryPill(
                            homeGenreLabel(cat.name),
                            active = cat.id == vm.homeCategory?.id,
                        ) { vm.selectHomeCategory(cat) }
                    }
                }
                val genreShown = genreCats.filter { it.id != defaultId }
                if (genreShown.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        genreShown.forEach { cat ->
                            HomeCategoryPill(
                                homeGenreLabel(cat.name),
                                active = cat.id == vm.homeCategory?.id,
                            ) { vm.selectHomeCategory(cat) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                // 单网格标题：默认分类叫「热门推荐」，其余显分类名；不再查看全部（网格本身分页全量）
                HomeSectionHead(
                    if (vm.homeOnDefaultCategory) "热门推荐"
                    else vm.homeCategory?.name ?: "热门推荐",
                )
                Spacer(Modifier.height(24.dp))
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
                            .background(Palette.Accent)
                            .clickable { vm.loadHomeManually() }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "加载首页", color = Palette.OnPrimary,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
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
                        CircularProgressIndicator(color = Palette.AccentText)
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
                                .background(Palette.Accent)
                                .clickable { vm.retryHome() }
                                .padding(horizontal = 26.dp, vertical = 10.dp),
                        ) {
                            Text("重试", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
            // 3 列紧凑封面网格（chunked 行排，避免嵌套懒加载网格）
            items(homeRows, key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowBooks.forEach { book ->
                        val cardModifier = Modifier.weight(1f)
                        key(book.id) {
                            HomeBookCard(book, cardModifier) { vm.openDetail(book) }
                        }
                    }
                    repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (list.isNotEmpty()) {
                item {
                    // 下一页只由滚动接近底部触发（见上方揭示窗口），
                    // 脚部被预取组合时不再自动拉页
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            vm.homeLoadingMore -> {
                                CircularProgressIndicator(
                                    color = Palette.PrimaryText,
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
    if (showSourceSheet) {
        SourceSwitchSheet(
            vm = vm,
            onClose = { showSourceSheet = false },
            onManage = {
                showSourceSheet = false
                vm.screen = Screen.Sources
            },
        )
    }
}

/**
 * 内置喜马首页（2026-12-28 用户定：首页喜马发现、其他源保留切换，源只播放）：
 * 顶行源胶囊显「喜马」点开切源、搜索、设置；分类胶囊两排横滑
 * （热门推荐/排行榜/男频女频/题材/频道，官网真分类）；登录后顶部
 * 「订阅更新」横滑（未听徽章真数据），未登录不显示不冒充；
 * 下方 3 列网格同源首页样式，点书走已装喜马源详情/播放。
 */
@Composable
private fun BuiltinXimalayaHome(vm: AppViewModel, padding: PaddingValues, onSourceSheet: () -> Unit) {
    LaunchedEffect(Unit) { vm.ensureXmHomeLoaded() }
    LaunchedEffect(vm.ximalayaAccount.loggedIn) {
        if (vm.ximalayaAccount.loggedIn) vm.refreshXmHomeUpdates()
    }
    var revealRows by remember(vm.xmHomeCategory.id) { mutableStateOf(HOME_REVEAL_ROWS) }
    val xmRows by remember(vm.xmHomeCategory.id) { derivedStateOf { vm.xmHomeBooks.distinctBy { it.albumId }.chunked(3).take(revealRows) } }
    LaunchedEffect(vm.homeListState, vm.xmHomeCategory.id) {
        snapshotFlow {
            vm.homeListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        }.collect { lastVisible ->
            val lastRow = lastVisible - 1
            val totalRows = (vm.xmHomeBooks.size + 2) / 3
            if (lastRow >= revealRows - 2 && revealRows < totalRows) {
                revealRows = minOf(revealRows + HOME_REVEAL_ROWS, totalRows)
            } else if (revealRows >= totalRows && totalRows > 0 &&
                lastRow >= totalRows - 2 && !vm.xmHomeEndReached
            ) {
                vm.loadMoreXmHome()
            }
        }
    }
    LazyColumn(
        state = vm.homeListState,
        modifier = Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg),
        contentPadding = PaddingValues(start = 15.dp, end = 15.dp, top = 10.dp, bottom = UiTokens.BottomContentPadding),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.widthIn(min = 76.dp).height(34.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable { onSourceSheet() }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "喜马", color = Palette.AccentText, fontSize = 12.sp,
                        lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.SwapHoriz, contentDescription = "切换站源",
                        tint = Palette.AccentText, modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                SearchCapsule(Modifier.weight(1f)) { vm.screen = Screen.Search }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.PlaybackSettings },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Settings, contentDescription = "设置",
                        tint = Palette.AccentText, modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            // 分类胶囊两排横滑（原版）：第一排热门推荐/排行榜/男频女频/题材，
            // 第二排历史小说/科幻/免费/新品榜/频道类，每个真分类只出现一次
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                vm.xmHomeCategories.take(9).forEach { cat ->
                    HomeCategoryPill(cat.name, active = cat.id == vm.xmHomeCategory.id) {
                        vm.selectXmHomeCategory(cat)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                vm.xmHomeCategories.drop(9).forEach { cat ->
                    HomeCategoryPill(cat.name, active = cat.id == vm.xmHomeCategory.id) {
                        vm.selectXmHomeCategory(cat)
                    }
                }
            }
            if (vm.ximalayaAccount.loggedIn && vm.xmHomeUpdates.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                HomeSectionHead("订阅更新") { vm.openSubscribeTab(0) }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    vm.xmHomeUpdates.take(12).forEach { sub ->
                        Box(Modifier.width(104.dp)) {
                            HomeBookCard(
                                sub.toBook("builtin-ximalaya", "喜马拉雅"),
                            ) {
                                vm.openXimalayaAlbum(
                                    sub.albumId, sub.title, sub.narrator,
                                    sub.coverUrl, sub.intro,
                                )
                            }
                            if (sub.unreadNum > 0) {
                                Box(
                                    Modifier.align(Alignment.TopEnd)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Palette.Accent)
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        "${sub.unreadNum}集未听", color = Palette.OnPrimary,
                                        fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                        lineHeight = 13.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            HomeSectionHead(vm.xmHomeCategory.name)
            Spacer(Modifier.height(20.dp))
        }
        when {
            vm.xmHomeLoading && vm.xmHomeBooks.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Palette.AccentText)
                    Spacer(Modifier.height(12.dp))
                    Text("正在从喜马拉雅取书…", color = Palette.Muted, fontSize = 13.sp)
                }
            }
            vm.xmHomeError != null && vm.xmHomeBooks.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        vm.xmHomeError ?: "取书失败",
                        color = Palette.Muted, fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Accent)
                            .clickable { vm.retryXmHome() }
                            .padding(horizontal = 26.dp, vertical = 10.dp),
                    ) {
                        Text("重试", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            vm.xmHomeBooks.isEmpty() && !vm.xmHomeLoading -> item {
                Text(
                    "这个分类暂时没有书，换个分类看看",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 40.dp),
                )
            }
        }
        items(
            xmRows,
            key = { row -> "xm" + row.first().albumId },
            contentType = { "xmBookRow" },
        ) { rowAlbums ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rowAlbums.forEach { album ->
                    val cardModifier = Modifier.weight(1f)
                    key(album.albumId) {
                        HomeBookCard(
                            remember(album) { album.toBook("builtin-ximalaya", "喜马拉雅") },
                            cardModifier,
                        ) { vm.openXmHomeAlbum(album) }
                    }
                }
                repeat(3 - rowAlbums.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (vm.xmHomeBooks.isNotEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        vm.xmHomeLoadingMore -> {
                            CircularProgressIndicator(
                                color = Palette.PrimaryText,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text("加载中…", color = Palette.Muted, fontSize = 12.sp)
                        }
                        vm.xmHomeError != null -> Text(
                            "加载更多失败：${vm.xmHomeError}",
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                        vm.xmHomeEndReached -> Text(
                            "已经到底了",
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}


/**
 * 选择站源浮层（2026-12-25 用户照 ts-agk 弹窗图：「我想这里直接换源」，
 * 后又强调「和我上面发的一样」）：不是底部抽屉，是左源胶囊下方贴左浮出的
 * 大圆角面板（2026-12-25 用户「靠左」：左边缘与源胶囊对齐 15dp、面板宽约屏宽 82%、
 * 顶部小灰字「选择站源」约 13sp、行高约 64dp、图标约 36dp、
 * 源名约 15sp、说明约 12sp、单选圈约 20dp），背景首页变暗、点空白关闭。
 * 已装插件真数据，启用的在前；只有当前源一行有浅灰底+描边框+
 * 「当前」徽章+灰色实心对勾，其余行无卡片底、右侧空心单选圈；
 * 点一行直接设为当前源（停用的先启用）并关浮层，首页由
 * setCurrentSource 的 maybeReloadHome 刷新，胶囊文案随当前源短名变；
 * 省积分规则不变：付费源可手动选，选后首页仍不自动加载、等手动点。
 * 面板底部「插件管理」独立一个大框（用户裁切图：独立白底圆角卡、
 * 两行排布——粗体大字+灰字说明、右侧 › 居中，框高与源行接近；
 * 与源列表分开有间距、整框可点）进原插件页（导入/排序/填 API Key 与插件设置）。
 * 行说明只显真字段：描述或版本/作者/能力/付费标记，有什么显示什么。
 */
@Composable
private fun SourceSwitchSheet(
    vm: AppViewModel,
    onClose: () -> Unit,
    onManage: () -> Unit,
) {
    // 启用的在前（稳定排序，组内保持插件管理页的拖动顺序）
    // 电台插件不进听书切源列表（插件管理里仍可见/可删）
    val ordered = vm.sources.filter { !it.isRadio }.sortedByDescending { it.enabled }
    val currentKey = if (vm.homeBuiltinXimalaya) null else vm.currentSource?.key
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 全屏变暗背景：点空白关闭，面板贴左浮在源胶囊下方（用户「靠左」）
        Box(
            Modifier.fillMaxSize()
                .background(
                    if (Palette.isPureWhite) Color.White.copy(alpha = 0.55f)
                    else Color.Black.copy(alpha = 0.45f),
                )
                .windowInsetsPadding(WindowInsets.statusBars)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        ) {
            Column(
                Modifier.align(Alignment.TopStart)
                    .padding(top = 58.dp, start = 15.dp, bottom = 16.dp)
                    .fillMaxWidth(0.82f)
                    .widthIn(max = 330.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Palette.HomeBg)
                    .border(1.dp, Palette.HomeOutline, RoundedCornerShape(16.dp))
                    // 面板内点击不穿透到背景关闭
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(horizontal = 8.dp)
                    .padding(top = 12.dp, bottom = 6.dp),
            ) {
                Text(
                    "选择站源", fontSize = 13.sp, lineHeight = 17.sp,
                    color = Palette.Muted,
                    modifier = Modifier.padding(start = 9.dp),
                )
                Spacer(Modifier.height(10.dp))
                // 内置喜马行（首页发现内置，源只播放）：置顶，选中态同源行
                Row(
                    Modifier.fillMaxWidth().height(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (vm.homeBuiltinXimalaya) Palette.AccentSoft else Color.Transparent)
                        .then(
                            if (vm.homeBuiltinXimalaya) Modifier.border(
                                1.dp, Palette.Accent.copy(alpha = 0.55f),
                                RoundedCornerShape(16.dp),
                            ) else Modifier,
                        )
                        .clickable {
                            vm.selectBuiltinHome()
                            onClose()
                        }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                            .background(Palette.Accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "喜马", color = Palette.OnPrimary, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold, lineHeight = 15.sp,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "喜马拉雅（内置）", fontSize = 15.sp, lineHeight = 19.sp,
                            fontWeight = FontWeight.Medium, color = Palette.Text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "发现/分类/订阅更新内置，源只播放",
                            color = Palette.Muted, fontSize = 12.sp, lineHeight = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (vm.homeBuiltinXimalaya) {
                        Box(
                            Modifier.size(20.dp).clip(RoundedCornerShape(999.dp))
                                .background(Palette.Accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Check, contentDescription = "当前",
                                tint = Palette.OnPrimary, modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
                if (ordered.isEmpty()) {
                    Text(
                        if (vm.sourcesLoaded) {
                            "还没添加源，去插件管理导入插件包"
                        } else {
                            "正在恢复已安装的源…"
                        },
                        color = Palette.Muted, fontSize = 12.sp,
                        modifier = Modifier.padding(start = 9.dp, top = 14.dp, bottom = 14.dp),
                    )
                } else {
                    // 面板限高：约 6 行（64dp×6），多出的滚动；
                    // 给底部插件管理大框留高，浮层总高不溢出屏幕
                    LazyColumn(Modifier.heightIn(max = 384.dp)) {
                        items(ordered, key = { it.key }, contentType = { "sourceSwitch" }) { src ->
                            SourceSwitchRow(
                                source = src,
                                isCurrent = src.key == currentKey,
                            ) {
                                if (!src.enabled) vm.setSourceEnabled(src.key, true)
                                vm.setCurrentSource(src.key)
                                onClose()
                            }
                        }
                    }
                }
                // 插件管理独立一个大框（用户 2026-12-25 裁切图）：独立白底圆角卡、
                // 两行排布（粗体大字+灰字说明）、右侧 › 居中，框高与源行接近，
                // 与源列表有间距，整框可点进插件页（导入/排序/插件设置与 API Key）
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Palette.Surface)
                        .border(
                            1.dp, Palette.Accent.copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp),
                        )
                        .clickable(onClick = onManage)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "插件管理", fontSize = 16.sp, lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Palette.Text,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "导入、排序、插件设置与 API Key",
                            color = Palette.Muted, fontSize = 12.sp, lineHeight = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.ChevronRight, contentDescription = "插件管理",
                        tint = Palette.AccentText, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/** 选择站源行（照参考图）：无卡片底，彩色圆角方短名图标+源名/当前徽章+一行真说明+右侧单选圈；只有当前行有浅底描边框 */
@Composable
private fun SourceSwitchRow(
    source: InstalledSource,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth().height(60.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (isCurrent) Palette.AccentSoft else Color.Transparent)
                .then(
                    if (isCurrent) {
                        Modifier.border(
                            1.dp, Palette.Accent.copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp),
                        )
                    } else {
                        Modifier
                    },
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(sourceIconColors(source))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    homeSourceShortName(source.name),
                    color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        source.name, fontSize = 15.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (source.enabled) Palette.Text else Palette.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isCurrent) {
                        Spacer(Modifier.width(7.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(Palette.Accent)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                "当前", color = Palette.OnPrimary,
                                fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                lineHeight = 13.sp,
                            )
                        }
                    }
                }
                val sub = sourceSwitchSubtitle(source)
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        sub, color = Palette.Muted, fontSize = 12.sp, lineHeight = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (isCurrent) {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Check, contentDescription = "当前源",
                        tint = Palette.OnPrimary, modifier = Modifier.size(13.dp),
                    )
                }
            } else {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(999.dp))
                        .border(1.dp, Palette.Muted.copy(alpha = 0.55f), RoundedCornerShape(999.dp)),
                )
            }
        }
    }
}

/** 站源行说明：只拼真字段（描述/版本/作者/能力/付费/停用），不编造 */
internal fun sourceSwitchSubtitle(source: InstalledSource): String {
    val parts = mutableListOf<String>()
    source.description?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
    if (parts.isEmpty()) {
        source.version.trim().takeIf { it.isNotEmpty() }?.let { parts += it }
        source.author?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
        if (source.capabilities.isNotEmpty()) {
            parts += source.capabilities.take(3).joinToString("/")
        }
    }
    if (source.paid) parts += "付费"
    if (!source.enabled) parts += "已停用 · 点选启用"
    return parts.joinToString(" · ")
}

/** 站源图标底色：按源名稳定取色（同源每次同色），照参考图多彩圆角方 */
internal fun sourceIconColors(source: InstalledSource): List<Color> {
    val palettes = Palette.SourceIconPalettes
    val known = listOf("喜马" to 0, "酷我" to 1, "网易" to 2, "懒人" to 3,
        "播客" to 4, "苹果" to 5, "荔枝" to 6)
    val idx = known.firstOrNull { source.name.contains(it.first) }?.second
        ?: (source.key.hashCode() and Int.MAX_VALUE) % palettes.size
    return palettes[idx]
}

/** 分类胶囊（照参考图）：白底细边、选中浅砖红底+砖红字+砖红边 */
@Composable
private fun HomeCategoryPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (active) Palette.AccentSoft else Palette.Surface)
            .border(
                1.dp,
                if (active) Palette.Accent.copy(alpha = 0.55f) else Palette.HomeOutline,
                RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp, lineHeight = 16.sp,
            color = if (active) Palette.AccentText else Palette.Text,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 分区标题（照参考图）：砖红竖条+粗黑标题，右侧可选查看全部 */
@Composable
private fun HomeSectionHead(title: String, onMore: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(4.dp).height(14.dp).clip(RoundedCornerShape(999.dp))
                .background(Palette.PrimaryText),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onMore != null) {
            Row(
                Modifier.clickable(onClick = onMore),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("查看全部", color = Palette.Muted, fontSize = 11.sp)
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = Palette.Muted,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/**
 * 首页书卡（照参考图+紧凑化）：近方封面大圆角+左上 VIP/免费徽章
 * （源声明 paidState 才显），下方书名两行截断、演播/作者一行灰字；
 * 播放量永不显示。2026-12-25 用户「我们的图和它的不一样」后按参考图量比例：
 * 封面宽高比约 0.74 取 0.75、圆角约 8dp、列间距约 10dp、封面-书名约 10dp、
 * 书名约 13sp/行高 17sp 两行、作者约 11sp/行高 14sp（此前紧凑化 0.95 已按图改回）。
 */
@Composable
private fun HomeBookCard(book: Book, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f)) {
            Cover(
                book, 0.dp, 0.dp, titleSize = 15,
                modifier = Modifier.fillMaxSize(), cornerRadius = 8.dp,
            )
            val badge = homePaidBadge(book.paidState)
            if (badge != null) {
                Box(
                    Modifier.align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(badge.second)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        badge.first, color = Color.White,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            remember(book.title) { cleanBookTitle(book.title) },
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
        )
        val sub = remember(book.author, book.narrator) { bookSubLine(book.author, book.narrator) }
        if (sub.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                sub, color = Palette.Muted, fontSize = 11.sp, lineHeight = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 付费徽章：只认源声明的 paidState，未声明不显示、不编造 */
internal fun homePaidBadge(paidState: String): Pair<String, Color>? = when (paidState) {
    "vip" -> "VIP" to Palette.HomeBadgeVip
    "paid" -> "付费" to Palette.HomeBadgeVip
    "free" -> "免费" to Palette.HomeBadgeFree
    "vipFree" -> "会员免费" to Palette.HomeBadgeFree
    else -> null
}

/** 站源胶囊短名（照参考图「喜马」）：已知源取短名，其余去后缀截 4 字，无源显「站源」 */
internal fun homeSourceShortName(name: String?): String {
    val n = name?.trim().orEmpty()
    if (n.isEmpty()) return "站源"
    val known = listOf("喜马拉雅" to "喜马", "懒人" to "懒人", "酷我" to "酷我",
        "网易" to "网易", "荔枝" to "荔枝", "番茄" to "番茄", "七猫" to "七猫")
    known.firstOrNull { n.contains(it.first) }?.let { return it.second }
    return n.removeSuffix("听书").removeSuffix("有声书").removeSuffix("小说")
        .ifEmpty { n }.take(4)
}

/** 首页默认分类（热门推荐）：优先推荐/热门类真分类，否则第一个；无分类返回 null */
internal fun homeDefaultCategoryOf(
    categories: List<DiscoverCategory>,
): DiscoverCategory? {
    val hotNames = listOf("热门推荐", "推荐", "热门", "排行榜", "热播榜", "男生听", "男频小说", "男频")
    return hotNames.firstNotNullOfOrNull { name -> categories.firstOrNull { it.name == name } }
        ?: categories.firstOrNull()
}

/**
 * 两排胶囊分类拆分：频道类（推荐/小说/相声评书等）进第一排，
 * 其余题材/榜单类进第二排；每个真分类只出现一次，不编造二级分类。
 * 题材类为空时第二排隐藏（调用方判定）。
 */
internal fun homeCategoryRows(
    categories: List<DiscoverCategory>,
): Pair<List<DiscoverCategory>, List<DiscoverCategory>> {
    val channelNames = setOf(
        "推荐", "小说", "相声评书", "历史", "财经", "儿童", "英语", "男生听", "女生听",
        "男频", "女频", "男频小说", "女频小说", "情节", "广播剧", "个人成长", "商业财经", "人文国学", "图书",
        "健康", "情感生活", "曲艺戏曲", "娱乐", "音乐", "外语", "二次元", "广播电台",
        "影视原声", "免费", "完结",
    )
    // 第一排顺序照参考图：热门推荐（默认分类）后紧跟男频/女频，再小说/相声评书等
    val channelOrder = listOf(
        "推荐", "热门推荐", "热门", "男频小说", "女频小说", "男频", "女频",
        "小说", "情节", "相声评书", "历史", "财经", "商业财经", "儿童", "英语",
        "男生听", "女生听", "广播剧", "个人成长", "人文国学", "图书", "健康",
        "情感生活", "曲艺戏曲", "娱乐", "音乐", "外语", "二次元", "广播电台",
        "影视原声", "免费", "完结",
    )
    val channel = categories.filter { it.name in channelNames }
        .sortedBy { channelOrder.indexOf(it.name).takeIf { i -> i >= 0 } ?: channelOrder.size }
    val genre = categories.filter { it.name !in channelNames }
    // 全是频道类或全是题材类时不拆：单排全显，避免一排空着
    return if (channel.isEmpty() || genre.isEmpty()) categories to emptyList()
    else channel to genre
}

/** 题材胶囊短名：去「小说」后缀贴合参考图短胶囊（都市小说->都市），去完太短则原样 */
internal fun homeGenreLabel(name: String): String =
    name.removeSuffix("小说").takeIf { it.length >= 2 } ?: name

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
                .background(Palette.Accent)
                .clickable(onClick = onImport)
                .padding(horizontal = 28.dp, vertical = 11.dp),
        ) {
            Text("去导入插件", color = Palette.OnPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
