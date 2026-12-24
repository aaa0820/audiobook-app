package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.Book

/** 封面：有真实封面图用 Coil 加载；原型纯色占位 + 书名，无渐变 */
@Composable
fun Cover(book: Book, width: Dp, height: Dp, titleSize: Int = 14, modifier: Modifier = Modifier) {
    Box(
        modifier
            .then(if (width.value > 0f) Modifier.size(width, height) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(book.coverColor)),
    ) {
        if (book.coverUrl != null) {
            AsyncImage(
                model = book.coverUrl,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            Column(Modifier.padding(9.dp)) {
                Text(
                    book.title,
                    color = Color.White,
                    fontSize = titleSize.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (titleSize * 1.3).sp,
                )
                Spacer(Modifier.weight(1f))
                Text(book.author, color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp)
            }
        }
    }
}

/** 顶部只保留一个胶囊：搜索入口 */
@Composable
fun SearchCapsule(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text("搜书名、作者、演播者", color = Palette.Muted, fontSize = 13.sp)
    }
}

@Composable
fun SectionHead(title: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = Palette.Muted, fontSize = 12.sp)
    }
}

/** 作者/演播分开标注，空字段不留分隔符（作者空时不再出现「· 三体宇宙 演播」） */
internal fun bookSubLine(author: String, narrator: String): String =
    listOfNotNull(
        author.trim().takeIf { it.isNotEmpty() }?.let { "$it 著" },
        narrator.trim().takeIf { it.isNotEmpty() }?.let { "$it 演播" },
    ).joinToString(" · ")

/** 书目行：封面 + 书名 + 一行信息，靠留白和细线分层，不堆卡片 */
@Composable
fun BookRow(book: Book, leading: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            Text(
                leading,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (leading.toIntOrNull()?.let { it <= 3 } == true) Palette.Primary else Palette.Muted,
                modifier = Modifier.width(30.dp),
            )
        }
        Cover(book, 48.dp, 64.dp, titleSize = 10)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            val sub = bookSubLine(book.author, book.narrator)
            if (sub.isNotEmpty()) {
                Text(sub, color = Palette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (book.updated.isNotEmpty()) Text(book.updated, color = Palette.Muted, fontSize = 12.sp, maxLines = 1)
        }
    }
}


/** 三列网格书卡：封面 + 书名 + 作者演播小字（搜索结果/聚合分组共用） */
@Composable
fun BookGridRow(books: List<Book>, onClick: (Book) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        books.forEach { book ->
            Column(Modifier.weight(1f).clickable { onClick(book) }) {
                Cover(
                    book, 0.dp, 0.dp, titleSize = 15,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    book.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp,
                    modifier = Modifier.height(36.dp),
                )
                val sub = bookSubLine(book.author, book.narrator)
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        sub, color = Palette.Muted, fontSize = 11.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        repeat(3 - books.size) { Spacer(Modifier.weight(1f)) }
    }
    Spacer(Modifier.height(16.dp))
}

/** 「我的」子页头：返回 + 标题居中 + 右侧动作（等级页「规则」、成就页分享图标） */
@androidx.compose.runtime.Composable
fun SubPageHead(
    title: String,
    onBack: () -> Unit,
    trailing: @androidx.compose.runtime.Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(999.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                androidx.compose.material.icons.Icons.Rounded.ArrowBackIosNew,
                contentDescription = "返回", tint = Palette.Text,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { trailing() }
    }
}

/**
 * 假账号头像：昵称首字 + 等级头像框（框色随等级深色，等级权益的本地化妆）。
 * 无真实头像图时用首字，简单干净不堆图。
 */
@androidx.compose.runtime.Composable
fun Avatar(nickname: String, avatarColor: Long, level: io.github.aaa0820.audiobook.data.LevelDef, size: Dp) {
    Box(
        Modifier.size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color(level.colorDeep))
            .padding(2.5.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color(avatarColor)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            nickname.take(1).ifEmpty { "听" },
            color = Color.White,
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** 等级称号小徽章：LV3 举人，底色/字色随等级 */
@androidx.compose.runtime.Composable
fun LevelChip(level: io.github.aaa0820.audiobook.data.LevelDef) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(Color(level.colorLight))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            "LV${level.lv} ${level.title}",
            color = Color(level.colorDeep), // 徽章底是浅色 colorLight，深浅模式都用深色字
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
