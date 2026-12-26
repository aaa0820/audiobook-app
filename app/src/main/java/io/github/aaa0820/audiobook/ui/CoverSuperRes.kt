package io.github.aaa0820.audiobook.ui

import android.content.Context
import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 封面本地超分（2026-12-26 用户拍板「借封面和超分都加」）：
 * Real-ESRGAN realesr-animevideov3 ×3（BSD-3，模型 1.25MB，插画向
 * 去噪锐边）+ ncnn 运行时，arm64 only。一本书只处理一张封面、
 * 结果缓存 WebP，几千章复用；后台 1–3s 不阻塞播放，先显锐化图、
 * 处理完换上。借不到大封面且原图短边 <600 时才跑（优先级链末端）。
 *
 * 懒加载：启动路径不加载 .so/模型，首次真要超分才 loadLibrary+读
 * assets 模型初始化；任何一步失败返回 null，调用方回退锐化图，
 * 绝不拖死播放页。native 源码 app/src/main/cpp/cover_sr.cpp，
 * 预编译 .so 在 jniLibs/arm64-v8a（CI 无 NDK 配置，不依赖 CI 编译）。
 */
internal object CoverSuperRes {
    private const val MODEL_PARAM = "models/realesr-animevideov3-x3.param"
    private const val MODEL_BIN = "models/realesr-animevideov3-x3.bin"

    /** 输入长边上限：封面 <600 短边，长边超 640 先等比缩， bound 推理耗时/内存 */
    private const val MAX_INPUT_LONG_SIDE = 640

    const val SCALE = 3

    @Volatile
    private var ready: Boolean? = null

    @Synchronized
    private fun ensureReady(context: Context): Boolean {
        ready?.let { return it }
        val ok = runCatching {
            System.loadLibrary("cover_sr")
            val param = context.assets.open(MODEL_PARAM).use { it.readBytes() }
            val bin = context.assets.open(MODEL_BIN).use { it.readBytes() }
            nativeInit(param, bin)
        }.getOrDefault(false)
        ready = ok
        return ok
    }

    /**
     * 超分一张封面位图，返回 ×3 位图；失败（无 .so/模型坏/推理错）返回 null。
     * 调用方放后台线程；内部同步串行（ncnn net 全局一份，不并发推理）。
     */
    @Synchronized
    fun upscale(context: Context, input: Bitmap): Bitmap? {
        if (!ensureReady(context)) return null
        return runCatching {
            val src = capInputSize(input)
            val w = src.width
            val h = src.height
            val pixels = IntArray(w * h)
            src.getPixels(pixels, 0, w, 0, 0, w, h)
            val rgb = ByteArray(w * h * 3)
            for (i in pixels.indices) {
                val p = pixels[i]
                rgb[i * 3] = (p ushr 16).toByte()
                rgb[i * 3 + 1] = (p ushr 8).toByte()
                rgb[i * 3 + 2] = p.toByte()
            }
            val out = nativeUpscale(rgb, w, h) ?: return null
            val outW = w * SCALE
            val outH = h * SCALE
            if (out.size != outW * outH * 3) return null
            val outPixels = IntArray(outW * outH)
            for (i in outPixels.indices) {
                val r = out[i * 3].toInt() and 0xFF
                val g = out[i * 3 + 1].toInt() and 0xFF
                val b = out[i * 3 + 2].toInt() and 0xFF
                outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            Bitmap.createBitmap(outPixels, outW, outH, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    private fun capInputSize(input: Bitmap): Bitmap {
        val longSide = max(input.width, input.height)
        if (longSide <= MAX_INPUT_LONG_SIDE) return input
        val ratio = MAX_INPUT_LONG_SIDE.toFloat() / longSide
        val w = (input.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (input.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(input, w, h, true)
    }

    private external fun nativeInit(param: ByteArray, bin: ByteArray): Boolean

    /** RGB888 输入 → RGB888 ×3 输出；失败返回 null */
    private external fun nativeUpscale(rgb: ByteArray, width: Int, height: Int): ByteArray?
}
