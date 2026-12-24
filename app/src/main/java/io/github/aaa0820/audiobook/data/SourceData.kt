package io.github.aaa0820.audiobook.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.aaa0820.audiobook.source.InstalledSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.sourceDataStore by preferencesDataStore(name = "source_data")

/**
 * 源私有数据：设置项值（secret 加密）、登录 Cookie（加密）、登录昵称。
 * 存独立 DataStore，不进备份导出（Backup 只含书架/历史/播放设置/假账号），
 * 不写日志。secret 与 Cookie 用 Android Keystore AES-GCM 加密后落盘。
 * 内存缓存供源引擎同步读取（ctx.settings/account、CookieJar），init 时载入。
 */
object SourceData {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var appContext: Context? = null

    // sourceKey -> (settingKey -> value)
    private val settingValues = mutableMapOf<String, MutableMap<String, String>>()
    // domain（去前导点） -> cookies
    private val cookiesByDomain = mutableMapOf<String, MutableList<Cookie>>()
    // sourceKey -> nickname（空串=已登录无昵称）
    private val accountNicknames = mutableMapOf<String, String>()
    // 允许音频请求带 Cookie 的域名（x-rumi login.applyTo 含 audio 时登记）
    private val audioCookieDomains = mutableSetOf<String>()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = runBlocking {
            context.applicationContext.sourceDataStore.data.first()
        }
        prefs.asMap().forEach { (key, value) ->
            val name = key.name
            val text = value as? String ?: return@forEach
            when {
                name.startsWith("set|") -> {
                    val rest = name.removePrefix("set|")
                    val sourceKey = rest.substringBeforeLast('|')
                    val settingKey = rest.substringAfterLast('|')
                    val plain = if (text.startsWith("enc:")) {
                        SecretBox.decrypt(text.removePrefix("enc:")) ?: return@forEach
                    } else {
                        text
                    }
                    settingValues.getOrPut(sourceKey) { mutableMapOf() }[settingKey] = plain
                }
                name.startsWith("cookie|") -> {
                    val domain = name.removePrefix("cookie|")
                    val plain = SecretBox.decrypt(text) ?: return@forEach
                    val arr = runCatching { JSONArray(plain) }.getOrNull() ?: return@forEach
                    val list = mutableListOf<Cookie>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        runCatching {
                            list += Cookie.Builder()
                                .name(o.optString("name"))
                                .value(o.optString("value"))
                                .domain(o.optString("domain").ifEmpty { domain })
                                .path(o.optString("path").ifEmpty { "/" })
                                .expiresAt(o.optLong("expiresAt", Long.MAX_VALUE))
                                .apply {
                                    if (o.optBoolean("secure")) secure()
                                    if (o.optBoolean("httpOnly")) httpOnly()
                                }
                                .build()
                        }
                    }
                    if (list.isNotEmpty()) cookiesByDomain[domain] = list
                }
                name.startsWith("acct|") -> accountNicknames[name.removePrefix("acct|")] = text
                name == "audioCookieDomains" -> {
                    audioCookieDomains += text.split(',').filter { it.isNotEmpty() }
                }
            }
        }
        pruneExpiredCookies()
    }

    /* ---------------- 源设置项 ---------------- */

    /** 当前值（含声明默认值），注入 ctx.settings；switch 转 Boolean、其余字符串 */
    @Synchronized
    fun settingsFor(source: InstalledSource): Map<String, Any> {
        val declared = source.module.extensions?.settings ?: return emptyMap()
        val stored = settingValues[source.key] ?: emptyMap()
        val out = mutableMapOf<String, Any>()
        declared.forEach { setting ->
            val raw = stored[setting.key] ?: setting.defaultValue ?: return@forEach
            out[setting.key] = if (setting.type == "switch") {
                raw == "true"
            } else {
                raw
            }
        }
        return out
    }

    @Synchronized
    fun settingValue(sourceKey: String, key: String): String? =
        settingValues[sourceKey]?.get(key)

    @Synchronized
    fun setSetting(source: InstalledSource, key: String, value: String) {
        val declared = source.module.extensions?.settings?.firstOrNull { it.key == key }
        settingValues.getOrPut(source.key) { mutableMapOf() }[key] = value
        val stored = if (declared?.secret == true || declared?.type == "password") {
            "enc:" + (SecretBox.encrypt(value) ?: return)
        } else {
            value
        }
        persist("set|${source.key}|$key", stored)
    }

    /* ---------------- 登录账号 ---------------- */

    @Synchronized
    fun accountFor(sourceKey: String): Pair<Boolean, String?> {
        val nickname = accountNicknames[sourceKey] ?: return false to null
        return true to nickname.ifEmpty { null }
    }

    @Synchronized
    fun setAccount(sourceKey: String, nickname: String?) {
        if (nickname == null) {
            accountNicknames.remove(sourceKey)
            persist("acct|$sourceKey", null)
        } else {
            accountNicknames[sourceKey] = nickname
            persist("acct|$sourceKey", nickname)
        }
    }

    /* ---------------- Cookie ---------------- */

    @Synchronized
    fun saveCookies(cookies: List<Cookie>) {
        cookies.groupBy { it.domain }.forEach { (domain, list) ->
            val existing = cookiesByDomain.getOrPut(domain) { mutableListOf() }
            list.forEach { cookie ->
                existing.removeAll { it.name == cookie.name && it.path == cookie.path }
                existing.add(cookie)
            }
            persistCookies(domain)
        }
    }

    @Synchronized
    fun cookiesFor(url: HttpUrl): List<Cookie> {
        pruneExpiredCookies()
        return cookiesByDomain.values.flatten().filter { it.matches(url) }
    }

    /** 音频请求 Cookie 头：仅 applyTo 含 audio 登记过的域名 */
    @Synchronized
    fun audioCookieHeader(host: String): String? {
        val allowed = audioCookieDomains.any { domain ->
            host == domain || host.endsWith(".$domain")
        }
        if (!allowed) return null
        val url = HttpUrl.Builder().scheme("https").host(host).build()
        val cookies = cookiesFor(url)
        if (cookies.isEmpty()) return null
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized
    fun registerAudioCookieDomains(domains: List<String>) {
        audioCookieDomains += domains.map { it.removePrefix(".") }
        persist("audioCookieDomains", audioCookieDomains.joinToString(","))
    }

    @Synchronized
    fun hasCookiesFor(domains: List<String>): Boolean =
        domains.any { domain ->
            val clean = domain.removePrefix(".")
            cookiesByDomain.any { (stored, list) ->
                list.isNotEmpty() && (stored == clean || stored.endsWith(".$clean") ||
                    clean.endsWith(".$stored"))
            }
        }

    /** 退出登录：清该源声明域名下的 Cookie 与账号状态 */
    @Synchronized
    fun clearCookiesFor(domains: List<String>) {
        val cleans = domains.map { it.removePrefix(".") }
        val hit = cookiesByDomain.keys.filter { stored ->
            cleans.any { clean ->
                stored == clean || stored.endsWith(".$clean") || clean.endsWith(".$stored")
            }
        }
        hit.forEach { domain ->
            cookiesByDomain.remove(domain)
            persist("cookie|$domain", null)
        }
        audioCookieDomains.removeAll { domain -> cleans.any { it == domain } }
        persist("audioCookieDomains", audioCookieDomains.joinToString(","))
    }

    private fun pruneExpiredCookies() {
        val now = System.currentTimeMillis()
        cookiesByDomain.values.forEach { list -> list.removeAll { it.expiresAt <= now } }
    }

    private fun persistCookies(domain: String) {
        val list = cookiesByDomain[domain].orEmpty()
        if (list.isEmpty()) {
            persist("cookie|$domain", null)
            return
        }
        val arr = JSONArray()
        list.forEach { cookie ->
            arr.put(
                JSONObject()
                    .put("name", cookie.name)
                    .put("value", cookie.value)
                    .put("domain", cookie.domain)
                    .put("path", cookie.path)
                    .put("expiresAt", cookie.expiresAt)
                    .put("secure", cookie.secure)
                    .put("httpOnly", cookie.httpOnly),
            )
        }
        SecretBox.encrypt(arr.toString())?.let { persist("cookie|$domain", it) }
    }

    private fun persist(key: String, value: String?) {
        val context = appContext ?: return
        scope.launch {
            context.sourceDataStore.edit { prefs ->
                val prefKey = stringPreferencesKey(key)
                if (value == null) prefs.remove(prefKey) else prefs[prefKey] = value
            }
        }
    }
}

/** Android Keystore AES-GCM：密钥不出设备，密文 Base64(iv + cipher) */
internal object SecretBox {
    private const val ALIAS = "rumi-source-data"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val combined = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    fun decrypt(encoded: String): String? = runCatching {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(128, combined.copyOfRange(0, 12)),
        )
        String(cipher.doFinal(combined.copyOfRange(12, combined.size)), Charsets.UTF_8)
    }.getOrNull()
}
