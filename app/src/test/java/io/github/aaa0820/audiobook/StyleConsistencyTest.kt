package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.DiscoverCategory
import io.github.aaa0820.audiobook.ui.homeCategoryRows
import io.github.aaa0820.audiobook.ui.homeGenreLabel
import io.github.aaa0820.audiobook.ui.homePaidBadge
import io.github.aaa0820.audiobook.ui.homeSourceShortName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 全 App 风格统一 + 详情首帧优化防回归（2026-12-24 自检批次） */
class StyleConsistencyTest {
    private val ui = File("src/main/java/io/github/aaa0820/audiobook/ui")
    private fun uiText() = ui.listFiles { f -> f.extension == "kt" }
        .orEmpty().joinToString("\n") { it.readText() }

    @Test
    fun noFractionalFontSizesOrOddRadii() {
        val text = uiText()
        assertFalse("半档字号应归一到整数档", Regex("""fontSize = \d+\.5\.sp""").containsMatchIn(text))
        assertFalse(text.contains("RoundedCornerShape(14.dp)"))
        assertFalse(text.contains("RoundedCornerShape(6.dp)"))
    }

    @Test
    fun semanticColorsAndBottomPaddingUseTokens() {
        val outsideTheme = ui.listFiles { f -> f.extension == "kt" && f.name != "Theme.kt" }
            .orEmpty().joinToString("\n") { it.readText() }
        // 2026-12-25 用户「风格色统一」+12-28 砖红强调：UI 层不写死颜色，
        // 例外色（站源图标/免费VIP徽章/详情源名蓝标签）也收在 Palette 里
        assertFalse("UI 层无写死颜色", outsideTheme.contains("Color(0xFF"))
        val theme = File(ui, "Theme.kt").readText()
        assertTrue("主色统一砖红", theme.contains("Primary = Color(0xFFB5503C)"))
        assertTrue("底色统一浅灰", theme.contains("Bg = Color(0xFFF7F7F7)"))
        assertFalse("旧红橙主色已删", theme.contains("Primary = Color(0xFFF04E30)"))
        // 去金色（2026-12-28 用户「把里面的金色元素都去掉」）：金色 hex 只许旧占位映射一处
        assertEquals("金色 hex 仅旧占位映射", 1, theme.split("0xFFC79A4B").size - 1)
        listOf("0xFF9A7422", "0xFFDCBE82", "0xFFE6CF9E", "0xFFF6ECD7", "0xFFF8F4EC")
            .forEach { assertFalse("金色/米色已删 $it", theme.contains(it)) }
        assertFalse("旧语义杂色已删", listOf("AccentOrange", "HomeTabRed", "PlayerAccent",
            "QuickGreen", "QuickPurple", "Palette.Warning").any { uiText().contains(it) })
        assertFalse(outsideTheme.contains("bottom = 232.dp"))
        assertTrue(uiText().contains("UiTokens.BottomContentPadding"))
    }

