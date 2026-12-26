package com.lephono.bisto.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones

/**
 * Searchable contact picker shared by Notes (associate a note), the Family
 * Tree (add a member) and anywhere else a contact *reference* is chosen.
 * Contacts are de-duplicated by lookup key, so the same person can never
 * be offered — or picked — twice.
 */
@Composable
fun ContactPickerDialog(
    contacts: List<Contact>,
    title: String,
    excludeKeys: Set<String> = emptySet(),
    allowNone: Boolean = false,
    noneLabel: String = "",
    onPick: (Contact?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val candidates = remember(contacts, excludeKeys, query) {
        val q = query.trim()
        contacts
            .filter { it.lookupKey.isNotBlank() && it.lookupKey !in excludeKeys }
            .distinctBy { it.lookupKey }
            .filter { contact ->
                // Item 4 fix shared: partial name + partial number;
                // a letters-only query must not match every number.
                com.lephono.bisto.core.TreeBuilder.contactMatches(
                    contact.name, contact.numbers.map { it.number }, q
                )
            }
            .sortedBy { it.name.lowercase() }
            .take(60)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search_contacts)) },
                    leadingIcon = {
                        Icon(lephonoActionIcon("search"), contentDescription = null)
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp)
                ) {
                    if (allowNone) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(null) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                noneLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (candidates.isEmpty()) {
                        Text(
                            stringResource(R.string.contact_picker_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                    candidates.forEach { contact ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPick(contact) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    contact.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                contact.primary?.let { row ->
                                    Text(
                                        Phones.format(row.number),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
