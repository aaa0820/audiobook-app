package io.github.aaa0820.audiobook.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 检查更新（用户 2026-12-24 定入口先留真逻辑）。
 *
 * 更新源为仓库滚动 Release「latest」的 version.json 固定直链
 * （照 Yomari，不经 GitHub API 免限流；JSON 含 versionName / apkUrl / notes，
 * CI 发布时生成）。地址为空时如实提示「未配置更新源」，不假装已是最新。
 */
object UpdateCheck {
    /** 仓库 Release 版本文件直链；为空表示更新源未配置 */
    const val UPDATE_FEED_URL: String =
        "https://github.com/aaa0820/audiobook-app/releases/download/latest/version.json"

    sealed interface Result {
        /** 更新源未配置（仓库还没建） */
        data object NotConfigured : Result

        data class Latest(val currentVersion: String) : Result
        data class Available(
            val currentVersion: String,
            val latestVersion: String,
            val apkUrl: String?,
            val notes: String?,
        ) : Result

        data class Failed(val message: String) : Result
    }

    suspend fun check(currentVersion: String): Result {
        if (UPDATE_FEED_URL.isBlank()) return Result.NotConfigured
        return withContext(Dispatchers.IO) {
            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(10, TimeUnit.SECONDS)
                    .build()
                val body = client.newCall(
                    Request.Builder().url(UPDATE_FEED_URL).build(),
                ).execute().use { resp ->
                    if (!resp.isSuccessful) error("更新源返回 ${resp.code}")
                    readBounded(resp.body) ?: error("更新源返回为空")
                }
                val json = JSONObject(body)
                val latest = json.optString("versionName")
                if (latest.isEmpty()) error("更新源缺少 versionName")
                if (compareVersions(latest, currentVersion) > 0) {
                    Result.Available(
                        currentVersion = currentVersion,
                        latestVersion = latest,
                        apkUrl = validApkUrl(json.optString("apkUrl")),
                        notes = json.optString("notes").ifEmpty { null },
                    )
                } else {
                    Result.Latest(currentVersion)
                }
            }.getOrElse { Result.Failed(it.message ?: "检查失败") }
        }
    }

    /**
     * 下载地址只认 https://github.com（CI 生成口径）：更新源被篡改时
     * 不把任意 scheme/站点地址交给系统打开。校验不过返回 null，
     * 界面只提示有新版、不给下载入口。
     */
    internal fun validApkUrl(raw: String): String? {
        val clean = raw.trim()
        val host = runCatching { java.net.URI(clean).host }.getOrNull()
            ?.lowercase() ?: return null
        return clean.takeIf {
            clean.startsWith("https://") && host == "github.com"
        }
    }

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
