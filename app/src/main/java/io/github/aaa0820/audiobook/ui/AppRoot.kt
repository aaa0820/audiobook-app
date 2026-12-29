package io.github.aaa0820.audiobook.ui

import io.github.aaa0820.audiobook.data.cleanBookTitle

import android.app.Activity
import android.os.Build
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/**
 * 简单干净的壳：白底、细线分层；底栏四入口（首页/订阅/书架/我的，
 * 订阅页 2026-12-28 用户「单独加个订源」单独成页），迷你播放器是底栏上方
 * 整宽悬浮胶囊（有当前书且在带底栏的页才显）。
 * 详情/播放器/插件/登录/诊断/收藏/作者等子页全屏带返回，不带底栏。
 *
 * 底栏照漫读（Yomari）样式（2026-12-29 用户「把底栏变成漫读那样式的」+参考图）：
 * 左侧悬浮毛玻璃胶囊四入口 + 右侧分离的同高圆形搜索按钮（搜索唯一入口，
 * 首页顶行不再放搜索框防重复），距边/距底 14dp、间距 10dp、高 64dp，
 * 选中是 56dp 整圆浅砖红填充包住图标+文字、砖红字（漫读为蓝色，听书走砖红强调）。
 * 内容层全屏延伸到停靠区下方并注册为 Haze source，滚动时封面在毛玻璃下透出模糊；
 * 图标文字在模糊层之上绘制。各列表 contentPadding 底部走
 * UiTokens.bottomContentPadding()：导航栏 inset+底栏+迷你条(有才算)+16dp 动态留白。
 * Haze 1.5.1：Android 12L(API 32)+ 真模糊，API 32 以下（含 minSdk 23）自动回退
 * 半透明 scrim（fallbackTint），不崩、不黑屏。
 */
