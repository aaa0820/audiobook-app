package io.github.aaa0820.audiobook.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette as AndroidPalette
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.aaa0820.audiobook.data.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面动态取色（用户 2026-12-24 定）：详情页头图与播放器全屏背景随当前封面主色生成。
 *
 * 取色来源：有真实封面 coverUrl 时 Coil 加载位图 + AndroidX Palette 提取
 * （darkVibrant → vibrant → dominant）；mock/无封面时用书目 coverColor 占位底色，
 * 每本书不同色、同样走压深与过渡，方便原型阶段验证换书跟色。
 * 压深到亮度足够低保白色文字对比；换书 animateColorAsState 平滑过渡，不跳色。
 */
/** 封面主色原色（已动画）：播放器背景/弹层底/弹层点缀都从它派生，同源同过渡 */
// 取色结果按封面 URL 缓存：详情/播放器来回进不重复下载+Palette，
// 也不再每进一次跑 600ms 颜色动画拖整页重组（2026-12-24 性能修）
// 上限 64 本 LRU，防长听多书缓存无界涨
private val coverColorCache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>) = size > 64
}

@Composable
fun rememberCoverBaseColor(book: Book): Color {
    val context = LocalContext.current
    var extracted by remember(book.id) {
        mutableStateOf(book.coverUrl?.let { coverColorCache[it] })
    }
    LaunchedEffect(book.id, book.coverUrl) {
        val url = book.coverUrl ?: return@LaunchedEffect
        // 首帧先显书卡信息+目录骨架，取色延后 120ms 不抢首帧
        kotlinx.coroutines.delay(120)
        if (coverColorCache.containsKey(url)) return@LaunchedEffect
        val color = withContext(Dispatchers.IO) {
            // 取色失败（包括 Palette/Coil 抛 Error）只回退占位色，绝不崩详情/播放器
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false) // Palette 需要软件位图
                    .size(128) // 取色不需大图：解码像素 256²→128²，-75%
                    .apply { coverHeaders(book).forEach { (k, v) -> setHeader(k, v) } }
                    .build()
                val result = ImageLoader(context).execute(request) as? SuccessResult
                val bitmap = (result?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
                    ?.let { extractColor(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                null
            }
        }
        if (color != null) {
            coverColorCache[url] = color
            extracted = color
        }
    }
    val base = extracted ?: Color(book.coverColor)
    val animated by animateColorAsState(
        targetValue = base,
        animationSpec = tween(durationMillis = 600),
        label = "coverColor",
    )
    return animated
}


private fun extractColor(bitmap: Bitmap): Color? {
    val palette = AndroidPalette.from(bitmap).maximumColorCount(16).generate()
    val swatch = palette.darkVibrantSwatch
        ?: palette.vibrantSwatch
        ?: palette.dominantSwatch
        ?: return null
    return Color(swatch.rgb)
}

/** 先按 amount 压深，亮度仍高（浅色封面）再继续压，直到白字对比够 */
internal fun darkenForContrast(color: Color, amount: Float): Color {
    var result = darken(color, amount)
    var guard = 0
    while (result.luminance() > 0.16f && guard < 6) {
        result = darken(result, 0.22f)
        guard++
    }
    return result
}


internal fun lighten(color: Color, amount: Float): Color {
    val a = amount.coerceIn(0f, 1f)
    return Color(
        color.red + (1f - color.red) * a,
        color.green + (1f - color.green) * a,
        color.blue + (1f - color.blue) * a,
        color.alpha,
    )
}
