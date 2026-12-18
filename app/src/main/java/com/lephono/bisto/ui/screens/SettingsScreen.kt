package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.SettingsRow

@Composable
fun SettingsScreen(
    model: AppModel,
    section: String?,
    onRequestRole: () -> Unit,
    onChanged: () -> Unit,
    onBack: () -> Unit
) {
    val prefs = model.prefs

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.settings),
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (section == "phone" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_phone),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = if (model.roleHeld.collectAsState().value) stringResource(R.string.role_held)
                    else stringResource(R.string.role_not_held),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(R.string.role_explain),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                if (!model.roleHeld.collectAsState().value) {
                    if (model.roleAvailable.collectAsState().value) {
                        Button(onClick = onRequestRole) {
                            Text(stringResource(R.string.role_request))
                        }
                    } else {
                        Text(
                            stringResource(R.string.role_not_available),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.size(4.dp))
                SettingsRow(
                    title = stringResource(R.string.keep_screen_awake),
                    trailing = {
                        Switch(checked = prefs.keepAwake, onCheckedChange = {
                            prefs.keepAwake = it
                            onChanged()
                        })
                    }
                )
            }
        }

        if (section == "contacts" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_contacts),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                SettingsRow(
                    title = stringResource(R.string.show_groups),
                    trailing = {
                        Switch(checked = prefs.showGroups, onCheckedChange = {
                            prefs.showGroups = it
                            onChanged()
                        })
                    }
                )
                SettingsRow(
                    title = stringResource(R.string.show_favourites),
                    trailing = {
                        Switch(checked = prefs.favouritesFirst, onCheckedChange = {
                            prefs.favouritesFirst = it
                            onChanged()
                        })
                    }
                )
            }
        }

        if (section == "recent" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_recent),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.codes_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "${model.codes.collectAsState().value.size}",
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        }

        if (section == "messages" || section == null) {
            SectionCard {
                Text(
                    stringResource(R.string.settings_messages),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    stringResource(R.string.message_read_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.settings_app),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.theme),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = prefs.theme == "dark",
                    onClick = { prefs.theme = "dark"; onChanged() },
                    label = { Text(stringResource(R.string.theme_dark)) }
                )
                FilterChip(
                    selected = prefs.theme == "amoled",
                    onClick = { prefs.theme = "amoled"; onChanged() },
                    label = { Text(stringResource(R.string.theme_amoled)) }
                )
                FilterChip(
                    selected = prefs.theme == "light",
                    onClick = { prefs.theme = "light"; onChanged() },
                    label = { Text(stringResource(R.string.theme_light)) }
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(
                stringResource(R.string.accent),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until 5) {
                    FilterChip(
                        selected = prefs.accent == i,
                        onClick = { prefs.accent = i; onChanged() },
                        label = { Text("${i + 1}") }
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(
                stringResource(R.string.density),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = prefs.density == "compact",
                    onClick = { prefs.density = "compact"; onChanged() },
                    label = { Text(stringResource(R.string.density_compact)) }
                )
                FilterChip(
                    selected = prefs.density == "comfortable",
                    onClick = { prefs.density = "comfortable"; onChanged() },
                    label = { Text(stringResource(R.string.density_comfortable)) }
                )
                FilterChip(
                    selected = prefs.density == "large",
                    onClick = { prefs.density = "large"; onChanged() },
                    label = { Text(stringResource(R.string.density_large)) }
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(
                stringResource(R.string.digits),
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !prefs.arabicDigits,
                    onClick = { prefs.arabicDigits = false; onChanged() },
                    label = { Text(stringResource(R.string.digits_latin)) }
                )
                FilterChip(
                    selected = prefs.arabicDigits,
                    onClick = { prefs.arabicDigits = true; onChanged() },
                    label = { Text(stringResource(R.string.digits_arabic)) }
                )
            }
        }

        SectionCard {
            Text(
                stringResource(R.string.about),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.version) + " " + versionName(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.size(30.dp))
    }
}

private fun versionName(): String = "1.0.0"
