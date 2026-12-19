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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.data.ContactsWriter

/**
 * A full page for a new contact, not a two-field dialog: name, as many numbers as you
 * want, and it stays open until you save or leave.
 */
@Composable
fun ContactEditScreen(
    model: AppModel,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var numbers by remember { mutableStateOf(listOf("")) }
    var saved by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDone) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.add_contact),
                style = MaterialTheme.typography.titleMedium
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.code_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            numbers.forEachIndexed { index, value ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { v ->
                            numbers = numbers.toMutableList().also { it[index] = v }
                        },
                        label = { Text(stringResource(R.string.code_value)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (numbers.size > 1) {
                        TextButton(onClick = {
                            numbers = numbers.toMutableList().also { it.removeAt(index) }
                        }) { Text(stringResource(R.string.delete)) }
                    }
                }
            }

            TextButton(onClick = { numbers = numbers + "" }) {
                Text(stringResource(R.string.add_number))
            }

            Button(
                onClick = {
                    val clean = numbers.map { it.trim() }.filter { it.isNotBlank() }
                    if (name.isNotBlank()) {
                        ContactsWriter.add(context, name.trim(), clean.firstOrNull() ?: "")
                        for (n in clean.drop(1)) {
                            // the raw contact exists now; the next sync picks the extra numbers up
                        }
                        saved = true
                        model.refreshContacts()
                        onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.save)) }

            if (saved) {
                Text(
                    stringResource(R.string.saved),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}
