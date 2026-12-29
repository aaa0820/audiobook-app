package io.github.aaa0820.audiobook.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.aaa0820.audiobook.data.ThemeMode

/**
 * 简单干净（用户第一优先级）+ 全 App 风格色统一（2026-12-25 用户定「风格色统一」）：
 * 所有页面同一套色——浅色/纯白中性底+砖红强调、深色中性黑底+浅砖红强调
 * （2026-12-28 用户选砖红：只用选中态/关键按钮/进度/小徽章，正文仍中性不刺眼），
 * 文字/卡片/描边/选中态/开关/进度条/按钮全走 Palette，不再各页写死旧红橙主色。
 * 例外只留：站源图标彩色方块、免费绿徽章、详情源名蓝标签、封面图本身。
 *
 * 深色模式（用户 2026-12-24 定：跟随系统/浅色/深色全 App 真切换）：
 * 全 App 颜色都走 Palette，故 Palette 各色是 Compose state，
 * AppTheme 按模式整套切换，读到颜色的界面自动重组；
 * 播放器/详情的封面动态取色深底不走 Palette，不受影响。
 */
object Palette {
    // 基础色与 Home* 同值：全 App 一套中性灰，Home* 保留作首页语义名
    var Bg by mutableStateOf(Color(0xFFF7F7F7))
        private set
    var Surface by mutableStateOf(Color(0xFFFFFFFF))
        private set
    var Surface2 by mutableStateOf(Color(0xFFF0F0F0))
        private set
    var Text by mutableStateOf(Color(0xFF1A1A1A))
        private set
    var Text2 by mutableStateOf(Color(0xFF595959))
        private set
    var Muted by mutableStateOf(Color(0xFF8A8A8A))
        private set
    var Primary by mutableStateOf(Color(0xFFB5503C))
        private set
    /** 主色按钮上的字/图标：浅色/纯白砖红底白字（5.0:1），深色浅砖红底近黑字 */
    var OnPrimary by mutableStateOf(Color.White)
        private set
    /**
     * 主色作前景（文字/图标/进度/开关滑块边）时用：浅色/纯白与 Primary 同为砖红
     * （白底 5.0:1），深色提亮浅砖红保深底对比。
     */
    var PrimaryText by mutableStateOf(Color(0xFFB5503C))
        private set
    var PrimaryContainer by mutableStateOf(Color(0xFFF7E8E4))
        private set
    var Outline by mutableStateOf(Color(0xFFE5E5E5))
        private set
    /** 首页中性底+砖红强调（2026-12-28 去金色后用户选砖红），深色走中性黑+浅砖红 */
    var HomeBg by mutableStateOf(Color(0xFFF7F7F7))
        private set
    var Accent by mutableStateOf(Color(0xFFB5503C))
        private set
    var AccentLight by mutableStateOf(Color(0xFFE3B7AC))
        private set
    /** 简洁页取色失败回退深灰（固定深色基调） */
    val DynamicFallback = Color(0xFF2B2B30)
    var AccentText by mutableStateOf(Color(0xFFA84A36))
        private set
    var AccentSoft by mutableStateOf(Color(0xFFF7E8E4))
        private set
    // 换源胶囊棕金渐变圆（照录屏取色，深浅主题同色）
    val CapsuleBrownStart = Color(0xFFA67C40)
    val CapsuleBrownEnd = Color(0xFF7E5E2E)
    var HomeOutline by mutableStateOf(Color(0xFFE5E5E5))
        private set
    /** 详情标签（中性灰底深灰字，深色反之） */
    var DetailChipBg by mutableStateOf(Color(0xFFF0F0F0))
        private set
    var DetailChipFg by mutableStateOf(Color(0xFF404040))
        private set
    /** 详情源名蓝标签（例外保留，照参考图） */
    var DetailSourceChipBg by mutableStateOf(Color(0xFFE3EEF9))
        private set
    var DetailSourceChipFg by mutableStateOf(Color(0xFF2B6CB0))
        private set
    /** VIP/付费徽章底（字走 HomeBadgeVip） */
    var BadgeVipBg by mutableStateOf(Color(0xFFF7E8E4))
        private set
    /** 免费徽章（例外保留绿，深色照参考图采样） */
    var BadgeFreeBg by mutableStateOf(Color(0xFFE2F5EC))
        private set
    var BadgeFreeFg by mutableStateOf(Color(0xFF159A6C))
        private set
    /** 封面徽章：付费砖红字（浅砖红底）/ 免费绿；深色提亮 */
    var HomeBadgeVip by mutableStateOf(Color(0xFFA84A36))
        private set
    val HomeBadgeFree = Color(0xFF1DB584)
    var isDark by mutableStateOf(false)
        private set
    /** 纯白背景（2026-12-28 用户「做一个纯白的背景」）：全 App 纯白底+中性灰层级 */
    var isPureWhite by mutableStateOf(false)
        private set
    /** 删除/错误语义色：砖红，不再用旧正红 */
    val Danger = Color(0xFFB5503C)
    /** 站源图标底色（例外保留多彩，照参考图；按源名稳定取色在 HomeShelf） */
    val SourceIconPalettes = listOf(
        listOf(Color(0xFFF59A5C), Color(0xFFF04E30)),
        listOf(Color(0xFFA6A6A6), Color(0xFF737373)),
        listOf(Color(0xFFF26D6D), Color(0xFFE5484D)),
        listOf(Color(0xFF4CC38A), Color(0xFF22A06B)),
        listOf(Color(0xFF9E8CFC), Color(0xFF7C5CFC)),
        listOf(Color(0xFF7D9BB3), Color(0xFF5B7C99)),
        listOf(Color(0xFFF26DA8), Color(0xFFE5487D)),
    )

