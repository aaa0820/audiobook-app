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
import coil.request.ImageRequest
import coil.request.SuccessResult
import io.github.aaa0820.audiobook.data.Book
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面动态取色（用户 2026-12-24 定）：详情页头图与播放器全屏背景随当前封面主色生成。
 *
 * 取色来源：有真实封面 coverUrl 时 Coil 加载位图 + 按面积权重取色
 * （dominant/muted 家族优先，vibrant 只在面积占比够大时才胜出；
 * 2026-12-26 用户问「封面是白的为什么是红的」——雪中悍刀行主体白/浅灰，
 * 只有小面积红色印章，旧 vibrant 优先把 0.3% 的强红当主色，目录整屏深红）；
 * mock/无封面时用书目 coverColor 占位底色，取色失败回退深灰，
 * 每本书不同色、同样走压深与过渡，方便原型阶段验证换书跟色。
 * 压深到亮度足够低保白色文字对比；换书 animateColorAsState 平滑过渡，不跳色。
 */
/** 封面主色原色（已动画）：播放器背景/弹层底/弹层点缀都从它派生，同源同过渡 */
// 取色结果按封面 URL 缓存：详情/播放器来回进不重复下载+Palette，
// 也不再每进一次跑 600ms 颜色动画拖整页重组（2026-12-24 性能修）
// 上限 64 本 LRU，防长听多书缓存无界涨
private val coverColorCache = object : LinkedHashMap<String, List<Color>>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Color>>) = size > 64
}

@Composable
fun rememberCoverBaseColor(book: Book): Color = rememberCoverColors(book).first()

/**
 * 封面多色（2026-12-26 用户看录屏「稍微有点渐变」）：主色+次色共 3 色，
 * 简洁页背景做低饱和多段渐变（左上青绿/右上粉红/下方棕紫一类），
 * 不是单色平涂；每色独立 450ms 动画，换书整组平滑过渡。
 */
@Composable
fun rememberCoverColors(book: Book): List<Color> {
    val context = LocalContext.current
    var extracted by remember(book.id) {
        mutableStateOf<List<Color>?>(book.coverUrl?.let { coverColorCache[it] })
    }
    var extractFailed by remember(book.id, book.coverUrl) { mutableStateOf(false) }
    LaunchedEffect(book.id, book.coverUrl) {
        val url = book.coverUrl ?: return@LaunchedEffect
        // 首帧先显书卡信息+目录骨架，取色延后 120ms 不抢首帧
        kotlinx.coroutines.delay(120)
        // 缓存已被详情/播放器另一处填好时同步到本处，别停在占位色等重进
        coverColorCache[url]?.let { extracted = it; return@LaunchedEffect }
        val color = withContext(Dispatchers.IO) {
            // 取色失败（包括 Palette/Coil 抛 Error）只回退占位色，绝不崩详情/播放器
            try {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false) // Palette 需要软件位图
                    .size(128) // 取色不需大图：解码像素 256²→128²，-75%
                    .apply { coverHeaders(book).forEach { (k, v) -> setHeader(k, v) } }
                    .build()
                val result = coil.Coil.imageLoader(context).execute(request) as? SuccessResult
                val bitmap = (result?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                bitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
                    ?.let { extractColors(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                null
            }
        }
        if (color != null) {
            coverColorCache[url] = color
            extracted = color
        } else {
            extractFailed = true
        }
    }
    val base = extracted ?: deriveCoverColors(
        if (extractFailed) DynamicColorFallback else Palette.placeholderColor(book.coverColor),
    )
    val c0 by animateColorAsState(base[0], tween(durationMillis = 450), label = "coverColor0")
    val c1 by animateColorAsState(base[1], tween(durationMillis = 450), label = "coverColor1")
    val c2 by animateColorAsState(base[2], tween(durationMillis = 450), label = "coverColor2")
    return listOf(c0, c1, c2)
}


private fun extractColors(bitmap: Bitmap): List<Color>? {
    // 步长采样约 64×64 个像素做面积统计，取色不需全图
    val stepX = maxOf(1, bitmap.width / 64)
    val stepY = maxOf(1, bitmap.height / 64)
    val pixels = ArrayList<Color>(4096)
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val argb = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(argb) > 128) pixels += Color(argb)
            x += stepX
        }
        y += stepY
    }
    if (pixels.isEmpty()) return null
    return pickCoverColors(pixels)
}

/**
 * 按面积权重取色（2026-12-26 修「白封面取成红」）：
 * 像素先按颜色家族聚合（中性灰分浅/中/深，有彩色按 12 个色相桶分明暗），
 * 家族色 = 面积加权平均，主色 = 面积分最高者——dominant/muted 优先。
 * 鲜艳色只在面积占比 ≥8% 时才有饱和度加成（最多 +40% 分），
 * 小面积高饱和（印章/logo）面积分太低，永远压不过主体色。
 * 次色要求面积 ≥4%（高饱和 >0.55 的要 ≥6%），且与已选色可区分；
 * 不够 3 色时由主色派生（灰封面只变明度）。
 * 浅色封面主色即浅灰家族，下游压暗成灰调，不会变红。
 */
