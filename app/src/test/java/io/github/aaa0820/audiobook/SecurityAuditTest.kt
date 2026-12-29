package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.Backup
import io.github.aaa0820.audiobook.data.UpdateCheck
import io.github.aaa0820.audiobook.data.decodeStoredCookie
import io.github.aaa0820.audiobook.data.encodeStoredCookie
import io.github.aaa0820.audiobook.data.isSecretLikeSettingKey
import io.github.aaa0820.audiobook.source.HtmlEngine
import io.github.aaa0820.audiobook.source.SyncHttpBridge
import io.github.aaa0820.audiobook.source.YqpModule
import io.github.aaa0820.audiobook.source.YqpParser
import io.github.aaa0820.audiobook.source.isBlockedAddress
import io.github.aaa0820.audiobook.source.isBlockedHostLiteral
import io.github.aaa0820.audiobook.source.parseSubscriptionJson
import io.github.aaa0820.audiobook.source.registrableDomainApprox
import io.github.aaa0820.audiobook.ui.isWebLoginUrl
import io.github.aaa0820.audiobook.ui.isXimalayaHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 代码+安全审查守卫（2026-12-28 分项A）：备份排除/解压上限/SSRF/Cookie/WebView */
class SecurityAuditTest {

    @Test fun systemBackupExcludesCachesAndResolvedAudio() {
        val paths = listOf(
            "resolved-audio.json", "diag-log.txt", "detail-cache/", "cover-enhance/",
        )
        val backup = File("src/main/res/xml/backup_rules.xml").readText()
        paths.forEach { assertTrue(it, backup.contains("path=\"$it\"")) }
        val extraction = File("src/main/res/xml/data_extraction_rules.xml").readText()
        // cloud-backup 与 device-transfer 两段都要排除
        paths.forEach {
            assertEquals(it, 2, extraction.split("path=\"$it\"").size - 1)
        }
    }