    @Test
    fun detailFirstFrameOptimizationsStay() {
        val vm = File(ui, "AppViewModel.kt").readText()
        assertTrue("已拉过的书应同步复用详情缓存", vm.contains("cachedChapters != null"))
        assertTrue(vm.contains("详情缓存全源复用"))
        val detail = File(ui, "SearchDetail.kt").readText()
        assertTrue("目录首批 60 行", detail.contains("mutableStateOf(60)"))
        val cover = File(ui, "CoverColor.kt").readText()
        assertTrue("取色延后首帧", cover.contains("delay(120)"))
        assertTrue("取色小图", cover.contains(".size(128)"))
        assertFalse("无引用取色函数已删", cover.contains("fun rememberCoverColor("))
        // 2026-12-25 详情页照 ts-agk 图：左竖封面96×124/右书名作者标签胶囊/
        // 播放量+集数/灰竖条简介可展开；播放量只详情页显示（用户更正），
        // 首页与搜索维持不显示；标签/集数/简介只用真数据
        assertTrue("详情竖封面量图尺寸", detail.contains("Cover(book, 104.dp, 148.dp"))
        // 用户问「这一样吗」后对齐：标签收紧两排排满/深色标签照图采样色；
        // 后又说「简介字体小一点」：正文14sp行高23，标题/收起不变
        assertTrue("详情标签收紧两排", detail.contains(".padding(horizontal = 7.dp, vertical = 3.dp)") &&
            detail.contains("Arrangement.spacedBy(6.dp)"))
        assertTrue("详情简介字体小一档", detail.contains("fontSize = 14.sp,\n                            lineHeight = 23.sp"))
        assertTrue("详情深色标签色照图", detail.contains("Palette.DetailSourceChipBg") &&
            detail.contains("Palette.DetailChipBg") && detail.contains("Palette.BadgeVipBg"))
        assertTrue("详情标签胶囊真数据", detail.contains("DetailTagChip") &&
            detail.contains("book.sourceName") && detail.contains("genreTags"))
        assertTrue("详情播放量只此一处", detail.contains("detailPlaysText(book.playsCount, book.plays)"))
        val home = File(ui, "HomeShelf.kt").readText()
        assertFalse("首页不显示播放量", home.contains("detailPlaysText"))
        assertTrue("详情简介灰竖条可展开", detail.contains("\"简介\"") &&
            detail.contains("Palette.Accent") && detail.contains("\"收起\""))
        // 换源入口沿革：12-25 删、12-28 用户重新要加并定在源名标签上，
        // 右上胶囊去掉不重复（DetailManualSwitchRemovedTest 另行断言弹层/保进度）
        assertTrue("换源在源名标签", detail.contains("SourceSwitchChip(book.sourceName)"))
        assertFalse("右上无换源胶囊", detail.contains("右上浅色胶囊"))
        // 2026-12-25 详情目录区照 ts-agk 图：简介收起3行、灰竖条「章节列表 (N集)」+
        // 正序/倒序胶囊、集行序号+免费/VIP徽章+时长+播放三角、无白卡同底；
        // 用户更正「片头片尾不要」：详情不加秒数框/保存（播放器跳片头设置保留）；
        // 下载入口长按集行，目录定位当前/上次听到集
        assertTrue("简介收起3行", detail.contains("else 3,"))
        assertTrue("章节列表标题照图", detail.contains("\"章节列表 (${'$'}{episodeCount}集)\"") &&
            detail.contains("if (descOrder) \"倒序\" else \"正序\""))
        assertTrue("集行徽章只认源声明", detail.contains("chapter.paidState == \"free\"") &&
            detail.contains("Palette.BadgeFreeBg"))
        assertTrue("集行长按下载", detail.contains("combinedClickable") &&
            detail.contains("onLongClick") && detail.contains("\"下载本集\""))
        assertTrue("目录定位当前集", detail.contains("listState.scrollToItem"))
        assertFalse("详情无片头片尾框", detail.contains("片头 [") ||
            detail.contains("\"保存\"") && detail.contains("skipIntro"))
    }

    @Test
    fun subPageHeadDoesNotClipTrailingText() {
        val components = File(ui, "Components.kt").readText()
        assertTrue("页头最小高度防大字体裁切", components.contains("heightIn(min = 56.dp)"))
        assertTrue("右侧动作自适应宽度", components.contains("widthIn(min = 48.dp)"))
        assertFalse("右侧动作不能再是 40dp 固定框", components.contains("Box(Modifier.size(40.dp), contentAlignment"))
        val level = File(ui, "LevelScreen.kt").readText()
        assertTrue("等级页顶部留白 18dp", level.contains("PaddingValues(top = 18.dp"))
        assertTrue("规则单行不竖排", level.contains("\"规则\", fontSize = 15.sp, lineHeight = 22.sp"))
    }

    @Test
    fun noMockDataInMain() {
        assertFalse(File("src/main/java/io/github/aaa0820/audiobook/data/MockData.kt").exists())
    }

