package io.github.aaa0820.audiobook.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * 自定义头像图（2026-12-25 用户「可以换头像」）：系统相册选图后
 * 中心裁方形、压到 512px JPEG，存 App 私有目录 filesDir/avatar/，
 * 账号只存文件名（AccountState.avatarImage），重启保留。
 * 图片只存本机、不联网；进备份时以 base64 随账号一起导出（见 Backup）。
 */

/** 中心裁方形区域（纯函数，可单测） */
data class CropSquare(val left: Int, val top: Int, val size: Int)

fun centerCropSquare(width: Int, height: Int): CropSquare {
    val size = minOf(width, height).coerceAtLeast(1)
    return CropSquare((width - size) / 2, (height - size) / 2, size)
}

/** 解码采样倍数：长边压到约 target*2 以内再精裁（纯函数，可单测） */
fun avatarSampleSize(width: Int, height: Int, target: Int = 512): Int {
    var sample = 1
    var w = width
    var h = height
    while (w / 2 >= target && h / 2 >= target) {
        w /= 2
        h /= 2
        sample *= 2
    }
    return sample
}

object AvatarImage {
    private const val DIR = "avatar"
    private const val TARGET_PX = 512

    /** 账号存的文件名 -> 私有目录文件；空名/文件不存在返回 null（回退首字头像） */
    fun file(context: Context, name: String): File? {
        if (name.isBlank()) return null
        // 只认文件名本身，防路径穿越（备份导入的旧值也走这里）
        val f = File(File(context.filesDir, DIR), File(name).name)
        return f.takeIf { it.isFile && it.length() > 0 }
    }

    fun delete(context: Context, name: String) {
        if (name.isBlank()) return
        runCatching { File(File(context.filesDir, DIR), File(name).name).delete() }
    }

    /**
     * 从相册 Uri 读图：EXIF 转正 -> 中心裁方形 -> 缩到 512 -> JPEG 落盘。
     * 成功返回新文件名，失败返回 null（调用方保留旧头像并提示）。
     */
    fun saveFromUri(context: Context, uri: Uri): String? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = avatarSampleSize(bounds.outWidth, bounds.outHeight, TARGET_PX)
        }
        var bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        bmp = applyExifOrientation(context, uri, bmp)
        val crop = centerCropSquare(bmp.width, bmp.height)
        var square = Bitmap.createBitmap(bmp, crop.left, crop.top, crop.size, crop.size)
        if (square.width > TARGET_PX) {
            square = Bitmap.createScaledBitmap(square, TARGET_PX, TARGET_PX, true)
        }
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val name = "avatar_${System.currentTimeMillis()}.jpg"
        val tmp = File(dir, "$name.tmp")
        FileOutputStream(tmp).use { out ->
            if (!square.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                tmp.delete()
                return null
            }
        }
        if (!tmp.renameTo(File(dir, name))) {
            tmp.delete()
            return null
        }
        name
    }.getOrNull()

    /** 备份恢复：把备份里的头像 JPEG 字节写回私有目录，返回新文件名 */
    fun saveBytes(context: Context, bytes: ByteArray): String? {
        // 头像是 512px JPEG（几十 KB）：超 2MB/边长超 4096 视为坏备份
        if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return null
        // 先验是真图片再落盘，坏备份不覆盖现有头像
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 ||
            bounds.outWidth > 4096 || bounds.outHeight > 4096
        ) {
            return null
        }
        return runCatching {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val name = "avatar_${System.currentTimeMillis()}.jpg"
            File(dir, name).writeBytes(bytes)
            name
        }.getOrNull()
    }

    /** 相册照片常带 EXIF 方向，不转正头像会躺倒；API 24 以下跳过（minSdk 23） */
    private fun applyExifOrientation(context: Context, uri: Uri, bmp: Bitmap): Bitmap {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return bmp
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: return bmp
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bmp
        }
        return runCatching {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        }.getOrDefault(bmp)
    }
}
