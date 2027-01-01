package com.lephono.bisto.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.CustomFontCore
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.CustomFontStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Custom Font Import UI (1.9.28 item 34). Drop into the Theme
 * Manager (global) and/or a section's theme editor
 * ([scopedSection] = tab key): "Use" applies the font app-wide or
 * to that section through the existing font settings.
 *
 * The layout warning is always visible: a decorative font can make
 * labels wrap, clip or misalign, and Lephono cannot promise every
 * screen stays tidy in a font it has never seen. Removing the font
 * restores the default wherever it was in use.
 */
@Composable
fun CustomFontSection(
    settings: Settings,
    set: ((Settings) -> Settings) -> Unit,
    scopedSection: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fonts by remember { mutableStateOf(CustomFontStore.list(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    var deleting by remember {
        mutableStateOf<CustomFontCore.FontMeta?>(null)
    }
    var importing by remember { mutableStateOf(false) }

    // Font MIME types are unreliable across file managers, so the
    // picker accepts anything and the store validates the actual
    // file (magic bytes + typeface proof) with an honest error.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    CustomFontStore.importFont(context, uri)
                }
                importing = false
                fonts = CustomFontStore.list(context)
                status = when (result) {
                    is CustomFontStore.ImportResult.Success ->
                        context.getString(
                            R.string.i28f_font_imported,
                            result.meta.name.ifBlank {
                                context.getString(
                                    R.string.i28f_font_unnamed
                                )
                            }
                        )
                    CustomFontStore.ImportResult.InvalidFont ->
                        context.getString(R.string.i28f_font_invalid)
                    CustomFontStore.ImportResult.UnsupportedWoff ->
                        context.getString(R.string.i28f_font_woff)
                    CustomFontStore.ImportResult.TooLarge ->
                        context.getString(R.string.i28f_font_too_large)
                    CustomFontStore.ImportResult.IoError ->
                        context.getString(R.string.i28f_font_io_error)
                }
            }
        }
    }

    fun applyFont(meta: CustomFontCore.FontMeta) {
        val style = CustomFontCore.styleValue(meta.id)
        if (scopedSection == null) {
            set { it.copy(fontStyle = style) }
        } else {
            set { current ->
                val override = current.sectionThemes[scopedSection]
                    ?: SectionThemeOverride()
                current.copy(
                    sectionThemes = current.sectionThemes +
                        (scopedSection to override.copy(fontStyle = style))
                )
            }
        }
        status = context.getString(
            R.string.i28f_font_applied,
            meta.name.ifBlank {
                context.getString(R.string.i28f_font_unnamed)
            }
        )
    }

    fun isInUse(meta: CustomFontCore.FontMeta): Boolean {
        val style = CustomFontCore.styleValue(meta.id)
        return if (scopedSection == null) {
            settings.fontStyle == style
        } else {
            settings.sectionThemes[scopedSection]?.fontStyle == style
        }
    }

    SectionCard {
        Text(
            text = stringResource(R.string.i28f_font_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i28f_font_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = stringResource(R.string.i28f_font_layout_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.size(10.dp))

        if (fonts.isEmpty()) {
            Text(
                text = stringResource(R.string.i28f_font_none),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
        }

        fonts.forEach { meta ->
            val family = remember(meta.id) {
                CustomFontStore.fontFamily(
                    context, CustomFontCore.styleValue(meta.id)
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = meta.name.ifBlank {
                        stringResource(R.string.i28f_font_unnamed)
                    } + if (isInUse(meta)) {
                        " · " + stringResource(R.string.i28f_font_in_use)
                    } else {
                        ""
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.i28f_font_sample),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = family
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row {
                    TextButton(onClick = { applyFont(meta) }) {
                        Text(
                            stringResource(
                                if (scopedSection == null) {
                                    R.string.i28f_font_use_app
                                } else {
                                    R.string.i28f_font_use_section
                                }
                            )
                        )
                    }
                    TextButton(onClick = { deleting = meta }) {
                        Text(stringResource(R.string.i28f_font_remove))
                    }
                }
            }
        }

        Button(
            onClick = { importLauncher.launch(arrayOf("*/*")) },
            enabled = !importing
        ) {
            Text(
                stringResource(
                    if (importing) {
                        R.string.i28f_font_importing
                    } else {
                        R.string.i28f_font_import
                    }
                )
            )
        }

        status?.let {
            Spacer(Modifier.size(8.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    deleting?.let { meta ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.i28f_font_remove)) },
            text = {
                Text(
                    stringResource(
                        R.string.i28f_font_remove_body,
                        meta.name.ifBlank {
                            stringResource(R.string.i28f_font_unnamed)
                        }
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                CustomFontStore.delete(context, meta.id)
                            }
                            fonts = CustomFontStore.list(context)
                            // Wherever this font was in use, fall
                            // back to the default font explicitly.
                            val style = CustomFontCore.styleValue(meta.id)
                            set { current ->
                                var next = current
                                if (next.fontStyle == style) {
                                    next = next.copy(
                                        fontStyle = Settings.FONT_DEFAULT
                                    )
                                }
                                val cleaned = next.sectionThemes
                                    .mapValues { (_, override) ->
                                        if (override.fontStyle == style) {
                                            override.copy(fontStyle = "")
                                        } else {
                                            override
                                        }
                                    }
                                    .filterValues { !it.isEmpty }
                                next.copy(sectionThemes = cleaned)
                            }
                            status = context.getString(
                                R.string.i28f_font_removed
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.i28f_font_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.i28f_cancel))
                }
            }
        )
    }
}