internal fun pickCoverColors(pixels: List<Color>): List<Color> {
    if (pixels.isEmpty()) return deriveCoverColors(DynamicColorFallback)
    // key: 中性 0/1/2（浅/中/深）；有彩 10 + 色相桶*2 + 明暗
    val families = HashMap<Int, DoubleArray>() // [count, sumR, sumG, sumB]
    for (pixel in pixels) {
        val (h, s, v) = rgbToHsv(pixel)
        val key = if (s < 0.18f) {
            when { v > 0.65f -> 0; v > 0.32f -> 1; else -> 2 }
        } else {
            10 + (h / 30f).toInt().coerceIn(0, 11) * 2 + if (v > 0.55f) 1 else 0
        }
        val acc = families.getOrPut(key) { DoubleArray(4) }
        acc[0] += 1.0; acc[1] += pixel.red; acc[2] += pixel.green; acc[3] += pixel.blue
    }
    val total = pixels.size.toDouble()
    data class Family(val color: Color, val share: Float, val score: Float)
    val ranked = families.values.map { acc ->
        val n = acc[0]
        val color = Color(
            (acc[1] / n).toFloat(), (acc[2] / n).toFloat(), (acc[3] / n).toFloat(),
        )
        val share = (n / total).toFloat()
        val sat = rgbToHsv(color).second
        // 饱和度加成只给面积够大的家族：vibrant 面积大才配当主色
        val score = if (share >= 0.08f) share * (1f + 0.5f * minOf(sat, 0.8f)) else share
        Family(color, share, score)
    }.sortedByDescending { it.score }

    val picked = mutableListOf(ranked.first().color)
    for (family in ranked.drop(1)) {
        if (picked.size == 3) break
        if (family.share < 0.04f) continue // 小面积色不进渐变（印章/logo）
        val (_, sat, value) = rgbToHsv(family.color)
        if (sat > 0.55f && family.share < 0.06f) continue // 小面积高饱和更严
        val distinct = picked.all { existing ->
            val (_, eSat, eValue) = rgbToHsv(existing)
            if (sat < 0.18f && eSat < 0.18f) {
                // 两个中性灰色相无意义，只看明度差
                kotlin.math.abs(value - eValue) > 0.22f
            } else {
                hueDistance(existing, family.color) > 25f ||
                    kotlin.math.abs(value - eValue) > 0.25f
            }
        }
        if (distinct) picked += family.color
    }
    return if (picked.size == 3) picked else deriveCoverColors(picked.first(), picked)
}

private fun hueDistance(a: Color, b: Color): Float {
    val d = kotlin.math.abs(rgbToHsv(a).first - rgbToHsv(b).first) % 360f
    return minOf(d, 360f - d)
}

/** 只有一色时派生次色：色相 ±40°（灰封面只变明度，不硬造色相），凑满 3 色 */
internal fun deriveCoverColors(base: Color, existing: List<Color> = listOf(base)): List<Color> {
    val (h, s, v) = rgbToHsv(base)
    val derived = if (s < 0.12f) listOf(
        hsvToRgb(h, s, (v * 1.18f).coerceAtMost(0.85f)),
        hsvToRgb(h, s, (v * 0.78f).coerceAtLeast(0.10f)),
    ) else listOf(
        hsvToRgb((h + 40f) % 360f, s * 0.85f, v),
        hsvToRgb((h + 320f) % 360f, s * 0.9f, v * 0.9f),
    )
    return (existing + derived).take(3)
}

/**
 * 渐变色标（录屏实测低饱和多色；2026-12-27 用户两图「紫封面背景灰褐、
 * 蓝封面背景灰」——压太灰色相跟不上，适度放开）：
 * 饱和度压到原色 70%、上限 0.36，明度钳 0.32–0.46（次色错开明度拉开层次），
 * 亮度封顶 0.10 保白字对比 ≥5；色相明显跟随封面但不鲜艳，几百章耐看。
 */
internal fun dynamicGradientColor(base: Color, index: Int): Color {
    val (h, s, v) = rgbToHsv(base)
    val sat = minOf(s * 0.70f, 0.36f)
    val valueOffset = when (index) { 0 -> -0.02f; 1 -> 0.04f; else -> -0.05f }
    var result = hsvToRgb(h, sat, (v + valueOffset).coerceIn(0.32f, 0.46f))
    var guard = 0
    while (result.luminance() > 0.10f && guard < 6) {
        result = darken(result, 0.15f); guard++
    }
    return result
}