    /** 旧版默认占位色（金）升级后映射中性灰，存量书架/头像不露金（2026-12-28 去金色） */
    fun placeholderColor(argb: Long): Color =
        if (argb == 0xFFC79A4BL) Color(0xFF8A8A8A) else Color(argb)

    fun apply(dark: Boolean, pureWhite: Boolean = false) {
        isDark = dark
        isPureWhite = pureWhite && !dark
        if (isPureWhite) {
            Bg = Color(0xFFFFFFFF)
            Surface = Color(0xFFFFFFFF)
            Surface2 = Color(0xFFF5F5F5)
            Text = Color(0xFF1A1A1A)
            Text2 = Color(0xFF595959)
            Muted = Color(0xFF8A8A8A)
            // 纯白底+砖红强调（2026-12-28 用户选砖红）：选中浅砖红底，
            // 关键按钮/进度砖红，其余仍全部浅色不刺眼
            Primary = Color(0xFFB5503C)
            OnPrimary = Color.White
            PrimaryText = Color(0xFFB5503C)
            PrimaryContainer = Color(0xFFF7E8E4)
            Outline = Color(0xFFE5E5E5)
            DetailChipBg = Color(0xFFF2F2F2)
            DetailChipFg = Color(0xFF404040)
            DetailSourceChipBg = Color(0xFFE3EEF9)
            DetailSourceChipFg = Color(0xFF2B6CB0)
            BadgeVipBg = Color(0xFFF7E8E4)
            HomeBadgeVip = Color(0xFFA84A36)
            BadgeFreeBg = Color(0xFFE2F5EC)
            BadgeFreeFg = Color(0xFF159A6C)
            HomeBg = Color(0xFFFFFFFF)
            Accent = Color(0xFFB5503C)
            AccentLight = Color(0xFFE3B7AC)
            AccentText = Color(0xFFA84A36)
            AccentSoft = Color(0xFFF7E8E4)
            HomeOutline = Color(0xFFE5E5E5)
        } else if (dark) {
            Bg = Color(0xFF161618)
            Surface = Color(0xFF212121)
            Surface2 = Color(0xFF2B2B2B)
            Text = Color(0xFFF5F5F5)
            Text2 = Color(0xFFA6A6A6)
            Muted = Color(0xFF8A8A8A)
            Primary = Color(0xFFD97B66)
            OnPrimary = Color(0xFF1A1A1A)
            PrimaryText = Color(0xFFE08A74)
            PrimaryContainer = Color(0xFF3A2622)
            Outline = Color(0xFF333333)
            DetailChipBg = Color(0xFF2B2B2B)
            DetailChipFg = Color(0xFFD9D9D9)
            DetailSourceChipBg = Color(0xFF1B2B44)
            DetailSourceChipFg = Color(0xFF5EA8E8)
            BadgeVipBg = Color(0xFF3A2622)
            HomeBadgeVip = Color(0xFFE08A74)
            BadgeFreeBg = Color(0xFF063F2C)
            BadgeFreeFg = Color(0xFF2ED3A3)
            HomeBg = Color(0xFF161618)
            Accent = Color(0xFFD97B66)
            AccentLight = Color(0xFF8A4A3C)
            AccentText = Color(0xFFE8A08D)
            AccentSoft = Color(0xFF3A2622)
            HomeOutline = Color(0xFF333333)
        } else {
            Bg = Color(0xFFF7F7F7)
            Surface = Color(0xFFFFFFFF)
            Surface2 = Color(0xFFF0F0F0)
            Text = Color(0xFF1A1A1A)
            Text2 = Color(0xFF595959)
            Muted = Color(0xFF8A8A8A)
            Primary = Color(0xFFB5503C)
            OnPrimary = Color.White
            PrimaryText = Color(0xFFB5503C)
            PrimaryContainer = Color(0xFFF7E8E4)
            Outline = Color(0xFFE5E5E5)
            DetailChipBg = Color(0xFFF0F0F0)
            DetailChipFg = Color(0xFF404040)
            DetailSourceChipBg = Color(0xFFE3EEF9)
            DetailSourceChipFg = Color(0xFF2B6CB0)
            BadgeVipBg = Color(0xFFF7E8E4)
            HomeBadgeVip = Color(0xFFA84A36)
            BadgeFreeBg = Color(0xFFE2F5EC)
            BadgeFreeFg = Color(0xFF159A6C)
            HomeBg = Color(0xFFF7F7F7)
            Accent = Color(0xFFB5503C)
            AccentLight = Color(0xFFE3B7AC)
            AccentText = Color(0xFFA84A36)
            AccentSoft = Color(0xFFF7E8E4)
            HomeOutline = Color(0xFFE5E5E5)
        }
    }
}

