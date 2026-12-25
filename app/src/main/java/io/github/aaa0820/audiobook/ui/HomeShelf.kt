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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
                                .background(if (active) Palette.HomeGold else Color.Transparent),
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
 * 首页（2026-12-25 照用户发的 ts-agk 网页版听书截图复刻）：
 * 米白底+金色强调；顶行左白色胶囊站源切换（当前源短名，点开「选择站源」弹窗直接换源，
 * 2026-12-25 用户照 ts-agk 弹窗图要求，插件管理入口在弹窗底部）、
 * 中间大圆角搜索框、右白色设置钮（齿轮，设置唯一入口，点进设置页；
 * 2026-12-25 用户拍板「喜马挪左边，右边改设置」，原左金色耳机等级钮去掉，
 * 等级走「我的」头像行）；
 * 搜索下两排横滑分类胶囊（白底、选中浅金底金字）：第一排「热门推荐」+频道类
 * 真分类，第二排「全部」+题材类真分类，两排不重复、不编造二级分类，
 * 源分类太少时第二排自动隐藏；下方金色竖条分区标题+三列紧凑封面网格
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
 * 点分类真过滤到该分类网格，「热门推荐/全部」回分区；无源/无分类空状态引导导入。
 */
@Composable
fun HomeScreen(vm: AppViewModel, padding: PaddingValues) {
    var showSourceSheet by remember { mutableStateOf(false) }
    val source = vm.currentSource
    val categories = vm.homeCategories
    val list = vm.homeBooks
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
                        color = Palette.HomeGoldText, fontSize = 12.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.SwapHoriz, contentDescription = "切换站源",
                        tint = Palette.HomeGoldText, modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                SearchCapsule(Modifier.weight(1f)) { vm.screen = Screen.Search }
                Spacer(Modifier.width(8.dp))
                // 右设置钮：白胶囊与顶行同高，齿轮金棕，设置唯一入口
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable { vm.screen = Screen.PlaybackSettings },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Settings, contentDescription = "设置",
                        tint = Palette.HomeGoldText, modifier = Modifier.size(16.dp),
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
                    CircularProgressIndicator(color = Palette.HomeGold)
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
                // 两排分类胶囊：第一排热门推荐+频道类、第二排全部+题材类（真分类拆分不重复）
                val (channelCats, genreCats) = homeCategoryRows(categories)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (vm.homeHasSections) {
                        HomeCategoryPill("热门推荐", active = !vm.homeCategorySelected) {
                            vm.selectHomeAll()
                        }
                    }
                    channelCats.forEach { cat ->
                        HomeCategoryPill(
                            cat.name,
                            active = vm.homeShowCategoryGrid &&
                                cat.id == vm.homeCategory?.id,
                        ) { vm.selectHomeCategory(cat) }
                    }
                }
                if (genreCats.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (vm.homeHasSections) {
                            HomeCategoryPill("全部", active = !vm.homeCategorySelected) {
                                vm.selectHomeAll()
                            }
                        }
                        genreCats.forEach { cat ->
                            HomeCategoryPill(
                                homeGenreLabel(cat.name),
                                active = vm.homeShowCategoryGrid &&
                                    cat.id == vm.homeCategory?.id,
                            ) { vm.selectHomeCategory(cat) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                if (vm.homeShowCategoryGrid) {
                    // 分类网格分区标题：金色竖条+分类名+查看全部（照参考图）
                    HomeSectionHead(vm.homeCategory?.name ?: "热门推荐") {
                        vm.openCategoryList()
                    }
                    Spacer(Modifier.height(24.dp))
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
                            .background(Palette.HomeGold)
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
            items(
                vm.homeSections,
                key = { it.section.id }, contentType = { "homeSection" },
            ) { state ->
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
                        CircularProgressIndicator(color = Palette.HomeGold)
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
                                .background(Palette.HomeGold)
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
            // 3 列紧凑封面网格（chunked 行排，避免嵌套懒加载网格）
            items(list.chunked(3), key = { row -> row.first().id }, contentType = { "bookRow" }) { rowBooks ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowBooks.forEach { book ->
                        HomeBookCard(
                            book,
                            Modifier.weight(1f),
                        ) { vm.openDetail(book) }
                    }
                    repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(16.dp))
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
                                    color = Palette.HomeGold,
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
 * 选择站源浮层（2026-12-25 用户照 ts-agk 弹窗图：「我想这里直接换源」，
 * 后又强调「和我上面发的一样」）：不是底部抽屉，是顶栏下方贴右浮出的
 * 大圆角面板（量参考图 921px≈360dp：面板宽约屏宽 82%、右边距约 11dp、
 * 顶部小灰字「选择站源」约 13sp、行高约 64dp、图标约 36dp、
 * 源名约 15sp、说明约 12sp、单选圈约 20dp），背景首页变暗、点空白关闭。
 * 已装插件真数据，启用的在前；只有当前源一行有浅金底+描边框+
 * 「当前」徽章+金色实心对勾，其余行无卡片底、右侧空心单选圈；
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
    val ordered = vm.sources.sortedByDescending { it.enabled }
    val currentKey = vm.currentSource?.key
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 全屏变暗背景：点空白关闭，面板贴右浮在顶栏下方（照参考图）
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .windowInsetsPadding(WindowInsets.statusBars)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        ) {
            Column(
                Modifier.align(Alignment.TopEnd)
                    .padding(top = 58.dp, end = 11.dp, bottom = 16.dp)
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
                            1.dp, Palette.HomeGold.copy(alpha = 0.55f),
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
                        tint = Palette.HomeGoldText, modifier = Modifier.size(20.dp),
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
                .background(if (isCurrent) Palette.HomeGoldSoft else Color.Transparent)
                .then(
                    if (isCurrent) {
                        Modifier.border(
                            1.dp, Palette.HomeGold.copy(alpha = 0.55f),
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
                                .background(Palette.HomeGold)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                "当前", color = Color.White,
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
                        .background(Palette.HomeGold),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Check, contentDescription = "当前源",
                        tint = Color.White, modifier = Modifier.size(13.dp),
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

/** 分类胶囊（照参考图）：白底细边、选中浅金底+金字+金边 */
@Composable
private fun HomeCategoryPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (active) Palette.HomeGoldSoft else Palette.Surface)
            .border(
                1.dp,
                if (active) Palette.HomeGold.copy(alpha = 0.55f) else Palette.HomeOutline,
                RoundedCornerShape(999.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp, lineHeight = 16.sp,
            color = if (active) Palette.HomeGoldText else Palette.Text,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 分区标题（照参考图）：金色竖条+粗黑标题，右侧可选查看全部 */
@Composable
private fun HomeSectionHead(title: String, onMore: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(4.dp).height(14.dp).clip(RoundedCornerShape(999.dp))
                .background(Palette.HomeGold),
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
            cleanBookTitle(book.title),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
        )
        val sub = book.narrator.trim().ifEmpty { book.author.trim() }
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
        "男频", "女频", "情节", "广播剧", "个人成长", "商业财经", "人文国学", "图书",
        "健康", "情感生活", "曲艺戏曲", "娱乐", "音乐", "外语", "二次元", "广播电台",
        "影视原声", "免费", "完结",
    )
    val channel = categories.filter { it.name in channelNames }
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
                .background(Palette.HomeGold)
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
        modifier = Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg),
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
            Spacer(Modifier.height(10.dp))
        }
        when {
            vm.homeLoading && list.isEmpty() -> item {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = Palette.HomeGold)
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
                            .background(Palette.HomeGold)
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
                    HomeBookCard(book, Modifier.weight(1f)) { vm.openDetail(book) }
                }
                repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(12.dp))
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
                                color = Palette.HomeGold,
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

/** x-rumi 首页分区（照参考图）：金色竖条标题+查看全部；carousel/grid 统一三列紧凑封面网格，rank 排行列表（金色名次）；失败分区内重试，无榜单的源不声明 rank 分区自然不显示 */
@Composable
private fun HomeSectionBlock(vm: AppViewModel, state: AppViewModel.SectionState) {
    val section = state.section
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        HomeSectionHead(
            section.title,
            onMore = if (section.moreCategoryId != null || section.moreFollowsTab) {
                { vm.openSectionMore(state) }
            } else {
                null
            },
        )
        Spacer(Modifier.height(24.dp))
        when {
            state.loading && state.books.isEmpty() -> Row(
                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Palette.HomeGold, modifier = Modifier.size(22.dp))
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
                    color = Palette.HomeGoldText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { vm.retrySection(state) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            state.books.isEmpty() -> Text(
                "这个分区暂时没有书",
                color = Palette.Muted, fontSize = 13.sp,
            )
            section.style == "rank" -> state.books.withIndex().forEach { (index, book) ->
                // 排行榜排行列表：名次 + 小封面 + 书名 + 集数/演播，播放量永不显示
                Row(
                    Modifier.fillMaxWidth().clickable { vm.openDetail(book) }
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        color = if (index < 3) Palette.HomeGoldText else Palette.Muted,
                        modifier = Modifier.width(30.dp),
                    )
                    Cover(book, 52.dp, 66.dp, titleSize = 13)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            cleanBookTitle(book.title),
                            fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(3.dp))
                        val sub = listOf(
                            bookSubLine(book.author, book.narrator),
                            if (book.chapterCount > 0) "${book.chapterCount}集" else "",
                        ).filter { it.isNotEmpty() }.joinToString(" · ")
                        if (sub.isNotEmpty()) {
                            Text(
                                sub, color = Palette.Muted, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            else -> state.books.take(9).chunked(3).forEach { rowBooks ->
                // 三列紧凑封面网格（照参考图，含原 carousel 热门推荐分区）
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rowBooks.forEach { book ->
                        HomeBookCard(book, Modifier.weight(1f)) { vm.openDetail(book) }
                    }
                    repeat(3 - rowBooks.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
