package com.lephono.bisto.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.lephono.bisto.core.Settings

/**
 * Accent presets by index. Index 5 is Settings.ACCENT_CUSTOM (shipped value),
 * so it is a placeholder here and never offered as a preset; the 1.8 extended
 * palette occupies 6..10. Offer Settings.ACCENT_PRESET_INDICES in UI.
 */
val Accents = listOf(
    Color(0xFF7CC4FF), // 0 blue
    Color(0xFF9BE7B0), // 1 green
    Color(0xFFFFC98B), // 2 amber
    Color(0xFFC9B6FF), // 3 violet
    Color(0xFFFF9BA8), // 4 rose
    Color(0xFF7CC4FF), // 5 = ACCENT_CUSTOM placeholder, not a preset
    Color(0xFF6FE3D4), // 6 teal
    Color(0xFFFFD76F), // 7 gold
    Color(0xFF8FE388), // 8 lime
    Color(0xFFFFAB7A), // 9 coral
    Color(0xFFA8B8FF)  // 10 periwinkle
)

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
 * 1.8 icon style packs. INTEGRATION (MainActivity bottom bar):
 * `Icon(lephonoTabIcon(tab.key, settings.iconStyle, settings.tabIcons[tab.key]), ...)`
 * [choice] is a Settings.ICON_CHOICES value; null/"default" = the tab's own icon.
 */
fun lephonoTabIcon(tabKey: String, iconStyle: String, choice: String?): ImageVector {
    val name = if (choice.isNullOrBlank() || choice == "default") {
        when (tabKey) {
            "contacts" -> "person"
            "messages" -> "mail"
            "recent" -> "list"
            "notes" -> "note"
            else -> "call"
        }
    } else {
        choice
    }
    return lephonoIcon(name, iconStyle)
}

/** One named icon in the chosen pack (filled / outline / rounded). */
fun lephonoIcon(name: String, iconStyle: String): ImageVector = when (iconStyle) {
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
        else -> Icons.Filled.Call
    }
}

/**
 * Settings-driven overload (1.8). INTEGRATION (MainActivity): replace the
 * theme/accentIndex/customAccent call with
 * `LephonoTheme(settings = settings, themeOverride = settings.themeFor(tabKey))`
 * so the custom theme builder colours actually apply app-wide.
 */
@Composable
fun LephonoTheme(
    settings: Settings,
    themeOverride: String? = null,
    content: @Composable () -> Unit
) {
    LephonoTheme(
        theme = themeOverride ?: settings.theme,
        accentIndex = settings.accent,
        customAccent = settings.customAccent,
        customBackground = settings.customThemeBackground,
        customSurface = settings.customThemeSurface,
        customText = settings.customThemeText,
        content = content
    )
}

@Composable
fun LephonoTheme(
    theme: String,
    accentIndex: Int,
    customAccent: Int = 0,
    customBackground: Int = 0,
    customSurface: Int = 0,
    customText: Int = 0,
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
    val customBg = if (isCustomTheme && customBackground != 0) Color(customBackground) else null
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
    val surface = if (isCustomTheme && customSurface != 0) Color(customSurface)
    else when (theme) {
        "amoled" -> Color(0xFF0C0C0C)
        "darkblue" -> Color(0xFF111A2E)
        "midnight" -> Color(0xFF0C1226)
        "light" -> Color(0xFFFFFFFF)
        else -> Color(0xFF15171C)
    }
    val surfaceVariant = when (theme) {
        "amoled" -> Color(0xFF141414)
        "darkblue" -> Color(0xFF18233C)
        "midnight" -> Color(0xFF141C33)
        "light" -> Color(0xFFECEEF2)
        else -> if (isCustomTheme) surface else Color(0xFF1D2027)
    }
    val onBg = if (isCustomTheme && customText != 0) Color(customText)
        else if (dark) Color(0xFFE8EAEF) else Color(0xFF14161B)
    val onVariant = if (dark) Color(0xFF9AA2AE) else Color(0xFF5C6470)
    val outline = if (dark) Color(0xFF2A2F38) else Color(0xFFD3D7DE)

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
            error = Color(0xFFFF8A80)
        )
    } else {
        lightColorScheme(
            // Preset pastels are too pale on white, so light keeps its blue;
            // a custom colour is the owner's explicit choice and is honoured.
            // A custom light theme honours the chosen accent the same way.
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
            error = Color(0xFFB3261E)
        )
    }

    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