    @Test fun manifestExportedSurfaceStaysMinimal() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        // 只有 MainActivity + 播放服务 exported；FileProvider 只为更新包
        // 交系统安装器，必须 exported=false 且只暴露 cache/update/
        assertEquals(2, manifest.split("android:exported=\"true\"").size - 1)
        assertTrue(manifest.contains("androidx.core.content.FileProvider"))
        assertTrue(manifest.contains("android:grantUriPermissions=\"true\""))
        val paths = File("src/main/res/xml/file_paths.xml").readText()
        assertTrue(paths.contains("cache-path"))
        assertTrue(paths.contains("path=\"update/\""))
        assertFalse(paths.contains("files-path"))
        assertFalse(paths.contains("external"))
    }

    private fun zipWithBigEntry(bigName: String, bigBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("yuanqi-plugin.json"))
            zip.write(
                """{"format":"yuanqi.plugin/v1","id":"a","name":"源","version":"1","modules":["modules/m.json"]}"""
                    .toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("modules/m.json"))
            zip.write(
                """{"format":"yuanqi.module/v1","id":"m","name":"源","search":{},"details":{},"audio":{}}"""
                    .toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(bigName))
            val chunk = ByteArray(64 * 1024)
            var left = bigBytes
            while (left > 0) {
                val n = minOf(left, chunk.size.toLong()).toInt()
                zip.write(chunk, 0, n)
                left -= n
            }
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test fun yqpZipBombRejected() {
        // 65MB 全零条目压缩后极小，解压超 64MB 上限必须拒绝
        try {
            YqpParser.parse(zipWithBigEntry("big.bin", 65L * 1024 * 1024))
            fail("zip 炸弹应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("过大"))
        }
    }

    @Test fun yqpBigNonTextEntryWithinBudgetParses() {
        val parsed = YqpParser.parse(zipWithBigEntry("assets/big.bin", 10L * 1024 * 1024))
        assertEquals(1, parsed.plugins.size)
    }

    @Test fun blockedHostLiterals() {
        listOf(
            "127.0.0.1", "10.0.0.5", "192.168.1.1", "172.16.0.9",
            "169.254.1.1", "0.0.0.0", "::1", "fd00::1", "fe80::1",
            "localhost", "router.local", "a.localhost",
        ).forEach { assertTrue(it, isBlockedHostLiteral(it)) }
        listOf(
            "8.8.8.8", "198.18.0.1", "100.64.0.1",
            "example.com", "www.ximalaya.com",
        ).forEach { assertFalse(it, isBlockedHostLiteral(it)) }
    }

    @Test fun blockedAddressesKeepFakeIpAndCgnat() {
        assertTrue(isBlockedAddress(InetAddress.getByName("192.168.0.1")))
        assertTrue(isBlockedAddress(InetAddress.getByName("::1")))
        // 代理 fake-ip 与运营商 CGNAT 不拦，免得误伤代理用户
        assertFalse(isBlockedAddress(InetAddress.getByName("198.18.0.1")))
        assertFalse(isBlockedAddress(InetAddress.getByName("100.64.0.1")))
        assertFalse(isBlockedAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test fun sourceRequestToPrivateHostRejectedBeforeNetwork() {
        val module = YqpModule(
            id = "m", name = "源", baseUrl = null, headers = emptyMap(),
            isJavascript = true, script = "m.js",
            categories = emptyList(),
            allowedHttpHosts = listOf("192.168.1.1"), rawJson = "{}",
        )
        val bridge = SyncHttpBridge(module)
        listOf(
            "https://127.0.0.1/admin",
            "http://192.168.1.1/admin", // 白名单也不能放行内网
            "https://localhost:8080/",
        ).forEach { url ->
            try {
                bridge.get(url)
                fail("$url 应被拒绝")
            } catch (e: IllegalArgumentException) {
                assertTrue(url, e.message!!.contains("内网"))
            }
        }
    }

    @Test fun registrableDomainApproxKeepsSubdomains() {
        assertEquals("example.com", registrableDomainApprox("api.example.com"))
        assertEquals("example.com", registrableDomainApprox("www.example.com"))
        assertEquals("evil.com", registrableDomainApprox("evil.com"))
        assertEquals("1.2.3.4", registrableDomainApprox("1.2.3.4"))
    }

    @Test fun secretLikeSettingKeysEncrypted() {
        listOf("apiKey", "api_key", "token", "accessToken", "secret", "密钥")
            .forEach { assertTrue(it, isSecretLikeSettingKey(it)) }
        listOf("quality", "speed", "region")
            .forEach { assertFalse(it, isSecretLikeSettingKey(it)) }
        val sourceData = File(
            "src/main/java/io/github/aaa0820/audiobook/data/SourceData.kt",
        ).readText()
        assertTrue(sourceData.contains("secret || isSecretLikeSettingKey(key)"))
    }

    @Test fun ximalayaCookieStoredEncodedWithLegacyRead() {
        assertEquals("", encodeStoredCookie(""))
        // 旧版明文兼容读；enc: 坏密文不回退明文
        assertEquals("a=b; c=d", decodeStoredCookie("a=b; c=d"))
        assertEquals("", decodeStoredCookie("enc:not-valid-base64!!"))
        val store = File(
            "src/main/java/io/github/aaa0820/audiobook/data/XimalayaAccount.kt",
        ).readText()
        assertTrue(store.contains("val encoded = encodeStoredCookie(account.cookie)"))
        assertTrue(store.contains("p[Keys.cookie] = encoded"))
        assertFalse(store.contains("p[Keys.cookie] = account.cookie"))
    }

    @Test fun updateApkUrlOnlyGithubHttps() {
        assertEquals(
            "https://github.com/aaa0820/audiobook-app/releases/download/latest/audiobook-arm64.apk",
            UpdateCheck.validApkUrl(
                "https://github.com/aaa0820/audiobook-app/releases/download/latest/audiobook-arm64.apk",
            ),
        )
        listOf(
            "http://github.com/x.apk",
            "https://evil.com/x.apk",
            "https://github.com.evil.com/x.apk",
            "intent://scan",
            "file:///sdcard/x.apk",
            "",
        ).forEach { assertNull(it, UpdateCheck.validApkUrl(it)) }
    }

    @Test fun webLoginUrlAndXimalayaHostGuards() {
        assertTrue(isWebLoginUrl("https://example.com/login"))
        assertTrue(isWebLoginUrl("http://example.com/login"))
        listOf("file:///data/data/x", "intent://scan", "javascript:alert(1)", "")
            .forEach { assertFalse(it, isWebLoginUrl(it)) }
        assertTrue(isXimalayaHost("https://passport.ximalaya.com/page/web/login"))
        assertTrue(isXimalayaHost("https://ximalaya.com/"))
        assertFalse(isXimalayaHost("https://ximalaya.com.evil.com/"))
        assertFalse(isXimalayaHost("https://evilximalaya.com/"))
        assertFalse(isXimalayaHost(""))
    }

    @Test fun webViewsDisableFileAccess() {
        listOf("SourceLogin.kt", "XimalayaScreens.kt").forEach { name ->
            val text = File(
                "src/main/java/io/github/aaa0820/audiobook/ui/$name",
            ).readText()
            assertTrue(name, text.contains("settings.allowFileAccess = false"))
            assertTrue(name, text.contains("settings.allowContentAccess = false"))
            assertTrue(name, text.contains("shouldOverrideUrlLoading"))
        }
    }

    @Test fun loginCookiesMarkedSecure() {
        val vm = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/AppViewModel.kt",
        ).readText()
        assertTrue(vm.contains(".domain(\"ximalaya.com\").path(\"/\")"))
        assertTrue("喜马 Cookie secure", vm.contains(".secure()"))
        assertTrue(
            "源登录 https Cookie secure",
            vm.contains("if (login.url.startsWith(\"https://\")) secure()"),
        )
    }

    @Test fun htmlDeepNestingDoesNotStackOverflow() {
        val depth = 20_000
        val html = "<div>".repeat(depth) + "正文" + "</div>".repeat(depth)
        val root = HtmlEngine.parse(html)
        assertTrue(root.descendants().isNotEmpty())
        assertTrue(root.text().contains("正文"))
    }

    @Test fun subscriptionPluginCountCapped() {
        val many = buildString {
            append("{\"plugins\":[")
            for (i in 0..500) {
                if (i > 0) append(',')
                append("{\"name\":\"p$i\",\"url\":\"https://example.com/$i.js\"}")
            }
            append("]}")
        }
        try {
            parseSubscriptionJson(many)
            fail("501 个插件应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("过多"))
        }
        assertEquals(
            1,
            parseSubscriptionJson(
                "{\"plugins\":[{\"name\":\"a\",\"url\":\"https://example.com/a.js\"}]}",
            ).size,
        )
    }

    @Test fun backupRejectsTooManyRows() {
        val json = buildString {
            append("{\"format\":\"audiobook-backup/v1\",\"shelf\":[")
            for (i in 0..10_000) {
                if (i > 0) append(',')
                append("{}")
            }
            append("]}")
        }
        try {
            Backup.decode(json)
            fail("超量备份应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("过多"))
        }
    }
}
