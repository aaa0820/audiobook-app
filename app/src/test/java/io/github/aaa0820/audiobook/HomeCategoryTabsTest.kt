package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.source.DiscoverCategory
import io.github.aaa0820.audiobook.ui.homeDefaultCategoryOf
import org.junit.Test
import java.io.File

/**
 * 首页单网格（2026-12-25 用户长截图定版）：顶部源胶囊+搜索+设置，
 * 分类胶囊横滑（热门推荐=源默认分类），下方单个三列长网格连续滚动分页，
 * 不再小编精选/排行榜等重复分区，分类切换真过滤分页。
 */
class HomeCategoryTabsTest {

    @Test
    fun defaultCategoryIsHotLikeRealCategory() {
        val cats = listOf(
            DiscoverCategory("novel", "小说"),
            DiscoverCategory("recommend", "推荐"),
            DiscoverCategory("man", "男频小说"),
        )
        assert(homeDefaultCategoryOf(cats)?.id == "recommend") { "热门推荐应对应推荐分类" }
        assert(homeDefaultCategoryOf(cats.drop(1))?.id == "recommend")
        assert(
            homeDefaultCategoryOf(listOf(DiscoverCategory("a", "都市")))!!.id == "a",
        ) { "无推荐类时取第一个真分类" }
        assert(homeDefaultCategoryOf(emptyList()) == null)
    }

    @Test
    fun homeIsSingleGridWithoutSections() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val home = File(root, "ui/HomeShelf.kt").readText()
        val vm = File(root, "ui/AppViewModel.kt").readText()
        // 顶行（源胶囊）之后紧跟分类胶囊，热门推荐胶囊回默认分类；
        // 搜索已移到底栏圆形钮，首页不再有搜索框（2026-12-29 漫读式底栏）
        val sourceIdx = home.indexOf("Icons.Rounded.KeyboardArrowDown")
        val tabIdx = home.indexOf("HomeCategoryPill(\"热门推荐\"")
        assert(!home.contains("SearchCapsule")) { "首页不应再有顶部搜索框" }
        assert(sourceIdx in 0 until tabIdx) { "分类胶囊应在顶行下方" }
        assert(home.contains("vm.selectHomeAll()")) { "热门推荐应回默认分类" }
        assert(home.contains("vm.selectHomeCategory(cat)")) { "点胶囊应真过滤" }
        assert(home.contains("homeCategoryRows(categories)")) { "胶囊应由真分类拆分" }
        // 默认分类只以热门推荐出现一次，不与推荐胶囊重复
        assert(home.contains("channelCats.filter { it.id != defaultId }"))
        assert(home.contains("genreCats.filter { it.id != defaultId }"))
        // 单网格标题 + 分页加载，不再分区渲染/查看全部
        assert(home.contains("if (vm.homeOnDefaultCategory) \"热门推荐\""))
        assert(home.contains("vm.loadMoreHome()")) { "长网格应滚到底分页" }
        assert(!home.contains("HomeSectionBlock")) { "不应再渲染多分区" }
        assert(!home.contains("homeSections")) { "首页不应再读分区数据" }
        assert(!home.contains("openCategoryList")) { "网格本身分页，不再查看全部" }
        // VM 不再取分区书（省调用），默认分类单网格取书
        assert(!vm.contains("loadHomeSections")) { "不应再逐分区取书" }
        assert(vm.contains("homeDefaultCategoryOf(source?.module?.categories"))
        assert(vm.contains("fun selectHomeAll()"))
    }
}
