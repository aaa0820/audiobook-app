package io.github.aaa0820.audiobook.data

import java.io.File
import java.security.MessageDigest

/**
 * 封面增强按书缓存（仿 DetailDiskCache）：一本书一个 JSON（借封面 URL/
 * 超分文件名/负缓存），超分 WebP 同目录。一本书一张图处理一次，
 * 几千章复用；最多 200 本，单条极小、超分图约 44KB/本。
 * 调用方放 IO 线程；全部 runCatching，缓存坏了当没缓存。不进备份。
 */
class CoverEnhanceDiskCache(private val dir: File) {

    private fun hashOf(bookId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bookId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun fileFor(bookId: String): File = File(dir, "${hashOf(bookId)}.json")

    /** 超分图文件（一本书一张，文件名由 bookId 哈希定，覆盖写） */
    fun superResFile(bookId: String): File = File(dir, "${hashOf(bookId)}.webp")

    fun load(bookId: String): CoverEnhanceEntry? = runCatching {
        val file = fileFor(bookId)
        if (!file.isFile) return null
        CoverEnhanceCodec.decode(file.readText(Charsets.UTF_8))
            ?.takeIf { it.bookId == bookId }
    }.getOrNull()

    fun save(entry: CoverEnhanceEntry) {
        runCatching {
            dir.mkdirs()
            val target = fileFor(entry.bookId)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeText(CoverEnhanceCodec.encode(entry), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            prune()
        }
    }

    /** 最多留 200 本：按 JSON 修改时间删最旧，连带删其超分图 */
    private fun prune() {
        val files = dir.listFiles()
            ?.filter { it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_ENTRIES).forEach { json ->
            File(dir, json.name.removeSuffix(".json") + ".webp").delete()
            json.delete()
        }
    }

    private companion object {
        const val MAX_ENTRIES = 200
    }
}
