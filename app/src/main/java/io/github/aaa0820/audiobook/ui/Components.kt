package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.cleanBookTitle
import io.github.aaa0820.audiobook.data.cleanPersonName

/** 封面请求头：图床防盗链常按 UA/Referer 拦默认 okhttp 请求（真机部分封面深色占位根因） */
internal fun coverHeaders(book: Book): Map<String, String> {
    val cover = book.coverUrl.orEmpty()
    val referer = when {
        book.bookUrl.startsWith("http") -> book.bookUrl
        cover.startsWith("http") -> cover.substringBefore('/', cover) + "//" +
            cover.substringAfter("://").substringBefore('/') + "/"
        else -> ""
    }
    return buildMap {
        put("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
        put("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        if (referer.isNotEmpty()) put("Referer", referer)
    }
}

/**
 * [sharpen] 只给播放页大封面与迷你胶囊预加载：小图 2× 放大+unsharp
 * （见 CoverSharpen），且必须 precision(INEXACT)——否则 Coil 把锐化后
 * ~580px 精确预放大到请求尺寸 1080 烘进缓存，糊且占内存（预加载与播放页
 * 同请求形状才能命中同一缓存条目）。列表/详情/取色不挂，不污染小图缓存。
 */
internal fun coverRequest(
    context: android.content.Context,
    book: Book,
    url: String,
    attempt: Int,
    sizePx: Int = 0,
    sharpen: Boolean = false,
): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .apply {
            coverHeaders(book).forEach { (k, v) -> setHeader(k, v) }
            if (sizePx > 0) size(sizePx, sizePx)
            if (sharpen) {
                transformations(SmallCoverSharpenTransformation())
                precision(Precision.INEXACT)
            }
            // 重试绕开失败缓存（Coil 会缓存失败结果，不绕开重试永远同一张坏图）
            if (attempt > 0) {
                memoryCachePolicy(CachePolicy.DISABLED)
                diskCachePolicy(CachePolicy.DISABLED)
            }
        }
        .build()

/**
 * 封面：带请求头加载、失败自动重试 2 次；占位浅色 + 书名首字，不再深色空块。
 * [upgrade] 只给详情页大封面（104×148dp 需 ~444px）：先升大图 URL 解码 444，
 * 失败回退原图再重试；列表小封面不升，避免整页流量/解码浪费。
 * 升大图与播放页同 URL，详情看过后进播放页直接命中磁盘缓存。
 */
@Composable
fun Cover(
    book: Book,
    width: Dp,
    height: Dp,
    titleSize: Int = 14,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    upgrade: Boolean = false,
    // 默认不报读：列表/详情封面旁都有书名文字，报读标题会重复一遍；
    // 只有迷你胶囊那种无文字入口才传书名作标签
    contentDescription: String? = null,
) {
    Box(
        modifier
            .then(if (width.value > 0f) Modifier.size(width, height) else Modifier)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Palette.Surface2),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            book.title.trim().take(1).ifEmpty { "听" },
            color = Palette.Muted,
            fontSize = (if (titleSize > 0) titleSize + 6 else 18).sp,
            fontWeight = FontWeight.Bold,
        )
        if (book.coverUrl != null) {
            val context = LocalContext.current
            // key 带 bookUrl：同封面 URL 换源时 Referer 头不同，旧请求不能复用
            var attempt by remember(book.coverUrl, book.bookUrl, upgrade) { mutableIntStateOf(0) }
            key(attempt) {
                AsyncImage(
                    model = remember(book.coverUrl, book.bookUrl, attempt, upgrade) {
                        if (upgrade && attempt == 0) {
                            // 详情 104×148dp × 密度 3 ≈ 312×444px，解码上限 444
                            coverRequest(context, book, upgradeCoverUrl(book.coverUrl), 0, sizePx = 444)
                        } else if (upgrade) {
                            // 升大图失败回退原图（attempt-1：首次回退走缓存、再失败绕缓存）
                            coverRequest(context, book, book.coverUrl, attempt - 1)
                        } else {
                            coverRequest(context, book, book.coverUrl, attempt)
                        }
                    },
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    // 列表只重试 1 次（第 2 次与第 1 次同为绕缓存同请求，纯浪费流量）；
                    // 详情升大图需 2 次：升大图->原图->绕缓存
                    onError = { if (attempt < if (upgrade) 2 else 1) attempt++ },
                )
            }
        }
    }
}

