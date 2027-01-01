package com.lephono.bisto.ui

import android.widget.ImageView
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lephono.bisto.R
import com.lephono.bisto.core.AppIconVariants
import com.lephono.bisto.platform.AppIconSwitcher

/**
 * App Icon Variants UI (1.9.28 item 36). Drop into the Theme
 * Manager. Previews are the real adaptive-icon resources, not
 * drawings of them. The note states the launcher honesty: the
 * shortcut may move/reorder and can take a moment to redraw.
 */
@Composable
fun AppIconSection() {
    val context = LocalContext.current
    var currentId by remember {
        mutableStateOf(AppIconSwitcher.currentId(context))
    }
    var status by remember { mutableStateOf<String?>(null) }

    SectionCard {
        Text(
            text = stringResource(R.string.i28f_icon_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i28f_icon_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(12.dp))

        AppIconVariants.ALL.chunked(4).forEach { rowVariants ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowVariants.forEach { variant ->
                    val selected = variant.id == currentId
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                val result = AppIconSwitcher.switchTo(
                                    context, variant.id
                                )
                                if (result.ok) {
                                    currentId =
                                        AppIconSwitcher.currentId(context)
                                    status = context.getString(
                                        R.string.i28f_icon_applied
                                    )
                                } else {
                                    // Show the real reason, not just
                                    // "could not be changed".
                                    status = context.getString(
                                        R.string.i28f_icon_failed_reason,
                                        result.error ?: "unknown"
                                    )
                                }
                            }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                ImageView(ctx).apply {
                                    setImageResource(
                                        iconResFor(variant.id)
                                    )
                                }
                            },
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = stringResource(iconNameRes(variant.id)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (selected) {
                            Text(
                                text = stringResource(
                                    R.string.i28f_icon_current
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                repeat(4 - rowVariants.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
            Spacer(Modifier.size(12.dp))
        }

        status?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** Adaptive-icon resource per variant id (AppIconVariants.ALL). */
private fun iconResFor(variantId: String): Int = when (variantId) {
    "ocean" -> R.mipmap.ic_launcher_ocean
    "sunset" -> R.mipmap.ic_launcher_sunset
    "grape" -> R.mipmap.ic_launcher_grape
    "mint" -> R.mipmap.ic_launcher_mint
    "rose" -> R.mipmap.ic_launcher_rose
    "mono" -> R.mipmap.ic_launcher_mono
    else -> R.mipmap.ic_launcher
}

/** Localized variant name per variant id. */
fun iconNameRes(variantId: String): Int = when (variantId) {
    "ocean" -> R.string.i28f_icon_ocean
    "sunset" -> R.string.i28f_icon_sunset
    "grape" -> R.string.i28f_icon_grape
    "mint" -> R.string.i28f_icon_mint
    "rose" -> R.string.i28f_icon_rose
    "mono" -> R.string.i28f_icon_mono
    else -> R.string.i28f_icon_default
}
