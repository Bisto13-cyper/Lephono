package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.imePadding

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.localizeDigits

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    model: AppModel,
    showGroups: Boolean,
    favouritesFirst: Boolean,
    groupsTab: Boolean,
    onGroupsTab: (Boolean) -> Unit,
    onOpenContact: (Long) -> Unit,
    onAddContact: () -> Unit
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var openGroup by remember { mutableStateOf<Group?>(null) }
    var addingMembersTo by remember { mutableStateOf<Group?>(null) }
    var memberDraft by remember { mutableStateOf("") }
    var groupFilter by rememberSaveable { mutableStateOf(-1L) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pickingGroup by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var creatingGroup by remember { mutableStateOf(false) }
    var groupTitle by remember { mutableStateOf("") }
    var groupImage by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var newNumber by remember { mutableStateOf("") }
    var undo by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    val contacts = model.contacts.collectAsState().value
    val styles = model.styles.collectAsState().value
    val systemGroups = model.systemGroups.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    val arabicDigits = model.settings.collectAsState().value.arabicDigits
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val groupImageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val file = com.lephono.bisto.data.GroupImages.save(context, uri)
                if (file != null) groupImage = file
            }
        }
    }

    val filtered = remember(query, contacts, groupFilter) {
        var list = Search.contacts(contacts, query)
        if (groupFilter >= 0) list = list.filter { it.groupIds.contains(groupFilter) }
        list
    }
    val favourites = remember(contacts) { contacts.filter { it.starred } }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selected.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !groupsTab,
                        onClick = { onGroupsTab(false) },
                        label = { Text(stringResource(R.string.numbers)) }
                    )
                    FilterChip(
                        selected = groupsTab,
                        onClick = { onGroupsTab(true) },
                        label = { Text(stringResource(R.string.groups)) }
                    )
                }
            } else {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = null)
                        }
                        Text(
                            text = "${selected.size}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { pickingGroup = true }) {
                            Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.add_to_group))
                        }
                        IconButton(onClick = { confirmingDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
            }

            if (undo.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.deleted_count, undo.size),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            for ((name, number) in undo) {
                                ContactsWriter.add(context, name, number)
                            }
                            undo = emptyList()
                            model.refreshContacts()
                        }) { Text(stringResource(R.string.undo)) }
                    }
                }
            }

            if (groupsTab && openGroup != null) {
                val open = openGroup!!
                val membershipNow = model.myMembership.collectAsState().value
                val memberKeys = if (open.system) {
                    contacts.filter { it.groupIds.contains(open.id) }.map { it.lookupKey }.toSet()
                } else {
                    membershipNow[open.id] ?: emptySet()
                }
                val members = contacts.filter { memberKeys.contains(it.lookupKey) }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, end = 12.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { openGroup = null }) {
                                Icon(
                                    Icons.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(open.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    localizeDigits(members.size.toString(), arabicDigits) + " " +
                                        stringResource(R.string.members),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!open.system) {
                                TextButton(onClick = { addingMembersTo = open }) {
                                    Text(stringResource(R.string.add_members))
                                }
                            }
                        }
                    }
                    if (members.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.no_members),
                                modifier = Modifier.padding(20.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(members, key = { it.lookupKey }) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenContact(c.id) }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhotoAvatar(
                                photoUri = c.photoUri,
                                initials = c.initials,
                                colour = colourFor(c, styles),
                                size = 44
                            )
                            Spacer(Modifier.size(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                c.primary?.let { p2 ->
                                    Text(
                                        localizeDigits(Phones.format(p2.number), arabicDigits),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (groupsTab) {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(myGroups.size + systemGroups.size) { index ->
                        val mine = index < myGroups.size
                        val g = if (mine) myGroups[index] else systemGroups[index - myGroups.size]
                        FolderCard(
                            title = g.title,
                            count = g.count,
                            image = g.image,
                            mine = mine,
                            onClick = { openGroup = g }
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = { Text(stringResource(R.string.search_contacts)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                )

                if (showGroups && systemGroups.isNotEmpty()) {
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
                }

                LazyColumn(Modifier.fillMaxSize().imePadding()) {
                    if (favouritesFirst && query.isBlank() && groupFilter < 0 && favourites.isNotEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.favourites),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp)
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
                                            .size(74.dp)
                                            .clickable { onOpenContact(c.id) },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        PhotoAvatar(
                                            photoUri = c.photoUri,
                                            initials = c.initials,
                                            colour = colourFor(c, styles),
                                            size = 52
                                        )
                                        Text(
                                            c.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    items(filtered, key = { it.id }) { c ->
                        val isSelected = selected.contains(c.lookupKey)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (selected.isEmpty()) onOpenContact(c.id)
                                        else selected = if (isSelected) selected - c.lookupKey else selected + c.lookupKey
                                    },
                                    onLongClick = {
                                        selected = if (isSelected) selected - c.lookupKey else selected + c.lookupKey
                                    }
                                )
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhotoAvatar(
                                photoUri = c.photoUri,
                                initials = c.initials,
                                colour = colourFor(c, styles),
                                size = 44
                            )
                            Spacer(Modifier.size(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = c.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                c.primary?.let { p ->
                                    Text(
                                        text = localizeDigits(Phones.format(p.number), arabicDigits),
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

        if (groupsTab && openGroup != null && openGroup!!.system.not()) {
            FloatingActionButton(
                onClick = { addingMembersTo = openGroup },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }

        if (groupsTab && openGroup == null) {
            FloatingActionButton(
                onClick = { creatingGroup = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }

        if (selected.isEmpty() && !groupsTab) {
            FloatingActionButton(
                onClick = onAddContact,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }
    }

    val target = addingMembersTo
    if (target != null) {
        val membershipNow = model.myMembership.collectAsState().value
        val current = membershipNow[target.id] ?: emptySet()
        val pool = remember(memberDraft, contacts) { Search.contacts(contacts, memberDraft) }
        AlertDialog(
            onDismissRequest = { addingMembersTo = null; memberDraft = "" },
            title = { Text(stringResource(R.string.add_members)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = memberDraft,
                        onValueChange = { memberDraft = it },
                        placeholder = { Text(stringResource(R.string.search_contacts)) },
                        singleLine = true
                    )
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.padding(top = 6.dp)) {
                        items(pool.take(200), key = { it.lookupKey }) { c ->
                            val isIn = current.contains(c.lookupKey)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { model.setMember(target.id, c.lookupKey, !isIn) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isIn) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { addingMembersTo = null; memberDraft = "" }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (pickingGroup) {
        AlertDialog(
            onDismissRequest = { pickingGroup = false },
            title = { Text(stringResource(R.string.add_to_group)) },
            text = {
                Column {
                    if (myGroups.isEmpty()) {
                        Text(stringResource(R.string.no_groups_yet))
                    }
                    myGroups.forEach { g ->
                        TextButton(onClick = {
                            selected.forEach { key -> model.setMember(g.id, key, true) }
                            selected = emptySet()
                            pickingGroup = false
                        }) { Text(g.title) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingGroup = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.delete_contacts_title)) },
            text = { Text(stringResource(R.string.delete_contacts_body, selected.size)) },
            confirmButton = {
                TextButton(onClick = {
                    val doomed = contacts.filter { selected.contains(it.lookupKey) }
                    val snapshot = doomed.map { it.name to (it.primary?.number ?: "") }
                    for (c in doomed) ContactsWriter.delete(context, c.lookupKey)
                    undo = snapshot
                    selected = emptySet()
                    confirmingDelete = false
                    model.refreshContacts()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (creatingGroup) {
        AlertDialog(
            onDismissRequest = { creatingGroup = false },
            title = { Text(stringResource(R.string.new_group)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = groupTitle,
                        onValueChange = { groupTitle = it },
                        label = { Text(stringResource(R.string.code_label)) },
                        singleLine = true
                    )
                    Spacer(Modifier.size(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { groupImageLauncher.launch("image/*") }) {
                            Text(stringResource(R.string.pick_image))
                        }
                        Text(
                            text = if (groupImage != null) stringResource(R.string.image_chosen)
                            else stringResource(R.string.no_image),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (groupTitle.isNotBlank()) {
                        model.addGroup(groupTitle.trim(), groupImage)
                        groupTitle = ""
                        groupImage = null
                        creatingGroup = false
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { creatingGroup = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.add_contact)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(R.string.code_label)) },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newNumber,
                        onValueChange = { newNumber = it },
                        label = { Text(stringResource(R.string.code_value)) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        ContactsWriter.add(context, newName.trim(), newNumber.trim())
                        newName = ""
                        newNumber = ""
                        adding = false
                        model.refreshContacts()
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

fun colourFor(contact: Contact, styles: Map<String, com.lephono.bisto.core.ContactStyle>): Color {
    val index = styles[contact.lookupKey]?.colour ?: 0
    return ContactColours[Math.floorMod(index, ContactColours.size)]
}

@Composable
private fun FolderCard(
    title: String,
    count: Int,
    image: String?,
    mine: Boolean,
    onClick: () -> Unit
) {
    androidx.compose.material3.Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .size(74.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (image != null) {
                    com.lephono.bisto.ui.PhotoAvatar(
                        photoUri = image,
                        initials = title.take(1),
                        colour = MaterialTheme.colorScheme.surfaceVariant,
                        size = 74
                    )
                } else {
                    Text(
                        text = title.take(1),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = localizeDigits(count.toString(), com.lephono.bisto.ui.LocalDigits.current),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
