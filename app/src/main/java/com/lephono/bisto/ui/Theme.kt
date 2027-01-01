package com.lephono.bisto.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.isUnspecified
import com.lephono.bisto.core.ResolvedTheme
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.data.CustomFontStore

/**
 * Accent presets by index. Index 5 is Settings.ACCENT_CUSTOM (shipped value),
 * so it is a placeholder here and never offered as a preset; the 1.8 extended
 * palette occupies 6..10. Offer Settings.ACCENT_PRESET_INDICES in UI.
 */
val Accents = ThemeEngine.ACCENT_PRESET_ARGB.map { Color(it) }

val ContactColours = listOf(
    Color(0xFF2E3A46), Color(0xFF3A2E46), Color(0xFF2E463A),
    Color(0xFF46392E), Color(0xFF46302E), Color(0xFF2E3546)
)

/** Swatch palette offered by the 1.8 custom theme builder (ARGB ints). */
val ThemeBuilderSwatches = listOf(
    0xFF000000.toInt(), 0xFF0B0C0E.toInt(), 0xFF101820.toInt(), 0xFF0A1020.toInt(),
    0xFF14101F.toInt(), 0xFF0C1A14.toInt(), 0xFF1F1410.toInt(), 0xFFF5F6F8.toInt(),
    0xFFFFFFFF.toInt(), 0xFF15171C.toInt(), 0xFF1D2027.toInt(), 0xFF22304A.toInt(),
    0xFF2E3A46.toInt(), 0xFFE8EAEF.toInt(), 0xFF9AA2AE.toInt(), 0xFF14161B.toInt()
)

/**
 * Tab icon for [tabKey] in [iconStyle], honouring the owner's per-tab
 * [choice] (a Settings.ICON_CHOICES value; null/"default" = the tab's
 * family default). Batch 9: family variants are custom vectors from
 * ui/LephonoIcons.kt; precedence lives in core/IconSystem.kt.
 */
fun lephonoTabIcon(tabKey: String, iconStyle: String, choice: String?): ImageVector =
    lephonoIcon(com.lephono.bisto.core.IconSystem.resolvedChoice(tabKey, choice), iconStyle)

/**
 * One named icon in the chosen pack (filled / outline / rounded).
 * Custom Lephono variants and the outlined action icons material core
 * lacks come from ui/LephonoIcons.kt; the rest are stock material.
 * Rounded has no custom form: it uses the filled drawing, whose
 * corners are already rounded.
 */
fun lephonoIcon(name: String, iconStyle: String): ImageVector {
    val style = Settings.sanitizedIconStyle(iconStyle)
    lephonoCustomIcon(name, filled = style != Settings.ICON_OUTLINE)?.let { return it }
    return when (style) {
        Settings.ICON_OUTLINE -> when (name) {
            "person" -> Icons.Outlined.Person
            "mail" -> Icons.Outlined.Email
            "list" -> Icons.Outlined.List
            "star" -> Icons.Outlined.Star
            "search" -> Icons.Outlined.Search
            "lock" -> Icons.Outlined.Lock
            "settings" -> Icons.Outlined.Settings
            "note" -> Icons.Filled.Edit
            else -> Icons.Outlined.Call
        }
        Settings.ICON_ROUNDED -> when (name) {
            "person" -> Icons.Rounded.Person
            "mail" -> Icons.Rounded.Email
            "list" -> Icons.Rounded.List
            "star" -> Icons.Rounded.Star
            "search" -> Icons.Rounded.Search
            "lock" -> Icons.Rounded.Lock
            "settings" -> Icons.Rounded.Settings
            "note" -> Icons.Filled.Edit
            // No rounded form in material core for these; filled is the
            // same drawing the owner already knows.
            "add" -> Icons.Filled.Add
            "close" -> Icons.Filled.Close
            "check" -> Icons.Filled.Check
            "back" -> Icons.Filled.ArrowBack
            "dropdown" -> Icons.Filled.ArrowDropDown
            "delete" -> Icons.Filled.Delete
            "edit" -> Icons.Filled.Edit
            "info" -> Icons.Filled.Info
            "play" -> Icons.Filled.PlayArrow
            "send" -> Icons.Filled.Send
            "share" -> Icons.Filled.Share
            else -> Icons.Rounded.Call
        }
        else -> when (name) {
            "person" -> Icons.Filled.Person
            "mail" -> Icons.Filled.Email
            "list" -> Icons.Filled.List
            "star" -> Icons.Filled.Star
            "search" -> Icons.Filled.Search
            "lock" -> Icons.Filled.Lock
            "settings" -> Icons.Filled.Settings
            "note" -> Icons.Filled.Edit
            "add" -> Icons.Filled.Add
            "close" -> Icons.Filled.Close
            "check" -> Icons.Filled.Check
            "back" -> Icons.Filled.ArrowBack
            "dropdown" -> Icons.Filled.ArrowDropDown
            "delete" -> Icons.Filled.Delete
            "edit" -> Icons.Filled.Edit
            "info" -> Icons.Filled.Info
            "play" -> Icons.Filled.PlayArrow
            "send" -> Icons.Filled.Send
            "share" -> Icons.Filled.Share
            else -> Icons.Filled.Call
        }
    }
}

