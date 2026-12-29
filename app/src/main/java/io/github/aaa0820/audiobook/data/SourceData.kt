package io.github.aaa0820.audiobook.data

import android.content.Context
import android.util.Log
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.aaa0820.audiobook.source.InstalledSource
import io.github.aaa0820.audiobook.source.hostOfUrl
import io.github.aaa0820.audiobook.source.subscriptionIdOf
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
 * 存独立 DataStore，不进备份导出（Backup 只含书架/历史/播放设置），
 * 不写日志。secret 与 Cookie 用 Android Keystore AES-GCM 加密后落盘。
 * 内存缓存供源引擎同步读取（ctx.settings/account、CookieJar），init 时载入。
 */
/** 订阅源的公开视图：不含完整链接（可能带密钥），界面只显示名称/域名/同步时间 */
data class MusicFreeSubscription(
    val id: String,
    val name: String,
    val host: String,
    val lastSyncAt: Long,
)

/**
 * Cookie 头合并（元气约定）：插件默认访客 Cookie 与 WebView 登录 Cookie
 * 合并发送，同名时登录新值优先，访客独有字段保留。
 * [base] 为插件/请求自带 Cookie 头，[override] 为登录 Cookie 头；
 * 任一为空返回另一方，两者皆空返回 null。顺序：base 原序（同名换新值），
 * override 独有字段按其原序追加。无等号的畸形片段原样保留不丢。
 */
internal fun mergeCookieHeaders(base: String?, override: String?): String? {
    fun parse(header: String?): List<Pair<String, String?>> =
        header?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) pair.substring(0, eq).trim() to pair.substring(eq + 1).trim()
            else pair to null
        } ?: emptyList()
    val basePairs = parse(base)
    val overridePairs = parse(override)
    if (overridePairs.isEmpty()) return base?.trim()?.ifEmpty { null }
    if (basePairs.isEmpty()) return override?.trim()?.ifEmpty { null }
    val overrideByName = overridePairs.filter { it.second != null }.toMap()
    val seen = mutableSetOf<String>()
    val merged = mutableListOf<String>()
    for ((name, value) in basePairs) {
        if (value == null) {
            merged += name
            continue
        }
        if (!seen.add(name)) continue
        merged += "$name=${overrideByName[name] ?: value}"
    }
    for ((name, value) in overridePairs) {
        if (value == null || !seen.add(name)) continue
        merged += "$name=$value"
    }
    return merged.joinToString("; ").ifEmpty { null }
}

/** 设置项 key 名是否像密钥（与 MusicFree userVariables 判定同口径） */
internal fun isSecretLikeSettingKey(key: String): Boolean {
    val hay = key.lowercase()
    return listOf("key", "token", "secret", "password", "密钥", "令牌")
        .any { hay.contains(it) }
}

