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
 * 简单干净（用户第一优先级）：白卡、细分割线，风格色只做小面积点缀
 * （选中态、进度、播放键），不用渐变和重毛玻璃。
 *
 * 深色模式（用户 2026-12-24 定：跟随系统/浅色/深色全 App 真切换）：
 * 全 App 颜色都走 Palette，故 Palette 各色是 Compose state，
 * AppTheme 按模式整套切换，读到颜色的界面自动重组；
 * 播放器/详情的封面动态取色深底不走 Palette，不受影响。
 */
object Palette {
    var Bg by mutableStateOf(Color(0xFFFAFAF8))
        private set
    var Surface by mutableStateOf(Color(0xFFFFFFFF))
        private set
    var Surface2 by mutableStateOf(Color(0xFFF2F2EF))
        private set
    var Text by mutableStateOf(Color(0xFF1C1E24))
        private set
    var Text2 by mutableStateOf(Color(0xFF4A4F59))
        private set
    var Muted by mutableStateOf(Color(0xFF9AA0AA))
        private set
    var Primary by mutableStateOf(Color(0xFF2F7BFF))
        private set
    var PrimaryContainer by mutableStateOf(Color(0xFFE8F0FE))
        private set
    var Outline by mutableStateOf(Color(0xFFECECE8))
        private set
    var isDark by mutableStateOf(false)
        private set
    /** 全 App 统一语义色：删除/错误、开关橙、提醒黄，不再各页写死近似色 */
    val Danger = Color(0xFFD64545)
    val AccentOrange = Color(0xFFF97316)
    val Warning = Color(0xFFFFC24B)
    /** 播放器橙（深底上提亮版，与开关橙区分） */
    val PlayerAccent = Color(0xFFF59A5C)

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

    fun apply(dark: Boolean) {
        isDark = dark
        if (dark) {
            Bg = Color(0xFF101114)
            Surface = Color(0xFF1A1C20)
            Surface2 = Color(0xFF24272D)
            Text = Color(0xFFF2F3F5)
            Text2 = Color(0xFFC3C8D1)
            Muted = Color(0xFF8A919C)
            Primary = Color(0xFF5B9BFF)
            PrimaryContainer = Color(0xFF1D2C47)
            Outline = Color(0xFF2A2D33)
        } else {
            Bg = Color(0xFFFAFAF8)
            Surface = Color(0xFFFFFFFF)
            Surface2 = Color(0xFFF2F2EF)
            Text = Color(0xFF1C1E24)
            Text2 = Color(0xFF4A4F59)
            Muted = Color(0xFF9AA0AA)
            Primary = Color(0xFF2F7BFF)
            PrimaryContainer = Color(0xFFE8F0FE)
            Outline = Color(0xFFECECE8)
        }
    }
}

private fun lightScheme() = lightColorScheme(
    primary = Palette.Primary,
    onPrimary = Color.White,
    primaryContainer = Palette.PrimaryContainer,
    onPrimaryContainer = Palette.Primary,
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
    primary = Palette.Primary,
    onPrimary = Color.White,
    primaryContainer = Palette.PrimaryContainer,
    onPrimaryContainer = Palette.Primary,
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
    val RadiusSmall = 10.dp
    val RadiusMedium = 16.dp
    val RadiusLarge = 20.dp
    val RadiusPill = 999.dp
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
        ThemeMode.Dark -> true
    }
    Palette.apply(dark)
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
