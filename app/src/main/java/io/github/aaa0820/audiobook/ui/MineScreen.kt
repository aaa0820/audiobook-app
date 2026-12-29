package io.github.aaa0820.audiobook.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 「我的」：喜马账号卡 + 设置一级二级直接展开（2026-12-29 用户
 * 「这样好看？把设置展开一级二级」）。设置六组一级卡片默认收起（2026-12-29 用户「默认收起」），
 * 点一级标题展开，二级控件在卡内直接操作，不再跳独立设置页。
 * 顶部头像/昵称/等级卡与统计卡同日已删，不加回；
 * 账号/等级/统计死代码已整链删除（旧备份相关字段导入时忽略）。
 */
@Composable
fun MineScreen(vm: AppViewModel, padding: PaddingValues) {
    LazyColumn(
        state = vm.profileListState,
        modifier = Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg),
        contentPadding = PaddingValues(
            start = 15.dp, end = 15.dp, top = 14.dp,
            bottom = UiTokens.bottomContentPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text("我的", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
                Spacer(Modifier.height(2.dp))
                Text(
                    "账号与全部设置都在这一页",
                    fontSize = 12.sp, color = Palette.Muted,
                )
            }
        }
        item {
            // 喜马账号卡：登录后头像昵称UID+关注/粉丝/订阅/收藏四计数
            XimalayaAccountCard(vm)
        }
        item {
            SettingsGroupCard(
                "播放", "倍速 · 跳头尾 · 音效 · 音质", Icons.Rounded.Headphones,
            ) { PlaybackSettingsGroup(vm) }
        }
        item {
            SettingsGroupCard(
                "下载缓存", "预缓冲 · 缓存上限 · 追更", Icons.Rounded.Download,
            ) { DownloadSettingsGroup(vm) }
        }
        item {
            SettingsGroupCard(
                "插件", "省积分模式", Icons.Rounded.Extension,
            ) { PluginSettingsGroup(vm) }
        }
        item {
            SettingsGroupCard(
                "外观", "主题背景 · 播放页样式 · 封面", Icons.Rounded.Palette,
            ) { AppearanceSettingsGroup(vm) }
        }
        item {
            SettingsGroupCard(
                "数据", "备份导出 · 备份导入", Icons.Rounded.Storage,
            ) { DataSettingsGroup(vm) }
        }
        item {
            SettingsGroupCard(
                "关于", "诊断日志 · 检查更新 · 版本", Icons.Rounded.Info,
            ) { AboutSettingsGroup(vm) }
        }
    }
}

/**
 * 设置一级卡片：图标圆 + 一级标题/二级摘要 + 展开箭头；
 * 默认收起，点标题展开/再收起。砖红只用在图标圆与箭头。
 */
@Composable
private fun SettingsGroupCard(
    title: String,
    summary: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
    // rememberSaveable：LazyColumn 里滚出屏 item 被回收，普通 remember
    // 展开态随之丢、滚回来自动收起；saveable 态由 Lazy 列表按 item 保存恢复
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Palette.AccentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon, contentDescription = title,
                    tint = Palette.AccentText, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = Palette.Text,
                )
                Text(summary, fontSize = 12.sp, color = Palette.Muted)
            }
            Icon(
                if (expanded) Icons.Rounded.KeyboardArrowUp
                else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "收起$title" else "展开$title",
                tint = Palette.AccentText, modifier = Modifier.size(22.dp),
            )
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(horizontal = 14.dp)) {
                HorizontalDivider(color = Palette.Outline)
                content()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
