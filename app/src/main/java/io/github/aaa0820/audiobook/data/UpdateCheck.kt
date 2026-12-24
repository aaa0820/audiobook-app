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
                    resp.body?.string() ?: error("更新源返回为空")
                }
                val json = JSONObject(body)
                val latest = json.optString("versionName")
                if (latest.isEmpty()) error("更新源缺少 versionName")
                if (compareVersions(latest, currentVersion) > 0) {
                    Result.Available(
                        currentVersion = currentVersion,
                        latestVersion = latest,
                        apkUrl = json.optString("apkUrl").ifEmpty { null },
                        notes = json.optString("notes").ifEmpty { null },
                    )
                } else {
                    Result.Latest(currentVersion)
                }
            }.getOrElse { Result.Failed(it.message ?: "检查失败") }
        }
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
