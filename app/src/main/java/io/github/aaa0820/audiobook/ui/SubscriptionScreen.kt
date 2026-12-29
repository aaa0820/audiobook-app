package io.github.aaa0820.audiobook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.Book
import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.XimalayaUpdateEpisode
import io.github.aaa0820.audiobook.data.filterXimalayaUpdates
import io.github.aaa0820.audiobook.data.groupXimalayaUpdates

/**
 * 订阅页（2026-12-28 用户参考图「单独加个订源」）：底栏独立入口，
 * 顶部筛选 + 刷新，两分区 听更新/订阅（2026-12-28 用户：历史收藏书签去了）。
 * 听更新=订阅专辑近 14 天新集时间线（今天/昨天分组，点集播放）；走喜马登录态。
 * 纯白浅灰无金（去金色批口径），选中胶囊浅灰底深灰字。
 */
@Composable
fun SubscriptionScreen(vm: AppViewModel, padding: PaddingValues) {
    val query = vm.subscribeQuery.trim()
    Column(
        Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)
            .padding(horizontal = 15.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(46.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Palette.Surface)
                    .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search, contentDescription = null,
                    tint = Palette.Muted, modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (vm.subscribeQuery.isEmpty()) {
                        Text(
                            "筛选更新与订阅",
                            color = Palette.Muted, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = vm.subscribeQuery,
                        onValueChange = { vm.subscribeQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Palette.Text, fontSize = 14.sp),
                        cursorBrush = SolidColor(Palette.Text),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(46.dp).clip(CircleShape)
                    .background(Palette.Surface)
                    .border(1.dp, Palette.HomeOutline, CircleShape)
                    .clickable { vm.refreshSubscribeUpdates(force = true) },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.ximalayaUpdatesBusy) {
                    CircularProgressIndicator(
                        Modifier.size(19.dp), color = Palette.PrimaryText, strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        Icons.Rounded.Refresh, contentDescription = "刷新订阅更新",
                        tint = Palette.Text2, modifier = Modifier.size(21.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            listOf("听更新", "订阅").forEachIndexed { index, label ->
                val active = vm.subscribeTab == index
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (active) Palette.AccentSoft else Palette.Surface)
                        .border(
                            1.dp,
                            if (active) Palette.AccentLight else Palette.HomeOutline,
                            RoundedCornerShape(999.dp),
                        )
                        .clickable {
                            vm.subscribeTab = index
                            when (index) {
                                0 -> vm.refreshSubscribeUpdates()
                                1 -> if (vm.ximalayaSubscriptions.isEmpty()) {
                                    vm.refreshSubscribeUpdates(force = true)
                                }
                            }
                        }
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                ) {
                    Text(
                        label, fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) Palette.AccentText else Palette.Muted,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        when (vm.subscribeTab) {
            1 -> SubscriptionsTab(vm, query)
            else -> UpdatesTab(vm, query)
        }
    }
}

@Composable
private fun LoginPrompt(vm: AppViewModel, text: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = Palette.Text2, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(999.dp))
                .background(Palette.AccentSoft)
                .border(1.dp, Palette.AccentLight, RoundedCornerShape(999.dp))
                .clickable { vm.screen = Screen.XimalayaLogin }
                .padding(horizontal = 26.dp, vertical = 10.dp),
        ) {
            Text(
                "登录喜马拉雅", color = Palette.AccentText,
                fontSize = 14.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.Muted, fontSize = 14.sp)
    }
}

private fun coverBook(title: String, coverUrl: String): Book = Book(
    id = "cover|$title", title = title, author = "", narrator = "",
    sourceName = "", category = "", chapterCount = 0,
    coverColor = 0xFF8A8A8A, coverUrl = coverUrl.ifEmpty { null },
    intro = "", plays = "", rating = "", updated = "",
)

@Composable
private fun UpdatesTab(vm: AppViewModel, query: String) {
    if (!vm.ximalayaAccount.loggedIn) {
        LoginPrompt(vm, "登录后看订阅专辑的新集更新")
        return
    }
    // 筛选/排序/分组缓存：数据或筛选词不变时重组（播放 tick 等）不重算
    val subs by remember(query) {
        derivedStateOf {
            vm.ximalayaSubscriptions
                .filter {
                    query.isEmpty() || it.title.contains(query, true) ||
                        it.narrator.contains(query, true)
                }
                .sortedWith(
                    compareByDescending<XimalayaSubscription> { it.unreadNum > 0 }
                        .thenByDescending { it.lastUpdateAt },
                )
        }
    }
    val groups by remember(query) {
        derivedStateOf {
            groupXimalayaUpdates(
                filterXimalayaUpdates(vm.ximalayaUpdates, query),
                System.currentTimeMillis(),
            )
        }
    }
    LazyColumn(
        state = vm.subscribeUpdatesListState,
        contentPadding = PaddingValues(bottom = UiTokens.bottomContentPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (subs.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    subs.take(12).forEachIndexed { subPos, sub ->
                        // key 带位置：订阅 albumId 重复行不串状态/不崩
                        key(sub.albumId, subPos) {
                        Column(
                            Modifier.width(76.dp).clickable {
                                vm.openXimalayaAlbum(
                                    sub.albumId, sub.title, sub.narrator, sub.coverUrl, sub.intro,
                                )
                            },
                        ) {
                            Box {
                                Cover(remember(sub.title, sub.coverUrl) { coverBook(sub.title, sub.coverUrl) }, 76.dp, 76.dp, cornerRadius = 12.dp)
                                if (sub.unreadNum > 0) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Palette.Primary)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            if (sub.unreadNum > 99) "99" else sub.unreadNum.toString(),
                                            color = Palette.OnPrimary, fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                sub.title, fontSize = 12.sp, color = Palette.Text,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        }
                    }
                }
            }
        }
        if (groups.isEmpty() && !vm.ximalayaUpdatesBusy) {
            item { EmptyLine(if (query.isEmpty()) "近两周没有新集" else "没有筛到的更新") }
        }
        groups.forEach { (label, rows) ->
            item {
                Row(
                    Modifier.padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape).background(Palette.PrimaryText),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
                }
            }
            // key 带位置：听更新同集重复行（album/track/chapter 全同）不因重复 key 崩
            itemsIndexed(
                rows,
                key = { pos, ep -> "${ep.albumId}|${ep.trackId}|${ep.chapterIndex}#$pos" },
            ) { _, ep ->
                UpdateEpisodeRow(ep) { vm.playXimalayaUpdate(ep) }
            }
        }
    }
}

@Composable
private fun UpdateEpisodeRow(ep: XimalayaUpdateEpisode, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
            .clickable(onClick = onPlay)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(remember(ep.albumTitle, ep.coverUrl) { coverBook(ep.albumTitle, ep.coverUrl) }, 58.dp, 58.dp, cornerRadius = 12.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                ep.episodeTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = Palette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOf(ep.albumTitle, ep.narrator)
                    .filter { it.isNotBlank() }.joinToString(" | "),
                fontSize = 13.sp, color = Palette.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(Palette.AccentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.PlayArrow, contentDescription = "播放这一集",
                tint = Palette.AccentText, modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun BookRow(
    title: String,
    subtitle: String,
    coverUrl: String,
    badge: String = "",
    onUnsubscribe: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(remember(title, coverUrl) { coverBook(title, coverUrl) }, 58.dp, 58.dp, cornerRadius = 12.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle, fontSize = 13.sp, color = Palette.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.AccentSoft)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(badge, color = Palette.AccentText, fontSize = 11.sp)
            }
        }
        if (onUnsubscribe != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                "取消订阅", fontSize = 12.sp, color = Palette.Muted,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                    .clickable { onUnsubscribe() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SubscriptionsTab(vm: AppViewModel, query: String) {
    if (!vm.ximalayaAccount.loggedIn) {
        LoginPrompt(vm, "登录后管理喜马拉雅订阅")
        return
    }
    val rows by remember(query) {
        derivedStateOf {
            vm.ximalayaSubscriptions.filter {
                query.isEmpty() || it.title.contains(query, true) ||
                    it.narrator.contains(query, true)
            }
        }
    }
    var confirmSub by remember { mutableStateOf<XimalayaSubscription?>(null) }
    if (rows.isEmpty() && !vm.ximalayaUpdatesBusy) {
        EmptyLine(if (query.isEmpty()) "还没有订阅" else "没有筛到的订阅")
        return
    }
    LazyColumn(
        state = vm.subscribeListState,
        contentPadding = PaddingValues(bottom = UiTokens.bottomContentPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // key 带位置：订阅 albumId 重复行不因重复 key 崩
        itemsIndexed(rows, key = { pos, sub -> "${sub.albumId}#$pos" }) { _, sub ->
            BookRow(
                title = sub.title,
                subtitle = listOf(sub.narrator, sub.latestTrackTitle)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                coverUrl = sub.coverUrl,
                badge = if (sub.unreadNum > 0) "${sub.unreadNum} 未听" else "",
                onUnsubscribe = { confirmSub = sub },
            ) {
                vm.openXimalayaAlbum(sub.albumId, sub.title, sub.narrator, sub.coverUrl, sub.intro)
            }
        }
        if (vm.ximalayaSubsHasMore && query.isEmpty()) {
            item {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                        .clickable(enabled = !vm.ximalayaBusy) {
                            vm.loadMoreXimalayaSubscriptions()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (vm.ximalayaBusy) "加载中…" else "加载更多",
                        color = Palette.Text2, fontSize = 14.sp,
                    )
                }
            }
        }
    }
    confirmSub?.let { sub ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmSub = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(Palette.Surface)
                    .padding(20.dp),
            ) {
                Text(
                    "取消订阅《${sub.title}》？", fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, color = Palette.Text,
                )
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        "再想想", fontSize = 14.sp, color = Palette.Muted,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp))
                            .clickable { confirmSub = null }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Primary)
                            .clickable {
                                confirmSub = null
                                vm.unsubscribeXimalaya(sub)
                            }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    ) {
                        Text(
                            "确定", color = Palette.OnPrimary,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