@Composable
fun AppRoot(vm: AppViewModel) {
    val showChrome = vm.screen == Screen.Home || vm.screen == Screen.Subscribe ||
        vm.screen == Screen.Shelf ||
        vm.screen == Screen.Profile ||
        vm.screen == Screen.Search
    val hazeState = remember { HazeState() }
    // 系统返回键与界面返回按钮同一套逻辑（BackLogic）；首页双击退出
    val context = LocalContext.current
    // 必须是 state：普通 remember{0L} 赋值只改局部变量，重组后归零，
    // 两次返回之间只要重组一次（如播放 tick）双击退出就永远触发不了
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler {
        if (!vm.goBack()) {
            val now = System.currentTimeMillis()
            if (now - lastBackAt < 2000) {
                (context as? Activity)?.finish()
            } else {
                lastBackAt = now
                Toast.makeText(context, "再按一次退出", Toast.LENGTH_SHORT).show()
            }
        }
    }
    // 底栏覆盖内容，内容不再吃 Scaffold 底 inset；各页 padding 传零，底部留白走 contentPadding
    val padding = PaddingValues(0.dp)
    // 迷你胶囊显隐同步给各列表算底部留白（无书时不多留一截空白）
    val miniVisible = showChrome && vm.currentBook != null
    SideEffect { UiTokens.miniPlayerVisible = miniVisible }
    // 播放器/详情沉浸：背景铺满到状态栏下（不吃 statusBarsPadding），
    // 内容层各自加状态栏留白；状态栏透明+浅色图标（深底），离开恢复主题明暗
    val immersive = vm.screen == Screen.Player || vm.screen == Screen.Detail
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = if (immersive) false else !Palette.isDark
            controller.isAppearanceLightNavigationBars = if (immersive) false else !Palette.isDark
        }
    }
    // 播放页沉浸全屏（2026-12-26 用户定，经典/简洁两样式都沉浸）：
    // 隐藏状态栏+导航栏，手势滑出临时显示（transient），背景渐变铺满含挖孔区；
    // 退出播放页恢复系统栏与挖孔模式。详情页只铺背景不隐藏（原样）。
    val playerImmersive = vm.screen == Screen.Player
    DisposableEffect(playerImmersive) {
        val window = (context as? Activity)?.window
        if (playerImmersive && window != null) setPlayerImmersive(window, hide = true)
        onDispose {
            if (playerImmersive && window != null) setPlayerImmersive(window, hide = false)
        }
    }
    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        Box(
            Modifier.fillMaxSize().then(if (immersive) Modifier else Modifier.statusBarsPadding())
                .then(if (showChrome) Modifier.hazeSource(hazeState) else Modifier)
        ) {
            when (vm.screen) {
                Screen.Home -> HomeScreen(vm, padding)
                Screen.Subscribe -> SubscriptionScreen(vm, padding)
                Screen.Shelf -> ShelfScreen(vm, padding)
                Screen.Profile -> MineScreen(vm, padding)
                Screen.Search -> SearchScreen(vm, padding)
                Screen.Detail -> DetailScreen(vm, padding)
                Screen.Player -> PlayerScreen(vm, padding)
                Screen.Sources -> SourcesScreen(vm, padding)
                Screen.SourceLogin -> SourceLoginScreen(vm, padding)
                Screen.DiagLog -> DiagLogScreen(vm, padding)
                Screen.XimalayaLogin -> XimalayaLoginScreen(vm, padding)
                Screen.XimalayaList -> XimalayaListScreen(vm, padding)
                Screen.XimalayaAuthor -> XimalayaAuthorScreen(vm, padding)
            }
        }
        // 首页换源胶囊+右上角喜马账号头像悬浮层（2026-12-29 用户录屏+「悬浮，不固定在一个地方」）：
        // 在 Haze source 之外渲染（同底栏），滚动时一直悬浮、内容从毛玻璃下过
        if (vm.screen == Screen.Home) {
            Box(Modifier.align(Alignment.TopStart).fillMaxWidth().zIndex(1f)) {
                HomeSourceCapsuleOverlay(vm, hazeState)
            }
        }
        if (showChrome) {
            // 漫读式停靠区：悬浮毛玻璃胶囊（四入口）+ 右侧独立圆形搜索钮，
            // 两者同高 64dp、同毛玻璃/描边/阴影（照 Yomari .bottom-dock/.bottom-nav/.nav-search-btn 量）
            val dockGlass = HazeStyle(
                backgroundColor = Color.Transparent,
                tint = HazeTint(Palette.Surface.copy(alpha = 0.55f)),
                blurRadius = 20.dp,
                noiseFactor = 0.04f,
                fallbackTint = HazeTint(Palette.Surface.copy(alpha = 0.94f)),
            )
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = UiTokens.DockMargin),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).height(UiTokens.DockHeight)
                        .shadow(14.dp, RoundedCornerShape(999.dp), clip = false)
                        .clip(RoundedCornerShape(999.dp))
                        .hazeEffect(state = hazeState, style = dockGlass)
                        .border(1.dp, Palette.Outline.copy(alpha = 0.9f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavItem("首页", Icons.Rounded.Home, vm.tab == Screen.Home && vm.screen != Screen.Search) {
                        vm.selectTab(Screen.Home)
                    }
                    NavItem("订阅", Icons.Rounded.Headphones, vm.tab == Screen.Subscribe && vm.screen != Screen.Search) {
                        vm.selectTab(Screen.Subscribe)
                    }
                    NavItem("书架", Icons.Rounded.MenuBook, vm.tab == Screen.Shelf && vm.screen != Screen.Search) {
                        vm.selectTab(Screen.Shelf)
                    }
                    NavItem("我的", Icons.Rounded.Person, vm.tab == Screen.Profile && vm.screen != Screen.Search) {
                        vm.selectTab(Screen.Profile)
                    }
                }
                // 圆形搜索按钮：搜索唯一入口（首页顶行搜索框已撤，防重复入口）
                val searchActive = vm.screen == Screen.Search
                Box(
                    Modifier.size(UiTokens.DockHeight)
                        .shadow(14.dp, CircleShape, clip = false)
                        .clip(CircleShape)
                        .hazeEffect(state = hazeState, style = dockGlass)
                        .background(
                            if (searchActive) Palette.AccentSoft.copy(alpha = 0.9f)
                            else Color.Transparent
                        )
                        .border(
                            1.dp,
                            if (searchActive) Palette.Accent.copy(alpha = 0.22f)
                            else Palette.Outline.copy(alpha = 0.9f),
                            CircleShape,
                        )
                        .semantics {
                            role = Role.Button
                            selected = searchActive
                        }
                        .clickable { vm.screen = Screen.Search },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Search, contentDescription = "搜索",
                        tint = if (searchActive) Palette.AccentText else Palette.Text,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
        // 迷你播放条照参考录屏（2026-12-29 用户「看这个」指底部播放栏）：
        // 整宽悬浮胶囊，圆封面+集名/书名+暂停/下一集；无进度线、无关闭钮，
        // 尺寸照参考图缩小（用户「去掉，我看我们的有点大」）。
        if (miniVisible) {
            MiniCapsule(
                vm,
                // zIndex+独立图层：压在磨砂底栏/Haze 内容层之上，
                // 防每秒 tick 重组时被内容层盖住闪烁（2026-12-28 录屏）
                Modifier.align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .graphicsLayer { }
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    // 底栏顶（边距+高）之上再隔 MiniPlayerGap，与留白口径同源
                    .padding(
                        bottom = UiTokens.DockMargin + UiTokens.DockHeight +
                            UiTokens.MiniPlayerGap,
                    ),
            )
        }
    }
}

