package com.binext.weavex.ui.utils.theme

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.LocalContentColor as Material3LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.binext.weavex.ui.style.LocalWxDarkMode
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Theme for the module's OWN UI (settings page + module dialogs). Wraps content in BOTH a Material 3
 * [MaterialExpressiveTheme] and a miuix [MiuixTheme] driven by [ThemeSettings], so components from
 * either design system share one accent:
 *
 * - custom color OFF → each system's default palette (miuix blue / the bundled Material scheme);
 * - custom color ON → the palette style + color spec generated from the user's custom seed
 *   ([SeedResolver.customSeed]: wallpaper accent when 动态壁纸取色 is on, else the chosen seed color).
 *
 * Re-themes live: every [ThemeSettings] value is observable, so a settings row change recomposes.
 *
 * NEVER CALL THIS INSIDE MODULE APP.
 */
@Composable
fun ModuleTheme(
    darkTheme: Boolean = ThemeSettings.themeMode.resolve(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    // ---- miuix ----
    val controller = if (!ThemeSettings.customColor) {
        ThemeController(
            colorSchemeMode = if (darkTheme) ColorSchemeMode.Dark else ColorSchemeMode.Light,
            isDark = darkTheme,
        )
    } else {
        ThemeController(
            colorSchemeMode = if (darkTheme) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
            keyColor = Color(SeedResolver.customSeed(context, darkTheme)),
            colorSpec = ThemeSettings.effectiveColorSpec.miuix,
            paletteStyle = ThemeSettings.paletteStyle.miuix,
            isDark = darkTheme,
        )
    }

    // ---- Material 3 ----
    val accentScheme = if (!ThemeSettings.customColor) {
        if (darkTheme) darkScheme.copy(
            primary = Color(0xFF8CB5FF), onPrimary = Color(0xFF102B50),
            primaryContainer = Color(0xFF233B60), onPrimaryContainer = Color(0xFFDCEAFF),
        ) else lightScheme.copy(
            primary = Color(0xFF2463D9), onPrimary = Color.White,
            primaryContainer = Color(0xFFE4EEFF), onPrimaryContainer = Color(0xFF153F82),
        )
    } else {
        SeedResolver.materialScheme(SeedResolver.customSeed(context, darkTheme), darkTheme)
    }

    // 功能页用中性底色。跟随主题色的选中、按钮和提示色继续沿用现有配色。
    val surface = if (darkTheme) Color(0xFF1A202B) else Color.White
    val ink = if (darkTheme) Color(0xFFEDF2FA) else Color(0xFF182334)
    val materialScheme = accentScheme.copy(
        surface = surface,
        onSurface = ink,
        onSurfaceVariant = lerp(ink, surface, 0.27f),
        surfaceBright = lerp(surface, ink, 0.04f),
        surfaceDim = lerp(surface, ink, if (darkTheme) 0f else 0.09f),
        surfaceContainerLowest = surface,
        surfaceContainerLow = lerp(surface, ink, 0.025f),
        surfaceContainer = lerp(surface, ink, 0.045f),
        surfaceContainerHigh = lerp(surface, ink, 0.065f),
        surfaceContainerHighest = lerp(surface, ink, 0.09f),
        surfaceVariant = lerp(surface, ink, 0.09f),
        outlineVariant = lerp(surface, ink, 0.16f),
    )

    MaterialExpressiveTheme(
        colorScheme = materialScheme,
        motionScheme = MotionScheme.expressive(),
    ) {
        MiuixTheme(controller = controller) {
            CompositionLocalProvider(
                // 模块自绘配色（WxPalette）跟随「主题模式」设置，而不是系统的深色开关
                LocalWxDarkMode provides darkTheme,
                LocalContentColor provides MiuixTheme.colorScheme.onBackground,
                // material3 的 Text 默认读取的是 material3 自己的 LocalContentColor
                // （默认 Color.Black）。miuix 组件树里无人提供它，导致深色模式下
                // 未显式指定颜色的 material3 Text 变成「深底黑字」看不清。
                // 这里显式提供，使两套设计系统的裸 Text 都能随主题自适应。
                Material3LocalContentColor provides materialScheme.onBackground,
            ) {
                content()
            }
        }
    }
}
