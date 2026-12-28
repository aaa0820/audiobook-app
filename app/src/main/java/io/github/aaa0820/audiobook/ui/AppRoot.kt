package io.github.aaa0820.audiobook.ui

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
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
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
 * 订阅页 2026-12-28 用户「单独加个订源」单独成页），迷你播放器默认左下悬浮胶囊。
 * 详情/播放器与「我的」子页（历史/插件/播放设置/等级/成就）全屏带返回，不带底栏。
 *
 * 底栏磨砂（用户 2026-12-24 定，只底栏、其他页不加重毛玻璃）：内容层全屏延伸到
 * 底栏下方并注册为 Haze source，底栏独立圆角卡覆盖其上做背景模糊+高不透明底，胶囊白色悬浮其上方左侧，
 * 滚动时封面/文字在底栏下透出模糊；图标文字在模糊层之上绘制，对比不受影响，
 * 选中态仍风格色。各列表 contentPadding 底部留 232dp，滚到底最后一项不被底栏压住。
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
    var lastBackAt = remember { 0L }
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
                Screen.ProfileEdit -> ProfileEditScreen(vm, padding)
                Screen.Search -> SearchScreen(vm, padding)
                Screen.Detail -> DetailScreen(vm, padding)
                Screen.Player -> PlayerScreen(vm, padding)
                Screen.Sources -> SourcesScreen(vm, padding)
                Screen.PlaybackSettings -> PlaybackSettingsScreen(vm, padding)
                Screen.Level -> LevelScreen(vm, padding)
                Screen.Achievement -> AchievementScreen(vm, padding)
                Screen.SourceLogin -> SourceLoginScreen(vm, padding)
                Screen.DiagLog -> DiagLogScreen(vm, padding)
                Screen.XimalayaLogin -> XimalayaLoginScreen(vm, padding)
                Screen.XimalayaList -> XimalayaListScreen(vm, padding)
                Screen.XimalayaAuthor -> XimalayaAuthorScreen(vm, padding)
            }
        }
        if (showChrome) {
            // 底栏分层（2026-12-24 用户真机：整块磨砂糊、书名透出）：底栏独立圆角卡，
            // 磨砂底 alpha 0.88 只透模糊不透文字，
            // 细边框定界，选中态胶囊底。内容底部 padding 232dp 不被盖。
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(60.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .hazeEffect(
                            state = hazeState,
                            style = HazeStyle(
                                backgroundColor = Color.Transparent,
                                tint = HazeTint(Palette.Surface.copy(alpha = 0.88f)),
                                blurRadius = 24.dp,
                                noiseFactor = 0.04f,
                                fallbackTint = HazeTint(Palette.Surface.copy(alpha = 0.96f)),
                            ),
                        )
                        .border(0.7.dp, Palette.Outline, RoundedCornerShape(20.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavItem("首页", Icons.Rounded.Home, vm.tab == Screen.Home) {
                        vm.selectTab(Screen.Home)
                    }
                    NavItem("订阅", Icons.Rounded.Headphones, vm.tab == Screen.Subscribe) {
                        vm.selectTab(Screen.Subscribe)
                    }
                    NavItem("书架", Icons.Rounded.MenuBook, vm.tab == Screen.Shelf) {
                        vm.selectTab(Screen.Shelf)
                    }
                    NavItem("我的", Icons.Rounded.Person, vm.tab == Screen.Profile) {
                        vm.selectTab(Screen.Profile)
                    }
                }
            }
        }
        // 迷你播放器默认就是左下悬浮胶囊（用户 2026-12-24「直接这样」，不再用整条条形）：
        // 白色圆角胶囊 / 左圆封面 / 中间播放键+进度环 / 右 × 关闭，悬浮底栏上方左侧。
        if (showChrome && vm.currentBook != null) {
            MiniCapsule(
                vm,
                // zIndex+独立图层：压在磨砂底栏/Haze 内容层之上，
                // 防每秒 tick 重组时被内容层盖住闪烁（2026-12-28 录屏）
                Modifier.align(Alignment.BottomStart)
                    .zIndex(2f)
                    .graphicsLayer { }
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 84.dp),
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
    // 预加载播放器大图：点胶囊进全屏时封面已在缓存，不先出字后出图。
    // sharpen 与播放页同请求形状（Transformation+INEXACT），否则缓存条目对不上白预加载
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(book.coverUrl) {
        book.coverUrl?.let { url ->
            coil.Coil.imageLoader(context).enqueue(
                coverRequest(context, book, upgradeCoverUrl(url), 0, sizePx = 1080, sharpen = true),
            )
        }
    }
    val chapter = vm.currentChapter
    // 照参考图量：胶囊约屏宽 1/3、高 56dp（132x56dp），圆封面 46dp、
    // 播放进度环 38dp、× 触区 30dp；白色底+轻阴影，悬浮不占满整行。
    Row(
        modifier
            .shadow(8.dp, RoundedCornerShape(999.dp), clip = false)
            .clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface)
            .border(0.7.dp, Palette.Outline, RoundedCornerShape(999.dp))
            .height(56.dp)
            .padding(start = 5.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 点封面进全屏播放器；播放键直接播放/暂停不进播放器（整行不设点击防抢键）
        Box(Modifier.size(46.dp).clip(CircleShape).clickable { vm.openPlayer() }) {
            Cover(book, 46.dp, 46.dp, titleSize = 0, contentDescription = book.title)
        }
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = {
                    val dur = vm.player.durationSec.takeIf { it > 0 }
                        ?: chapter?.durationSec?.toFloat() ?: 0f
                    if (dur > 0) (vm.player.positionSec / dur).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier.size(38.dp),
                color = Palette.Text,
                trackColor = Palette.Surface2,
                strokeWidth = 2.5.dp,
            )
            Box(
                Modifier.size(34.dp).clip(CircleShape).clickable { vm.togglePlay() },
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
                    tint = Palette.Text, modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(2.dp))
        Box(
            Modifier.size(30.dp).clip(CircleShape).clickable { vm.closeMiniPlayer() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Close, contentDescription = "关闭播放器",
                tint = Palette.Muted, modifier = Modifier.size(18.dp),
            )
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
    Column(
        Modifier.weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) Palette.AccentSoft else Color.Transparent)
            .semantics {
                role = Role.Tab
                selected = active
            }
            .clickable(onClick = onClick).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = null,
            tint = if (active) Palette.AccentText else Palette.Muted,
            modifier = Modifier.size(23.dp),
        )
        Text(
            label, fontSize = 11.sp,
            color = if (active) Palette.AccentText else Palette.Muted,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