/**
 * Shadow colour chosen in the theme builder (Batch 8). Material3 has no
 * shadow slot in the colour scheme, so this travels beside it: it tints
 * surfaceTint/scrim in the scheme and is read by SectionCard (Components)
 * for its card shadow. Color.Unspecified = platform default shadow.
 */
val LocalLephonoShadow = staticCompositionLocalOf { Color.Unspecified }

/** Compose font family for a Settings.FONT_* value. */
fun lephonoFontFamily(style: String): FontFamily = when (style) {
    Settings.FONT_SANS -> FontFamily.SansSerif
    Settings.FONT_SERIF -> FontFamily.Serif
    Settings.FONT_MONO -> FontFamily.Monospace
    Settings.FONT_CURSIVE -> FontFamily.Cursive
    else -> FontFamily.Default
}

private fun TextStyle.scaled(scale: Float, family: FontFamily): TextStyle {
    if (scale == 1f && family == FontFamily.Default) return this
    return copy(
        fontFamily = family,
        fontSize = if (fontSize.isUnspecified) fontSize else fontSize * scale,
        lineHeight = if (lineHeight.isUnspecified) lineHeight else lineHeight * scale
    )
}

/**
 * Material typography with the owner's font scale/style applied to
 * every style. [customFamily] is the loaded imported font when
 * [fontStyle] is a "custom:<fontId>" value (1.9.28 item 34); null
 * (missing/invalid file) falls back to the builtin mapping, which
 * reads a custom style as the default font.
 */
fun lephonoTypography(
    fontScale: Float,
    fontStyle: String,
    customFamily: FontFamily? = null
): Typography {
    val scale = ThemeEngine.clampFontScale(fontScale)
    val family = customFamily
        ?: lephonoFontFamily(ThemeEngine.sanitizedFontStyle(fontStyle))
    if (scale == 1f && family == FontFamily.Default) return Typography()
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.scaled(scale, family),
        displayMedium = base.displayMedium.scaled(scale, family),
        displaySmall = base.displaySmall.scaled(scale, family),
        headlineLarge = base.headlineLarge.scaled(scale, family),
        headlineMedium = base.headlineMedium.scaled(scale, family),
        headlineSmall = base.headlineSmall.scaled(scale, family),
        titleLarge = base.titleLarge.scaled(scale, family),
        titleMedium = base.titleMedium.scaled(scale, family),
        titleSmall = base.titleSmall.scaled(scale, family),
        bodyLarge = base.bodyLarge.scaled(scale, family),
        bodyMedium = base.bodyMedium.scaled(scale, family),
        bodySmall = base.bodySmall.scaled(scale, family),
        labelLarge = base.labelLarge.scaled(scale, family),
        labelMedium = base.labelMedium.scaled(scale, family),
        labelSmall = base.labelSmall.scaled(scale, family)
    )
}

/**
 * Settings-driven theme (Batch 8). [tabKey] selects the per-section
 * override; null renders the global theme (Settings itself, so the
 * colours being picked are the colours on screen).
 */
@Composable
fun LephonoTheme(
    settings: Settings,
    tabKey: String? = null,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalLephonoIconAppearance provides LephonoIconAppearance(
            style = Settings.sanitizedIconStyle(settings.iconStyle),
            fillColor = settings.iconFillColor,
            stateMode = com.lephono.bisto.core.IconSystem
                .sanitizedStateMode(settings.iconStateMode)
        )
    ) {
        LephonoTheme(resolved = ThemeEngine.resolve(settings, tabKey), content = content)
    }
}

@Composable
fun LephonoTheme(resolved: ResolvedTheme, content: @Composable () -> Unit) {
    LephonoTheme(
        theme = resolved.theme,
        accentIndex = resolved.accentIndex,
        customAccent = resolved.customAccent,
        customBackground = resolved.background,
        customSurface = resolved.surface,
        customText = resolved.text,
        customShadow = resolved.shadow,
        fontScale = resolved.fontScale,
        fontStyle = resolved.fontStyle,
        content = content
    )
}

private fun blend(a: Color, b: Color, fraction: Float): Color = Color(
    red = a.red + (b.red - a.red) * fraction,
    green = a.green + (b.green - a.green) * fraction,
    blue = a.blue + (b.blue - a.blue) * fraction,
    alpha = 1f
)

