package io.github.aaa0820.audiobook.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.aaa0820.audiobook.source.guardedDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 检查更新（用户 2026-12-24 定入口先留真逻辑）。
 *
 * 更新源为仓库滚动 Release「latest」的 version.json 固定直链
 * （照 Yomari，不经 GitHub API 免限流；JSON 含 versionName / apkUrl /
 * sha256 / size / notes，CI 发布时生成）。地址为空时如实提示
 * 「未配置更新源」，不假装已是最新。
 *
 * 下载校验（2026-12-29 安全审查线A）：不再把 apkUrl 交浏览器下载，
 * App 内下载到缓存后依次校验 SHA-256（对 version.json）、包名、
 * 版本号递增、签名者与已安装包一致，全过才交系统安装器。
 * 注意 sha256 与 APK 同在可变的 latest Release 里：它防的是传输
 * 损坏/下错文件/中途被换，防不了仓库本身被攻陷（那时 sha 也能
 * 一起换）；签名者校验才是硬门槛——没有发布密钥签出的包过不了，
 * 系统安装器覆盖安装时也会再验一次签名。
 */
object UpdateCheck {
    /** 仓库 Release 版本文件直链；为空表示更新源未配置 */
    const val UPDATE_FEED_URL: String =
        "https://github.com/aaa0820/audiobook-app/releases/download/latest/version.json"

    /** 更新包下载上限（现包约 8MB，200MB 封顶防异常响应撑爆存储） */
    private const val MAX_APK_BYTES = 200L * 1024 * 1024

    sealed interface Result {
        /** 更新源未配置（仓库还没建） */
        data object NotConfigured : Result

        data class Latest(val currentVersion: String) : Result
        data class Available(
            val currentVersion: String,
            val latestVersion: String,
            val apkUrl: String?,
            val notes: String?,
            /** version.json 声明的 APK SHA-256（小写 hex）；缺失/非法为 null，不给下载 */
            val sha256: String? = null,
            val sizeBytes: Long? = null,
        ) : Result

        data class Failed(val message: String) : Result
    }

    sealed interface DownloadResult {
        /** 下载且校验全过，可交系统安装器的 APK 文件 */
        data class Verified(val file: File) : DownloadResult
        data class Failed(val message: String) : DownloadResult
    }

    suspend fun check(currentVersion: String): Result {
        if (UPDATE_FEED_URL.isBlank()) return Result.NotConfigured
        return withContext(Dispatchers.IO) {
            runCatching {
                val body = httpClient().newCall(
                    Request.Builder().url(UPDATE_FEED_URL).build(),
                ).execute().use { resp ->
                    if (!resp.isSuccessful) error("更新源返回 ${resp.code}")
                    readBounded(resp.body) ?: error("更新源返回为空")
                }
                val json = JSONObject(body)
                val latest = json.optString("versionName")
                if (latest.isEmpty()) error("更新源缺少 versionName")
                if (compareVersions(latest, currentVersion) > 0) {
                    val sha256 = validSha256(json.optString("sha256"))
                    Result.Available(
                        currentVersion = currentVersion,
                        latestVersion = latest,
                        // 无合法 sha256 不给下载入口：下下来也无从校验
                        apkUrl = sha256?.let { validApkUrl(json.optString("apkUrl")) },
                        notes = json.optString("notes").ifEmpty { null },
                        sha256 = sha256,
                        sizeBytes = json.optLong("size", 0L).takeIf { it > 0 },
                    )
                } else {
                    Result.Latest(currentVersion)
                }
            }.getOrElse { Result.Failed(it.message ?: "检查失败") }
        }
    }

