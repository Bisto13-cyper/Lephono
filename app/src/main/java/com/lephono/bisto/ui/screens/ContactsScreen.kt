package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.imePadding

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.lephono.bisto.data.ContactExtras
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.VCard
import com.lephono.bisto.data.Db
import com.lephono.bisto.data.GroupImages
import com.lephono.bisto.data.GroupPrefs
import com.lephono.bisto.data.GroupsRepo
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.GroupSourceBadge
import com.lephono.bisto.ui.groupSavedWhere
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.TagDot
import com.lephono.bisto.ui.localizeDigits
import com.lephono.bisto.ui.lephonoActionIcon

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    model: AppModel,
    showGroups: Boolean,
    favouritesFirst: Boolean,
    groupsTab: Boolean,
    onGroupsTab: (Boolean) -> Unit,
    onOpenContact: (Long) -> Unit,
    onAddContact: () -> Unit,
    // Batch 5: calls go through MainActivity's SIM priority + ask step.
    onCallNumber: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var openGroup by remember { mutableStateOf<Group?>(null) }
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
    var confirmingBlockSelected by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<Group?>(null) }
    var editGroupTitle by remember { mutableStateOf("") }
    var editGroupImage by remember { mutableStateOf<String?>(null) }
    var confirmingDeleteGroup by remember { mutableStateOf(false) }
    var choosingCallFor by remember { mutableStateOf<Group?>(null) }
    var choosingMessageFor by remember { mutableStateOf<Group?>(null) }
    var memberNumberDraft by remember { mutableStateOf("") }
    // 1.8: sort mode (persisted), hidden set, import/export status + pending import.
    var sortMode by remember { mutableStateOf(ContactMeta.sortMode(context)) }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    // Batch 4: Open Graph tab (relationship graph) at the top of Contacts.
    var graphTab by rememberSaveable { mutableStateOf(false) }
    // 1.9.14: Blocked tab lives in Contacts (moved out of Recent).
    var blockedTab by rememberSaveable { mutableStateOf(false) }
    var editGroupHidden by remember { mutableStateOf(false) }
    var metaTick by remember { mutableStateOf(0) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<List<VCard.Parsed>?>(null) }

    val contacts = model.contacts.collectAsState().value
    val styles = model.styles.collectAsState().value
    val systemGroups = model.systemGroups.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    // 1.9: groups hidden in Settings leave the group list, the filter
    // chips and their counts here (they stay manageable in Settings).
    // Read on every recomposition so returning from Settings applies at once.
    val hiddenGroupKeys = GroupPrefs.hiddenKeys(context)
    val visibleSystemGroups = systemGroups.filter { it.hideKey !in hiddenGroupKeys }
    val visibleMyGroups = myGroups.filter { it.hideKey !in hiddenGroupKeys }
    val openGroupVisible = openGroup?.takeIf { it.hideKey !in hiddenGroupKeys }
    val effectiveGroupFilter =
        if (visibleSystemGroups.any { it.id == groupFilter }) groupFilter else -1L
    val arabicDigits = model.settings.collectAsState().value.arabicDigits
    val blockedNow = model.blocked.collectAsState().value
    val myMembership = model.myMembership.collectAsState().value
    val calls = model.calls.collectAsState().value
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

    // SAF pick for an existing group's photo: copied app-private by GroupImages,
    // applied (and the old file deleted) when the edit dialog saves.
    val editGroupImageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val file = GroupImages.save(context, uri)
                if (file != null) editGroupImage = file
            }
        }
    }

    fun startEditingGroup(group: Group) {
        editingGroup = group
        editGroupTitle = group.title
        editGroupImage = group.image
        editGroupHidden = GroupPrefs.isHidden(context, group)
        confirmingDeleteGroup = false
        memberDraft = ""
        memberNumberDraft = ""
    }

    fun isBlockedNumber(number: String): Boolean =
        com.lephono.bisto.data.BlocklistRepo.matches(number, blockedNow)

    // Hidden contacts are excluded from list, search, favourites and group
    // members until the Settings unlock placeholder pref is on.
    val hiddenKeys = remember(metaTick, contacts) { ContactMeta.hiddenKeys(context) }
    val hiddenUnlocked = remember(metaTick) { ContactMeta.hiddenUnlocked(context) }
    val visibleContacts = remember(contacts, hiddenKeys, hiddenUnlocked) {
        if (hiddenUnlocked) contacts else contacts.filter { it.lookupKey !in hiddenKeys }
    }

    /** Contact members + bare-number members of [group], for call/message actions. */
    fun groupMembers(group: Group): Pair<List<Contact>, List<String>> {
        val keys = if (group.system) {
            visibleContacts.filter { it.groupIds.contains(group.id) }.map { it.lookupKey }.toSet()
        } else {
            myMembership[group.id] ?: emptySet()
        }
        val members = visibleContacts.filter { keys.contains(it.lookupKey) }
        val numbers = keys.mapNotNull { GroupsRepo.numberFromKey(it) }.sorted()
        return members to numbers
    }

    /** (label, number) for every reachable number in [group], primary first. */
    fun groupNumbers(group: Group): List<Pair<String, String>> {
        val (members, numbers) = groupMembers(group)
        val out = ArrayList<Pair<String, String>>()
        for (member in members) {
            for (row in member.numbers) out.add(member.name to row.number)
        }
        for (number in numbers) out.add(number to number)
        return out.distinctBy { Phones.normalize(it.second) }
    }

    // 1.10 tags: definitions + assignments, refreshed with metaTick.
    val allTags = remember(metaTick, contacts) { ContactTags.all(context) }
    val tagAssignments = remember(metaTick, contacts) {
        ContactTags.assignments(context)
    }
    val tagsById = remember(allTags) { allTags.associateBy { it.id } }

    val filtered = remember(
        query, visibleContacts, effectiveGroupFilter, sortMode, calls,
        tagFilter, tagAssignments, allTags
    ) {
        var list = Search.contacts(visibleContacts, query)
        // Tag-name search.
        val tq = query.trim().lowercase()
        if (tq.isNotEmpty()) {
            val byTag = visibleContacts.filter { c ->
                tagAssignments[c.lookupKey].orEmpty().any { id ->
                    tagsById[id]?.name?.lowercase()?.contains(tq) == true
                }
            }
            list = (list + byTag).distinctBy { it.id }
        }
        if (tagFilter != null) {
            list = list.filter { tagFilter in tagAssignments[it.lookupKey].orEmpty() }
        }
        // Email search: Search.contacts knows names/numbers only.
        val q = query.trim().lowercase()
        if (q.isNotEmpty()) {
            val byEmail = visibleContacts.filter { c ->
                c.emails.any { it.address.lowercase().contains(q) }
            }
            list = (list + byEmail).distinctBy { it.id }
        }
        if (effectiveGroupFilter >= 0) {
            list = list.filter { it.groupIds.contains(effectiveGroupFilter) }
        }
        sortContacts(list, sortMode, calls)
    }
    val favourites = remember(visibleContacts) { visibleContacts.filter { it.starred } }

    // ---- 1.8 VCF import/export (SAF); Batch 3: shared import engine ----
    // Duplicate handling (skip/merge/new) is chosen in the confirmation
    // dialog below; the write itself is AppModel.importParsed, the same
    // path Settings > Contacts > Import/Export uses.
    fun doImport(parsed: List<VCard.Parsed>, mode: String) {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val (added, merged, skipped) = model.importParsed(parsed, mode)
            val status = context.getString(R.string.c18_import_done, added, merged, skipped)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                importStatus = status
                metaTick++
                model.refreshContacts()
            }
        }
    }

    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val text = try {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                } catch (t: Throwable) {
                    ""
                }
                val parsed = VCard.parse(text)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (parsed.isEmpty()) {
                        importStatus = context.getString(R.string.c18_import_none)
                    } else {
                        pendingImport = parsed
                    }
                }
            }
        }
    }

    val exportAllLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/x-vcard")
    ) { uri ->
        if (uri != null) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val text = VCard.buildAll(visibleContacts) { c ->
                    val extras = ContactExtras.load(context, c.id)
                    Triple(
                        extras.birthday, extras.websites,
                        ContactMeta.load(context, c.lookupKey).customFields
                    )
                }
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray())
                    }
                } catch (t: Throwable) {
                }
            }
        }
    }


    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selected.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !groupsTab && !graphTab && !blockedTab,
                        onClick = {
                            graphTab = false; blockedTab = false
                            onGroupsTab(false)
                        },
                        label = { Text(stringResource(R.string.numbers)) }
                    )
                    FilterChip(
                        selected = groupsTab && !graphTab && !blockedTab,
                        onClick = {
                            graphTab = false; blockedTab = false
                            onGroupsTab(true)
                        },
                        label = { Text(stringResource(R.string.groups)) }
                    )
                    FilterChip(
                        selected = blockedTab,
                        onClick = {
                            blockedTab = true; graphTab = false
                            selected = emptySet()
                        },
                        label = {
                            Text(
                                stringResource(R.string.blocked_list) +
                                    if (blockedNow.isEmpty()) ""
                                    else " (" + localizeDigits(
                                        blockedNow.size.toString(), arabicDigits
                                    ) + ")"
                            )
                        }
                    )
                    FilterChip(
                        selected = graphTab,
                        onClick = { graphTab = true; blockedTab = false },
                        label = { Text(stringResource(R.string.rg_open_graph)) }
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
                            Icon(lephonoActionIcon("close"), contentDescription = null)
                        }
                        Text(
                            text = "${selected.size}",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        // Block (or unblock) every number of the selected contacts:
                        // long-press a contact, then Block. Same list as screening/SMS.
                        val selectedNumbers = contacts
                            .filter { selected.contains(it.lookupKey) }
                            .flatMap { c -> c.numbers.map { it.number } }
                        val allBlocked = selectedNumbers.isNotEmpty() &&
                            selectedNumbers.all { blockedNow.contains(Phones.normalize(it)) }
                        TextButton(
                            enabled = selectedNumbers.isNotEmpty(),
                            onClick = { confirmingBlockSelected = true }
                        ) {
                            Text(
                                stringResource(
                                    if (allBlocked) R.string.unblock_number
                                    else R.string.block_number
                                )
                            )
                        }
                        val anyHidden = selected.any { hiddenKeys.contains(it) }
                        TextButton(onClick = {
                            val hide = !anyHidden
                            for (key in selected) {
                                val name = contacts.firstOrNull { it.lookupKey == key }?.name ?: ""
                                ContactMeta.update(context, key) {
                                    it.copy(hidden = hide, contactName = name)
                                }
                            }
                            selected = emptySet()
                            metaTick++
                        }) {
                            Text(
                                stringResource(
                                    if (anyHidden) R.string.c18_unhide_contact
                                    else R.string.c18_hide_contact
                                )
                            )
                        }
                        IconButton(onClick = { pickingGroup = true }) {
                            Icon(lephonoActionIcon("check"), contentDescription = stringResource(R.string.add_to_group))
                        }
                        IconButton(onClick = { confirmingDelete = true }) {
                            Icon(lephonoActionIcon("delete"), contentDescription = stringResource(R.string.delete))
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

            if (graphTab) {
                RelationshipGraphScreen(model = model, onOpenContact = onOpenContact, onCallNumber = onCallNumber)
            } else if (blockedTab) {
                BlockedSection(model = model, modifier = Modifier.fillMaxSize())
            } else if (groupsTab && openGroupVisible != null) {
                // Re-read the group from the flows so a rename / new photo shows
                // immediately instead of the stale copy that was tapped.
                val tapped = openGroupVisible
                val open = (visibleMyGroups + visibleSystemGroups).firstOrNull {
                    it.id == tapped.id && it.system == tapped.system
                } ?: tapped
                val (members, numberMembers) = groupMembers(open)
                val reachable = groupNumbers(open)
                val memberCount = members.size + numberMembers.size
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
                                    lephonoActionIcon("back"),
                                    contentDescription = stringResource(R.string.back)
                                )
                            }
                            // Group photo in the header; tap (own groups) to change it.
                            Box(
                                Modifier.clickable { startEditingGroup(open) }
                            ) {
                                PhotoAvatar(
                                    photoUri = open.image,
                                    initials = open.title.take(1),
                                    colour = MaterialTheme.colorScheme.surfaceVariant,
                                    size = 52
                                )
                            }
                            Spacer(Modifier.size(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(open.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    localizeDigits(memberCount.toString(), arabicDigits) + " " +
                                        stringResource(R.string.members),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.size(4.dp))
                                GroupSourceBadge(open)
                                Text(
                                    groupSavedWhere(open),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { startEditingGroup(open) }) {
                                Icon(
                                    lephonoActionIcon("edit"),
                                    contentDescription = stringResource(
                                        R.string.v1914_group_settings
                                    )
                                )
                            }
                        }
                        // Group call / message: first number, or choose; message all.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                enabled = reachable.isNotEmpty(),
                                onClick = {
                                    reachable.firstOrNull()?.let {
                                        onCallNumber(it.second)
                                    }
                                }
                            ) {
                                Icon(lephonoActionIcon("call"), contentDescription = null)
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.call))
                            }
                            if (reachable.size > 1) {
                                TextButton(onClick = { choosingCallFor = open }) {
                                    Text(stringResource(R.string.call_ellipsis))
                                }
                            }
                            TextButton(
                                enabled = reachable.isNotEmpty(),
                                onClick = {
                                    sendGroupMessage(
                                        context, reachable.map { it.second }
                                    )
                                }
                            ) {
                                Icon(lephonoActionIcon("send"), contentDescription = null)
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.message_action))
                            }
                            if (reachable.size > 1) {
                                TextButton(onClick = { choosingMessageFor = open }) {
                                    Text(stringResource(R.string.message_ellipsis))
                                }
                            }
                        }
                    }
                    if (members.isEmpty() && numberMembers.isEmpty()) {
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            localizeDigits(Phones.format(p2.number), arabicDigits),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (isBlockedNumber(p2.number)) {
                                            Spacer(Modifier.size(8.dp))
                                            BlockedLabel()
                                        }
                                    }
                                }
                            }
                            c.primary?.let { p2 ->
                                IconButton(onClick = { onCallNumber(p2.number) }) {
                                    Icon(lephonoActionIcon("call"), contentDescription = null)
                                }
                                IconButton(onClick = { SmsCompose.open(context, p2.number) }) {
                                    Icon(lephonoActionIcon("send"), contentDescription = null)
                                }
                            }
                            // Removing members lives in group settings.
                        }
                    }
                    items(numberMembers, key = { "number:$it" }) { number ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PhotoAvatar(
                                photoUri = null,
                                initials = "#",
                                colour = MaterialTheme.colorScheme.surfaceVariant,
                                size = 44
                            )
                            Spacer(Modifier.size(14.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        localizeDigits(Phones.format(number), arabicDigits),
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1
                                    )
                                    if (isBlockedNumber(number)) {
                                        Spacer(Modifier.size(8.dp))
                                        BlockedLabel()
                                    }
                                }
                                Text(
                                    stringResource(R.string.not_saved_contact),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onCallNumber(number) }) {
                                Icon(lephonoActionIcon("call"), contentDescription = null)
                            }
                            IconButton(onClick = { SmsCompose.open(context, number) }) {
                                Icon(lephonoActionIcon("send"), contentDescription = null)
                            }
                            // Removing members lives in group settings.
                        }
                    }
                }
            } else if (groupsTab) {
                Column(Modifier.fillMaxSize()) {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleMyGroups.size + visibleSystemGroups.size) { index ->
                        val mine = index < visibleMyGroups.size
                        val g = if (mine) visibleMyGroups[index]
                        else visibleSystemGroups[index - visibleMyGroups.size]
                        FolderCard(
                            title = g.title,
                            count = g.count,
                            image = g.image,
                            mine = mine,
                            group = g,
                            onClick = { openGroup = g },
                            onLongClick = { startEditingGroup(g) }
                        )
                    }
                }
                // Hidden groups stay reachable here so they can be shown
                // again from their group settings.
                val hiddenGroups = (myGroups + systemGroups)
                    .filter { it.hideKey in hiddenGroupKeys }
                if (hiddenGroups.isNotEmpty()) {
                    Text(
                        stringResource(R.string.v1914_hidden_groups),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = 20.dp, top = 8.dp, bottom = 4.dp
                        )
                    )
                    Column(
                        Modifier.heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                    hiddenGroups.forEach { g ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { startEditingGroup(g) }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    g.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    stringResource(R.string.b3_group_hidden),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { startEditingGroup(g) }) {
                                Icon(
                                    lephonoActionIcon("edit"),
                                    contentDescription = stringResource(
                                        R.string.v1914_group_settings
                                    )
                                )
                            }
                        }
                    }
                    }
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
                    leadingIcon = { Icon(lephonoActionIcon("search"), contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                )

                // 1.8: sorting + VCF import/export tools.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        ContactMeta.SORT_NAME_ASC to R.string.c18_sort_name_asc,
                        ContactMeta.SORT_NAME_DESC to R.string.c18_sort_name_desc,
                        ContactMeta.SORT_RECENT to R.string.c18_sort_recent,
                        ContactMeta.SORT_FAVOURITES to R.string.c18_sort_favourites,
                        ContactMeta.SORT_FREQUENCY to R.string.c18_sort_frequency
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = {
                                sortMode = mode
                                ContactMeta.setSortMode(context, mode)
                            },
                            label = { Text(stringResource(label)) }
                        )
                    }
                    TextButton(onClick = {
                        importLauncher.launch(arrayOf("text/x-vcard", "text/vcard", "*/*"))
                    }) { Text(stringResource(R.string.c18_import_vcf)) }
                    TextButton(onClick = { exportAllLauncher.launch("lephono-contacts.vcf") }) {
                        Text(stringResource(R.string.c18_export_all))
                    }
                }
                if (importStatus != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            importStatus ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { importStatus = null }) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }

                if (showGroups && visibleSystemGroups.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = effectiveGroupFilter == -1L,
                                onClick = { groupFilter = -1L },
                                label = { Text(stringResource(R.string.all)) }
                            )
                        }
                        items(visibleSystemGroups) { g ->
                            FilterChip(
                                selected = effectiveGroupFilter == g.id,
                                onClick = {
                                    groupFilter =
                                        if (effectiveGroupFilter == g.id) -1L else g.id
                                },
                                label = { Text(g.title) }
                            )
                        }
                    }
                }

                if (allTags.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = tagFilter == null,
                                onClick = { tagFilter = null },
                                label = {
                                    Text(stringResource(R.string.c19_all_tags))
                                }
                            )
                        }
                        items(allTags) { tag ->
                            FilterChip(
                                selected = tagFilter == tag.id,
                                onClick = {
                                    tagFilter = if (tagFilter == tag.id) {
                                        null
                                    } else {
                                        tag.id
                                    }
                                },
                                leadingIcon = { TagDot(tag.color) },
                                label = {
                                    Text(
                                        if (tag.category.equals(
                                                com.lephono.bisto.core
                                                    .TagDefs.GENERAL,
                                                ignoreCase = true
                                            )
                                        ) {
                                            tag.name
                                        } else {
                                            stringResource(
                                                R.string.b10_tag_chip,
                                                com.lephono.bisto.ui
                                                    .tagCategoryLabel(
                                                        tag.category
                                                    ),
                                                tag.name
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                LazyColumn(Modifier.fillMaxSize().imePadding()) {
                    if (favouritesFirst && query.isBlank() && effectiveGroupFilter < 0 && favourites.isNotEmpty()) {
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
                                        val primary = c.primary
                                        if (primary != null &&
                                            isBlockedNumber(primary.number)
                                        ) {
                                            BlockedLabel()
                                        }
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
                                val secondary = c.primary?.let {
                                    localizeDigits(Phones.format(it.number), arabicDigits)
                                } ?: c.emails.firstOrNull()?.address
                                if (secondary != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = secondary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val primary = c.primary
                                        if (primary != null &&
                                            isBlockedNumber(primary.number)
                                        ) {
                                            Spacer(Modifier.size(8.dp))
                                            BlockedLabel()
                                        }
                                    }
                                }
                                if (hiddenUnlocked && hiddenKeys.contains(c.lookupKey)) {
                                    Text(
                                        text = stringResource(R.string.c18_hidden),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                val contactTags = tagAssignments[c.lookupKey]
                                    ?.mapNotNull { tagsById[it] }
                                    .orEmpty()
                                if (contactTags.isNotEmpty()) {
                                    Row(
                                        horizontalArrangement =
                                            Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(top = 2.dp)
                                    ) {
                                        contactTags.take(3).forEach { tag ->
                                            TagDot(tag.color, size = 8)
                                            Text(
                                                text = tag.name,
                                                style = MaterialTheme.typography
                                                    .labelSmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                            c.emails.firstOrNull()?.let { email ->
                                IconButton(onClick = { sendEmail(context, email.address) }) {
                                    Icon(
                                        lephonoActionIcon("mail"),
                                        contentDescription = stringResource(R.string.c18_send_email)
                                    )
                                }
                            }
                            if (c.starred) {
                                Icon(
                                    lephonoActionIcon("star"),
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

        // No extra add-members button on a group: members are added and
        // removed inside group settings.

        if (!graphTab && !blockedTab && groupsTab && openGroupVisible == null) {
            FloatingActionButton(
                onClick = { creatingGroup = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
            }
        }

        if (selected.isEmpty() && !groupsTab && !graphTab && !blockedTab) {
            FloatingActionButton(
                onClick = onAddContact,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp),
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
            }
        }
    }

    if (confirmingBlockSelected) {
        val chosen = contacts.filter { selected.contains(it.lookupKey) }
        val numbers = chosen.flatMap { c -> c.numbers.map { it.number } }
            .distinctBy { Phones.normalize(it) }
        val allBlocked = numbers.isNotEmpty() &&
            numbers.all { blockedNow.contains(Phones.normalize(it)) }
        AlertDialog(
            onDismissRequest = { confirmingBlockSelected = false },
            title = {
                Text(
                    stringResource(
                        if (allBlocked) R.string.unblock_number else R.string.block_number
                    )
                )
            },
            text = {
                Column {
                    Text(
                        stringResource(
                            if (allBlocked) R.string.unblock_again_body
                            else R.string.blocked_body_long
                        )
                    )
                    Spacer(Modifier.size(8.dp))
                    chosen.forEach { c ->
                        Text(
                            c.name + " · " + c.numbers.joinToString(", ") {
                                Phones.format(it.number)
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    numbers.forEach { number ->
                        if (allBlocked) model.unblock(number) else model.block(number)
                    }
                    selected = emptySet()
                    confirmingBlockSelected = false
                }) {
                    Text(
                        stringResource(
                            if (allBlocked) R.string.unblock_number
                            else R.string.block_number
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingBlockSelected = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val editing = editingGroup
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { editingGroup = null },
            title = { Text(stringResource(R.string.v1914_group_settings)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PhotoAvatar(
                            photoUri = editGroupImage,
                            initials = editGroupTitle.take(1).ifBlank { "#" },
                            colour = MaterialTheme.colorScheme.surfaceVariant,
                            size = 56
                        )
                        Spacer(Modifier.size(12.dp))
                        if (!editing.system) Column {
                            TextButton(onClick = {
                                editGroupImageLauncher.launch("image/*")
                            }) {
                                Text(
                                    if (editGroupImage == null) {
                                        stringResource(R.string.pick_image)
                                    } else {
                                        stringResource(R.string.change_photo)
                                    }
                                )
                            }
                            if (editGroupImage != null) {
                                TextButton(onClick = { editGroupImage = null }) {
                                    Text(stringResource(R.string.remove_photo))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = editGroupTitle,
                        onValueChange = { editGroupTitle = it },
                        label = { Text(stringResource(R.string.group_name)) },
                        singleLine = true,
                        enabled = !editing.system,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.size(6.dp))
                    GroupSourceBadge(editing)
                    Text(
                        groupSavedWhere(editing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(8.dp))
                    // Show/hide this group, inside its own settings.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.l19_show_group),
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                stringResource(
                                    if (editGroupHidden) {
                                        R.string.b3_group_hidden
                                    } else {
                                        R.string.b3_group_shown
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = !editGroupHidden,
                            onCheckedChange = { show ->
                                editGroupHidden = !show
                                GroupPrefs.setHidden(context, editing, !show)
                                if (!show && openGroup?.hideKey == editing.hideKey) {
                                    openGroup = null
                                }
                            }
                        )
                    }
                    Spacer(Modifier.size(8.dp))
                    // Members: add/remove here, in group settings.
                    val (settingsMembers, settingsNumbers) = groupMembers(editing)
                    Text(
                        stringResource(R.string.members) + " (" +
                            localizeDigits(
                                (settingsMembers.size + settingsNumbers.size)
                                    .toString(), arabicDigits
                            ) + ")",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (settingsMembers.isEmpty() && settingsNumbers.isEmpty()) {
                        Text(
                            stringResource(R.string.no_members),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                    settingsMembers.forEach { member ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    member.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                member.primary?.let { primary ->
                                    Row(
                                        verticalAlignment =
                                            Alignment.CenterVertically
                                    ) {
                                        Text(
                                            localizeDigits(
                                                Phones.format(primary.number),
                                                arabicDigits
                                            ),
                                            style = MaterialTheme.typography
                                                .bodySmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant
                                        )
                                        if (isBlockedNumber(primary.number)) {
                                            Spacer(Modifier.size(8.dp))
                                            BlockedLabel()
                                        }
                                    }
                                }
                            }
                            if (!editing.system) {
                                IconButton(onClick = {
                                    model.setMember(
                                        editing.id, member.lookupKey, false
                                    )
                                }) {
                                    Icon(
                                        lephonoActionIcon("close"),
                                        contentDescription = stringResource(
                                            R.string.remove_from_group
                                        )
                                    )
                                }
                            }
                        }
                    }
                    settingsNumbers.forEach { number ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    localizeDigits(
                                        Phones.format(number), arabicDigits
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (isBlockedNumber(number)) {
                                    Spacer(Modifier.size(8.dp))
                                    BlockedLabel()
                                }
                            }
                            if (!editing.system) {
                                IconButton(onClick = {
                                    scope.launch(
                                        kotlinx.coroutines.Dispatchers.IO
                                    ) {
                                        var db: Db? = null
                                        try {
                                            db = Db(context.applicationContext)
                                            GroupsRepo(db).setMemberNumber(
                                                editing.id, number, false
                                            )
                                        } catch (t: Throwable) {
                                        } finally {
                                            try { db?.close() } catch (t: Throwable) {}
                                        }
                                        model.refreshLocal()
                                    }
                                }) {
                                    Icon(
                                        lephonoActionIcon("close"),
                                        contentDescription = stringResource(
                                            R.string.remove_from_group
                                        )
                                    )
                                }
                            }
                        }
                    }
                    if (!editing.system) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            stringResource(R.string.add_members),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = memberNumberDraft,
                                onValueChange = { memberNumberDraft = it },
                                label = {
                                    Text(stringResource(R.string.add_by_number))
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = androidx.compose.ui.text
                                        .input.KeyboardType.Phone
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                enabled = Phones.digits(memberNumberDraft)
                                    .isNotEmpty(),
                                onClick = {
                                    val number = memberNumberDraft.trim()
                                    memberNumberDraft = ""
                                    scope.launch(
                                        kotlinx.coroutines.Dispatchers.IO
                                    ) {
                                        var db: Db? = null
                                        try {
                                            db = Db(context.applicationContext)
                                            GroupsRepo(db).setMemberNumber(
                                                editing.id, number, true
                                            )
                                        } catch (t: Throwable) {
                                        } finally {
                                            try { db?.close() } catch (t: Throwable) {}
                                        }
                                        model.refreshLocal()
                                    }
                                }
                            ) { Text(stringResource(R.string.add_members)) }
                        }
                        Spacer(Modifier.size(6.dp))
                        OutlinedTextField(
                            value = memberDraft,
                            onValueChange = { memberDraft = it },
                            placeholder = {
                                Text(stringResource(R.string.search_contacts))
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val currentKeys = myMembership[editing.id] ?: emptySet()
                        Search.contacts(visibleContacts, memberDraft)
                            .take(50).forEach { candidate ->
                                val isIn = currentKeys.contains(candidate.lookupKey)
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable {
                                            model.setMember(
                                                editing.id,
                                                candidate.lookupKey, !isIn
                                            )
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        candidate.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isIn) {
                                        Icon(
                                            lephonoActionIcon("check"),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                    }
                    Spacer(Modifier.size(8.dp))
                    if (confirmingDeleteGroup) {
                        Text(
                            stringResource(R.string.delete_group_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Row {
                            TextButton(onClick = {
                                val group = editing
                                editingGroup = null
                                if (openGroup?.id == group.id) openGroup = null
                                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    var db: Db? = null
                                    try {
                                        db = Db(context.applicationContext)
                                        GroupsRepo(db).delete(group.id)
                                    } catch (t: Throwable) {
                                    } finally {
                                        try { db?.close() } catch (t: Throwable) {}
                                    }
                                    GroupImages.delete(context, group.image)
                                    model.refreshLocal()
                                }
                            }) { Text(stringResource(R.string.delete)) }
                            TextButton(onClick = { confirmingDeleteGroup = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    } else if (!editing.system) {
                        TextButton(onClick = { confirmingDeleteGroup = true }) {
                            Text(
                                stringResource(R.string.delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = editing.system || editGroupTitle.isNotBlank(),
                    onClick = {
                        if (editing.system) {
                            editingGroup = null
                            return@TextButton
                        }
                        val group = editing
                        val title = editGroupTitle.trim()
                        val image = editGroupImage
                        editingGroup = null
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            var db: Db? = null
                            try {
                                db = Db(context.applicationContext)
                                val repo = GroupsRepo(db)
                                repo.rename(group.id, title)
                                repo.setImage(group.id, image)
                            } catch (t: Throwable) {
                            } finally {
                                try { db?.close() } catch (t: Throwable) {}
                            }
                            if (group.image != null && group.image != image) {
                                GroupImages.delete(context, group.image)
                            }
                            model.refreshLocal()
                        }
                    }
                ) {
                    Text(
                        stringResource(
                            if (editing.system) R.string.close else R.string.save
                        )
                    )
                }
            },
            dismissButton = {
                if (!editing.system) {
                    TextButton(onClick = { editingGroup = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }

    val callChoice = choosingCallFor
    if (callChoice != null) {
        val options = groupNumbers(callChoice)
        AlertDialog(
            onDismissRequest = { choosingCallFor = null },
            title = { Text(stringResource(R.string.call_from, callChoice.title)) },
            text = {
                Column {
                    options.forEach { (label, number) ->
                        TextButton(onClick = {
                            choosingCallFor = null
                            onCallNumber(number)
                        }) {
                            Text(
                                if (label == number) Phones.format(number)
                                else label + " · " + Phones.format(number)
                            )
                            if (isBlockedNumber(number)) {
                                Spacer(Modifier.size(8.dp))
                                BlockedLabel()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingCallFor = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    val messageChoice = choosingMessageFor
    if (messageChoice != null) {
        val options = groupNumbers(messageChoice)
        AlertDialog(
            onDismissRequest = { choosingMessageFor = null },
            title = { Text(stringResource(R.string.message_person, messageChoice.title)) },
            text = {
                Column {
                    TextButton(onClick = {
                        choosingMessageFor = null
                        sendGroupMessage(context, options.map { it.second })
                    }) { Text(stringResource(R.string.message_all, options.size)) }
                    options.forEach { (label, number) ->
                        TextButton(onClick = {
                            choosingMessageFor = null
                            SmsCompose.open(context, number)
                        }) {
                            Text(
                                if (label == number) Phones.format(number)
                                else label + " · " + Phones.format(number)
                            )
                            if (isBlockedNumber(number)) {
                                Spacer(Modifier.size(8.dp))
                                BlockedLabel()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosingMessageFor = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    val pending = pendingImport
    if (pending != null) {
        val duplicateCount = model.duplicateCount(pending)
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.c18_import_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.c18_import_body, pending.size, duplicateCount
                        )
                    )
                    Spacer(Modifier.size(8.dp))
                    pending.take(8).forEach { card ->
                        Text(
                            card.name + (card.numbers.firstOrNull()?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Column {
                    TextButton(onClick = {
                        pendingImport = null
                        doImport(pending, "merge")
                    }) { Text(stringResource(R.string.c18_merge_duplicates)) }
                    TextButton(onClick = {
                        pendingImport = null
                        doImport(pending, "skip")
                    }) { Text(stringResource(R.string.c18_skip_duplicates)) }
                    TextButton(onClick = {
                        pendingImport = null
                        doImport(pending, "new")
                    }) { Text(stringResource(R.string.c18_import_all_new)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) {
                    Text(stringResource(R.string.cancel))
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
                    if (visibleMyGroups.isEmpty()) {
                        Text(stringResource(R.string.no_groups_yet))
                    }
                    visibleMyGroups.forEach { g ->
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
                        PhotoAvatar(
                            photoUri = groupImage,
                            initials = groupTitle.take(1).ifBlank { "#" },
                            colour = MaterialTheme.colorScheme.surfaceVariant,
                            size = 44
                        )
                        Spacer(Modifier.size(8.dp))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderCard(
    title: String,
    count: Int,
    image: String?,
    mine: Boolean,
    group: Group? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    androidx.compose.material3.Card(
        modifier = Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        ),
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
                text = localizeDigits(count.toString(), com.lephono.bisto.ui.LocalDigits.current) +
                    " " + stringResource(R.string.members),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (group != null) {
                Spacer(Modifier.size(6.dp))
                GroupSourceBadge(group)
                Spacer(Modifier.size(4.dp))
                Text(
                    text = groupSavedWhere(group),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Group message: one compose screen addressed to every member number.
 * A single number goes through SmsCompose like everywhere else; several use a
 * smsto: URI with ';'-separated recipients, which the default messaging app
 * (Lephono or the system one) opens as a group conversation.
 */
fun sendGroupMessage(context: android.content.Context, numbers: List<String>) {
    val clean = numbers.map { number ->
        val digits = Phones.digits(number)
        if (number.trim().startsWith("+")) "+$digits" else digits
    }.filter { it.isNotEmpty() }.distinct()
    when {
        clean.isEmpty() -> Unit
        clean.size == 1 -> SmsCompose.open(context, clean.first())
        else -> {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_SENDTO,
                android.net.Uri.parse("smsto:" + clean.joinToString(";"))
            ).apply {
                putExtra("sms_body", "")
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (t: Throwable) {
                SmsCompose.open(context, clean.first())
            }
        }
    }
}

/** 1.8 contact sorting. Recent/frequency use the call log, falling back to
 * the provider LAST_TIME_CONTACTED / TIMES_CONTACTED counters. */
fun sortContacts(
    list: List<Contact>,
    mode: String,
    calls: List<com.lephono.bisto.core.CallRow>
): List<Contact> {
    val byName = compareBy<Contact> { it.name.lowercase() }
    if (mode == ContactMeta.SORT_NAME_ASC) return list.sortedWith(byName)
    if (mode == ContactMeta.SORT_NAME_DESC) return list.sortedWith(byName.reversed())
    if (mode == ContactMeta.SORT_FAVOURITES) {
        return list.sortedWith(compareByDescending<Contact> { it.starred }.then(byName))
    }
    val lastCall = HashMap<String, Long>()
    val callCount = HashMap<String, Int>()
    for (call in calls) {
        if (call.normalized.isEmpty()) continue
        val tail = Phones.tail(call.normalized)
        if (call.date > (lastCall[tail] ?: 0L)) lastCall[tail] = call.date
        callCount[tail] = (callCount[tail] ?: 0) + 1
    }
    fun recentOf(c: Contact): Long = maxOf(
        c.lastContacted,
        c.numbers.maxOfOrNull { lastCall[Phones.tail(it.normalized)] ?: 0L } ?: 0L
    )
    fun frequencyOf(c: Contact): Int = maxOf(
        c.timesContacted,
        c.numbers.sumOf { callCount[Phones.tail(it.normalized)] ?: 0 }
    )
    return when (mode) {
        ContactMeta.SORT_RECENT ->
            list.sortedWith(compareByDescending<Contact> { recentOf(it) }.then(byName))
        ContactMeta.SORT_FREQUENCY ->
            list.sortedWith(compareByDescending<Contact> { frequencyOf(it) }.then(byName))
        else -> list.sortedWith(byName)
    }
}

/** Open the mail app addressed to [address] (mailto:, no permission needed). */
fun sendEmail(context: android.content.Context, address: String) {
    val intent = android.content.Intent(
        android.content.Intent.ACTION_SENDTO,
        android.net.Uri.fromParts("mailto", address, null)
    ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
    try {
        context.startActivity(intent)
    } catch (t: Throwable) {
    }
}
