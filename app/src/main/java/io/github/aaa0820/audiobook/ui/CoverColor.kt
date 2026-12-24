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
@Composable
fun rememberCoverColor(book: Book, darkenAmount: Float): Color =
    darkenForContrast(rememberCoverBaseColor(book), darkenAmount)

/** 封面主色原色（已动画）：播放器背景/弹层底/弹层点缀都从它派生，同源同过渡 */
// 取色结果按封面 URL 缓存：详情/播放器来回进不重复下载+Palette，
// 也不再每进一次跑 600ms 颜色动画拖整页重组（2026-12-24 性能修）
private val coverColorCache = mutableMapOf<String, Color>()

@Composable
fun rememberCoverBaseColor(book: Book): Color {
    val context = LocalContext.current
    var extracted by remember(book.id) {
        mutableStateOf(book.coverUrl?.let { coverColorCache[it] })
    }
    LaunchedEffect(book.id, book.coverUrl) {
        val url = book.coverUrl ?: return@LaunchedEffect
        if (coverColorCache.containsKey(url)) return@LaunchedEffect
        val color = withContext(Dispatchers.IO) {
            // 取色失败（包括 Palette/Coil 抛 Error）只回退占位色，绝不崩详情/播放器
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false) // Palette 需要软件位图
                    .size(256)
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

/** 点缀色：封面主色略压深，白底上可读（目录下划线、立即播放按钮、正在播放字） */
@Composable
fun rememberCoverAccent(book: Book): Color = rememberCoverColor(book, darkenAmount = 0.18f)

/**
 * 向白色插值提亮：从已动画的封面主色派生同色系浅色（播放器弹层开关/选中态），
 * 与背景同源、换书时随背景一起平滑过渡，不再单独取色以免两处过渡不一致。
 */
internal fun lighten(color: Color, amount: Float): Color {
    val f = amount.coerceIn(0f, 1f)
    return Color(
        red = color.red + (1f - color.red) * f,
        green = color.green + (1f - color.green) * f,
        blue = color.blue + (1f - color.blue) * f,
        alpha = color.alpha,
    )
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
