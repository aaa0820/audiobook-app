package io.github.aaa0820.audiobook.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.aaa0820.audiobook.data.SourceOrder
import io.github.aaa0820.audiobook.data.fmtRelativeTime
import io.github.aaa0820.audiobook.source.InstalledSource

/**
 * 插件管理页（照 MusicFree 截图）：顶栏返回 + 标题 + 「+」添加 +「⋮」更多
 * （设置入口在「我的」页，2026-12-25 用户加「我的」后插件页齿轮去掉，不重复）；
 * 列表行照选择站源浮层：彩色圆角方短名图标+插件名粗体+一行灰说明+
 * 开关、› 展开详情（2026-12-25 用户「插件按照这个」）
 * （描述 / 设置项 / 设为当前源 / 更新 / 删除）。
 * .yqp 源与 MusicFree 插件混排，能力标签按各自真实能力；当前源高亮。
 * 软件不带内容，插件自己添加；订阅链接加密存本机，界面只显示域名。
 */
private enum class PluginInputMode { Subscription, SingleUrl }

@Composable
fun SourcesScreen(vm: AppViewModel, padding: PaddingValues) {
    var addMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var inputMode by remember { mutableStateOf<PluginInputMode?>(null) }
    var inputText by remember { mutableStateOf("") }
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var batchMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSubscriptions by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<InstalledSource?>(null) }
    var pendingBatchDelete by remember { mutableStateOf(false) }

    // 长按拖动排序（2026-12-24 用户反馈书源不能移动）：拖动期间本地 orderedKeys
    // 实时换位，松手 vm.reorderSources 落盘 sortOrder；非拖动时与 vm.sources 同步
    // （导入/删除/更新重建列表）。聚合搜索与换源候选按 sources 顺序自动跟随。
    val listState = rememberLazyListState()
    var orderedKeys by remember { mutableStateOf(vm.sources.map { it.key }) }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    // 偏移用 State 持有、只在行 graphicsLayer（绘制阶段）读：手指移动只平移
    // 图层，不重组整页/整表（此前 Float 传参每帧全表重组，拖动发涩）
    val dragOffsetState = remember { mutableFloatStateOf(0f) }
    var dragOffsetY by dragOffsetState
    var lastDragEndAt by remember { mutableStateOf(0L) }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val sourceKeys by remember {
        derivedStateOf { vm.sources.map { it.key } }
    }
    LaunchedEffect(sourceKeys) {
        if (draggingKey == null) orderedKeys = sourceKeys
    }
    // 缺 API Key 从搜索报错直达：展开该插件的设置表单并滚到它
    LaunchedEffect(vm.pluginFocusKey, sourceKeys) {
        val focus = vm.pluginFocusKey ?: return@LaunchedEffect
        val index = vm.sources.indexOfFirst { it.key == focus }
        if (index >= 0) {
            expandedKey = focus
            vm.consumePluginFocusKey()
            runCatching { listState.scrollToItem(index) }
        }
    }
    // 不能用 remember 缓存（key 放 vm.sources）：vm.sources 是同一个
    // SnapshotStateList 对象、key 永不变，缓存里一直是旧 InstalledSource
    // 副本——点开关内存和 DB 都翻了，行里 enabled 还是旧值，开关像点不动
    // （2026-12-28 v1.0.114 真机录屏）。直接每次重组现算（几十个源，
    // 读 vm.sources 本身订阅变更，补丁后立即重组翻转）。
    val orderedSources = run {
        val byKey = vm.sources.associateBy { it.key }
        val orderedKeySet = orderedKeys.toSet()
        orderedKeys.mapNotNull { byKey[it] } +
            vm.sources.filter { it.key !in orderedKeySet }
    }

    fun checkDragSwap() {
        val key = draggingKey ?: return
        val info = listState.layoutInfo
        val dragging = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val center = dragging.offset + dragOffsetY + dragging.size / 2f
        // 中心越过邻行中线才换位（此前一进邻行边界就换，行提前让位显跳）
        val target = info.visibleItemsInfo.firstOrNull { item ->
            val itemKey = item.key as? String
            if (itemKey == null || itemKey == key) return@firstOrNull false
            if (center < item.offset || center >= item.offset + item.size) {
                return@firstOrNull false
            }
            val itemCenter = item.offset + item.size / 2f
            if (item.offset > dragging.offset) center > itemCenter
            else center < itemCenter
        } ?: return
        val from = orderedKeys.indexOf(key)
        val to = orderedKeys.indexOf(target.key as String)
        if (from < 0 || to < 0 || from == to) return
        orderedKeys = SourceOrder.moved(orderedKeys, from, to)
        // 换位后布局偏移变到目标行原位置，补偿差值保持手指下视觉连续
        dragOffsetY += dragging.offset - target.offset
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun onDragStart(key: String) {
        if (batchMode) return
        draggingKey = key
        dragOffsetY = 0f
        expandedKey = null
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun onDrag(deltaY: Float) {
        if (draggingKey == null) return
        dragOffsetY += deltaY
        checkDragSwap()
    }

    fun onDragEnd() {
        if (draggingKey == null) return
        val keys = orderedKeys
        draggingKey = null
        dragOffsetY = 0f
        lastDragEndAt = System.currentTimeMillis()
        vm.reorderSources(keys)
    }

    // 拖到列表上下边缘自动滚动，边滚边换位（源多时能拖过一屏）。
    // 帧同步 + 按探入边缘深度比例加速（此前定速步进，
    // 与 90/120Hz 刷新率错拍且慢，边缘拖动一顿一顿）
    LaunchedEffect(draggingKey) {
        if (draggingKey == null) return@LaunchedEffect
        val edgePx = with(density) { 90.dp.toPx() }
        val maxSpeedPxPerSec = with(density) { 720.dp.toPx() }
        var lastFrameNanos = 0L
        while (true) {
            val frameNanos = withFrameNanos { it }
            val dtSec = if (lastFrameNanos == 0L) {
                0f
            } else {
                (frameNanos - lastFrameNanos) / 1_000_000_000f
            }
            lastFrameNanos = frameNanos
            if (dtSec <= 0f) continue
            val info = listState.layoutInfo
            val dragging = info.visibleItemsInfo
                .firstOrNull { it.key == draggingKey } ?: continue
            val center = dragging.offset + dragOffsetY + dragging.size / 2f
            val topEdge = info.viewportStartOffset + edgePx
            val bottomEdge = info.viewportEndOffset - edgePx
            val penetration = when {
                center < topEdge -> (topEdge - center) / edgePx
                center > bottomEdge -> (center - bottomEdge) / edgePx
                else -> 0f
            }
            if (penetration > 0f) {
                val direction = if (center < topEdge) -1f else 1f
                val speed = maxSpeedPxPerSec * penetration.coerceIn(0.15f, 1f)
                listState.scrollBy(direction * speed * dtSec)
                checkDragSwap()
            }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importPluginFile(it) } }

    LaunchedEffect(Unit) { vm.refreshSubscriptions() }

    Column(Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)) {
        // 顶栏：返回 + 插件管理 + 「+」+「⋮」（设置在「我的」页）
        Row(
            Modifier.fillMaxWidth().height(52.dp)
                .padding(start = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .clickable { vm.goBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.ArrowBackIosNew, contentDescription = "返回",
                    tint = Palette.Text, modifier = Modifier.size(19.dp),
                )
            }
            Text(
                "插件管理", fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Box {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .clickable(enabled = !vm.importingPlugins) { addMenuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Add, contentDescription = "添加插件",
                        tint = if (vm.importingPlugins) Palette.Muted else Palette.Text,
                        modifier = Modifier.size(24.dp),
                    )
                }
                DropdownMenu(
                    expanded = addMenuOpen,
                    onDismissRequest = { addMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("订阅链接导入") },
                        onClick = {
                            addMenuOpen = false
                            inputText = ""
                            inputMode = PluginInputMode.Subscription
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("单个插件链接") },
                        onClick = {
                            addMenuOpen = false
                            inputText = ""
                            inputMode = PluginInputMode.SingleUrl
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("本地文件（.yqp/.js/.json）") },
                        onClick = {
                            addMenuOpen = false
                            fileLauncher.launch(arrayOf("*/*"))
                        },
                    )
                }
            }
            Box {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .clickable { moreMenuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.MoreVert, contentDescription = "更多",
                        tint = Palette.Text, modifier = Modifier.size(22.dp),
                    )
                }
                DropdownMenu(
                    expanded = moreMenuOpen,
                    onDismissRequest = { moreMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("更新插件") },
                        enabled = !vm.importingPlugins,
                        onClick = {
                            moreMenuOpen = false
                            vm.updatePlugins()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("同步订阅") },
                        enabled = !vm.importingPlugins,
                        onClick = {
                            moreMenuOpen = false
                            vm.syncSubscriptions()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("批量管理") },
                        onClick = {
                            moreMenuOpen = false
                            batchMode = true
                            selectedKeys = emptySet()
                            expandedKey = null
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("订阅源管理") },
                        onClick = {
                            moreMenuOpen = false
                            vm.refreshSubscriptions()
                            showSubscriptions = true
                        },
                    )
                }
            }
        }

        if (vm.importingPlugins) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                color = Palette.PrimaryText,
            )
        }
        vm.importMessage?.let { message ->
            Text(
                message, color = Palette.PrimaryText, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
        }

        if (batchMode) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已选 ${selectedKeys.size} 个",
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                BatchAction("全选") {
                    selectedKeys = vm.sources.map { it.key }.toSet()
                }
                BatchAction("启用", enabled = selectedKeys.isNotEmpty()) {
                    vm.setSourcesEnabled(selectedKeys, true)
                }
                BatchAction("停用", enabled = selectedKeys.isNotEmpty()) {
                    vm.setSourcesEnabled(selectedKeys, false)
                }
                BatchAction(
                    "删除", enabled = selectedKeys.isNotEmpty(),
                    color = Palette.Danger,
                ) { pendingBatchDelete = true }
                BatchAction("完成") {
                    batchMode = false
                    selectedKeys = emptySet()
                }
            }
            HorizontalDivider(color = Palette.Outline)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp, top = 4.dp,
                // 全屏页无底栏：导航栏 inset+16dp（旧固定 132dp 多留空白）
                bottom = UiTokens.bottomContentPadding(withChrome = false),
            ),
        ) {
            if (vm.sources.isEmpty()) {
                item {
                    Column(Modifier.padding(horizontal = 6.dp, vertical = 28.dp)) {
                        Text(
                            "还没添加插件",
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "软件不带内容，插件自己添加。点右上角「+」：" +
                                "粘贴订阅链接批量导入、粘贴单个插件链接，" +
                                "或选择本地 .yqp / .js / .json 文件。" +
                                "兼容元气听书 .yqp 与 MusicFree 插件。",
                            color = Palette.Muted, fontSize = 13.sp,
                        )
                    }
                }
            }
            itemsIndexed(
                orderedSources,
                key = { _, s -> s.key },
                contentType = { _, _ -> "plugin" },
            ) { index, source ->
              Box(
                Modifier
                    .zIndex(if (draggingKey == source.key) 1f else 0f)
                    .animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = null,
                        // 被拖行不做位置动画（跟手平移，动画会与手指打架显粘）；
                        // 其余行弹簧让位
                        // 只在拖动排序时弹簧让位；平时点开关/列表更新
                        // 不做位置动画，防整表动画卡顿吞点击
                        placementSpec = if (draggingKey == null ||
                            draggingKey == source.key
                        ) {
                            null
                        } else {
                            spring(
                                dampingRatio = 0.9f,
                                stiffness = Spring.StiffnessMediumLow,
                            )
                        },
                    ),
              ) {
                Column {
                PluginRow(
                    vm = vm,
                    source = source,
                    isCurrent = vm.currentSource?.key == source.key,
                    expanded = expandedKey == source.key,
                    batchMode = batchMode,
                    selected = source.key in selectedKeys,
                    dragging = draggingKey == source.key,
                    dragOffsetState = dragOffsetState,
                    onDragStart = { onDragStart(source.key) },
                    onDrag = { onDrag(it) },
                    onDragEnd = { onDragEnd() },
                    onRowClick = {
                        // 拖完松手不误触展开
                        if (draggingKey != null ||
                            System.currentTimeMillis() - lastDragEndAt < 300
                        ) {
                            // 刚拖完，忽略这次点击
                        } else if (batchMode) {
                            selectedKeys = if (source.key in selectedKeys) {
                                selectedKeys - source.key
                            } else {
                                selectedKeys + source.key
                            }
                        } else {
                            expandedKey =
                                if (expandedKey == source.key) null else source.key
                        }
                    },
                    onDelete = { pendingDelete = source },
                )
                }
              }
            }
            if (vm.sources.isNotEmpty()) {
                item {
                    Text(
                        "共 ${vm.sources.size} 个插件 · 长按拖动排序，" +
                            "当前源用于首页与搜索取书",
                        color = Palette.Muted, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }

    // 订阅 / 单链接输入（链接只进导入逻辑，确认后清空输入框）
    inputMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { inputMode = null },
            title = {
                Text(
                    if (mode == PluginInputMode.Subscription) {
                        "订阅链接导入"
                    } else {
                        "单个插件链接"
                    },
                )
            },
            text = {
                Column {
                    Text(
                        if (mode == PluginInputMode.Subscription) {
                            "粘贴订阅链接，一次批量导入订阅里的全部插件。" +
                                "链接加密保存在本机供同步，不显示完整链接。"
                        } else {
                            "粘贴单个插件 .js 链接导入。"
                        },
                        color = Palette.Muted, fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("https://…", fontSize = 13.sp) },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inputText.isNotBlank() && !vm.importingPlugins,
                    onClick = {
                        val url = inputText.trim()
                        inputText = ""
                        inputMode = null
                        if (mode == PluginInputMode.Subscription) {
                            vm.importMusicFreeSubscription(url)
                        } else {
                            vm.importMusicFreeUrl(url)
                        }
                    },
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { inputMode = null }) { Text("取消") }
            },
        )
    }

    // 订阅源管理：只显示名称/域名/上次同步，不显示完整链接
    if (showSubscriptions) {
        AlertDialog(
            onDismissRequest = { showSubscriptions = false },
            title = { Text("订阅源管理") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (vm.subscriptions.isEmpty()) {
                        Text(
                            "还没有订阅。用「+ → 订阅链接导入」添加后，" +
                                "这里可以同步或删除订阅。",
                            color = Palette.Muted, fontSize = 13.sp,
                        )
                    }
                    vm.subscriptions.forEach { sub ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    sub.name, fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    sub.host + if (sub.lastSyncAt > 0) {
                                        " · 上次同步 ${fmtRelativeTime(sub.lastSyncAt)}"
                                    } else {
                                        " · 还没同步过"
                                    },
                                    color = Palette.Muted, fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                enabled = !vm.importingPlugins,
                                onClick = {
                                    showSubscriptions = false
                                    vm.syncSubscription(sub.id)
                                },
                            ) { Text("同步") }
                            TextButton(onClick = { vm.deleteSubscription(sub.id) }) {
                                Text("删除", color = Palette.Danger)
                            }
                        }
                        HorizontalDivider(color = Palette.Outline)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "订阅链接加密保存在本机，只显示域名；" +
                            "删除订阅不删已导入的插件。",
                        color = Palette.Muted, fontSize = 12.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubscriptions = false }) { Text("关闭") }
            },
        )
    }

    pendingDelete?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除插件") },
            text = { Text("删除「${source.name}」？书架和历史里的书还在，插件删了就播不了。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    if (expandedKey == source.key) expandedKey = null
                    vm.deleteSource(source.key)
                }) { Text("删除", color = Palette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }

    if (pendingBatchDelete) {
        AlertDialog(
            onDismissRequest = { pendingBatchDelete = false },
            title = { Text("批量删除") },
            text = { Text("删除选中的 ${selectedKeys.size} 个插件？书架和历史里的书还在。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingBatchDelete = false
                    vm.deleteSources(selectedKeys)
                    selectedKeys = emptySet()
                    batchMode = false
                }) { Text("删除", color = Palette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingBatchDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun BatchAction(
    label: String,
    enabled: Boolean = true,
    color: Color = Palette.PrimaryText,
    onClick: () -> Unit,
) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = if (enabled) color else Palette.Muted,
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun PluginRow(
    vm: AppViewModel,
    source: InstalledSource,
    isCurrent: Boolean,
    expanded: Boolean,
    batchMode: Boolean,
    selected: Boolean,
    dragging: Boolean = false,
    dragOffsetState: MutableFloatState? = null,
    onDragStart: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    modifier: Modifier = Modifier,
    onRowClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 2.dp)
            .graphicsLayer {
                // 绘制阶段读偏移：移动只平移本行图层，零重组
                translationY = if (dragging) {
                    dragOffsetState?.floatValue ?: 0f
                } else {
                    0f
                }
                shadowElevation = if (dragging) 8f else 0f
                shape = RoundedCornerShape(16.dp)
                clip = false
            },
    ) {
        // 行样式照选择站源浮层：无独立大卡片，当前源浅灰底+灰边框+对勾
        Row(
            Modifier.fillMaxWidth().height(60.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    when {
                        dragging -> Palette.Surface
                        isCurrent -> Palette.AccentSoft
                        else -> Color.Transparent
                    },
                )
                .then(
                    if (isCurrent) {
                        Modifier.border(
                            1.dp, Palette.Accent.copy(alpha = 0.55f),
                            RoundedCornerShape(16.dp),
                        )
                    } else {
                        Modifier
                    },
                )
                // 长按整行拖动排序（批量管理时禁用）；手柄可直接拖，见行尾
                .pointerInput(source.key, batchMode) {
                    if (!batchMode) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                        ) { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount.y)
                        }
                    }
                }
                .clickable(onClick = onRowClick)
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (batchMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onRowClick() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Palette.Accent,
                        checkmarkColor = Palette.OnPrimary,
                    ),
                    modifier = Modifier.size(36.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(sourceIconColors(source))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    homeSourceShortName(source.name),
                    color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        source.name, fontSize = 15.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (source.enabled) Palette.Text else Palette.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isCurrent) {
                        Spacer(Modifier.width(7.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(Palette.Accent)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                "当前", color = Palette.OnPrimary,
                                fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                lineHeight = 13.sp,
                            )
                        }
                    }
                }
                // 一行灰说明：只拼真字段（版本/作者/能力/付费标记/今日调用）
                Text(
                    buildString {
                        append(source.version)
                        append(" · ")
                        append(
                            source.author?.takeIf { it.isNotBlank() }
                                ?: if (source.format == "musicfree") {
                                    "MusicFree 插件"
                                } else {
                                    ".yqp 源"
                                },
                        )
                        if (source.capabilities.isNotEmpty()) {
                            append(" · ")
                            append(source.capabilities.take(3).joinToString("/"))
                        }
                        append(if (source.paid) " · 付费" else " · 免费")
                        if (source.paid) {
                            append(" · 今日调用 ${vm.pointsCallsToday[source.key] ?: 0} 次")
                        }
                    },
                    color = Palette.Muted, fontSize = 12.sp, lineHeight = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (isCurrent) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(999.dp))
                        .background(Palette.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Check, contentDescription = "当前源",
                        tint = Palette.OnPrimary, modifier = Modifier.size(13.dp),
                    )
                }
            }
            CompactSwitch(
                checked = source.enabled,
                onCheckedChange = { vm.setSourceEnabled(source.key, it) },
            )
            Icon(
                if (expanded) {
                    Icons.Rounded.KeyboardArrowDown
                } else {
                    Icons.Rounded.ChevronRight
                },
                contentDescription = if (expanded) "收起详情" else "展开详情",
                tint = Palette.Muted, modifier = Modifier.size(20.dp),
            )
            if (!batchMode) {
                // 拖动手柄：按住直接拖（整行长按也可拖）
                Box(
                    Modifier.size(width = 26.dp, height = 44.dp)
                        .pointerInput(source.key) {
                            detectDragGestures(
                                onDragStart = { onDragStart() },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() },
                            ) { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount.y)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = "拖动排序",
                        tint = if (dragging) Palette.PrimaryText else Palette.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (expanded && !batchMode) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(start = 58.dp, end = 11.dp, top = 4.dp, bottom = 14.dp),
            ) {
                source.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(desc, color = Palette.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    if (source.format == "musicfree") {
                        "MusicFree 插件 · ${source.version}" +
                            (source.author?.let { " · $it" } ?: "")
                    } else {
                        "元气 .yqp 插件 · ${source.version}" +
                            (source.author?.let { " · $it" } ?: "") +
                            if (source.isJavascript) " · JS 模块" else " · 声明式"
                    },
                    color = Palette.Muted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (source.paid) "付费插件" else "免费插件",
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        )
                        Text(
                            when {
                                source.paidOverride != -1 -> "手动标记，优先于自动判定"
                                source.autoPaid -> "自动判定：调用付费接口"
                                else -> "自动判定：未调用付费接口"
                            } + if (source.paid) {
                                " · 今日调用 ${vm.pointsCallsToday[source.key] ?: 0} 次"
                            } else {
                                ""
                            },
                            color = Palette.Muted, fontSize = 12.sp,
                        )
                    }
                    CompactSwitch(
                        checked = source.paid,
                        onCheckedChange = { vm.setSourcePaid(source, it) },
                    )
                }
                Text(
                    "省积分模式（设置里开关，默认开）只管付费插件：" +
                        "不进全部源搜索、首页不自动加载、关预缓冲、" +
                        "自动换源不换付费。",
                    color = Palette.Muted, fontSize = 12.sp,
                )
                Spacer(Modifier.height(4.dp))
                // 登录入口 + 设置项（MusicFree userVariables 复用同一表单）
                SourceLoginAndSettings(vm, source)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCurrent) {
                        Text(
                            "已是当前源", color = Palette.Muted,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    } else {
                        DetailAction("设为当前源") { vm.setCurrentSource(source.key) }
                    }
                    if (source.format == "musicfree" &&
                        !source.srcUrl.isNullOrBlank()
                    ) {
                        DetailAction(
                            if (vm.importingPlugins) "更新中…" else "更新",
                            enabled = !vm.importingPlugins,
                        ) { vm.updatePlugin(source.key) }
                    }
                    Spacer(Modifier.weight(1f))
                    DetailAction("删除", color = Palette.Danger, onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun DetailAction(
    label: String,
    enabled: Boolean = true,
    color: Color = Palette.PrimaryText,
    onClick: () -> Unit,
) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = if (enabled) color else Palette.Muted,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/**
 * 紧凑开关：轨道 42x24dp、滑块 18dp（Material 默认 52x32 在 60dp 行里
 * 显巨大，用户 2026-12-28「开关巨大，点不了关闭」）。触区 48x36dp 不缩，
 * toggleable 子节点直接消费点按，不被整行长按拖拽/点击手势吞。
 */
@Composable
private fun CompactSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        label = "compactSwitchThumb",
    )
    Box(
        Modifier.size(width = 48.dp, height = 36.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 42.dp, height = 24.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (checked) Palette.Accent else Palette.Surface2,
                )
                .border(
                    0.7.dp,
                    if (checked) Palette.Accent else Palette.Outline,
                    RoundedCornerShape(999.dp),
                ),
        ) {
            Box(
                Modifier.offset(x = thumbOffset, y = 2.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    // 开态滑块走 OnPrimary：纯白档轨道浅灰+白滑块开/关分不清，
                    // 深灰滑块保状态可辨（浅色档 OnPrimary=白，与原来一致）
                    .background(if (checked) Palette.OnPrimary else Color.White)
                    .border(0.5.dp, Palette.Outline, CircleShape),
            )
        }
    }
}
