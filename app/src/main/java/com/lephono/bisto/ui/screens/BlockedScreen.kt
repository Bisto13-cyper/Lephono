package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.BlocklistRepo
import com.lephono.bisto.data.Db
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.SectionCard
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import com.lephono.bisto.ui.lephonoActionIcon

/**
 * Blocked-numbers management: manual entry (number or SMS sender ID), the full
 * list with unblock per row, and unblock-all. One list drives call screening,
 * SMS dropping and dial refusal (see BlocklistRepo). Blocked numbers stay
 * visible elsewhere with a rectangular Blocked label beside them.
 *
 * Shown as the Blocked tab in Contacts and embedded in Settings.
 */
@Composable
fun BlockedScreen(model: AppModel, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(lephonoActionIcon("back"), contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.blocked_list),
                style = MaterialTheme.typography.titleMedium
            )
        }
        BlockedSection(model = model, modifier = Modifier.weight(1f))
    }
}

@Composable
fun BlockedSection(model: AppModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val blocked = model.blocked.collectAsState().value
    val arabicDigits = model.settings.collectAsState().value.arabicDigits
    var draft by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<BlocklistRepo.Entry>>(emptyList()) }
    var confirmingClear by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // Dates come from the repo; membership itself is the model's flow so a block
    // from Contacts/Recent/detail shows up here without a manual refresh.
    LaunchedEffect(blocked) {
        entries = withContext(Dispatchers.IO) {
            var db: Db? = null
            try {
                db = Db(context.applicationContext)
                BlocklistRepo(db).entries()
            } catch (t: Throwable) {
                blocked.sorted().map { BlocklistRepo.Entry(it, 0L) }
            } finally {
                try {
                    db?.close()
                } catch (t: Throwable) {
                }
            }
        }
    }

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            SectionCard {
                Text(
                    stringResource(R.string.blocked_list),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    stringResource(R.string.blocked_body_long),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text(stringResource(R.string.blocked_number_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.size(8.dp))
                    Button(
                        enabled = draft.isNotBlank(),
                        onClick = {
                            val key = BlocklistRepo.keyFor(draft)
                            if (key == null) {
                                message = context.getString(R.string.blocked_enter_number)
                            } else if (blocked.contains(key)) {
                                message = context.getString(R.string.blocked_already)
                            } else {
                                model.block(draft)
                                draft = ""
                                message = null
                            }
                        }
                    ) {
                        Icon(lephonoActionIcon("add"), contentDescription = null)
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.block_number))
                    }
                }
                if (message != null) {
                    Spacer(Modifier.size(6.dp))
                    Text(
                        message ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (entries.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_blocked),
                    modifier = Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        items(entries, key = { it.number }) { entry ->
            val name = model.nameFor(entry.number)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = name ?: localizeDigits(
                                Phones.format(entry.number), arabicDigits
                            ),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Spacer(Modifier.size(8.dp))
                        BlockedLabel()
                    }
                    val detail = buildString {
                        if (name != null) {
                            append(localizeDigits(Phones.format(entry.number), arabicDigits))
                        }
                        if (entry.added > 0L) {
                            if (isNotEmpty()) append(" · ")
                            append(
                                context.getString(
                                    R.string.blocked_on,
                                    DateFormat.getDateInstance(DateFormat.MEDIUM)
                                        .format(Date(entry.added))
                                )
                            )
                        }
                    }
                    if (detail.isNotEmpty()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = { model.unblock(entry.number) }) {
                    Text(stringResource(R.string.unblock_number))
                }
            }
        }

        if (entries.isNotEmpty()) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { confirmingClear = true }) {
                        Icon(lephonoActionIcon("close"), contentDescription = null)
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.unblock_all))
                    }
                }
            }
        }
    }

    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text(stringResource(R.string.unblock_all_title)) },
            text = {
                Text(stringResource(R.string.unblock_all_body, entries.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    entries.forEach { model.unblock(it.number) }
                    confirmingClear = false
                }) { Text(stringResource(R.string.unblock_number)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
