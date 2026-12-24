package io.github.aaa0820.audiobook.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import io.github.aaa0820.audiobook.data.Levels
import io.github.aaa0820.audiobook.data.ThemeMode
import io.github.aaa0820.audiobook.data.fmtListen

/**
 * 插件（源管理）子页（首页右上角入口）：导入 .yqp、源列表启停/删除、点源设为当前源。
 * 软件不带内容，源自己添加；同 id 导入覆盖更新（YqpParser 真解析）。
 */
@Composable
fun SourcesScreen(vm: AppViewModel, padding: PaddingValues) {
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importYqp(it) } }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 32.dp),
    ) {
        item {
            SubPageHead("插件", onBack = { vm.goBack() })
            Text(
                "兼容元气听书 .yqp 插件，单源包和多源包都能导入。点源设为当前源，首页与搜索按当前源取书。",
                color = Palette.Muted, fontSize = 12.5.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (vm.sources.isEmpty()) {
                Text(
                    "还没添加源。软件不带内容，导入插件包后就能搜书。",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }
        }
        items(vm.sources.size, key = { vm.sources[it].key }, contentType = { "source" }) { i ->
            val s = vm.sources[i]
            val isCurrent = vm.currentSource?.key == s.key
            Row(
                Modifier.fillMaxWidth().clickable { vm.setCurrentSource(s.key) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (isCurrent) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Palette.PrimaryContainer)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "当前源", color = Palette.Primary,
                                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    Text(
                        "v${s.version} · ${if (s.isJavascript) "JS 模块" else "声明式"}" +
                            (s.author?.let { " · $it" } ?: ""),
                        color = Palette.Muted, fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = s.enabled,
                    onCheckedChange = { vm.setSourceEnabled(s.key, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Primary),
                )
                Box(
                    Modifier.size(38.dp).clip(CircleShape)
                        .clickable { vm.deleteSource(s.key) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline, contentDescription = "删除源",
                        tint = Palette.Muted, modifier = Modifier.size(19.dp),
                    )
                }
            }
            SourceLoginAndSettings(vm, s)
            HorizontalDivider(color = Palette.Outline)
        }
        item {
            Row(
                Modifier.fillMaxWidth().clickable { importLauncher.launch(arrayOf("*/*")) }
                    .padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("导入插件包", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("选择 .yqp 文件", color = Palette.Muted, fontSize = 12.sp)
                }
                Text("导入", color = Palette.Primary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            vm.importMessage?.let {
                Text(it, color = Palette.Primary, fontSize = 12.5.sp)
            }
        }
    }
}

/**
 * 设置子页（用户 2026-12-24 定全套）：播放 / 下载缓存 / 外观 / 数据 / 关于
 * 五组，全部真生效并持久化 DataStore，无假开关。简单干净：细线分组。
 */
@Composable
fun PlaybackSettingsScreen(vm: AppViewModel, padding: PaddingValues) {
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let { vm.exportBackupTo(it) } }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importBackup(it) } }

    LaunchedEffect(Unit) { vm.refreshCacheUsage() }

    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 40.dp),
    ) {
        item {
            SubPageHead("设置", onBack = { vm.goBack() })

            SettingGroup("播放")
            SegmentedRow("默认倍速") {
                Segmented(
                    options = listOf(1f, 1.25f, 1.5f, 2f),
                    selected = vm.settings.defaultSpeed,
                    label = { "${trim(it)}x" },
                ) { v ->
                    vm.updateSettings { it.copy(defaultSpeed = v) }
                    vm.setSpeed(v)
                }
            }
            SegmentedRow("续播回退") {
                Segmented(
                    options = listOf(0, 3, 5, 10),
                    selected = vm.settings.resumeRewindSec,
                    label = { if (it == 0) "关" else "${it}秒" },
                ) { v -> vm.updateSettings { it.copy(resumeRewindSec = v) } }
            }
            SettingNote("断点续听、暂停一会儿再播时往回退几秒，接上剧情。")
            SegmentedRow("跳过片头（手动）") {
                Segmented(
                    options = listOf(0, 15, 30, 60),
                    selected = vm.settings.skipIntroSec,
                    label = { "${it}s" },
                ) { v -> vm.setManualSkipIntro(v) }
            }
            SettingNote("播放器点「跳过头尾」可自定义自动识别与手动秒数，长按快速开关。")
            SwitchRow(
                "定时结束淡出", "定时最后 30 秒音量慢慢变小再停",
                vm.settings.sleepFadeOut,
            ) { vm.updateSettings { s -> s.copy(sleepFadeOut = it) } }
            SwitchRow(
                "拔耳机暂停", "耳机拔掉或蓝牙断开自动暂停",
                vm.settings.pauseOnHeadsetUnplug,
            ) { vm.updateSettings { s -> s.copy(pauseOnHeadsetUnplug = it) } }
            SwitchRow(
                "连蓝牙自动播放", "连上蓝牙耳机/音箱接着上次的播",
                vm.settings.autoPlayOnBluetooth,
            ) { vm.updateSettings { s -> s.copy(autoPlayOnBluetooth = it) } }

            SettingGroup("下载缓存")
            SegmentedRow("预缓冲后面集数") {
                Segmented(
                    options = listOf(0, 1, 3, 5),
                    selected = vm.settings.prefetchCount,
                    label = { if (it == 0) "关" else "$it 集" },
                ) { v -> vm.setPrefetchCount(v) }
            }
            SettingNote("听当前集时后台预下载后面几集，下一集秒开不断流。")
            SwitchRow(
                "仅 Wi-Fi 预缓冲", "流量下只预取播放地址、不下音频",
                vm.settings.prefetchWifiOnly,
            ) { vm.setPrefetchWifiOnly(it) }
            SwitchRow(
                "仅 Wi-Fi 下载", "手动下载章节只在 Wi-Fi 下进行",
                vm.settings.wifiOnlyDownload,
            ) { vm.updateSettings { s -> s.copy(wifiOnlyDownload = it) } }
            SegmentedRow("缓存上限") {
                Segmented(
                    options = listOf(200, 500, 1024, 2048),
                    selected = vm.settings.cacheLimitMb,
                    label = { if (it >= 1024) "${it / 1024}GB" else "${it}MB" },
                ) { v -> vm.setCacheLimitMb(v) }
            }
            SettingNote("预缓冲缓存超过上限按最近使用自动清理最旧的；调小立即修剪。")
            ActionRow(
                "清理缓存",
                "当前占用 ${fmtBytes(vm.cacheUsageBytes)}",
                "清理",
            ) { vm.clearCache() }

            SettingGroup("外观")
            SegmentedRow("深色模式") {
                Segmented(
                    options = ThemeMode.entries,
                    selected = vm.settings.themeMode,
                    label = {
                        when (it) {
                            ThemeMode.System -> "跟随系统"
                            ThemeMode.Light -> "浅色"
                            ThemeMode.Dark -> "深色"
                        }
                    },
                ) { v -> vm.updateSettings { it.copy(themeMode = v) } }
            }
            SettingNote("播放器和详情页的封面取色深底不受影响。")

            SettingGroup("数据")
            ActionRow(
                "备份导出",
                "书架 / 历史 / 设置 / 等级存成一个文件",
                "导出",
            ) { exportLauncher.launch("audiobook-backup.json") }
            ActionRow(
                "备份导入",
                "从备份文件恢复，覆盖当前数据",
                "导入",
            ) { importLauncher.launch(arrayOf("application/json", "*/*")) }
            vm.backupMessage?.let {
                Text(
                    it, color = Palette.Primary, fontSize = 12.5.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            SettingGroup("关于")
            ActionRow(
                "检查更新",
                vm.updateMessage ?: "当前版本 ${vm.appVersion}",
                if (vm.checkingUpdate) "检查中" else "检查",
            ) { vm.checkForUpdate() }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("版本", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(vm.appVersion, color = Palette.Muted, fontSize = 13.sp)
            }
            HorizontalDivider(color = Palette.Outline)
            Text(
                "软件不带内容，源由用户自己添加，兼容元气听书 .yqp 插件" +
                    "（单源包和多源包都能导入，入口在首页右上角插件图标）。" +
                    "账号与等级只存本机，不联网。",
                color = Palette.Muted, fontSize = 12.5.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SettingGroup(title: String) {
    Text(
        title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = Palette.Primary,
        modifier = Modifier.padding(top = 22.dp, bottom = 4.dp),
    )
}

@Composable
private fun SegmentedRow(title: String, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(title, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        control()
    }
    HorizontalDivider(color = Palette.Outline)
}

@Composable
private fun SettingNote(text: String) {
    Text(
        text, color = Palette.Muted, fontSize = 12.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(subtitle, color = Palette.Muted, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Primary),
        )
    }
    HorizontalDivider(color = Palette.Outline)
}

@Composable
private fun ActionRow(title: String, subtitle: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(subtitle, color = Palette.Muted, fontSize = 12.sp)
        }
        Text(action, color = Palette.Primary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
    HorizontalDivider(color = Palette.Outline)
}

/** 字节数文案：0 -> 0 B；1536 -> 1.5 KB；500MB 上限口径同设置 */
private fun fmtBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    else -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
}

@Composable
private fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface2).padding(3.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (active) Palette.Surface else Color.Transparent)
                    .clickable { onSelect(opt) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(opt), fontSize = 12.5.sp,
                    color = if (active) Palette.Primary else Palette.Text2,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

private fun trim(s: Float): String =
    if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()

/** 源登录入口 + 设置项表单（x-rumi P2/P3；无声明的源不显示，官方包不受影响） */
@Composable
private fun SourceLoginAndSettings(
    vm: AppViewModel,
    source: io.github.aaa0820.audiobook.source.InstalledSource,
) {
    val login = source.module.login
    val settings = source.module.extensions?.settings.orEmpty()
    if (login == null && settings.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp)) {
        if (login != null) {
            val nickname = vm.sourceAccounts[source.key]
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (nickname != null) {
                            "已登录" + if (nickname.isNotEmpty()) " · $nickname" else ""
                        } else {
                            "未登录"
                        },
                        fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                    )
                    login.description?.let {
                        Text(it, color = Palette.Muted, fontSize = 12.sp)
                    }
                }
                if (nickname != null) {
                    Text(
                        "退出登录",
                        color = Palette.Muted, fontSize = 13.sp,
                        modifier = Modifier.clickable { vm.logoutSource(source) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                } else {
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.Primary)
                            .clickable { vm.openSourceLogin(source) }
                            .padding(horizontal = 18.dp, vertical = 7.dp),
                    ) {
                        Text(
                            "登录", color = Color.White,
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        settings.forEach { setting ->
            val value = vm.sourceSettingValues["${source.key}|${setting.key}"] ?: ""
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(setting.title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        setting.description?.let {
                            Text(it, color = Palette.Muted, fontSize = 12.sp)
                        }
                    }
                    if (setting.type == "switch") {
                        Switch(
                            checked = value == "true",
                            onCheckedChange = {
                                vm.setSourceSetting(source, setting.key, it.toString())
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Palette.Primary,
                            ),
                        )
                    }
                }
                when (setting.type) {
                    "text", "password" -> {
                        var text by remember(source.key, setting.key, value) {
                            mutableStateOf(value)
                        }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            placeholder = {
                                Text(setting.placeholder ?: setting.title, fontSize = 13.sp)
                            },
                            visualTransformation = if (setting.type == "password") {
                                PasswordVisualTransformation()
                            } else {
                                androidx.compose.ui.text.input.VisualTransformation.None
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                        if (text != value) {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "保存",
                                    color = Palette.Primary, fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clickable { vm.setSourceSetting(source, setting.key, text) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                    "select" -> Row(
                        Modifier.padding(top = 6.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement
                            .spacedBy(8.dp),
                    ) {
                        setting.options.forEach { (optionValue, optionTitle) ->
                            val active = value == optionValue
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (active) Palette.Primary else Palette.Surface2,
                                    )
                                    .clickable {
                                        vm.setSourceSetting(source, setting.key, optionValue)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    optionTitle,
                                    color = if (active) Color.White else Palette.Text,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
