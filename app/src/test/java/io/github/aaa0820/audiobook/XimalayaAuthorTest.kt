package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.fmtXimalayaCount
import io.github.aaa0820.audiobook.data.parseXimalayaAlbumAnchor
import io.github.aaa0820.audiobook.data.parseXimalayaAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 作者页（2026-12-28 参考图「点作者」：流三声 17关注/115.9万粉丝/39专辑） */
class XimalayaAuthorTest {

    @Test fun parseAuthorPage() {
        val json = """
            {"ret":200,"data":{"uid":172058349,
             "pubPageInfo":{"totalCount":39,"pubInfoList":[
               {"id":78715354,"title":"分手后，我成了国民巨星丨流三声娱乐文",
                "subTitle":"2023回归之作","coverPath":"//imagev2.xmcdn.com/a.jpg",
                "isFinished":true,"isPaid":true,"anchorNickName":"流三声",
                "anchorUid":172058349,"playCount":45527171,"trackCount":562,"vipType":0},
               {"id":0,"title":"坏行"}
             ]},
             "followingPageInfo":{"totalCount":17},
             "fansPageInfo":{"totalCount":1158521}}}
        """.trimIndent()
        val author = parseXimalayaAuthor(json, 172058349)!!
        assertEquals("流三声", author.nickname)
        assertEquals(17, author.followingCount)
        assertEquals(1158521, author.fansCount)
        assertEquals(39, author.albumCount)
        assertEquals(1, author.albums.size)
        assertEquals("分手后，我成了国民巨星", author.albums[0].title)
        assertEquals(562, author.albums[0].chapterCount)
        assertEquals("paid", author.albums[0].paidState)
        assertEquals(172058349L, author.albums[0].anchorId)
        assertEquals("https://imagev2.xmcdn.com/a.jpg", author.avatarUrl)
    }

    @Test fun parseAuthorFailureIsNull() {
        assertNull(parseXimalayaAuthor("""{"ret":401}""", 1))
        assertNull(parseXimalayaAuthor("not json", 1))
    }

    @Test fun parseAlbumAnchor() {
        val anchor = parseXimalayaAlbumAnchor(
            """{"ret":0,"album":{"albumId":78715354,"uid":172058349,"nickname":"流三声"}}""",
        )!!
        assertEquals(172058349L, anchor.first)
        assertEquals("流三声", anchor.second)
        assertNull(parseXimalayaAlbumAnchor("""{"album":{"uid":0}}"""))
    }

    @Test fun fmtCount() {
        assertEquals("17", fmtXimalayaCount(17))
        assertEquals("39", fmtXimalayaCount(39))
        assertEquals("115.9万", fmtXimalayaCount(1158521))
        assertEquals("1.2亿", fmtXimalayaCount(123456789))
    }

    @Test fun authorPageWiredFromDetail() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("fun openXimalayaAuthor(book: Book)"))
        assertTrue(vm.contains("Screen.XimalayaAuthor"))
        assertTrue(vm.contains("fun openAuthorAlbum(album: XimalayaAlbum)"))
        val detail = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(detail.contains("onOpenAuthor"))
        assertTrue(detail.contains("演播 ›"))
        val root = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppRoot.kt",
        ).readText()
        assertTrue(root.contains("Screen.XimalayaAuthor -> XimalayaAuthorScreen"))
        val back = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/BackLogic.kt",
        ).readText()
        assertTrue(back.contains("Screen.XimalayaAuthor -> Screen.Detail"))
    }
}
