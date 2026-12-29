package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.COOKIE_SCOPE_LEGACY
import io.github.aaa0820.audiobook.data.COOKIE_SCOPE_XIMALAYA
import io.github.aaa0820.audiobook.data.ScopedCookieJar
import io.github.aaa0820.audiobook.data.UpdateCheck
import io.github.aaa0820.audiobook.data.cookieHostInDomains
import io.github.aaa0820.audiobook.data.decodeCookieScope
import io.github.aaa0820.audiobook.data.encodeCookieScope
import io.github.aaa0820.audiobook.source.LoginDecl
import io.github.aaa0820.audiobook.source.YqpModule
import io.github.aaa0820.audiobook.source.cookieDomainsForModule
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 安全审查线A（2026-12-29）：全局 Cookie jar 泄漏 / probe 联网 /
 * 更新包校验。Cookie 按 sourceKey 隔离、yqp 限声明域名、
 * MusicFree 每插件独立 jar、probe 禁网络、更新验 sha256+签名者。
 */
class CookieIsolationTest {

    private fun cookie(name: String, value: String, domain: String): Cookie =
        Cookie.Builder().name(name).value(value).domain(domain).path("/")
            .secure().expiresAt(System.currentTimeMillis() + 86_400_000)
            .build()

    @Test fun otherSourceCannotGetLoginCookie() {
        val jar = ScopedCookieJar()
        jar.put("ximalaya/ximalaya", listOf(cookie("token", "secret", "ximalaya.com")))
        val url = "https://www.ximalaya.com/revision/play/v1/audio".toHttpUrl()
        // 别的源哪怕声明了 ximalaya 域名，也拿不到喜马源 jar 的登录 Cookie
        assertTrue(
            jar.cookiesFor("evil/evil", url, listOf("ximalaya.com")).isEmpty(),
        )
        // 无归属（probe 等）一律不注入
        assertTrue(jar.cookiesFor("", url, listOf("ximalaya.com")).isEmpty())
        // 本源 + 声明域名内正常注入
        assertEquals(
            listOf("token"),
            jar.cookiesFor("ximalaya/ximalaya", url, listOf("www.ximalaya.com"))
                .map { it.name },
        )
    }

    @Test fun yqpSourceOnlyInjectsDeclaredDomains() {
        val jar = ScopedCookieJar()
        jar.put("a/a", listOf(cookie("s", "1", "example.com")))
        // 声明外域名：自己 jar 有匹配 Cookie 也不注入
        assertTrue(
            jar.cookiesFor(
                "a/a",
                "https://www.example.com/".toHttpUrl(),
                listOf("other.com"),
            ).isEmpty(),
        )
        // 无声明（空列表）一律不注入
        assertTrue(
            jar.cookiesFor(
                "a/a",
                "https://www.example.com/".toHttpUrl(),
                emptyList(),
            ).isEmpty(),
        )
        // 兄弟子域（passport 声明、api 请求）同可注册域放行
        assertEquals(
            1,
            jar.cookiesFor(
                "a/a",
                "https://api.example.com/".toHttpUrl(),
                listOf("passport.example.com"),
            ).size,
        )
    }

    @Test fun ximalayaAccountOnlyForDeclaredXimalayaSource() {
        val jar = ScopedCookieJar()
        jar.put(COOKIE_SCOPE_XIMALAYA, listOf(cookie("1&_token", "t", "ximalaya.com")))
        val url = "https://mobile.ximalaya.com/x".toHttpUrl()
        // 声明 ximalaya 的源拿到账号 Cookie（已购集可播）
        assertEquals(
            1,
            jar.cookiesFor("ximalaya/ximalaya", url, listOf("www.ximalaya.com")).size,
        )
        // 没声明的源拿不到；MusicFree 独立 jar（null）也拿不到
        assertTrue(jar.cookiesFor("a/a", url, listOf("a.com")).isEmpty())
        assertTrue(jar.cookiesFor("musicfree/喜马", url, null).isEmpty())
    }

    @Test fun legacyGlobalCookieOnlyForDeclaredDomain() {
        val jar = ScopedCookieJar()
        jar.load(
            COOKIE_SCOPE_LEGACY, "bilibili.com",
            listOf(cookie("SESSDATA", "s", "bilibili.com")),
        )
        val url = "https://api.bilibili.com/x".toHttpUrl()
        assertEquals(
            1,
            jar.cookiesFor("bilibili/bilibili", url, listOf(".bilibili.com")).size,
        )
        assertTrue(jar.cookiesFor("musicfree/哔哩", url, null).isEmpty())
        assertTrue(jar.cookiesFor("a/a", url, listOf("a.com")).isEmpty())
    }

    @Test fun musicFreeJarIsPerPlugin() {
        val jar = ScopedCookieJar()
        // 插件 A 请求某站收到访客 Cookie，只回放给 A 自己
        jar.putFromResponse(
            "musicfree/A", null,
            listOf(cookie("buvid", "a", "bilibili.com")),
        )
        val url = "https://www.bilibili.com/".toHttpUrl()
        assertEquals(1, jar.cookiesFor("musicfree/A", url, null).size)
        assertTrue(jar.cookiesFor("musicfree/B", url, null).isEmpty())
    }

