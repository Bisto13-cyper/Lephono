package com.lephono.bisto.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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
    content: @Composable () -> Unit
) {
    val accent = Accents.getOrElse(accentIndex) { Accents[0] }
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
            onPrimary = Color(0xFF06121C),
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
            primary = Color(0xFF0B62A8),
            onPrimary = Color.White,
            secondary = Color(0xFF0B62A8),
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