/** 顶部只保留一个胶囊：搜索入口 */
@Composable
fun SearchCapsule(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text("搜索有声书...", color = Palette.Muted, fontSize = 12.sp)
    }
}

@Composable
fun SectionHead(title: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = Palette.Muted, fontSize = 12.sp)
    }
}

/** 作者/演播分开标注，空字段不留分隔符（作者空时不再出现「· 三体宇宙 演播」） */
internal fun bookSubLine(author: String, narrator: String): String {
    val a = cleanPersonName(author)
    val n = cleanPersonName(narrator)
    return listOfNotNull(
        a.takeIf { it.isNotEmpty() }?.let { "$it 著" },
        n.takeIf { it.isNotEmpty() && it != a }?.let { "$it 演播" },
    ).joinToString(" · ")
}

/** 书目行：封面 + 书名 + 一行信息，靠留白和细线分层，不堆卡片 */


/** 三列网格书卡：封面 + 书名 + 作者演播小字（搜索结果/聚合分组共用） */
@Composable
fun BookGridRow(books: List<Book>, bottomSpacer: androidx.compose.ui.unit.Dp = 16.dp, onClick: (Book) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        books.forEach { book ->
            // key 按书 id：行内换书时封面重试状态不串到下一本
            val cardModifier = Modifier.weight(1f)
            key(book.id) {
            Column(
                cardModifier
                    .semantics { role = Role.Button }
                    .clickable { onClick(book) },
            ) {
                Cover(
                    book, 0.dp, 0.dp, titleSize = 15,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    remember(book.title) { cleanBookTitle(book.title) },
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp,
                    modifier = Modifier.height(36.dp),
                )
                val sub = remember(book.author, book.narrator) { bookSubLine(book.author, book.narrator) }
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        sub, color = Palette.Muted, fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            }
        }
        repeat(3 - books.size) { Spacer(Modifier.weight(1f)) }
    }
    Spacer(Modifier.height(bottomSpacer))
}

/** 「我的」子页头：返回 + 标题居中 + 右侧动作（等级页「规则」、成就页分享图标） */
@androidx.compose.runtime.Composable
fun SubPageHead(
    title: String,
    onBack: () -> Unit,
    trailing: @androidx.compose.runtime.Composable () -> Unit = {},
) {
    Row(
        // 最小高度而非固定高度：系统大字体时标题/右侧文字不被裁
        Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(999.dp))
                .semantics { role = Role.Button }.clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                androidx.compose.material.icons.Icons.Rounded.ArrowBackIosNew,
                contentDescription = "返回", tint = Palette.Text,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            title, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        // 右侧动作自适应宽度（最小 48dp 与返回键对称）：「规则」等两字不再被 40dp 框挤成竖排截断
        Box(
            Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) { trailing() }
    }
}

/**
 * 假账号头像：等级头像框（框色随等级深色）+ 自定义头像图；
 * 无图时昵称首字 + 自选底色。图只存本机私有目录（AvatarImage）。
 */
@androidx.compose.runtime.Composable
fun Avatar(
    nickname: String,
    avatarColor: Long,
    level: io.github.aaa0820.audiobook.data.LevelDef,
    size: Dp,
    avatarFile: java.io.File? = null,
) {
    Box(
        Modifier.size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color(level.colorDeep))
            .padding(2.5.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Palette.placeholderColor(avatarColor)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            nickname.take(1).ifEmpty { "听" },
            // 占位底色可被备份带入任意色：浅底深字、深底白字
            color = if (Palette.placeholderColor(avatarColor).luminance() > 0.35f) {
                Palette.Text
            } else {
                Color.White
            },
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
        )
        if (avatarFile != null) {
            AsyncImage(
                model = avatarFile,
                contentDescription = "头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