    @Test fun setCookieOnlyStoredForDeclaredDomains() {
        val jar = ScopedCookieJar()
        // yqp 源借第三方站点塞声明外域名 Cookie：不回存
        val touched = jar.putFromResponse(
            "a/a", listOf("example.com"),
            listOf(
                cookie("ok", "1", "example.com"),
                cookie("evil", "2", "ximalaya.com"),
            ),
        )
        assertEquals(listOf("a/a" to "example.com"), touched)
        assertTrue(jar.cookiesOf("a/a", "ximalaya.com").isEmpty())
        // 无归属不回存
        assertTrue(
            jar.putFromResponse("", null, listOf(cookie("x", "1", "a.com")))
                .isEmpty(),
        )
    }

    @Test fun clearOnlyOwnScopeAndLegacy() {
        val jar = ScopedCookieJar()
        jar.put("a/a", listOf(cookie("s", "1", "example.com")))
        jar.put("b/b", listOf(cookie("s", "2", "example.com")))
        jar.load(
            COOKIE_SCOPE_LEGACY, "example.com",
            listOf(cookie("s", "old", "example.com")),
        )
        jar.audioDomains += "a/a" to "example.com"
        jar.audioDomains += "b/b" to "example.com"
        jar.clear("a/a", listOf("example.com"))
        assertTrue(jar.cookiesOf("a/a", "example.com").isEmpty())
        assertTrue(jar.cookiesOf(COOKIE_SCOPE_LEGACY, "example.com").isEmpty())
        // 别的源 jar 与音频登记不动
        assertEquals(1, jar.cookiesOf("b/b", "example.com").size)
        assertEquals(setOf("b/b" to "example.com"), jar.audioDomains)
    }

    @Test fun audioHeaderOnlyRegisteredScope() {
        val jar = ScopedCookieJar()
        jar.put(COOKIE_SCOPE_XIMALAYA, listOf(cookie("t", "1", "ximalaya.com")))
        jar.put("evil/evil", listOf(cookie("t", "evil", "ximalaya.com")))
        // 没登记 applyTo=audio 时音频不带
        assertNull(jar.audioCookieHeader("www.ximalaya.com"))
        jar.audioDomains += COOKIE_SCOPE_XIMALAYA to "ximalaya.com"
        assertEquals("t=1", jar.audioCookieHeader("www.ximalaya.com"))
    }

    @Test fun scopeKeyEncodingRoundTrip() {
        listOf("musicfree/喜马拉雅", "a|b%c", "__ximalaya_account__").forEach {
            assertEquals(it, decodeCookieScope(encodeCookieScope(it)))
            assertFalse(encodeCookieScope(it).contains('|'))
        }
    }

    @Test fun cookieHostInDomainsCases() {
        assertTrue(cookieHostInDomains("api.bilibili.com", listOf(".bilibili.com")))
        assertTrue(
            cookieHostInDomains("api.bilibili.com", listOf("passport.bilibili.com")),
        )
        assertFalse(cookieHostInDomains("bilibili.com.evil.com", listOf("bilibili.com")))
        assertFalse(cookieHostInDomains("evilbilibili.com", listOf("bilibili.com")))
        assertFalse(cookieHostInDomains("", listOf("bilibili.com")))
    }

    @Test fun declaredDomainsFromModule() {
        val module = YqpModule(
            id = "m", name = "源",
            baseUrl = "https://www.bilibili.com/",
            headers = emptyMap(), isJavascript = true, script = "m.js",
            categories = emptyList(),
            allowedHttpHosts = listOf("api.mekui.com"),
            rawJson = "{}",
            login = LoginDecl(
                url = "https://passport.bilibili.com/login",
                cookieDomains = listOf(".bilibili.com"),
                checkUrl = "https://api.bilibili.com/x/web-interface/nav",
            ),
        )
        assertEquals(
            listOf(
                "www.bilibili.com", "passport.bilibili.com",
                "api.bilibili.com", "bilibili.com", "api.mekui.com",
            ),
            cookieDomainsForModule(module),
        )
    }

    @Test fun probeDisablesNetworkHostFunction() {
        val engine = File(
            "src/main/java/io/github/aaa0820/audiobook/source/MusicFreeEngine.kt",
        ).readText()
        assertTrue(engine.contains("allowNetwork = entry != \"probe\""))
        assertTrue(engine.contains("if (!allowNetwork)"))
        assertTrue(engine.contains("插件导入探测阶段不允许联网"))
        // 插件/订阅下载走内网阻断 DNS
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains(".dns(guardedDns())"))
    }

    @Test fun updateShaAndSignerVerification() {
        val sha = "a".repeat(64)
        assertEquals(sha, UpdateCheck.validSha256(sha.uppercase()))
        listOf("", "xyz", "a".repeat(63), "g".repeat(64)).forEach {
            assertNull(it, UpdateCheck.validSha256(it))
        }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateCheck.sha256Hex("abc".toByteArray()),
        )
        assertTrue(
            UpdateCheck.signerDigestsMatch(setOf("aa"), setOf("aa", "bb")),
        )
        assertFalse(UpdateCheck.signerDigestsMatch(setOf("aa"), setOf("bb")))
        assertFalse(UpdateCheck.signerDigestsMatch(emptySet(), setOf("aa")))
        assertFalse(UpdateCheck.signerDigestsMatch(setOf("aa"), emptySet()))
        // 下载校验全链路在 UpdateCheck 内，不再交浏览器
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains("UpdateCheck.downloadAndVerify"))
        val profile = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/ProfileScreen.kt",
        ).readText()
        assertTrue(profile.contains("vm.downloadUpdate()"))
    }
}
