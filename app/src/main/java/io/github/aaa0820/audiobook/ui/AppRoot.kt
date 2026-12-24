package io.github.aaa0820.audiobook.ui

import android.app.Activity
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
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import io.github.aaa0820.audiobook.data.fmtTime

/**
 * 简单干净的壳：白底、细线分层；底栏三入口（首页/书架/我的，用户 2026-12-24 定，
 * 记录统计/播放历史/插件都进「我的」），迷你播放器一条细栏。
 * 详情/播放器与「我的」子页（历史/插件/播放设置/等级/成就）全屏带返回，不带底栏。
 *
 * 底栏磨砂（用户 2026-12-24 定，只底栏、其他页不加重毛玻璃）：内容层全屏延伸到
 * 底栏下方并注册为 Haze source，迷你播放器与三入口各自独立圆角卡覆盖其上做背景模糊+高不透明底，
 * 滚动时封面/文字在底栏下透出模糊；图标文字在模糊层之上绘制，对比不受影响，
 * 选中态仍风格色。各列表 contentPadding 底部留 176dp，滚到底最后一项不被底栏压住。
 * Haze 1.5.1：Android 12L(API 32)+ 真模糊，API 32 以下（含 minSdk 23）自动回退
 * 半透明 scrim（fallbackTint），不崩、不黑屏。
 */
@Composable
fun AppRoot(vm: AppViewModel) {
    val showChrome = vm.screen == Screen.Home || vm.screen == Screen.Shelf ||
        vm.screen == Screen.Search || vm.screen == Screen.CategoryList ||
        vm.screen == Screen.Profile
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
    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        Box(
            Modifier.fillMaxSize().then(if (immersive) Modifier else Modifier.statusBarsPadding())
                .then(if (showChrome) Modifier.hazeSource(hazeState) else Modifier)
        ) {
            when (vm.screen) {
                Screen.Home -> HomeScreen(vm, padding)
                Screen.Shelf -> ShelfScreen(vm, padding)
                Screen.Search -> SearchScreen(vm, padding)
                Screen.CategoryList -> CategoryListScreen(vm, padding)
                Screen.Detail -> DetailScreen(vm, padding)
                Screen.Player -> PlayerScreen(vm, padding)
                Screen.Profile -> ProfileScreen(vm, padding)
                Screen.Sources -> SourcesScreen(vm, padding)
                Screen.PlaybackSettings -> PlaybackSettingsScreen(vm, padding)
                Screen.Level -> LevelScreen(vm, padding)
                Screen.Achievement -> AchievementScreen(vm, padding)
                Screen.SourceLogin -> SourceLoginScreen(vm, padding)
            }
        }
        if (showChrome) {
            // 底栏分层（2026-12-24 用户真机：整块磨砂糊、书名透出）：迷你播放器与
            // 底栏各自独立圆角卡、间距分开；磨砂底 alpha 0.88 只透模糊不透文字，
            // 细边框定界，选中态胶囊底。内容底部 padding 176dp 不被盖。
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                if (vm.currentBook != null && !vm.settings.miniCollapsed) {
                    Box(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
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
                            .border(0.7.dp, Palette.Outline, RoundedCornerShape(16.dp)),
                    ) { MiniPlayer(vm) }
                }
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
                    NavItem("书架", Icons.Rounded.MenuBook, vm.tab == Screen.Shelf) {
                        vm.selectTab(Screen.Shelf)
                    }
                    NavItem("我的", Icons.Rounded.Person, vm.tab == Screen.Profile) {
                        vm.selectTab(Screen.Profile)
                    }
                }
            }
        }
        // 收起态：左下悬浮胶囊（圆形封面 / 播放键+进度环 / ×关闭，照参考图）
        if (showChrome && vm.currentBook != null && vm.settings.miniCollapsed) {
            MiniCapsule(
                vm,
                Modifier.align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 84.dp),
            )
        }
    }
}

@Composable
private fun MiniCapsule(vm: AppViewModel, modifier: Modifier = Modifier) {
    val book = vm.currentBook ?: return
    val chapter = vm.currentChapter
    Row(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Palette.Surface.copy(alpha = 0.96f))
            .border(0.7.dp, Palette.Outline, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 点封面展开回条形
        Box(Modifier.size(44.dp).clip(CircleShape).clickable { vm.setMiniCollapsed(false) }) {
            Cover(book, 44.dp, 44.dp, titleSize = 0)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = {
                    val dur = vm.player.durationSec.takeIf { it > 0 }
                        ?: chapter?.durationSec?.toFloat() ?: 0f
                    if (dur > 0) (vm.player.positionSec / dur).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier.size(44.dp),
                color = Palette.Primary,
                trackColor = Palette.Surface2,
                strokeWidth = 3.dp,
            )
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (vm.player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (vm.player.playing) "暂停" else "播放",
                    tint = Palette.Text, modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.width(2.dp))
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable { vm.closeMiniPlayer() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Close, contentDescription = "关闭播放器",
                tint = Palette.Muted, modifier = Modifier.size(20.dp),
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
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Palette.PrimaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon, contentDescription = label,
            tint = if (active) Palette.Primary else Palette.Muted,
            modifier = Modifier.size(23.dp),
        )
        Text(
            label, fontSize = 11.sp,
            color = if (active) Palette.Primary else Palette.Muted,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun MiniPlayer(vm: AppViewModel) {
    val book = vm.currentBook ?: return
    val chapter = vm.currentChapter
    Column {
        Row(
            Modifier.fillMaxWidth().clickable { vm.openPlayer() }
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(book, 40.dp, 40.dp, titleSize = 0)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(chapter?.title ?: vm.playerChapterTitle.ifEmpty { "第 ${vm.player.chapterIndex + 1} 集" }, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${book.title} · ${fmtTime(vm.player.positionSec)}",
                    color = Palette.Muted, fontSize = 11.5.sp, maxLines = 1,
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Palette.Text)
                    .clickable { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (vm.player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (vm.player.playing) "暂停" else "播放",
                    // 圆底是 Palette.Text（深色模式变浅），图标用 Bg 保对比
                    tint = Palette.Bg, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .clickable { vm.setMiniCollapsed(true) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "收起迷你播放器",
                    tint = Palette.Muted, modifier = Modifier.size(22.dp),
                )
            }
        }
        LinearProgressIndicator(
            progress = {
                val dur = vm.player.durationSec.takeIf { it > 0 }
                    ?: chapter?.durationSec?.toFloat() ?: 0f
                if (dur > 0) (vm.player.positionSec / dur).coerceIn(0f, 1f) else 0f
            },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = Palette.Primary,
            trackColor = Palette.Surface2,
        )
    }
}
