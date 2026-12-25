package io.github.aaa0820.audiobook

import org.junit.Test
import java.io.File

/**
 * 首页分类胶囊（2026-12-25 照 ts-agk 参考图）：搜索框下两排横滑胶囊，
 * 第一排热门推荐+频道类、第二排全部+题材类；分区源默认看分区，点分类真过滤。
 */
class HomeCategoryTabsTest {

    @Test
    fun categoryTabsUnderSearchAndSectionsDoNotRepeat() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val home = File(root, "ui/HomeShelf.kt").readText()
        // 搜索框之后紧跟两排分类胶囊（热门推荐/全部回分区）
        val searchIdx = home.indexOf("SearchCapsule")
        val tabIdx = home.indexOf("HomeCategoryPill(\"热门推荐\"")
        assert(searchIdx in 0 until tabIdx) { "分类胶囊应在搜索框下方" }
        assert(home.contains("HomeCategoryPill(\"全部\"")) { "第二排应有全部" }
        assert(home.contains("homeCategoryRows(categories)")) { "两排应由真分类拆分" }
        assert(home.contains("vm.selectHomeCategory(cat)")) { "点胶囊应真过滤" }
        // 分区标题行不再渲染 tabs 标签
        val sectionBlock = home.substringAfter("private fun HomeSectionBlock")
        assert(!sectionBlock.contains("section.tabs.forEachIndexed")) {
            "分区标题行不应重复分类标签"
        }
        // 分类网格分区标题照参考图：金竖条+分类名
        assert(home.contains("HomeSectionHead(vm.homeCategory?.name ?: \"热门推荐\"")) {
            "分类网格应有分区标题"
        }
    }

    @Test
    fun categorySelectionFiltersAndAllReturnsToSections() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("var homeCategorySelected")) { "缺分类选中态" }
        assert(vm.contains("fun selectHomeAll()")) { "缺「全部」回分区" }
        assert(vm.contains("get() = !homeHasSections || homeCategorySelected")) {
            "无分区源应恒显分类网格，分区源选分类才过滤"
        }
        val home = File(root, "ui/HomeShelf.kt").readText()
        assert(home.contains("vm.homeSections.isNotEmpty() && !vm.homeCategorySelected")) {
            "选分类后应隐藏分区只显过滤网格"
        }
        assert(home.contains("vm.homeShowCategoryGrid")) { "网格显隐应走统一判定" }
    }
}
