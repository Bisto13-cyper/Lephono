package com.lephono.bisto.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.ThemePresets

/**
 * Theme Preset Gallery UI (1.9.28 item 31). Drop into the Theme
 * Manager (global, [scopedSection] null) and/or a section's theme
 * editor ([scopedSection] = tab key). Tapping a card applies the
 * preset immediately as a starting point through the existing theme
 * system; every Theme Manager control can then tweak it.
 */
@Composable
fun ThemePresetGallerySection(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    scopedSection: String? = null,
    // 1.9.30: when set, tapping a preset routes here (apply into
    // Manual) instead of writing Settings directly, and "current"
    // is judged by [currentCheck] against the manual snapshot.
    onApplyPreset: ((ThemePresets.Preset) -> Unit)? = null,
    currentCheck: ((ThemePresets.Preset) -> Boolean)? = null
) {
    var category by remember {
        mutableStateOf<ThemePresets.Category?>(null)
    }
    var status by remember { mutableStateOf<String?>(null) }

    SectionCard {
        Text(
            text = stringResource(R.string.i28f_gallery_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(
                if (scopedSection == null) {
                    R.string.i28f_gallery_body
                } else {
                    R.string.i28f_gallery_body_section
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = category == null,
                onClick = { category = null },
                label = { Text(stringResource(R.string.i28f_gallery_all)) }
            )
            FilterChip(
                selected = category == ThemePresets.Category.LIGHT,
                onClick = { category = ThemePresets.Category.LIGHT },
                label = { Text(stringResource(R.string.i28f_gallery_light)) }
            )
            FilterChip(
                selected = category == ThemePresets.Category.DARK,
                onClick = { category = ThemePresets.Category.DARK },
                label = { Text(stringResource(R.string.i28f_gallery_dark)) }
            )
            FilterChip(
                selected = category == ThemePresets.Category.COLORFUL,
                onClick = { category = ThemePresets.Category.COLORFUL },
                label = {
                    Text(stringResource(R.string.i28f_gallery_colorful))
                }
            )
        }
        Spacer(Modifier.size(12.dp))

        val presets = ThemePresets.byCategory(category)
        presets.chunked(2).forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowPresets.forEach { preset ->
                    val current = if (currentCheck != null) {
                        currentCheck(preset)
                    } else if (scopedSection == null) {
                        ThemePresets.matches(preset, settings)
                    } else {
                        ThemePresets.matchesSection(
                            preset, scopedSection, settings
                        )
                    }
                    PresetCard(
                        preset = preset,
                        current = current,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (onApplyPreset != null) {
                                onApplyPreset(preset)
                            } else if (scopedSection == null) {
                                set { ThemePresets.applyTo(preset, it) }
                            } else {
                                set {
                                    ThemePresets.applyToSection(
                                        preset, scopedSection, it
                                    )
                                }
                            }
                            status = preset.id
                        }
                    )
                }
                if (rowPresets.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.size(12.dp))
        }

        status?.let { appliedId ->
            Text(
                text = stringResource(
                    R.string.i28f_gallery_applied,
                    stringResource(presetNameRes(appliedId))
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** Mini preview: the preset's own background/surface/text/accent. */
@Composable
private fun PresetCard(
    preset: ThemePresets.Preset,
    current: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = Color(preset.previewBackground)
    val surface = Color(preset.previewSurface)
    val text = Color(preset.previewText)
    val accent = Color(preset.previewAccent)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(
                width = if (current) 2.dp else 1.dp,
                color = if (current) accent
                else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.size(8.dp))
            Column {
                Box(
                    Modifier
                        .size(width = 64.dp, height = 8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(text)
                )
                Spacer(Modifier.size(4.dp))
                Box(
                    Modifier
                        .size(width = 44.dp, height = 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(text.copy(alpha = 0.55f))
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(surface)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .size(width = 52.dp, height = 7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(accent)
            )
        }
        Spacer(Modifier.size(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(presetNameRes(preset.id)),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = text,
                modifier = Modifier.weight(1f)
            )
            if (current) {
                Text(
                    text = stringResource(R.string.i28f_gallery_current),
                    style = MaterialTheme.typography.labelSmall,
                    color = accent
                )
            }
        }
    }
}

/** Localized preset name; ids are ThemePresets.Preset.id values. */
fun presetNameRes(presetId: String): Int = when (presetId) {
    "paper" -> R.string.i28f_preset_paper
    "sand" -> R.string.i28f_preset_sand
    "mint" -> R.string.i28f_preset_mint
    "graphite" -> R.string.i28f_preset_graphite
    "amoled_teal" -> R.string.i28f_preset_amoled_teal
    "midnight_violet" -> R.string.i28f_preset_midnight_violet
    "forest" -> R.string.i28f_preset_forest
    "sunset" -> R.string.i28f_preset_sunset
    "grape" -> R.string.i28f_preset_grape
    "ocean" -> R.string.i28f_preset_ocean
    "rose_quartz" -> R.string.i28f_preset_rose_quartz
    "citrus" -> R.string.i28f_preset_citrus
    "sky" -> R.string.i30_preset_sky
    "lavender" -> R.string.i30_preset_lavender
    "peach" -> R.string.i30_preset_peach
    "cobalt" -> R.string.i30_preset_cobalt
    "emerald" -> R.string.i30_preset_emerald
    "crimson_noir" -> R.string.i30_preset_crimson_noir
    "caramel" -> R.string.i30_preset_caramel
    "mono_paper" -> R.string.i30_preset_mono_paper
    else -> R.string.i28f_gallery_title
}