/**
 * 播放页沉浸全屏开关：hide 时隐藏状态栏+导航栏、手势滑出临时显示，
 * 挖孔区短边全铺（背景渐变含挖孔）；恢复时 show 系统栏、行为与挖孔模式回默认。
 * 目录等弹层打开后由 PlayerScreen 再调一次 hide，防弹层窗口把系统栏带回来跳动。
 */
internal fun setPlayerImmersive(window: Window, hide: Boolean) {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    if (hide) {
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val attrs = window.attributes
        attrs.layoutInDisplayCutoutMode = if (hide) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        window.attributes = attrs
    }
}

@Composable
private fun MiniCapsule(vm: AppViewModel, modifier: Modifier = Modifier) {
    val book = vm.currentBook ?: return
    val context = LocalContext.current
    // 预加载播放器大图：迷你条在时先把 1080 大封面烘进缓存，点进播放页首帧即出图
    androidx.compose.runtime.LaunchedEffect(book.coverUrl) {
        book.coverUrl?.let { url ->
            coil.Coil.imageLoader(context).enqueue(
                coverRequest(context, book, upgradeCoverUrl(url), 0, sizePx = 1080, sharpen = true),
            )
        }
    }
    val chapter = vm.currentChapter
    // 照参考图量（921px宽≈360dp）：播放条高约50dp、圆封面约38-40dp，
    // 集名粗体一行+书名灰字一行，右暂停/下一集。无进度线、无×。
    Box(
        modifier
            .shadow(8.dp, RoundedCornerShape(999.dp), clip = false)
            .clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface.copy(alpha = 0.96f))
            .border(0.7.dp, Palette.Outline, RoundedCornerShape(999.dp))
            .clickable { vm.openPlayer() },
    ) {
        Row(
            Modifier.fillMaxWidth().height(UiTokens.MiniPlayerHeight)
                .padding(start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape)) {
                Cover(book, 40.dp, 40.dp, titleSize = 0, contentDescription = book.title)
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    chapter?.title?.takeIf { it.isNotBlank() } ?: cleanBookTitle(book.title),
                    color = Palette.Text, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    cleanBookTitle(book.title) +
                        if (vm.player.playing) "" else " · 已暂停",
                    color = Palette.Muted, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).clickable { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                if (vm.playerBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Palette.Text, strokeWidth = 2.dp,
                    )
                } else Icon(
                    if (vm.player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (vm.player.playing) "暂停" else "播放",
                    tint = Palette.Text, modifier = Modifier.size(24.dp),
                )
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .clickable(enabled = vm.hasNextChapter()) { vm.jumpChapter(1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.SkipNext, contentDescription = "下一集",
                    tint = if (vm.hasNextChapter()) Palette.Text else Palette.Muted,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    // 照漫读 .nav-pill：选中整圆 56dp 浅砖红填充+砖红细环，图标+文字一起包住；
    // 未选中深字半粗（参考图黑图标黑字），压在毛玻璃上也读得清
    val fg = if (active) Palette.AccentText else Palette.Text.copy(alpha = 0.82f)
    Box(
        Modifier.weight(1f).fillMaxHeight()
            .clip(RoundedCornerShape(999.dp))
            .semantics {
                role = Role.Tab
                selected = active
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.size(56.dp)
                .clip(CircleShape)
                .background(
                    if (active) Palette.AccentSoft.copy(alpha = 0.9f) else Color.Transparent
                )
                .border(
                    1.dp,
                    if (active) Palette.Accent.copy(alpha = 0.22f) else Color.Transparent,
                    CircleShape,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            Icon(
                icon, contentDescription = null,
                tint = fg,
                modifier = Modifier.size(23.dp),
            )
            Spacer(Modifier.height(1.dp))
            Text(
                label, fontSize = 11.sp, lineHeight = 12.sp,
                color = fg,
                fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}
