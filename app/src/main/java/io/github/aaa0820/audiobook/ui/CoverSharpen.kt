package io.github.aaa0820.audiobook.ui

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 小图封面锐化（零新依赖，2026-12-26 封面清晰度修复的零体积档）：
 * 部分源只有 ~290–400px 小图（听友/275/听书网/有听网无大图可拿），
 * 播放页铺到 ~912px 宽靠 GPU 双线性拉伸发糊。先软件放大 2× 再做
 * unsharp mask，补约 1/4 与超分的差距；真超分（Real-ESRGAN +2.7~4.6MB）
 * 等用户拍板，本档不引入模型/新依赖。
 *
 * 只挂播放页大封面（经典上层大图/回退原图、简洁页方形封面）与迷你胶囊
 * 预加载，列表/详情/取色不处理，避免小图缓存被锐化版污染、列表白耗 CPU。
 * 请求侧须同时 precision(INEXACT)（见 coverRequest sharpen 分支）：
 * 否则 Coil 会把放大锐化后的 580px 再精确拉到请求尺寸 1080 预放大烘进缓存，
 * 糊且占内存；INEXACT 保留 580px 交 GPU 以 FilterQuality.Medium 缩放显示。
 */
internal object CoverSharpenParams {
    /** 参数变更时递增，cacheKey 带版本+强度，旧锐化缓存自动失效不串图 */
    const val VERSION = 1

    /** 输入短边 <600px 才处理：≥600 拉到 912 差距小，锐化收益抵不过 CPU/伪影 */
    const val MAX_MIN_SIDE = 600

    /** 输入像素上限（600×600）：防细长图放大后像素爆炸（输出 4×） */
    const val MAX_INPUT_PIXELS = 360_000

    const val UPSCALE = 2

    /** unsharp 强度 0.5–0.8 区间取 0.65：再高边缘光晕/噪点明显 */
    const val AMOUNT = 0.65f

    /** 通道差阈值（0–255）：平坦区小差异不放大，避免噪点/JPEG 块被锐出来 */
    const val THRESHOLD = 4

    /** 高斯模糊半径（放大后像素，≈原图 1px） */
    const val BLUR_RADIUS = 2

    val cacheKey: String =
        "small-cover-sharpen-v$VERSION-${UPSCALE}x-a$AMOUNT-t$THRESHOLD-r$BLUR_RADIUS"

    fun shouldSharpen(width: Int, height: Int): Boolean =
        width > 0 && height > 0 &&
            min(width, height) < MAX_MIN_SIDE &&
            width.toLong() * height <= MAX_INPUT_PIXELS

    fun outputSize(width: Int, height: Int): Pair<Int, Int> =
        width * UPSCALE to height * UPSCALE
}

/**
 * unsharp mask 纯像素实现（可单测）：out = orig + amount × (orig − gaussianBlur(orig))，
 * 通道差绝对值 ≤ threshold 时原样保留。alpha 不动。
 * 模糊为可分离高斯核 [1,4,6,4,1]/16（半径 2），边缘钳制。
 */
internal fun unsharpMaskPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    amount: Float = CoverSharpenParams.AMOUNT,
    threshold: Int = CoverSharpenParams.THRESHOLD,
): IntArray {
    require(pixels.size == width * height) { "pixels size must equal width*height" }
    if (width <= 0 || height <= 0) return pixels.copyOf()
    val n = pixels.size
    // 通道拆 ByteArray（&0xFF 还原），7 字节/像素，避免多份 IntArray 占内存
    val channels = Array(3) { ByteArray(n) }
    for (i in 0 until n) {
        val p = pixels[i]
        channels[0][i] = (p ushr 16).toByte()
        channels[1][i] = (p ushr 8).toByte()
        channels[2][i] = p.toByte()
    }
    val blurred = Array(3) { c -> gaussianBlurChannel(channels[c], width, height) }
    val out = IntArray(n)
    for (i in 0 until n) {
        var rgb = 0
        for (c in 0..2) {
            val orig = channels[c][i].toInt() and 0xFF
            val diff = orig - (blurred[c][i].toInt() and 0xFF)
            val v = if (abs(diff) <= threshold) {
                orig
            } else {
                (orig + amount * diff).roundToInt().coerceIn(0, 255)
            }
            rgb = (rgb shl 8) or v
        }
        out[i] = (pixels[i] and 0xFF000000.toInt()) or rgb
    }
    return out
}

private fun gaussianBlurChannel(src: ByteArray, width: Int, height: Int): ByteArray {
    // 核 [1,4,6,4,1]/16，半径 2；先横后纵可分离，边缘钳制不黑边
    val tmp = ByteArray(src.size)
    val dst = ByteArray(src.size)
    for (y in 0 until height) {
        val row = y * width
        for (x in 0 until width) {
            var sum = 0
            for (k in -2..2) {
                val xx = (x + k).coerceIn(0, width - 1)
                sum += (src[row + xx].toInt() and 0xFF) * GAUSS_KERNEL[k + 2]
            }
            tmp[row + x] = ((sum + 8) ushr 4).toByte()
        }
    }
    for (y in 0 until height) {
        for (x in 0 until width) {
            var sum = 0
            for (k in -2..2) {
                val yy = (y + k).coerceIn(0, height - 1)
                sum += (tmp[yy * width + x].toInt() and 0xFF) * GAUSS_KERNEL[k + 2]
            }
            dst[y * width + x] = ((sum + 8) ushr 4).toByte()
        }
    }
    return dst
}

private val GAUSS_KERNEL = intArrayOf(1, 4, 6, 4, 1)

/** Coil Transformation：小图先 2× 双线性放大再 unsharp；大图原样返回不耗 CPU */
internal class SmallCoverSharpenTransformation : Transformation {
    override val cacheKey: String = CoverSharpenParams.cacheKey

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        if (!CoverSharpenParams.shouldSharpen(input.width, input.height)) return input
        var scaled: Bitmap? = null
        return try {
            val (outW, outH) = CoverSharpenParams.outputSize(input.width, input.height)
            scaled = Bitmap.createScaledBitmap(input, outW, outH, true)
            val pixels = IntArray(outW * outH)
            scaled.getPixels(pixels, 0, outW, 0, 0, outW, outH)
            val sharpened = unsharpMaskPixels(pixels, outW, outH)
            // config 兜底 ARGB_8888：硬件位图/HARDWARE config 时 createBitmap 可能抛
            val config = scaled.config?.takeIf { it != Bitmap.Config.HARDWARE }
                ?: Bitmap.Config.ARGB_8888
            Bitmap.createBitmap(sharpened, outW, outH, config)
        } catch (t: Throwable) {
            // 锐化失败（含 OOM）回退原图，绝不拖死播放页封面
            if (t is kotlinx.coroutines.CancellationException) throw t
            input
        } finally {
            // 中间放大图用完即回收；input 归 Coil 管，不回收
            scaled?.takeIf { it !== input && !it.isRecycled }?.recycle()
        }
    }
}
