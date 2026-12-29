package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.parseXimalayaCounts
import io.github.aaa0820.audiobook.data.parseXimalayaFavorites
import io.github.aaa0820.audiobook.data.parseXimalayaProfile
import io.github.aaa0820.audiobook.data.parseXimalayaSubscriptions
import io.github.aaa0820.audiobook.data.parseXimalayaUserAvatar
import io.github.aaa0820.audiobook.data.toBook
import io.github.aaa0820.audiobook.data.ximalayaCoverUrl
import io.github.aaa0820.audiobook.data.ximalayaAlbumIdFromUrl
import io.github.aaa0820.audiobook.data.ximalayaUidFromCookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XimalayaAccountTest {

    @Test
    fun uidFromCookie() {
        assertEquals(390845313L, ximalayaUidFromCookie("a=1; 1&_token=390845313&abc; b=2"))
        assertEquals(390845313L, ximalayaUidFromCookie("1&_token=390845313%26abc"))
        assertEquals(0L, ximalayaUidFromCookie("a=1; b=2"))
        assertEquals(0L, ximalayaUidFromCookie(""))
    }

    @Test
    fun coverUrlCompletion() {
        assertEquals("https://imagev2.xmcdn.com/a/b.jpg", ximalayaCoverUrl("a/b.jpg"))
        assertEquals("https://imagev2.xmcdn.com/a.jpg", ximalayaCoverUrl("//imagev2.xmcdn.com/a.jpg"))
        assertEquals("https://x.com/a.jpg", ximalayaCoverUrl("https://x.com/a.jpg"))
        // xmcdn http 头像升 https
        assertEquals("https://imagev2.xmcdn.com/a.jpg", ximalayaCoverUrl("http://imagev2.xmcdn.com/a.jpg"))
        assertEquals("", ximalayaCoverUrl(" "))
    }

    @Test
    fun profileParse() {
        val json = """{"ret":200,"data":{"userInfo":{"uid":390845313,"nickname":"沐橙小铁粉","avatar":"group1/a.jpg"}}}"""
        val profile = parseXimalayaProfile(json, 0)!!
        assertEquals(390845313L, profile.uid)
        assertEquals("沐橙小铁粉", profile.nickname)
        assertEquals("https://imagev2.xmcdn.com/group1/a.jpg", profile.avatarUrl)
        assertNull(parseXimalayaProfile("""{"ret":401}""", 0))
        assertNull(parseXimalayaProfile("not json", 0))
    }

    @Test
    fun avatarFallbackParse() {
        // getCurrentUserInfo 无头像字段时 revision/user?includeProfile=1 兜底：
        // data 直属头像字段认，专辑列表 coverPath 不串成头像
        val withAvatar = """{"ret":200,"data":{"uid":1,"logoPic":"group1/me.jpg",
            "pubPageInfo":{"pubInfoList":[{"id":9,"coverPath":"group1/album.jpg"}]}}}"""
        assertEquals(
            "https://imagev2.xmcdn.com/group1/me.jpg",
            parseXimalayaUserAvatar(withAvatar),
        )
        val onlyAlbum = """{"ret":200,"data":{"uid":1,
            "pubPageInfo":{"pubInfoList":[{"id":9,"coverPath":"group1/album.jpg"}]}}}"""
        assertEquals("", parseXimalayaUserAvatar(onlyAlbum))
        // 资料接口头像字段别名（largeLogo/smallHeader）也认
        val alias = """{"ret":200,"data":{"nickname":"x","smallHeader":"h.jpg"}}"""
        assertEquals("https://imagev2.xmcdn.com/h.jpg", parseXimalayaProfile(alias, 7)!!.avatarUrl)
    }

    @Test
    fun countsParse() {
        val json = """{"ret":200,"data":{
            "followingPageInfo":{"totalCount":35},
            "fansPageInfo":{"totalCount":0},
            "subscriptionPageInfo":{"totalCount":47}}}"""
        val counts = parseXimalayaCounts(json)!!
        assertEquals(listOf(35, 0, 47), counts.toList())
        assertNull(parseXimalayaCounts("""{"ret":200}"""))
    }

    @Test
    fun subscriptionsParse() {
        val json = """{"ret":0,"data":{"hasMore":true,"albumResults":[
            {"albumId":123,"albumTitle":"三体","nickname":"主播","coverLarge":"c.jpg",
             "trackTitle":"第10集","unreadNum":3,"lastUpdateAt":1700000000000},
            {"albumId":0,"albumTitle":"坏行"}]}}"""
        val (rows, hasMore) = parseXimalayaSubscriptions(json)
        assertTrue(hasMore)
        assertEquals(1, rows.size)
        assertEquals(123L, rows[0].albumId)
        assertEquals("三体", rows[0].title)
        assertEquals(3, rows[0].unreadNum)
        val book = rows[0].toBook("com.rumi.ximalaya", "喜马拉雅")
        assertEquals("com.rumi.ximalaya|123", book.id)
        assertEquals("123", book.bookUrl)
        assertTrue(book.urlAsIs)
    }

    @Test
    fun favoritesParseFiltersNonTrack() {
        val json = """{"ret":0,"data":{"maxPageId":2,"dataList":[
            {"resourceType":1,"trackId":9,"albumId":123,"title":"第1集","albumTitle":"三体","duration":600,"isPaid":true},
            {"resourceType":2,"trackId":10,"albumId":124,"title":"专辑行"},
            {"resourceType":1,"trackId":11,"title":"无专辑"}]}}"""
        val (rows, maxPage) = parseXimalayaFavorites(json)
        assertEquals(2, maxPage)
        assertEquals(1, rows.size)
        assertTrue(rows[0].paid)
        assertFalse(rows[0].title.isEmpty())
    }

    @Test
    fun albumIdFromBookUrl() {
        assertEquals(4626171151L, ximalayaAlbumIdFromUrl("4626171151"))
        assertEquals(123L, ximalayaAlbumIdFromUrl("https://www.ximalaya.com/album/123"))
        assertEquals(123L, ximalayaAlbumIdFromUrl("https://www.ximalaya.com/album/123?p=1"))
        assertNull(ximalayaAlbumIdFromUrl(""))
        assertNull(ximalayaAlbumIdFromUrl("https://example.com/book/123"))
        assertNull(ximalayaAlbumIdFromUrl("0"))
    }

    /**
     * 启动闪退守卫（v1.0.125 真机）：viewModelScope 是 Main.immediate，
     * init 里 launch 在构造期立即执行，collect 的接收者字段必须已声明赋值。
     * 当时 ximalayaStore 声明在 init 之后，字段还是 null，启动即 NPE，
     * 桌面单测不构造 ViewModel 测不出。断言声明顺序防回归。
     */
    @Test
    fun ximalayaStoreDeclaredBeforeCollectInit() {
        val vm = java.io.File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        val decl = vm.indexOf("private val ximalayaStore = XimalayaAccountStore(app)")
        val accountDecl = vm.indexOf("var ximalayaAccount by mutableStateOf")
        val collect = vm.indexOf("ximalayaStore.account.collect")
        assertTrue("ximalayaStore 声明缺失", decl >= 0)
        assertTrue("ximalayaAccount 声明缺失", accountDecl >= 0)
        assertTrue("collect 缺失", collect >= 0)
        assertTrue("collect 必须在字段声明之后", decl < collect && accountDecl < collect)
    }

    /**
     * 登录二维码守卫（v1.0.127 真机：桌面 UA 整页缩放没生效，二维码在屏外）。
     * 必须注入 JS 按文案定位卡片居中缩放，且页面完成+轮询反复注入校正异步 DOM。
     */
    @Test
    fun loginQrCardFitInjected() {
        val src = java.io.File(
            "src/main/java/io/github/aaa0820/audiobook/ui/XimalayaScreens.kt",
        ).readText()
        assertTrue(src.contains("XIMALAYA_LOGIN_FIT_JS"))
        assertTrue(src.contains("扫码登录"))
        assertTrue(src.contains("'position','fixed'"))
        assertTrue(src.contains("translateX(-50%) scale("))
        // v1.0.129 二维码在卡片右列被裁：必须直接定位二维码元素居中+实测校正
        assertTrue("二维码直定位缺失", src.contains("querySelectorAll('canvas,img,svg')"))
        assertTrue("二维码居中校正缺失", src.contains("wantLeft+(wantLeft-mr.left)"))
        assertTrue(
            "onPageFinished 注入缺失",
            src.contains("override fun onPageFinished") &&
                src.indexOf("evaluateJavascript(XIMALAYA_LOGIN_FIT_JS") >
                src.indexOf("override fun onPageFinished"),
        )
        assertTrue(
            "轮询反复注入缺失",
            src.split("evaluateJavascript(XIMALAYA_LOGIN_FIT_JS").size >= 3,
        )
    }
}
