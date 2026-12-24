package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Chapter
import io.github.aaa0820.audiobook.data.detailSwitchAutoSearch
import io.github.aaa0820.audiobook.data.mapDetailSwitchResume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 详情页换源：付费手动搜判定、集数/进度映射、入口与迁移接线 */
class DetailSwitchTest {

    private fun chapters(vararg titles: String) =
        titles.mapIndexed { i, t -> Chapter(index = i, title = t, durationSec = 600) }

    @Test
    fun paidSourceNotAutoSearchedWhenSaverOn() {
        // 省积分开 + 付费：打开弹层不自动搜，手动点「搜这个源」才调用
        assertFalse(detailSwitchAutoSearch(pointsSaverOn = true, paid = true))
        // 免费源打开即搜；省积分关时付费也打开即搜（用户已明确关省积分）
        assertTrue(detailSwitchAutoSearch(pointsSaverOn = true, paid = false))
        assertTrue(detailSwitchAutoSearch(pointsSaverOn = false, paid = true))
        assertTrue(detailSwitchAutoSearch(pointsSaverOn = false, paid = false))
    }

    @Test
    fun resumeMapsSameEpisodeAndKeepsPosition() {
        val list = chapters("第1集 牢狱之灾", "第2集 妖物作祟", "第3集 推理")
        // 新源集号对上（下标不同也认集号），保留秒数
        val shifted = chapters("序章", "第1集 牢狱之灾", "第2集 妖物作祟")
        assertEquals(
            2 to 123,
            mapDetailSwitchResume(shifted, "大奉打更人 第2集 妖物作祟", 1, 123, 3),
        )
        assertEquals(
            1 to 45,
            mapDetailSwitchResume(list, "第2集 妖物作祟", 1, 45, 3),
        )
    }

    @Test
    fun resumeFallsBackToNearestIndexAndClearsPosition() {
        // 集号/标题都对不上且集数差太多：按原集号就近落位，秒数清零不串集
        val short = chapters("甲", "乙", "丙")
        assertEquals(
            2 to 0,
            mapDetailSwitchResume(short, "第99集 zzz", 99, 300, 100),
        )
        assertEquals(0 to 0, mapDetailSwitchResume(emptyList(), "第1集", 0, 10, 1))
    }

    @Test
    fun entrySheetAndMigrationWired() {
        val ui = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        // 演播/作者行右侧换源入口 + 弹层付费手动搜文案
        assertTrue(ui.contains("演播/作者行右侧「换源」"))
        assertTrue(ui.contains("搜这个源"))
        assertTrue(ui.contains("省积分模式：付费源不会自动搜"))
        // 只搜其他启用源、重开复用不重复调用、选候选先拉详情对集
        assertTrue(vm.contains("sources.filter { it.enabled && it.key != book.sourceKey }"))
        assertTrue(vm.contains("已搜过：复用候选"))
        assertTrue(vm.contains("mapDetailSwitchResume("))
        // 书架条目迁移到新源保留进度；不在书架记 detailResume
        assertTrue(vm.contains("db.shelfDao().delete(intent.originalBook.id)"))
        assertTrue(vm.contains("detailResume = DetailResumeIntent("))
        // 付费搜索走 30 分钟缓存 + 真实调用才计数
        assertTrue(vm.contains("paidSearchCache[cacheKey]"))
        assertTrue(vm.contains("countPaidCall(source)"))
    }
}
