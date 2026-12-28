package io.github.aaa0820.audiobook.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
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
 * 所有页面同一套色——浅色中性灰底+灰色强调、深色中性黑底+浅灰强调，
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
    var Primary by mutableStateOf(Color(0xFF737373))
        private set
    /** 主色按钮上的字/图标：纯白主题主色浅灰用深灰字保对比，深色浅灰主色用近黑字，其余白字 */
    var OnPrimary by mutableStateOf(Color.White)
        private set
    /**
     * 主色作前景（文字/图标/进度/开关滑块边）时用：浅色/深色与 Primary 同值，
     * 纯白档 Primary 是浅灰底色（E8，作字在白底仅 1.23:1 近乎隐形），
     * 前景改深灰 404040（10.3:1）；按钮底仍走 Primary 浅灰不留深色块。
     */
    var PrimaryText by mutableStateOf(Color(0xFF737373))
        private set
    var PrimaryContainer by mutableStateOf(Color(0xFFF0F0F0))
        private set
    var Outline by mutableStateOf(Color(0xFFE5E5E5))
        private set
    /** 首页中性灰底+灰色强调（2026-12-28 用户「把里面的金色元素都去掉」），深色走中性黑+浅灰 */
    var HomeBg by mutableStateOf(Color(0xFFF7F7F7))
        private set
    var Accent by mutableStateOf(Color(0xFF737373))
        private set
    var AccentLight by mutableStateOf(Color(0xFFBFBFBF))
        private set
    /** 简洁页取色失败回退深灰（固定深色基调） */
    val DynamicFallback = Color(0xFF2B2B30)
    var AccentText by mutableStateOf(Color(0xFF404040))
        private set
    var AccentSoft by mutableStateOf(Color(0xFFF0F0F0))
        private set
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
    var BadgeVipBg by mutableStateOf(Color(0xFFF0F0F0))
        private set
    /** 免费徽章（例外保留绿，深色照参考图采样） */
    var BadgeFreeBg by mutableStateOf(Color(0xFFE2F5EC))
        private set
    var BadgeFreeFg by mutableStateOf(Color(0xFF159A6C))
        private set
    /** 封面徽章：VIP 灰 / 免费绿 */
    val HomeBadgeVip = Color(0xFF737373)
    val HomeBadgeFree = Color(0xFF1DB584)
    var isDark by mutableStateOf(false)
        private set
    /** 纯白背景（2026-12-28 用户「做一个纯白的背景」）：全 App 纯白底+中性灰层级 */
    var isPureWhite by mutableStateOf(false)
        private set
    /** 删除/错误语义色：砖红，不再用旧正红 */
    val Danger = Color(0xFFB5503C)
    /** 排行前三名次字（浅灰圆底上） */
    val RankText = Color(0xFF404040)
    /** 收听类型分析环形图：灰色深浅区分，不再彩虹色 */
    val ChartColors = listOf(
        Color(0xFF737373), Color(0xFF404040), Color(0xFFBFBFBF),
        Color(0xFF8A8A8A), Color(0xFF595959), Color(0xFF404040),
    )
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

    /** 等级深色等点缀色作文字/图标时：深色底上提亮保对比，浅色原样 */
    fun accentOnBg(deep: Long): Color {
        val c = Color(deep)
        if (!isDark) return c
        return Color(
            red = c.red + (1f - c.red) * 0.45f,
            green = c.green + (1f - c.green) * 0.45f,
            blue = c.blue + (1f - c.blue) * 0.45f,
        )
    }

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
            // 全部浅色（2026-12-28 用户）：主色浅灰，不留深色块，字走 OnPrimary 深灰
            Primary = Color(0xFFE8E8E8)
            OnPrimary = Color(0xFF333333)
            PrimaryText = Color(0xFF404040)
            PrimaryContainer = Color(0xFFF2F2F2)
            Outline = Color(0xFFE5E5E5)
            DetailChipBg = Color(0xFFF2F2F2)
            DetailChipFg = Color(0xFF404040)
            DetailSourceChipBg = Color(0xFFE3EEF9)
            DetailSourceChipFg = Color(0xFF2B6CB0)
            BadgeVipBg = Color(0xFFF2F2F2)
            BadgeFreeBg = Color(0xFFE2F5EC)
            BadgeFreeFg = Color(0xFF159A6C)
            HomeBg = Color(0xFFFFFFFF)
            Accent = Color(0xFFE8E8E8)
            AccentLight = Color(0xFFF0F0F0)
            AccentText = Color(0xFF404040)
            AccentSoft = Color(0xFFF5F5F5)
            HomeOutline = Color(0xFFE5E5E5)
        } else if (dark) {
            Bg = Color(0xFF161618)
            Surface = Color(0xFF212121)
            Surface2 = Color(0xFF2B2B2B)
            Text = Color(0xFFF5F5F5)
            Text2 = Color(0xFFA6A6A6)
            Muted = Color(0xFF8A8A8A)
            Primary = Color(0xFFA6A6A6)
            OnPrimary = Color(0xFF1A1A1A)
            PrimaryText = Color(0xFFA6A6A6)
            PrimaryContainer = Color(0xFF2B2B2B)
            Outline = Color(0xFF333333)
            DetailChipBg = Color(0xFF2B2B2B)
            DetailChipFg = Color(0xFFD9D9D9)
            DetailSourceChipBg = Color(0xFF1B2B44)
            DetailSourceChipFg = Color(0xFF5EA8E8)
            BadgeVipBg = Color(0xFF2B2B2B)
            BadgeFreeBg = Color(0xFF063F2C)
            BadgeFreeFg = Color(0xFF2ED3A3)
            HomeBg = Color(0xFF161618)
            Accent = Color(0xFFA6A6A6)
            AccentLight = Color(0xFFBFBFBF)
            AccentText = Color(0xFFD9D9D9)
            AccentSoft = Color(0xFF2B2B2B)
            HomeOutline = Color(0xFF333333)
        } else {
            Bg = Color(0xFFF7F7F7)
            Surface = Color(0xFFFFFFFF)
            Surface2 = Color(0xFFF0F0F0)
            Text = Color(0xFF1A1A1A)
            Text2 = Color(0xFF595959)
            Muted = Color(0xFF8A8A8A)
            Primary = Color(0xFF737373)
            OnPrimary = Color.White
            PrimaryText = Color(0xFF737373)
            PrimaryContainer = Color(0xFFF0F0F0)
            Outline = Color(0xFFE5E5E5)
            DetailChipBg = Color(0xFFF0F0F0)
            DetailChipFg = Color(0xFF404040)
            DetailSourceChipBg = Color(0xFFE3EEF9)
            DetailSourceChipFg = Color(0xFF2B6CB0)
            BadgeVipBg = Color(0xFFF0F0F0)
            BadgeFreeBg = Color(0xFFE2F5EC)
            BadgeFreeFg = Color(0xFF159A6C)
            HomeBg = Color(0xFFF7F7F7)
            Accent = Color(0xFF737373)
            AccentLight = Color(0xFFBFBFBF)
            AccentText = Color(0xFF404040)
            AccentSoft = Color(0xFFF0F0F0)
            HomeOutline = Color(0xFFE5E5E5)
        }
    }
}

private fun lightScheme() = lightColorScheme(
    // primary 是 M3 组件前景色（TextButton 字/滑杆/开关/进度），走 PrimaryText；
    // 纯白档 onPrimary 配深灰前景用白字（浅灰按钮底上的字仍走 Palette.OnPrimary）
    primary = Palette.PrimaryText,
    onPrimary = if (Palette.isPureWhite) Color.White else Palette.OnPrimary,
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

/** 全 App 统一尺寸令牌：页边距、底部留白（悬浮胶囊+底栏）、圆角档位 */
object UiTokens {
    val PagePadding = 16.dp
    val BottomContentPadding = 232.dp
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