object SourceData {
    // persist 必须保序：Dispatchers.IO 多线程 launch 时后写的旧值可能
    // 后落盘覆盖新值（如连改两次设置/登录后立刻退出清 Cookie）。
    // limitedParallelism(1) 单线程队列 FIFO，enqueue 顺序=调用顺序
    // （调用方均为 @Synchronized 方法，enqueue 本身已串行）。
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1),
    )
    private var appContext: Context? = null

    // sourceKey -> (settingKey -> value)
    private val settingValues = mutableMapOf<String, MutableMap<String, String>>()
    // domain（去前导点） -> cookies
    private val cookiesByDomain = mutableMapOf<String, MutableList<Cookie>>()
    // sourceKey -> nickname（空串=已登录无昵称）
    private val accountNicknames = mutableMapOf<String, String>()
    // 允许音频请求带 Cookie 的域名（x-rumi login.applyTo 含 audio 时登记）
    private val audioCookieDomains = mutableSetOf<String>()
    // MusicFree 订阅：id -> (名称, 完整链接, 上次同步时间)；链接只在内存与加密区，
    // 不进 Room、不进备份、不写日志、不进界面（界面只拿 MusicFreeSubscription）
    private data class StoredSubscription(
        var name: String,
        val url: String,
        var lastSyncAt: Long,
    )

    private val subscriptionsById = mutableMapOf<String, StoredSubscription>()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = runBlocking {
            context.applicationContext.sourceDataStore.data.first()
        }
        // 订阅链接（mfsub|<id> 加密）与元信息（mfsubmeta|<id> 明文 JSON，
        // 只含名称/域名/同步时间）分开存，载入时按 id 合并
        val subUrls = mutableMapOf<String, String>()
        val subMetas = mutableMapOf<String, JSONObject>()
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
                name.startsWith("mfsubmeta|") -> {
                    runCatching { JSONObject(text) }.getOrNull()?.let {
                        subMetas[name.removePrefix("mfsubmeta|")] = it
                    }
                }
                name.startsWith("mfsub|") -> {
                    SecretBox.decrypt(text)?.let {
                        subUrls[name.removePrefix("mfsub|")] = it
                    }
                }
                name == "audioCookieDomains" -> {
                    audioCookieDomains += text.split(',').filter { it.isNotEmpty() }
                }
            }
        }
        subUrls.forEach { (id, url) ->
            val meta = subMetas[id]
            subscriptionsById[id] = StoredSubscription(
                name = meta?.optString("name")?.takeIf { it.isNotEmpty() }
                    ?: hostOfUrl(url),
                url = url,
                lastSyncAt = meta?.optLong("lastSyncAt") ?: 0L,
            )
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
        setSettingValue(
            source.key, key, value,
            secret = declared?.secret == true || declared?.type == "password",
        )
    }

    /** 某源全部已存设置值（插件更新迁移用；只在本机读，不记录） */
    @Synchronized
    fun settingValuesFor(sourceKey: String): Map<String, String> =
        settingValues[sourceKey]?.toMap() ?: emptyMap()

    /** 全部已存设置（sourceKey -> 值表），供改名后找回旧值；只在本机用 */
    @Synchronized
    fun allSettingValues(): Map<String, Map<String, String>> =
        settingValues.mapValues { it.value.toMap() }

    /** 按源 key 写设置值（更新迁移时新源还没重建，先按 key 落盘） */
    @Synchronized
    fun setSettingValue(sourceKey: String, key: String, value: String, secret: Boolean) {
        // 声明没标 secret 但 key 名像密钥（apiKey/token 等）也加密存：
        // 加密对读取透明，误加密无害，明文存密钥才是真风险。
        // 先加密再改内存：加密失败不静默——回滚该项（内存保留旧值，
        // 与盘上一致，重启不回退成另一副样子）并记日志（不带值/键名）。
        val stored = if (secret || isSecretLikeSettingKey(key)) {
            val encrypted = SecretBox.encrypt(value)
            if (encrypted == null) {
                logPersistFailure("setting encrypt")
                return
            }
            "enc:$encrypted"
        } else {
            value
        }
        settingValues.getOrPut(sourceKey) { mutableMapOf() }[key] = value
        persist("set|$sourceKey|$key", stored)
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
            val previous = cookiesByDomain[domain]?.toList()
            val existing = cookiesByDomain.getOrPut(domain) { mutableListOf() }
            list.forEach { cookie ->
                existing.removeAll { it.name == cookie.name && it.path == cookie.path }
                existing.add(cookie)
            }
            if (!persistCookies(domain)) {
                // 加密失败回滚该域名内存 Cookie 并记日志，不让内存/盘上分叉
                if (previous == null) {
                    cookiesByDomain.remove(domain)
                } else {
                    cookiesByDomain[domain] = previous.toMutableList()
                }
                logPersistFailure("cookie encrypt")
            }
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

    /* ---------------- MusicFree 订阅（链接加密存，不进备份） ---------------- */

    @Synchronized
    fun subscriptions(): List<MusicFreeSubscription> =
        subscriptionsById.entries
            .map { (id, sub) ->
                MusicFreeSubscription(
                    id = id,
                    name = sub.name,
                    host = hostOfUrl(sub.url),
                    lastSyncAt = sub.lastSyncAt,
                )
            }
            .sortedByDescending { it.lastSyncAt }

    /**
     * 保存订阅链接（SecretBox 加密落盘）。同链接重复保存只更新名称/同步时间。
     * 加密失败返回 null 且不落明文。返回订阅 id。
     */
    @Synchronized
    fun saveSubscription(url: String, name: String? = null, syncedAt: Long = 0L): String? {
        val clean = url.trim()
        if (clean.isEmpty()) return null
        val id = subscriptionIdOf(clean)
        val encrypted = SecretBox.encrypt(clean) ?: run {
            logPersistFailure("subscription encrypt")
            return null
        }
        val existing = subscriptionsById[id]
        val stored = StoredSubscription(
            name = name?.takeIf { it.isNotEmpty() } ?: existing?.name ?: hostOfUrl(clean),
            url = clean,
            lastSyncAt = maxOf(syncedAt, existing?.lastSyncAt ?: 0L),
        )
        subscriptionsById[id] = stored
        persist("mfsub|$id", encrypted)
        persistSubscriptionMeta(id, stored)
        return id
    }

    /** 取完整订阅链接（仅同步时内部用，不展示、不记录） */
    @Synchronized
    fun subscriptionUrl(id: String): String? = subscriptionsById[id]?.url

    @Synchronized
    fun touchSubscription(id: String, syncedAt: Long) {
        val stored = subscriptionsById[id] ?: return
        stored.lastSyncAt = syncedAt
        persistSubscriptionMeta(id, stored)
    }

    @Synchronized
    fun deleteSubscription(id: String) {
        subscriptionsById.remove(id)
        persist("mfsub|$id", null)
        persist("mfsubmeta|$id", null)
    }

    private fun persistSubscriptionMeta(id: String, stored: StoredSubscription) {
        persist(
            "mfsubmeta|$id",
            JSONObject()
                .put("name", stored.name)
                .put("host", hostOfUrl(stored.url))
                .put("lastSyncAt", stored.lastSyncAt)
                .toString(),
        )
    }

    /** 返回是否已安排落盘；加密失败返回 false 供调用方回滚内存 */
    private fun persistCookies(domain: String): Boolean {
        val list = cookiesByDomain[domain].orEmpty()
        if (list.isEmpty()) {
            persist("cookie|$domain", null)
            return true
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
        val encrypted = SecretBox.encrypt(arr.toString()) ?: return false
        persist("cookie|$domain", encrypted)
        return true
    }

    private fun persist(key: String, value: String?) {
        val context = appContext
        if (context == null) {
            // init 前写入只进内存、重启即丢：记日志不静默（不带 key/value）
            logPersistFailure("persist before init")
            return
        }
        scope.launch {
            runCatching {
                context.sourceDataStore.edit { prefs ->
                    val prefKey = stringPreferencesKey(key)
                    if (value == null) prefs.remove(prefKey) else prefs[prefKey] = value
                }
            }.onFailure { logPersistFailure("datastore edit") }
        }
    }

    /**
     * 落盘失败日志：只记环节名，绝不带 key/value/域名/链接（可能含密钥）。
     * runCatching 包住 Log 本身，桌面单测的 android stub 不抛穿。
     */
    private fun logPersistFailure(stage: String) {
        runCatching { Log.w("SourceData", "persist failed: $stage") }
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
