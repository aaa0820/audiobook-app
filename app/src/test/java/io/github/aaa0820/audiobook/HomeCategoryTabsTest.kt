package io.github.aaa0820.audiobook

import org.junit.Test
import java.io.File

/**
 * 首页分类标签（2026-12-24 用户圈图）：标签统一在搜索框下方一行横滑，
 * 分区标题行不再重复标签；分区源默认「全部」看分区，点分类真过滤。
 */
class HomeCategoryTabsTest {

    @Test
    fun categoryTabsUnderSearchAndSectionsDoNotRepeat() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val home = File(root, "ui/HomeShelf.kt").readText()
        // 搜索胶囊之后紧跟分类标签行（含分区源「全部」）
        val searchIdx = home.indexOf("SearchCapsule")
        val tabIdx = home.indexOf("HomeCategoryTab(\"全部\"")
        assert(searchIdx in 0 until tabIdx) { "分类标签应在搜索框下方" }
        assert(home.contains("categories.forEach { cat ->")) { "分类标签应横滑真列" }
        assert(home.contains("vm.selectHomeCategory(cat)")) { "点标签应真过滤" }
        // 分区标题行不再渲染 tabs 标签
        val sectionBlock = home.substringAfter("private fun HomeSectionBlock")
        assert(!sectionBlock.contains("section.tabs.forEachIndexed")) {
            "分区标题行不应重复分类标签"
        }
        // 分类网格标题不与标签重复
        assert(!home.contains("vm.homeCategory?.name ?: \"热门推荐\"")) {
            "分类网格不应再重复分类名标题"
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