/**
 * 渐变三色标整组生成（2026-12-28 用户问「颜色对吗」实测：蓝封面色相
 * 213°跟对了，但第三色标取到封面黑色区、饱和度仅 0.03，渐变中段
 * 一条灰带）。主色有彩（饱和度≥0.40）时，中性次色（<0.18）染主色相、
 * 按主色饱和度 55% 给色，不再出灰带；整封面中性（白封面）不硬造色相。
 */
internal fun dynamicGradientColors(bases: List<Color>): List<Color> {
    val anchor = bases.maxByOrNull { rgbToHsv(it).second } ?: return emptyList()
    val (anchorHue, anchorSat, _) = rgbToHsv(anchor)
    return bases.mapIndexed { index, base ->
        val (h, s, v) = rgbToHsv(base)
        val effective = when {
            // 整封面近中性（白封面，锚点饱和度<0.40）：不硬造色相，
            // 整组压饱和保持灰调（深蓝灰色标也不冒色）
            anchorSat < 0.40f -> hsvToRgb(h, minOf(s, 0.25f), v)
            s < 0.18f -> hsvToRgb(anchorHue, anchorSat * 0.55f, v.coerceAtLeast(0.30f))
            else -> base
        }
        dynamicGradientColor(effective, index)
    }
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

/** 取色失败回退深灰（固定深色基调不变） */
internal val DynamicColorFallback get() = Palette.DynamicFallback

/**
 * 简洁页背景色（2026-12-26 用户点醒：听书同一封面看几百章，不能按音乐 App
 * 每首歌换一屏鲜艳色）。深 neutral 为主，封面色只作低饱和晕染：
 * 饱和度压到原色 70% 且上限 0.36（2026-12-27 由 0.18 放开、12-28 再微放：紫/蓝封面
 * 背景灰褐跟不上色相），明度钳 0.18–0.34；色相跟随但整屏不鲜艳，
 * 白字对比度远超 4.5。
 */
internal fun dynamicBackgroundColor(base: Color): Color {
    val (h, s, v) = rgbToHsv(base)
    val sat = minOf(s * 0.70f, 0.36f)
    var result = hsvToRgb(h, sat, v.coerceIn(0.18f, 0.34f))
    var guard = 0
    while (result.luminance() > 0.07f && guard < 6) {
        result = darken(result, 0.15f); guard++
    }
    return result
}

/**
 * 动态强调色：只给小元素（进度已播段/选中小点/倍速角标），用量克制。
 * 饱和度压到原色 55%、钳 0.18–0.38（不再提饱和），明度钳 0.68–0.84，
 * 再提亮到与背景对比度 ≥3.2；播放键/图标保持白色不染色。
 * 灰封面不硬造色相，保持中性灰白。
 */
internal fun dynamicAccentColor(base: Color, background: Color): Color {
    val (h, s, v) = rgbToHsv(base)
    // 中性/浅灰封面（s<0.15）不抬饱和，强调色保持灰调，不给白封面硬染
    val sat = if (s < 0.15f) s else (s * 0.55f).coerceIn(0.18f, 0.38f)
    var result = hsvToRgb(h, sat, v.coerceIn(0.68f, 0.84f))
    var guard = 0
    while (contrastRatio(result, background) < 3.2f && guard < 8) {
        result = lighten(result, 0.10f)
        guard++
    }
    return result
}

/**
 * 简洁页目录弹层底色（2026-12-26 用户图「目录跟随封面」）：
 * 主色已按面积取（白封面主色是浅灰，目录出灰调不是印章红），
 * 封面色压深、低饱和耐看口径同背景，但比背景实一档让弹层分层——
 * 饱和度压到原色 85%、上限 0.62，明度钳 0.34–0.46，亮度封顶 0.08 保白字对比 ≥6。
 */
internal fun dynamicDirectoryColor(base: Color): Color {
    val (h, s, v) = rgbToHsv(base)
    val sat = minOf(s * 0.85f, 0.62f)
    var result = hsvToRgb(h, sat, v.coerceIn(0.34f, 0.46f))
    var guard = 0
    while (result.luminance() > 0.08f && guard < 6) {
        result = darken(result, 0.15f); guard++
    }
    return result
}

/** 目录当前集卡片：同色系略亮一档（照图圆角高亮卡） */
internal fun dynamicDirectoryCardColor(directory: Color): Color = lighten(directory, 0.16f)

/** WCAG 对比度（相对亮度比） */
internal fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun rgbToHsv(color: Color): Triple<Float, Float, Float> {
    val max = maxOf(color.red, color.green, color.blue)
    val min = minOf(color.red, color.green, color.blue)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == color.red -> (60f * ((color.green - color.blue) / delta) + 360f) % 360f
        max == color.green -> 60f * ((color.blue - color.red) / delta) + 120f
        else -> 60f * ((color.red - color.green) / delta) + 240f
    }
    val sat = if (max == 0f) 0f else delta / max
    return Triple(hue, sat, max)
}

private fun hsvToRgb(h: Float, s: Float, v: Float): Color {
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(r + m, g + m, b + m)
}
