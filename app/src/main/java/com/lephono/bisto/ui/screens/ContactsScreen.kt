package com.lephono.bisto.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.ui.Avatar
import androidx.compose.ui.res.stringResource

@Composable
fun ContactsScreen(
    model: AppModel,
    showGroups: Boolean,
    favouritesFirst: Boolean,
    onOpenContact: (Long) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var groupFilter by rememberSaveable { mutableStateOf(-1L) }

    val contacts = model.contacts.collectAsState().value
    val styles = model.styles.collectAsState().value
    val systemGroups = model.systemGroups.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value

    val filtered = remember(query, contacts, groupFilter) {
        var list = Search.contacts(contacts, query)
        if (groupFilter >= 0) list = list.filter { it.groupIds.contains(groupFilter) }
        list
    }
    val favourites = remember(contacts) { contacts.filter { it.starred } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.search_contacts)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
        )

        if (showGroups && (systemGroups.isNotEmpty() || myGroups.isNotEmpty())) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = groupFilter == -1L,
                        onClick = { groupFilter = -1L },
                        label = { Text(stringResource(R.string.all)) }
                    )
                }
                items(systemGroups) { g ->
                    FilterChip(
                        selected = groupFilter == g.id,
                        onClick = { groupFilter = if (groupFilter == g.id) -1L else g.id },
                        label = { Text(g.title) }
                    )
                }
            }
            Spacer(Modifier.size(4.dp))
        }

        LazyColumn(Modifier.fillMaxSize()) {
            if (favouritesFirst && query.isBlank() && groupFilter < 0 && favourites.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.favourites),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp)
                    )
                }
                item {
                    LazyRow(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(favourites.take(20)) { c ->
                            Column(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clickable { onOpenContact(c.id) },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Avatar(
                                    initials = c.initials,
                                    colour = colourFor(c, styles),
                                    size = 52
                                )
                                Text(
                                    text = c.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
                item {
                    Text(
                        text = stringResource(R.string.tab_contacts),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp)
                    )
                }
            }

            items(filtered, key = { it.id }) { c ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenContact(c.id) }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(initials = c.initials, colour = colourFor(c, styles), size = 44)
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = c.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val primaryNumber = c.primary
                        if (primaryNumber != null) {
                            Text(
                                text = Phones.format(primaryNumber.number),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (c.starred) {
                        Icon(
                            Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

fun colourFor(contact: Contact, styles: Map<String, com.lephono.bisto.core.ContactStyle>): Color {
    val index = styles[contact.lookupKey]?.colour ?: 0
    return com.lephono.bisto.ui.ContactColours[
        Math.floorMod(index, com.lephono.bisto.ui.ContactColours.size)
    ]
}