private fun lightScheme() = lightColorScheme(
    // primary 是 M3 组件前景色（TextButton 字/滑杆/开关/进度），走 PrimaryText 砖红
    primary = Palette.PrimaryText,
    onPrimary = Palette.OnPrimary,
    primaryContainer = Palette.PrimaryContainer,
    onPrimaryContainer = Palette.AccentText,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.Text2,
    outline = Palette.Outline,
    outlineVariant = Palette.Outline,
)

private fun darkScheme() = darkColorScheme(
    primary = Palette.PrimaryText,
    onPrimary = Palette.OnPrimary,
    primaryContainer = Palette.PrimaryContainer,
    onPrimaryContainer = Palette.PrimaryText,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.Surface2,
    onSurfaceVariant = Palette.Text2,
    outline = Palette.Outline,
    outlineVariant = Palette.Outline,
)

/** 全 App 统一尺寸令牌：页边距、底栏/迷你条尺寸与底部留白、圆角档位 */
object UiTokens {
    val PagePadding = 16.dp

    /** 悬浮底栏高（AppRoot 停靠区，改这里底栏与留白一起变） */
    val DockHeight = 64.dp

    /** 停靠区距屏底（导航栏 inset 之上再留的边距） */
    val DockMargin = 14.dp

    /** 迷你播放胶囊高 */
    val MiniPlayerHeight = 52.dp

    /** 迷你胶囊与底栏之间的间距 */
    val MiniPlayerGap = 6.dp

    /** 迷你胶囊当前是否压在列表上（AppRoot 写，各列表读；同 Palette 的 state 口径） */
    var miniPlayerVisible by mutableStateOf(false)
        internal set

    /**
     * 列表底部留白（dp 纯算，守卫测试用）：导航栏 inset + 底栏(边距+高)
     * + 迷你胶囊(间距+高，仅显示时) + 16dp 呼吸位。无底栏的全屏页
     * （收藏/作者/插件）withChrome=false，只留导航栏 inset+16dp。
     * 旧固定 232dp 不分有无迷你条/导航栏形态，一律多留一大截空白。
     */
    internal fun bottomContentPaddingDp(
        navBarDp: Int,
        withChrome: Boolean,
        miniVisible: Boolean,
    ): Int {
        val nav = navBarDp.coerceAtLeast(0)
        if (!withChrome) return nav + 16
        val dock = (DockMargin + DockHeight).value.toInt()
        val mini = if (miniVisible) (MiniPlayerGap + MiniPlayerHeight).value.toInt() else 0
        return nav + dock + mini + 16
    }

    /** 列表 contentPadding 底部：按导航栏 inset 与迷你胶囊有无动态算，不遮挡末行 */
    @Composable
    fun bottomContentPadding(withChrome: Boolean = true): androidx.compose.ui.unit.Dp {
        val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // nav 原样相加不取整，inset 是小数 dp 时也不少留
        return nav + bottomContentPaddingDp(
            navBarDp = 0,
            withChrome = withChrome,
            miniVisible = miniPlayerVisible,
        ).dp
    }
}

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private val typography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelMedium = TextStyle(fontSize = 12.sp),
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun AppTheme(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.PureWhite -> false
        ThemeMode.Dark -> true
    }
    // 只在模式变化时整套切换：此前每次重组写 25 个 Palette state，
    // 值相同虽不通知，但白跑一遍且写在组合期；remember 后同模式零写
    remember(dark, mode) { Palette.apply(dark, pureWhite = mode == ThemeMode.PureWhite); true }
    // 状态栏/导航栏图标明暗跟当前模式走（手动深色时系统可能还是浅色）
    val activity = LocalContext.current.findActivity()
    SideEffect {
        activity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = if (dark) darkScheme() else lightScheme(),
        shapes = shapes,
        typography = typography,
    ) {
        // 默认文字/图标色跟主题走：不写 color 的 Text/Icon 用 LocalContentColor，
        // 不提供时默认黑色，深色底上看不清（2026-12-24 真机插件页源名黑字）
        CompositionLocalProvider(LocalContentColor provides Palette.Text) {
            content()
        }
    }
}
