package com.lephono.bisto.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.lephono.bisto.core.Settings

val Accents = listOf(
    Color(0xFF7CC4FF),
    Color(0xFF9BE7B0),
    Color(0xFFFFC98B),
    Color(0xFFC9B6FF),
    Color(0xFFFF9BA8)
)

val ContactColours = listOf(
    Color(0xFF2E3A46), Color(0xFF3A2E46), Color(0xFF2E463A),
    Color(0xFF46392E), Color(0xFF46302E), Color(0xFF2E3546)
)

@Composable
fun LephonoTheme(
    theme: String,
    accentIndex: Int,
    customAccent: Int = 0,
    content: @Composable () -> Unit
) {
    // A custom colour only counts once one is actually picked; until then the
    // first preset stands in so the Custom chip never renders transparent.
    val custom = accentIndex == Settings.ACCENT_CUSTOM && customAccent != 0
    val accent = if (custom) Color(customAccent)
        else Accents.getOrElse(accentIndex) { Accents[0] }
    // Presets are pastels and take dark text; a custom colour can be anything,
    // so its on-colour follows its luminance instead.
    val onAccent = if (custom && accent.luminance() <= 0.5f) Color.White
        else Color(0xFF06121C)
    val dark = theme != "light"
    val bg = when (theme) {
        "amoled" -> Color(0xFF000000)
        "darkblue" -> Color(0xFF0A1020)
        "midnight" -> Color(0xFF05070F)
        "light" -> Color(0xFFF5F6F8)
        else -> Color(0xFF0B0C0E)
    }
    val surface = when (theme) {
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
        else -> Color(0xFF1D2027)
    }
    val onBg = if (dark) Color(0xFFE8EAEF) else Color(0xFF14161B)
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
            primary = if (custom) accent else Color(0xFF0B62A8),
            onPrimary = if (custom) onAccent else Color.White,
            secondary = if (custom) accent else Color(0xFF0B62A8),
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
