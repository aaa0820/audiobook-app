package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.XIMALAYA_HOME_CATEGORIES
import io.github.aaa0820.audiobook.data.parseXimalayaDiscover
import io.github.aaa0820.audiobook.data.toBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 内置喜马首页（2026-12-28 用户定：首页喜马发现、其他源保留切换，源只播放） */
class XimalayaDiscoverTest {

    @Test fun parseDiscoverAlbums() {
        val json = """
            {"ret":200,"data":{"albums":[
              {"albumId":123,"albumTitle":"第九特区丨头陀渊演播丨都市丨伪戒",
               "albumUserNickName":"头陀渊","albumCoverPath":"group1/cover.jpg",
               "intro":"简介","albumPlayCount":1000000,"albumTrackCount":800,
               "isPaid":true,"vipType":0,"isFinished":1},
              {"albumId":0,"albumTitle":"坏行"},
              {"albumId":456,"albumTitle":"免费书","isPaid":false,"isFinished":2}
            ]}}
        """.trimIndent()
        val rows = parseXimalayaDiscover(json)!!
        assertEquals(2, rows.size)
        assertEquals("第九特区", rows[0].title)
        assertEquals("头陀渊", rows[0].narrator)
        assertEquals("https://imagev2.xmcdn.com/group1/cover.jpg", rows[0].coverUrl)
        assertEquals("paid", rows[0].paidState)
        assertEquals(800, rows[0].chapterCount)
        assertEquals("free", rows[1].paidState)
        assertTrue(rows[1].finished)
        val book = rows[0].toBook("builtin-ximalaya", "喜马拉雅")
        assertEquals("123", book.bookUrl)
        assertTrue(book.urlAsIs)
    }

    @Test fun parseDiscoverFailureIsNull() {
        assertNull(parseXimalayaDiscover("""{"ret":401}"""))
        assertNull(parseXimalayaDiscover("not json"))
    }

    @Test fun categoriesCoverRecommendGenresChannels() {
        val ids = XIMALAYA_HOME_CATEGORIES.map { it.id }
        assertEquals("recommend", ids.first())
        listOf("rank", "male", "female", "dushi", "xuanhuan", "free", "latest",
            "ertong", "xiangsheng", "history", "caijing", "yingyu")
            .forEach { assertTrue(it, it in ids) }
        val recommend = XIMALAYA_HOME_CATEGORIES.first { it.id == "recommend" }
        assertEquals(0, recommend.sort)
        val ertong = XIMALAYA_HOME_CATEGORIES.first { it.id == "ertong" }
        assertEquals(6, ertong.categoryId)
    }

    @Test fun builtinHomeWiredAndSourceHomeKept() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        val home = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/HomeShelf.kt",
        ).readText()
        // 默认内置、选其他源切回源首页、源胶囊可切回内置
        assertTrue(vm.contains("homeBuiltinXimalaya by mutableStateOf(true)"))
        assertTrue(vm.contains("homeBuiltinXimalaya = false"))
        assertTrue(vm.contains("fun selectBuiltinHome()"))
        assertTrue(vm.contains("fun refreshXmHomeUpdates"))
        assertTrue(home.contains("BuiltinXimalayaHome"))
        assertTrue(home.contains("喜马拉雅（内置）"))
        assertTrue(home.contains("订阅更新"))
        // 右上角喜马账号头像（2026-12-29 用户「把喜马拉雅帐号放到右上角」）：
        // 登录显头像点进我的，未登录点进扫码登录
        assertTrue(home.contains("XimalayaAccountAvatar(vm, hazeState)"))
        assertTrue(home.contains("vm.selectTab(Screen.Profile)"))
        assertTrue(home.contains("else vm.screen = Screen.XimalayaLogin"))
        // 点书走已装喜马源（源只播放），没装提示导入不假播
        assertTrue(vm.contains("fun openXmHomeAlbum"))
        // 首页结构：两排横滑分类胶囊（2026-12-29 用户「保持原来的」撤图标格
        // 恢复，18 真分类前9/后9两排）+ 订阅更新 + 热门网格；
        // 2026-12-28 两版特色版（今日推荐/排行榜横滑、编辑精选轮播/
        // 继续收听/榜单列表）仍全部撤掉，无残留
        assertTrue(home.contains("vm.xmHomeCategories.take(9).map { cat ->"))
        assertTrue(home.contains("vm.xmHomeCategories.drop(9).map { cat ->"))
        assertTrue(home.contains("HomeCategoryPillRow("))
        assertTrue(!home.contains("HomeCategoryIconGrid"))
        assertTrue(!home.contains("FeaturedCarousel"))
        assertTrue(!home.contains("编辑精选"))
        assertTrue(!home.contains("HorizontalPager"))
        assertTrue(!home.contains("ContinueListeningCard"))
        assertTrue(!home.contains("继续收听"))
        assertTrue(!home.contains("RankListRow"))
        assertTrue(!home.contains("CategoryTile"))
        assertTrue(!home.contains("HeroRecommendCard"))
        assertTrue(!home.contains("RankCard"))
        assertTrue(!vm.contains("fun refreshXmRank()"))
        assertTrue(!vm.contains("xmRankBooks"))
        // 网格全量出书，不再 drop 前几本给轮播让位
        assertTrue(!home.contains("xmHomeBooks.drop(5)"))
        assertTrue(home.contains("vm.xmHomeBooks.distinctBy { it.albumId }.chunked(3)"))
    }
}