    /**
     * 下载更新包并校验：SHA-256 / 包名 / 版本递增 / 签名者一致。
     * 任一不过删掉下载文件返回中文失败原因，不交安装器。
     */
    suspend fun downloadAndVerify(
        context: Context,
        available: Result.Available,
    ): DownloadResult = withContext(Dispatchers.IO) {
        val apkUrl = available.apkUrl
            ?: return@withContext DownloadResult.Failed("更新源没给可校验的下载地址")
        val expectedSha = available.sha256
            ?: return@withContext DownloadResult.Failed("更新源缺少校验信息，已停止下载")
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val part = File(dir, "audiobook-update.apk.part")
        val target = File(dir, "audiobook-update.apk")
        try {
            val actualSha = downloadToFile(apkUrl, part, available.sizeBytes)
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                part.delete()
                return@withContext DownloadResult.Failed(
                    "更新包校验没通过（文件与发布信息不一致），已删除，请稍后重试",
                )
            }
            verifyArchive(context, part)?.let { problem ->
                part.delete()
                return@withContext DownloadResult.Failed(problem)
            }
            target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            DownloadResult.Verified(target)
        } catch (e: Exception) {
            part.delete()
            DownloadResult.Failed(
                e.message?.takeIf { it.any { ch -> ch in '一'..'鿿' } }
                    ?: "更新包下载失败，检查网络后重试",
            )
        }
    }

    /** 流式下载并边下边算 SHA-256；超上限/大小与声明不符抛中文错 */
    private fun downloadToFile(url: String, dest: File, sizeBytes: Long?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        httpClient().newCall(Request.Builder().url(url).build())
            .execute().use { resp ->
                if (!resp.isSuccessful) error("下载失败（HTTP ${resp.code}）")
                val body = resp.body ?: error("下载内容为空")
                dest.outputStream().use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_APK_BYTES) {
                                error("更新包异常过大，已停止下载")
                            }
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                        }
                    }
                }
            }
        if (total == 0L) error("下载内容为空")
        if (sizeBytes != null && total != sizeBytes) {
            error("更新包大小与发布信息不一致，已停止安装")
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * 校验下载包：包名与本应用一致、versionCode 比已装新、签名者
     * 与已装包一致。返回 null=通过，否则中文失败原因。
     */
    private fun verifyArchive(context: Context, apk: File): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: return "更新包读不出来，可能已损坏，已删除"
        if (archive.packageName != context.packageName) {
            return "更新包不是本应用，已删除"
        }
        val installed = runCatching {
            pm.getPackageInfo(context.packageName, flags)
        }.getOrNull() ?: return "读不到当前版本信息，已停止安装"
        val archiveCode = versionCodeOf(archive)
        val installedCode = versionCodeOf(installed)
        if (archiveCode <= installedCode) {
            return "更新包版本不比当前新，已停止安装"
        }
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        if (!signerDigestsMatch(installedSigners, archiveSigners)) {
            return "更新包签名与当前版本不一致，已删除"
        }
        return null
    }

    private fun versionCodeOf(info: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    /** 签名证书 SHA-256 摘要集合（API 28+ signingInfo，旧版 signatures） */
    private fun signerDigests(info: android.content.pm.PackageInfo): Set<String> {
        val certs: List<ByteArray> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }
                    ?: emptyList()
            } else {
                @Suppress("DEPRECATION")
                info.signatures?.map { it.toByteArray() } ?: emptyList()
            }
        return certs.map { sha256Hex(it) }.toSet()
    }

    /** 签名者一致判定：两边都非空且有共同签名者（兼容签名轮换历史） */
    internal fun signerDigestsMatch(
        installed: Set<String>,
        archive: Set<String>,
    ): Boolean =
        installed.isNotEmpty() && archive.isNotEmpty() &&
            installed.intersect(archive).isNotEmpty()

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** 合法 SHA-256（64 位 hex）归一小写，否则 null */
    internal fun validSha256(raw: String): String? {
        val clean = raw.trim().lowercase()
        return clean.takeIf {
            it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' }
        }
    }

    /**
     * 下载地址只认 https://github.com（CI 生成口径）：更新源被篡改时
     * 不把任意 scheme/站点地址交给下载器。校验不过返回 null，
     * 界面只提示有新版、不给下载入口。重定向由 OkHttp 跟随
     * （github 跳 release 资源域），每一跳强制 https + 内网 DNS 阻断。
     */
    internal fun validApkUrl(raw: String): String? {
        val clean = raw.trim()
        val host = runCatching { java.net.URI(clean).host }.getOrNull()
            ?.lowercase() ?: return null
        return clean.takeIf {
            clean.startsWith("https://") && host == "github.com"
        }
    }

    private fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .dns(guardedDns())
        .addNetworkInterceptor { chain ->
            // 更新链路不许降级明文（version.json/APK 被中间人换掉）
            if (!chain.request().url.isHttps) {
                throw IOException("更新连接被降级到明文，已拦截")
            }
            chain.proceed(chain.request())
        }
        .build()

    /** 版本文件上限读（正常几百字节，256KB 封顶防异常响应撑内存） */
    private fun readBounded(body: okhttp3.ResponseBody?): String? {
        if (body == null) return null
        val out = java.io.ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > 256 * 1024) error("更新源返回过大")
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    /** 点分数字版本比较：1.0.10 > 1.0.9；非数字段按 0 算 */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrNull(i) ?: 0) - (pb.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }
}