    @Test
    fun homeIsTsAgkStyleWithoutCommercialBlocks() {
        // 2026-12-25 照 ts-agk 参考图：浅灰底灰强调/左站源胶囊/搜索框/右设置钮/
        // 两排分类胶囊/灰竖条分区标题/三列紧凑封面网格+VIP免费徽章；商业元素不加
        val home = File(ui, "HomeShelf.kt").readText()
        assertTrue("浅灰底", home.contains("background(Palette.HomeBg)"))
        // 用户拍板「喜马挪左边，右边改设置」：左站源胶囊/中搜索/右设置钮，耳机等级钮去掉
        assertFalse("首页无耳机等级钮", home.contains("Icons.Rounded.Headphones") ||
            home.contains("vm.screen = Screen.Level"))
        assertTrue("左站源胶囊开选择站源弹窗", home.contains("Icons.Rounded.KeyboardArrowDown") &&
            home.contains("SourceSwitchCapsule(\"喜马拉雅\")") &&
            home.contains("{ showSourceSheet = true }"))
        // 用户照 ts-agk 弹窗图「我想这里直接换源」，后强调「和我上面发的一样」：
        // 不是底部抽屉，是源胶囊下方贴左浮层（用户「靠左」左边缘15dp对齐胶囊/宽约屏宽82%/背景变暗/小灰字标题/
        // 行无卡片底、只有当前行有框）；真数据/启用的在前/当前高亮/
        // 点行直接设当前源关浮层/底部插件管理独立一个框入口不丢功能
        assertFalse("选择站源不是底部抽屉", home.contains("ModalBottomSheet("))
        assertTrue("选择站源顶栏下浮层", home.contains("\"选择站源\"") &&
            home.contains("Dialog(") &&
            home.contains(".fillMaxWidth(0.82f)") &&
            home.contains("Alignment.TopStart") &&
            home.contains("padding(top = 76.dp, start = 15.dp") &&
            home.contains("Color.Black.copy(alpha = 0.45f)") &&
            home.contains("vm.sources.filter { !it.isRadio }.sortedByDescending { it.enabled }"))
        assertTrue("浮层量图尺寸", home.contains("Modifier.size(36.dp)") &&
            home.contains(".height(60.dp)") &&
            home.contains("fontSize = 15.sp, lineHeight = 19.sp") &&
            home.contains("Modifier.size(20.dp)"))
        assertTrue("弹窗点行直接换源", home.contains("vm.setCurrentSource(src.key)") &&
            home.contains("if (!src.enabled) vm.setSourceEnabled(src.key, true)"))
        assertTrue("弹窗当前源徽章与对勾", home.contains("\"当前\"") &&
            home.contains("Icons.Rounded.Check"))
        // 用户指令「插件管理独立一个框」+裁切图大框：独立白底圆角卡、两行排布
        // （粗体大字+灰字说明、右侧›居中）、框高64dp与源行接近、整框可点
        assertTrue("弹窗底部插件管理独立大框", home.contains("\"插件管理\"") &&
            home.contains("插件管理独立一个大框") &&
            home.contains(".background(Palette.Surface)") &&
            home.contains(".height(64.dp)") &&
            home.contains("fontSize = 16.sp, lineHeight = 20.sp") &&
            home.contains("fontWeight = FontWeight.SemiBold") &&
            home.contains("导入、排序、插件设置与 API Key") &&
            home.contains("vm.screen = Screen.Sources"))
        assertTrue("弹窗行说明只拼真字段", home.contains("fun sourceSwitchSubtitle") &&
            home.contains("source.capabilities.take(3)"))
        // 2026-12-29 用户「换源那里弄个胶囊，设置放到我的」+照漫读参考图「这样的」：
        // 左上角悬浮毛玻璃胶囊（高54dp/白底alpha0.72/44dp砖红大圆白四宫格/
        // 源名16sp/下拉箭头15dp），首页顶行只留它，设置移我的页唯一入口
        assertTrue("首页换源胶囊照漫读参考图", home.contains("private fun SourceSwitchCapsule") &&
            home.contains(".height(54.dp)") &&
            home.contains("Palette.Surface.copy(alpha = 0.72f)") &&
            home.contains("Modifier.size(44.dp)") &&
            home.contains(".background(Palette.Accent)") &&
            home.contains("fontSize = 16.sp") &&
            home.contains("Icons.Rounded.KeyboardArrowDown") &&
            home.contains("contentDescription = \"切换站源\"") &&
            home.contains("Modifier.size(15.dp)"))
        assertFalse("首页无设置齿轮", home.contains("Icons.Rounded.Settings") ||
            home.contains("vm.screen = Screen.PlaybackSettings"))
        assertTrue("顶行无搜索框", !home.contains("SearchCapsule("))
        val dockRoot = File(ui, "AppRoot.kt").readText()
        assertTrue("漫读式底栏胶囊+圆形搜索钮",
            dockRoot.contains(".height(64.dp)") &&
            dockRoot.contains("RoundedCornerShape(999.dp)") &&
            dockRoot.contains("Modifier.size(64.dp)") &&
            dockRoot.contains("Icons.Rounded.Search, contentDescription = \"搜索\"") &&
            dockRoot.contains("vm.screen = Screen.Search") &&
            dockRoot.contains("Modifier.size(56.dp)") &&
            dockRoot.contains("Palette.AccentSoft.copy(alpha = 0.9f)"))
        // 胶囊内序照参考图：左侧大圆图标在前、源名居中、下拉箭头在后，
        // 不再写「⇄ 换源」字样
        val capsuleStart = home.indexOf("private fun SourceSwitchCapsule")
        val capsule = home.substring(capsuleStart, home.indexOf("fun HomeScreen", capsuleStart))
        assertTrue("源胶囊圆图标源名下拉序",
            capsule.indexOf("Modifier.size(44.dp)") < capsule.indexOf("label, color = Palette.Text") &&
            capsule.indexOf("label, color = Palette.Text") <
            capsule.indexOf("contentDescription = \"切换站源\"") &&
            !capsule.contains("SwapHoriz") &&
            !capsule.contains("\"换源\""))
        val plugin = File(ui, "PluginScreen.kt").readText()
        assertFalse("插件页无设置齿轮（设置只在我的页）", plugin.contains("Screen.PlaybackSettings"))
        // 2026-12-25 用户「插件按照这个」：插件行照选择站源浮层行样式，
        // 彩色短名图标+粗名+一行灰说明+开关，当前源灰边框+当前徽章+对勾，
        // 展开/拖动/批量/导入功能保留
        assertTrue("插件行照选择站源样式", plugin.contains("sourceIconColors(source)") &&
            plugin.contains("homeSourceShortName(source.name)") &&
            plugin.contains(".height(60.dp)") && plugin.contains("Palette.AccentSoft"))
        assertTrue("插件当前源徽章对勾", plugin.contains("\"当前\"") &&
            plugin.contains("Icons.Rounded.Check"))
        assertTrue("插件功能保留", plugin.contains("SourceLoginAndSettings(vm, source)") &&
            plugin.contains("detectDragGesturesAfterLongPress") &&
            plugin.contains("\"批量管理\"") && plugin.contains("订阅链接导入"))
        // 2026-12-25 用户「加个我的」：底栏三入口，我的页真数据+设置入口
        val root = File(ui, "AppRoot.kt").readText()
        assertTrue("底栏我的入口", root.contains("NavItem(\"我的\", Icons.Rounded.Person"))
        assertTrue("我的页路由", root.contains("Screen.Profile -> MineScreen"))
        val mine = File(ui, "MineScreen.kt").readText()
        // 用户红圈删底部入口列表；2026-12-29「把设置展开一级二级」：
        // 设置六组一级卡片默认展开在我的页，二级控件卡内直接操作，不跳设置页
        assertTrue("我的页设置一级二级展开", mine.contains("SettingsGroupCard(") &&
            mine.contains("PlaybackSettingsGroup(vm)") &&
            mine.contains("DownloadSettingsGroup(vm)") &&
            mine.contains("PluginSettingsGroup(vm)") &&
            mine.contains("AppearanceSettingsGroup(vm)") &&
            mine.contains("DataSettingsGroup(vm)") &&
            mine.contains("AboutSettingsGroup(vm)") &&
            mine.contains("mutableStateOf(true)"))
        assertFalse("我的页不跳独立设置页", mine.contains("vm.screen = Screen.PlaybackSettings"))
        assertFalse("我的页无底部入口列表", mine.contains("MineEntry") ||
            mine.contains("\"插件管理\"") || mine.contains("\"播放历史\"") ||
            mine.contains("\"等级与成就\""))
        // 2026-12-29 用户「把下面这些去了吧」：统计卡全删
        assertFalse("我的页无统计卡", mine.contains("vm.mineStats") ||
            mine.contains("MineCard") || mine.contains("GoalRing") ||
            mine.contains("WeekBars") || mine.contains("SourceDonut"))
        // 2026-12-29 用户「把听友去了/我是说我的里面」：顶部头像/昵称/等级卡删，
        // 我的页只留喜马账号+展开的设置，不另塞编辑资料入口
        assertTrue("我的页喜马卡+展开设置", mine.contains("XimalayaAccountCard(vm)") &&
            mine.contains("SettingsGroupCard("))
        assertFalse("我的页无听友头像等级卡", mine.contains("MineAvatar") ||
            mine.contains("vm.account.nickname") || mine.contains("Levels.of") ||
            mine.contains("成长值") || mine.contains("Screen.ProfileEdit") ||
            mine.contains("Icons.Rounded.PhotoCamera"))
        assertFalse("我的页无分散换头像改名弹窗", mine.contains("showAvatarMenu") ||
            mine.contains("showRename") || mine.contains("PickVisualMedia"))
        assertTrue("编辑资料页路由", root.contains("Screen.ProfileEdit -> ProfileEditScreen"))
        val edit = File(ui, "ProfileEditScreen.kt").readText()
        assertTrue("编辑页换头像走系统相册", edit.contains("ActivityResultContracts.PickVisualMedia()") &&
            edit.contains("vm.setAvatar(it)") && edit.contains("恢复默认头像") &&
            edit.contains("vm.clearAvatar()"))
        assertTrue("编辑页改昵称保存", edit.contains("vm.rename(nameText)") &&
            edit.contains("NICKNAME_MAX") && edit.contains("nameText.isNotBlank()") &&
            edit.contains("vm.screen = Screen.Profile"))
        assertTrue("等级入口在编辑页", edit.contains("\"等级与成就\"") &&
            edit.contains("vm.screen = Screen.Level"))
        val level = File(ui, "LevelScreen.kt").readText()
        assertTrue("等级页头像同步新图", level.contains("30.dp, vm.avatarFile)"))
        // 统计卡已删（同上），每日目标入口随卡删除不另找地方塞
        assertFalse("我的页无每日目标卡", mine.contains("DAILY_GOAL_OPTIONS") ||
            mine.contains("dailyGoalMinutes = m"))
        assertTrue("两排胶囊真分类拆分", home.contains("homeCategoryRows(categories)"))
        assertTrue("砖红竖条分区标题", home.contains("HomeSectionHead("))
        assertTrue("封面网格照参考图比例", home.contains("aspectRatio(0.75f)"))
        assertFalse("首页单网格无排行榜分区", home.contains("HomeSectionBlock"))
        assertFalse("旧横幅轮播已删", home.contains("HomeBanner"))
        assertFalse("旧分类按钮白卡已删", home.contains("HomeCategoryButtons"))
        assertFalse("旧红下划线页签已删", home.contains("HomeCategoryTab"))
        val theme = File(ui, "Theme.kt").readText()
        assertTrue("首页浅灰", theme.contains("HomeBg = Color(0xFFF7F7F7)"))
        assertTrue("首页砖红强调", theme.contains("Accent = Color(0xFFB5503C)"))
        assertFalse("首页不加领现金/会员/刷歌/公告", home.contains("领现金入口") ||
            home.contains("会员条") || home.contains("刷歌入口") || home.contains("公告条入口"))
        // 徽章只认源声明，未声明不显示
        assertEquals("VIP", homePaidBadge("vip")?.first)
        assertEquals("免费", homePaidBadge("free")?.first)
        assertEquals(null, homePaidBadge(""))
        assertEquals("喜马", homeSourceShortName("喜马拉雅"))
        assertEquals("站源", homeSourceShortName(null))
    }