@Composable
fun LephonoTheme(
    theme: String,
    accentIndex: Int,
    customAccent: Int = 0,
    customBackground: Int = 0,
    customSurface: Int = 0,
    customText: Int = 0,
    customShadow: Int = 0,
    fontScale: Float = 1f,
    fontStyle: String = Settings.FONT_DEFAULT,
    content: @Composable () -> Unit
) {
    // A custom colour only counts once one is actually picked; until then the
    // first preset stands in so the Custom chip never renders transparent.
    val custom = accentIndex == Settings.ACCENT_CUSTOM && customAccent != 0
    val accent = if (custom) Color(customAccent)
        else Accents.getOrElse(accentIndex) { Accents[0] }
    // Presets are pastels and take dark text; a custom colour can be anything,
    // so its on-colour follows its luminance instead.
    val onAccent = if (accent.luminance() <= 0.5f) Color.White
        else Color(0xFF06121C)

    val isCustomTheme = theme == Settings.THEME_CUSTOM
    // Builder colours arrive pre-resolved (section override already merged
    // by ThemeEngine), so a non-zero slot applies even on a preset base —
    // that is what makes a per-section background visible.
    val customBg = if (customBackground != 0) Color(customBackground) else null
    // A custom theme is dark or light by its background, not by its name.
    val dark = when {
        customBg != null -> customBg.luminance() <= 0.5f
        isCustomTheme -> true
        else -> theme != Settings.THEME_LIGHT
    }
    val bg = customBg ?: when (theme) {
        "amoled" -> Color(0xFF000000)
        "darkblue" -> Color(0xFF0A1020)
        "midnight" -> Color(0xFF05070F)
        "light" -> Color(0xFFF5F6F8)
        else -> Color(0xFF0B0C0E)
    }
    val surface = if (customSurface != 0) Color(customSurface)
    else if (customBg != null) blend(bg, if (dark) Color.White else Color.Black, 0.06f)
    else when (theme) {
        "amoled" -> Color(0xFF0C0C0C)
        "darkblue" -> Color(0xFF111A2E)
        "midnight" -> Color(0xFF0C1226)
        "light" -> Color(0xFFFFFFFF)
        else -> Color(0xFF15171C)
    }
    // Derived from the chosen surface/text instead of fixed preset greys:
    // fixed variant/outline colours were why a custom theme looked only
    // half applied (cards and secondary text ignored the builder).
    val surfaceVariant = if (customBg != null || customSurface != 0) {
        blend(surface, if (dark) Color.White else Color.Black, 0.07f)
    } else when (theme) {
        "amoled" -> Color(0xFF141414)
        "darkblue" -> Color(0xFF18233C)
        "midnight" -> Color(0xFF141C33)
        "light" -> Color(0xFFECEEF2)
        else -> Color(0xFF1D2027)
    }
    val onBg = if (customText != 0) Color(customText)
        else if (dark) Color(0xFFE8EAEF) else Color(0xFF14161B)
    val onVariant = if (customText != 0) blend(onBg, bg, 0.38f)
        else if (dark) Color(0xFF9AA2AE) else Color(0xFF5C6470)
    val outline = if (customBg != null || customText != 0) blend(bg, onBg, 0.22f)
        else if (dark) Color(0xFF2A2F38) else Color(0xFFD3D7DE)
    val shadow = if (customShadow != 0) Color(customShadow) else Color.Unspecified

    val scheme = if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            secondary = accent,
            background = bg,
            onBackground = onBg,
            surface = surface,
            onSurface = onBg,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onVariant,
            outline = outline,
            error = Color(0xFFFF8A80),
            surfaceTint = if (shadow == Color.Unspecified) accent else shadow,
            scrim = if (shadow == Color.Unspecified) Color.Black else shadow
        )
    } else {
        lightColorScheme(
            // Honoured in light too: swapping in a fixed blue made colour
            // picks look broken in light mode.
            primary = accent,
            onPrimary = onAccent,
            secondary = accent,
            background = bg,
            onBackground = onBg,
            surface = surface,
            onSurface = onBg,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onVariant,
            outline = outline,
            error = Color(0xFFB3261E),
            surfaceTint = if (shadow == Color.Unspecified) accent else shadow,
            scrim = if (shadow == Color.Unspecified) Color.Black else shadow
        )
    }

    // 1.9.28 item 34: an imported font file, loaded once per style
    // value. A deleted/corrupt file yields null and the default
    // font renders instead of crashing the theme.
    val context = LocalContext.current
    val customFamily = remember(fontStyle) {
        CustomFontStore.fontFamily(context, fontStyle)
    }

    CompositionLocalProvider(LocalLephonoShadow provides shadow) {
        MaterialTheme(
            colorScheme = scheme,
            typography = lephonoTypography(fontScale, fontStyle, customFamily),
            content = content
        )
    }
}
