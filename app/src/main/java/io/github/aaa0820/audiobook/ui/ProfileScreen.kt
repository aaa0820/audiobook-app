package io.github.aaa0820.audiobook.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import io.github.aaa0820.audiobook.data.AudioQuality
import io.github.aaa0820.audiobook.data.PlayerStyle
import io.github.aaa0820.audiobook.data.ThemeMode
import io.github.aaa0820.audiobook.player.AudioFxPresets
import kotlinx.coroutines.launch

/**
 * 设置子页（用户 2026-12-24 定全套）：播放 / 下载缓存 / 外观 / 数据 / 关于
 * 五组，全部真生效并持久化 DataStore，无假开关。简单干净：细线分组。
 */
@OptIn(ExperimentalLayoutApi::class)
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
                    selectedOpt = vm.settings.defaultSpeed,
                    label = { "${trim(it)}x" },
                ) { v ->
                    vm.updateSettings { it.copy(defaultSpeed = v) }
                    vm.setSpeed(v)
                }
            }
            SegmentedRow("续播回退") {
                Segmented(
                    options = listOf(0, 3, 5, 10),
                    selectedOpt = vm.settings.resumeRewindSec,
                    label = { if (it == 0) "关" else "${it}秒" },
                ) { v -> vm.updateSettings { it.copy(resumeRewindSec = v) } }
            }
            SettingNote("断点续听、暂停一会儿再播时往回退几秒，接上剧情。")
            SegmentedRow("跳过片头（手动）") {
                Segmented(
                    options = listOf(0, 15, 30, 60),
                    selectedOpt = vm.settings.skipIntroSec,
                    label = { "${it}s" },
                ) { v -> vm.setManualSkipIntro(v) }
            }
            // −1/+1 微调当前生效秒数（长按连加）：自动锁定时存本书微调值不被复验覆盖
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("片头秒数微调", fontSize = 15.sp, modifier = Modifier.weight(1f))
                SkipSecondStepper(
                    sec = vm.effectiveIntroSec(),
                    textColor = Palette.Text,
                    buttonBg = Palette.Surface2,
                    buttonTextColor = Palette.Text2,
                    onAdjust = { vm.adjustSkipIntro(it) },
                )
            }
            HorizontalDivider(color = Palette.Outline)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("片尾秒数微调", fontSize = 15.sp, modifier = Modifier.weight(1f))
                SkipSecondStepper(
                    sec = vm.effectiveOutroSec(),
                    textColor = Palette.Text,
                    buttonBg = Palette.Surface2,
                    buttonTextColor = Palette.Text2,
                    onAdjust = { vm.adjustSkipOutro(it) },
                )
            }
            HorizontalDivider(color = Palette.Outline)
            SwitchRow(
                "自动识别跳片头", "听完第一集自动识别锁定，第二集起自动跳",
                vm.settings.autoSkipIntro,
            ) { vm.setAutoSkipIntro(it) }
            SwitchRow(
                "自动识别跳片尾", "相邻集共同片尾自动识别，到点自动进下一集",
                vm.settings.autoSkipOutro,
            ) { vm.setAutoSkipOutro(it) }
            SettingNote(
                when (vm.skipStatus) {
                    AppViewModel.SkipStatus.Ready ->
                        "本书已锁定：片头 ${vm.effectiveIntroSec()} 秒 · " +
                            "片尾 ${vm.effectiveOutroSec()} 秒。−1/+1 微调按你的值跳，不被复验覆盖；" +
                            "手动选秒数即切手动。"
                    AppViewModel.SkipStatus.Analyzing -> "正在识别本书片头片尾…"
                    AppViewModel.SkipStatus.Failed ->
                        "本书未识别到共同片头片尾，用手动秒数。播放器点「跳过头尾」可调，长按快速开关。"
                    AppViewModel.SkipStatus.Unknown ->
                        "播放一本书后自动识别。手动选秒数即切手动，不被识别覆盖。"
                },
            )
        }
        item {
            SwitchRow(
                "定时结束淡出", "定时最后 30 秒音量慢慢变小再停",
                vm.settings.sleepFadeOut,
            ) { vm.updateSettings { s -> s.copy(sleepFadeOut = it) } }
            SwitchRow(
                "跳过静音", "长停顿自动快进，听书更紧凑",
                vm.settings.skipSilence,
            ) { vm.updateSettings { s -> s.copy(skipSilence = it) } }
            SwitchRow(
                "音量均衡", "不同源音量忽大忽小自动拉平",
                vm.settings.volumeBalance,
            ) { vm.updateSettings { s -> s.copy(volumeBalance = it) } }
            SegmentedRow("音效") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AudioFxPresets.ALL.forEach { preset ->
                        val active = vm.settings.audioFxPreset == preset.id
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .background(if (active) Palette.Primary else Palette.Surface2)
                                .clickable {
                                    vm.updateSettings { it.copy(audioFxPreset = preset.id) }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                preset.name, fontSize = 13.sp,
                                color = if (active) Palette.OnPrimary else Palette.Text2,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // 拖动只改本地值、松手才落盘：旧写法每 tick updateSettings+写 DataStore，
                // 一次拖动几十次整页重组+落盘
                var fxStrength by remember(vm.settings.audioFxStrength) {
                    androidx.compose.runtime.mutableFloatStateOf(
                        vm.settings.audioFxStrength.toFloat(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("音效强度", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        "${fxStrength.toInt()}%", fontSize = 14.sp,
                        color = Palette.PrimaryText, fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = fxStrength,
                    onValueChange = { fxStrength = it },
                    onValueChangeFinished = {
                        vm.updateSettings {
                            it.copy(audioFxStrength = fxStrength.toInt().coerceIn(0, 100))
                        }
                    },
                    valueRange = 0f..100f,
                )
            }
            SettingNote("软件音效蓝牙也生效，原声为直通；强度默认 80%，0% 等于原声。播放页「音效」也能调。")
            SegmentedRow("音质") {
                Segmented(
                    options = AudioQuality.entries,
                    selectedOpt = vm.settings.audioQuality,
                    label = { it.label },
                ) { q -> vm.setAudioQuality(q) }
            }
            SettingNote(
                "源支持哪档用哪档，不支持自动回退，播放页…里显示实际音质。" +
                    "高清/无损优先耗流量明显更多，移动网络慎用" +
                    if (vm.settings.audioQuality != AudioQuality.Standard && !vm.isOnWifi()) {
                        "（当前不在 Wi-Fi）"
                    } else "",
            )
            SwitchRow(
                "拔耳机暂停", "耳机拔掉或蓝牙断开自动暂停",
                vm.settings.pauseOnHeadsetUnplug,
            ) { vm.updateSettings { s -> s.copy(pauseOnHeadsetUnplug = it) } }
            SwitchRow(
                "连蓝牙自动播放", "连上蓝牙耳机/音箱接着上次的播",
                vm.settings.autoPlayOnBluetooth,
            ) { vm.updateSettings { s -> s.copy(autoPlayOnBluetooth = it) } }
            SwitchRow(
                "蓝牙断开暂停", "蓝牙耳机/音箱断开自动暂停",
                vm.settings.pauseOnBluetoothDisconnect,
            ) { vm.updateSettings { s -> s.copy(pauseOnBluetoothDisconnect = it) } }
            SwitchRow(
                "蓝牙下一集", "耳机下一集键切下一集；耳机太灵敏误触的可关",
                vm.settings.bluetoothNextChapter,
            ) { vm.updateSettings { s -> s.copy(bluetoothNextChapter = it) } }
            SwitchRow(
                "同时听", "和其它软件一起出声；打电话、发语音时会暂停一下",
                vm.settings.simultaneousPlay || vm.settings.simultaneousEnhanced,
            ) { vm.updateSettings { s -> s.copy(simultaneousPlay = it, simultaneousEnhanced = if (it) s.simultaneousEnhanced else false) } }
            SwitchRow(
                "同时听增强", "打电话、发语音或其它情况都不暂停",
                vm.settings.simultaneousEnhanced,
            ) { vm.updateSettings { s -> s.copy(simultaneousEnhanced = it, simultaneousPlay = s.simultaneousPlay || it) } }
            SwitchRow(
                "夜间暂停",
                "到了 " + io.github.aaa0820.audiobook.data.PlaybackGuard.fmtClock(
                    vm.settings.nightPauseHour, vm.settings.nightPauseMinute,
                ) + " 强制暂停",
                vm.settings.nightPauseEnabled,
            ) { vm.updateSettings { s -> s.copy(nightPauseEnabled = it) } }
            if (vm.settings.nightPauseEnabled) {
                SegmentedRow("夜间暂停时刻") {
                    Segmented(
                        options = listOf(23, 0, 1, 2, 3),
                        selectedOpt = vm.settings.nightPauseHour,
                        label = { "${it}点" },
                    ) { v -> vm.updateSettings { it.copy(nightPauseHour = v) } }
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = listOf(0, 30),
                        selectedOpt = vm.settings.nightPauseMinute,
                        label = { if (it == 0) "整点" else "半点" },
                    ) { v -> vm.updateSettings { it.copy(nightPauseMinute = v) } }
                }
            }
            SwitchRow(
                "儿童锁",
                "每天 " + io.github.aaa0820.audiobook.data.PlaybackGuard.fmtClock(
                    vm.settings.childLockStartHour, vm.settings.childLockStartMinute,
                ) + " 至次日 " + io.github.aaa0820.audiobook.data.PlaybackGuard.fmtClock(
                    vm.settings.childLockEndHour, vm.settings.childLockEndMinute,
                ) + " 禁止播放",
                vm.settings.childLockEnabled,
            ) { vm.updateSettings { s -> s.copy(childLockEnabled = it) } }
            if (vm.settings.childLockEnabled) {
                SegmentedRow("儿童锁开始") {
                    Segmented(
                        options = listOf(20, 21, 22, 23),
                        selectedOpt = vm.settings.childLockStartHour,
                        label = { "${it}点" },
                    ) { v -> vm.updateSettings { it.copy(childLockStartHour = v) } }
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = listOf(0, 30),
                        selectedOpt = vm.settings.childLockStartMinute,
                        label = { if (it == 0) "整点" else "半点" },
                    ) { v -> vm.updateSettings { it.copy(childLockStartMinute = v) } }
                }
                SegmentedRow("儿童锁结束") {
                    Segmented(
                        options = listOf(5, 6, 7, 8),
                        selectedOpt = vm.settings.childLockEndHour,
                        label = { "${it}点" },
                    ) { v -> vm.updateSettings { it.copy(childLockEndHour = v) } }
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = listOf(0, 30),
                        selectedOpt = vm.settings.childLockEndMinute,
                        label = { if (it == 0) "整点" else "半点" },
                    ) { v -> vm.updateSettings { it.copy(childLockEndMinute = v) } }
                }
            }

        }
        item {
            SettingGroup("下载缓存")
            SegmentedRow("预缓冲后面集数") {
                Segmented(
                    options = listOf(0, 1, 3, 5, 9),
                    selectedOpt = vm.settings.prefetchCount,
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
                    selectedOpt = vm.settings.cacheLimitMb,
                    label = { if (it >= 1024) "${it / 1024}GB" else "${it}MB" },
                ) { v -> vm.setCacheLimitMb(v) }
            }
            SettingNote("预缓冲缓存超过上限按最近使用自动清理最旧的；调小立即修剪。")
            SegmentedRow("追更数量") {
                Segmented(
                    options = listOf(0, 2, 5, 10),
                    selectedOpt = vm.settings.followUpdateCount,
                    label = { if (it == 0) "关" else "前 $it 本" },
                ) { v -> vm.setFollowUpdateCount(v) }
            }
            SettingNote("每天自动刷新书架前几本连载，书架封面下显示更新了几集；付费插件省积分时不自动刷。")
            ActionRow(
                "清理缓存",
                "当前占用 ${fmtBytes(vm.cacheUsageBytes)}",
                "清理",
            ) { vm.clearCache() }

        }
        item {
            SettingGroup("插件")
            SwitchRow(
                "省积分模式",
                "默认开，只影响付费插件：不进全部源搜索、首页不自动加载、" +
                    "关预缓冲、自动换源不换付费；" +
                    "搜索/章节/播放地址走缓存。免费源不受影响",
                vm.settings.pointsSaver,
            ) { vm.updateSettings { s -> s.copy(pointsSaver = it) } }
            SettingNote("插件页可改每个插件的付费/免费标记，并看今日调用次数。")

        }
        item {
            SettingGroup("外观")
            SegmentedRow("主题背景") {
                Segmented(
                    options = ThemeMode.entries,
                    selectedOpt = vm.settings.themeMode,
                    label = {
                        when (it) {
                            ThemeMode.System -> "跟随系统"
                            ThemeMode.Light -> "浅色"
                            ThemeMode.PureWhite -> "纯白"
                            ThemeMode.Dark -> "深色"
                        }
                    },
                ) { v -> vm.updateSettings { it.copy(themeMode = v) } }
            }
            SettingNote("纯白是全 App 纯白底；播放器和详情页的封面取色深底不受影响。")
            SegmentedRow("播放页样式") {
                Segmented(
                    options = PlayerStyle.entries,
                    selectedOpt = vm.settings.playerStyle,
                    label = {
                        when (it) {
                            PlayerStyle.Classic -> "经典"
                            PlayerStyle.Simple -> "简洁"
                        }
                    },
                ) { v -> vm.updateSettings { it.copy(playerStyle = v) } }
            }
            SettingNote("经典是沉浸大封面；简洁是封面卡片极简页，功能一样。")
            SwitchRow(
                "借封面",
                "播放页封面太小时，去其他免费源借同一本书的大封面（书名对得上才借，付费插件不参与不耗积分）",
                vm.settings.coverBorrow,
            ) { vm.updateSettings { s -> s.copy(coverBorrow = it) } }
            SwitchRow(
                "封面超分",
                "借不到大封面时，本地把小封面放大变清，一本书只处理一次",
                vm.settings.coverSuperRes,
            ) { vm.updateSettings { s -> s.copy(coverSuperRes = it) } }

        }
        item {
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
                    it, color = Palette.PrimaryText, fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

        }
        item {
            SettingGroup("关于")
            ActionRow(
                "诊断日志",
                "连播 / 跳头尾事件，出问题复制发给开发者",
                "查看",
            ) { vm.screen = Screen.DiagLog }
            val updateContext = LocalContext.current
            ActionRow(
                "检查更新",
                vm.updateMessage ?: "当前版本 ${vm.appVersion}",
                when {
                    vm.checkingUpdate -> "检查中"
                    vm.updateApkUrl != null -> "下载新版"
                    else -> "检查"
                },
            ) {
                val url = vm.updateApkUrl
                if (url != null) {
                    runCatching {
                        updateContext.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url),
                            ),
                        )
                    }
                } else vm.checkForUpdate()
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("版本", fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(vm.appVersion, color = Palette.Muted, fontSize = 13.sp)
            }
            HorizontalDivider(color = Palette.Outline)
            Text(
                "软件不带内容，插件由用户自己添加，兼容元气听书 .yqp 插件" +
                    "（单源包和多源包都能导入）与 MusicFree 插件" +
                    "（订阅链接批量导入、单个 .js 链接、本地 .js/.json 文件），" +
                    "入口在首页右上角插件图标的插件管理页。" +
                    "账号与等级只存本机，不联网。" +
                    "vivo 原子随身听：OriginOS 7 打开原子随身听二级页，右上角设置→个性化设置→更多设置→音源应用管理→全部应用，勾选本应用并开启原子岛/锁屏/通知中心显示。",
                color = Palette.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SettingGroup(title: String) {
    Text(
        title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = Palette.PrimaryText,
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
            colors = SwitchDefaults.colors(
                checkedTrackColor = Palette.Primary,
                // 纯白档浅灰轨道配深灰滑块才分得清开/关（浅色档滑块仍白）
                checkedThumbColor = Palette.OnPrimary,
                checkedBorderColor = Palette.PrimaryText,
            ),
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
        Text(action, color = Palette.PrimaryText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
private fun <T> Segmented(options: List<T>, selectedOpt: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface2).padding(3.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selectedOpt
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (active) Palette.Surface else Color.Transparent)
                    .semantics {
                        role = Role.RadioButton
                        selectedOpt = active
                    }
                    .clickable { onSelect(opt) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(opt), fontSize = 12.sp,
                    color = if (active) Palette.PrimaryText else Palette.Text2,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

private fun trim(s: Float): String =
    if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString()

/** 源登录入口 + 设置项表单（x-rumi P2/P3；MusicFree userVariables 复用；
 * 无声明的源不显示，官方包不受影响）。插件管理页在 PluginScreen.kt。 */
@Composable
internal fun SourceLoginAndSettings(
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
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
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
                            "登录", color = Palette.OnPrimary,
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
                        Text(setting.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
                                checkedThumbColor = Palette.OnPrimary,
                                checkedBorderColor = Palette.PrimaryText,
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
                                    color = Palette.PrimaryText, fontSize = 13.sp,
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
                                    color = if (active) Palette.OnPrimary else Palette.Text,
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


/** 诊断日志页：落盘事件倒序看，一键复制/导出/清空（2026-12-28） */
@Composable
fun DiagLogScreen(vm: AppViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    // 日志文件读写走 IO：旧写法组合期主线程 readAll、点击主线程 clear/write
    var text by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) {
        text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            io.github.aaa0820.audiobook.player.DiagLog.readAll()
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        uri?.let { target ->
            val snapshot = text
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(target)?.use { out ->
                        out.write(snapshot.toByteArray())
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
        SubPageHead("诊断日志", onBack = { vm.goBack() })
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "复制全部", color = Palette.PrimaryText, fontSize = 15.sp,
                modifier = Modifier.clickable {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("diag", text))
                    android.widget.Toast.makeText(context, "已复制", android.widget.Toast.LENGTH_SHORT).show()
                },
            )
            Text(
                "导出", color = Palette.PrimaryText, fontSize = 15.sp,
                modifier = Modifier.clickable { exportLauncher.launch("diag-log.txt") },
            )
            Text(
                "清空", color = Palette.PrimaryText, fontSize = 15.sp,
                modifier = Modifier.clickable {
                    text = ""
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        io.github.aaa0820.audiobook.player.DiagLog.clear()
                    }
                },
            )
            Text(
                "刷新", color = Palette.PrimaryText, fontSize = 15.sp,
                modifier = Modifier.clickable {
                    scope.launch {
                        text = kotlinx.coroutines.withContext(
                            kotlinx.coroutines.Dispatchers.IO,
                        ) { io.github.aaa0820.audiobook.player.DiagLog.readAll() }
                    }
                },
            )
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    remember(text) {
                        if (text.isBlank()) "暂无日志"
                        else text.lines().reversed().joinToString("\n")
                    },
                    color = Palette.Text2, fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 40.dp),
                )
            }
        }
    }
}