    @Test
    fun homeCategoryRowsSplitRealCategoriesOnly() {
        // 喜马源真实分类：频道类第一排、题材类第二排，每类只出现一次
        val cats = listOf(
            "推荐", "小说", "相声评书", "历史", "财经", "儿童", "英语", "男生听", "女生听",
            "热播榜", "新品榜", "免费", "完结", "都市小说", "玄幻仙侠", "悬疑灵异",
            "言情", "武侠", "历史小说", "科幻", "文学名著",
        ).mapIndexed { i, n -> DiscoverCategory("c$i", n) }
        val (channel, genre) = homeCategoryRows(cats)
        assertEquals(
            listOf("推荐", "小说", "相声评书", "历史", "财经", "儿童", "英语", "男生听", "女生听", "免费", "完结"),
            channel.map { it.name },
        )
        assertEquals(
            listOf("热播榜", "新品榜", "都市小说", "玄幻仙侠", "悬疑灵异", "言情", "武侠", "历史小说", "科幻", "文学名著"),
            genre.map { it.name },
        )
        assertEquals(cats.size, channel.size + genre.size)
        assertEquals("都市", homeGenreLabel("都市小说"))
        assertEquals("言情", homeGenreLabel("言情"))
        // 分类很少/全频道类：不拆第二排，单排全显不编造
        val few = homeCategoryRows(listOf(DiscoverCategory("a", "都市小说")))
        assertEquals(listOf("都市小说"), few.first.map { it.name })
        assertTrue(few.second.isEmpty())
    }

