package io.github.aaa0820.audiobook.source

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * ctx 加密垫片（md5/sha256/base64/aesEcbDecrypt/desDecrypt），纯 JVM 实现可单测。
 * 口径与 tools/yqp-harness.js 一致：文本 UTF-8、hex 小写、密文 base64、
 * AES key 按 UTF-8 字节补零/截断到 16/24/32、DES key 补零/截断到 8，
 * 均为 ECB + PKCS5Padding（等同 PKCS7）。
 *
 * Base64 自带实现：minSdk 23 上没有 java.util.Base64（API 26+），
 * android.util.Base64 又进不了单测。
 */
object SourceCrypto {

    fun md5(text: String): String = digestHex("MD5", text)

    fun sha256(text: String): String = digestHex("SHA-256", text)

    private fun digestHex(algorithm: String, text: String): String {
        val bytes = MessageDigest.getInstance(algorithm).digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun base64Encode(text: String): String = encodeBase64(text.toByteArray(Charsets.UTF_8))

    fun base64Decode(text: String): String = String(decodeBase64(text), Charsets.UTF_8)

    fun aesEcbDecrypt(cipherBase64: String, key: String): String {
        val keyBytes = fitKey(key.toByteArray(Charsets.UTF_8), aesKeySize(key.toByteArray(Charsets.UTF_8).size))
        val plain = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        }.doFinal(decodeBase64(cipherBase64))
        return String(plain, Charsets.UTF_8)
    }

    fun aesEcbEncrypt(plainText: String, key: String): String {
        val rawKey = key.toByteArray(Charsets.UTF_8)
        val keyBytes = fitKey(rawKey, aesKeySize(rawKey.size))
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        }.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return encodeBase64(cipher)
    }

    fun desDecrypt(cipherBase64: String, key: String): String {
        val keyBytes = fitKey(key.toByteArray(Charsets.UTF_8), 8)
        val plain = Cipher.getInstance("DES/ECB/PKCS5Padding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
        }.doFinal(decodeBase64(cipherBase64))
        return String(plain, Charsets.UTF_8)
    }

    fun desEncrypt(plainText: String, key: String): String {
        val keyBytes = fitKey(key.toByteArray(Charsets.UTF_8), 8)
        val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
        }.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return encodeBase64(cipher)
    }

    private fun aesKeySize(rawSize: Int): Int = when {
        rawSize <= 16 -> 16
        rawSize <= 24 -> 24
        else -> 32
    }

    /** 补零到目标长度，超长截断（与 harness Buffer.alloc + copy 同口径） */
    private fun fitKey(raw: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        raw.copyInto(out, 0, 0, minOf(raw.size, size))
        return out
    }

    /* ---------------- Base64（标准字母表，解码容忍空白/URL 安全字符/缺 padding） ---------------- */

    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encodeBase64(data: ByteArray): String {
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i + 3 <= data.size) {
            val v = ((data[i].toInt() and 0xFF) shl 16) or
                ((data[i + 1].toInt() and 0xFF) shl 8) or
                (data[i + 2].toInt() and 0xFF)
            sb.append(ALPHABET[(v shr 18) and 0x3F])
            sb.append(ALPHABET[(v shr 12) and 0x3F])
            sb.append(ALPHABET[(v shr 6) and 0x3F])
            sb.append(ALPHABET[v and 0x3F])
            i += 3
        }
        when (data.size - i) {
            1 -> {
                val v = (data[i].toInt() and 0xFF) shl 16
                sb.append(ALPHABET[(v shr 18) and 0x3F])
                sb.append(ALPHABET[(v shr 12) and 0x3F])
                sb.append("==")
            }
            2 -> {
                val v = ((data[i].toInt() and 0xFF) shl 16) or ((data[i + 1].toInt() and 0xFF) shl 8)
                sb.append(ALPHABET[(v shr 18) and 0x3F])
                sb.append(ALPHABET[(v shr 12) and 0x3F])
                sb.append(ALPHABET[(v shr 6) and 0x3F])
                sb.append('=')
            }
        }
        return sb.toString()
    }

    fun decodeBase64(text: String): ByteArray {
        val clean = text.filter { !it.isWhitespace() }
            .replace('-', '+').replace('_', '/')
            .trimEnd('=')
        if (clean.isEmpty()) return ByteArray(0)
        val out = mutableListOf<Byte>()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val value = ALPHABET.indexOf(c)
            if (value < 0) throw IllegalArgumentException("base64 含非法字符：$c")
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out += ((buffer shr bits) and 0xFF).toByte()
            }
        }
        return ByteArray(out.size) { out[it] }
    }
}