    @Test
    fun historyRowIsLargeAndFilled() {
        val history = File(ui, "HistoryScreen.kt").readText()
        assertTrue("历史封面加大", history.contains("Cover(book, 76.dp, 100.dp"))
        assertTrue("历史书名 18sp", history.contains("cleanBookTitle(book.title), fontSize = 18.sp"))
        assertTrue("历史章节 14sp", history.contains("fontSize = 14.sp, lineHeight = 20.sp"))
        assertTrue("历史时间 13sp", history.contains("fmtRelativeTime(item.updatedAt), color = Palette.Muted, fontSize = 13.sp"))
        assertTrue("章节剥书名前缀", history.contains("stripChapterBookPrefix(book.title, item.chapterTitle)"))
    }

    @Test
    fun detailBottomBarButtonsDoNotWrapVertically() {
        // 三按钮时默认 contentPadding 横向 24dp×2 把文字挤成竖排（真机大奉详情）
        val detail = File(ui, "SearchDetail.kt").readText()
        assertTrue(
            "三按钮 contentPadding 收窄到 6dp",
            detail.split("contentPadding = PaddingValues(horizontal = 6.dp").size - 1 >= 3,
        )
        assertTrue(
            "三按钮文字单行不换行",
            detail.split("softWrap = false").size - 1 >= 3,
        )
        assertTrue(
            "纯白主题详情底栏走浅灰不加深",
            detail.contains("if (Palette.isPureWhite) Palette.Accent"),
        )
    }
}
