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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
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
import com.lephono.bisto.data.ContactUndo
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.Db
import com.lephono.bisto.data.GroupImages
import com.lephono.bisto.data.GroupPrefs
import com.lephono.bisto.data.GroupsRepo
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.DuplicateFinderDialog
import com.lephono.bisto.ui.QrScanImportDialog
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.GroupSourceBadge
import com.lephono.bisto.ui.groupSavedWhere
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.localizeDigits
import com.lephono.bisto.ui.relationKindLabel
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
    // Item 4: full snapshots (contact + pin/local meta), not name+number.
    var undo by remember {
        mutableStateOf<List<ContactUndo.Snapshot>>(emptyList())
    }
    var confirmingBlockSelected by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<Group?>(null) }
    var editGroupTitle by remember { mutableStateOf("") }
    var editGroupImage by remember { mutableStateOf<String?>(null) }
    var confirmingDeleteGroup by remember { mutableStateOf(false) }
    var choosingCallFor by remember { mutableStateOf<Group?>(null) }
    var choosingMessageFor by remember { mutableStateOf<Group?>(null) }
    var memberNumberDraft by remember { mutableStateOf("") }
    // 1.8: sort mode (persisted), hidden set. Import/export lives in
    // Settings only (Contacts settings > Import/Export, Backup Manager);
    // the Contacts tab itself offers no import/export/transfer entry.
    var sortMode by remember { mutableStateOf(ContactMeta.sortMode(context)) }
    // Batch 4: Open Graph tab (relationship graph) at the top of Contacts.
    var graphTab by rememberSaveable { mutableStateOf(false) }
    // 1.9.14: Blocked tab lives in Contacts (moved out of Recent).
    var blockedTab by rememberSaveable { mutableStateOf(false) }
    var editGroupHidden by remember { mutableStateOf(false) }
    var metaTick by remember { mutableStateOf(0) }
    // 1.9.28: duplicate finder + QR import entry points (overflow menu).
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDuplicates by remember { mutableStateOf(false) }
    var showQrImport by remember { mutableStateOf(false) }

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
    // 1.9.28 item 1: the Group messaging feature toggle gates messaging
    // a whole contact group at once. While off, "message all" disappears
    // (header + chooser) and sendGroupMessage refuses multi-recipient
    // sends; messaging one member at a time keeps working. Message
    // groups in the Messages tab are a separate concept, untouched.
    val groupMessagingOn = model.settings.collectAsState().value
        .featureEnabled(com.lephono.bisto.core.Settings.FEATURE_GROUP_MESSAGING)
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
    // Relationship-graph edges for the list rows: rows show the contact's
    // relationship label(s) instead of tag chips (tags still searchable).
    val relationEdges = remember(metaTick, contacts) {
        ContactMeta.relationEdges(context)
    }
    // Item 6: pinned contacts (Lephono-local, separate from the
    // provider favourite/star). Pins for contacts that no longer
    // exist are pruned so a deleted contact leaves no ghost pin.
    val pinnedKeys = remember(metaTick, contacts) {
        ContactMeta.pinnedKeys(context)
    }
    LaunchedEffect(contacts) {
        if (contacts.isNotEmpty() &&
            ContactMeta.prunePinned(
                context, contacts.map { it.lookupKey }.toSet()
            )
        ) {
            metaTick++
        }
    }

    val filtered = remember(
        query, visibleContacts, effectiveGroupFilter, sortMode, calls,
        tagAssignments, allTags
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
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(
                                lephonoActionIcon("more"),
                                contentDescription = stringResource(
                                    R.string.i28d_dup_title
                                )
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.i28d_dup_title)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showDuplicates = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.i28d_qr_scan)
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showQrImport = true
                                }
                            )
                        }
                    }
                }
            } else {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { selected = emptySet() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                lephonoActionIcon("close"),
                                contentDescription = stringResource(R.string.cancel)
                            )
                        }
                        Text(
                            text = localizeDigits(
                                selected.size.toString(), arabicDigits
                            ),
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
                        // 1.9.27: selection actions are icons, not long
                        // words (owner request); the label lives in the
                        // content description, dialogs keep their words.
                        val allPinned = selected.isNotEmpty() &&
                            selected.all { it in pinnedKeys }
                        IconButton(
                            onClick = {
                                // Any unpinned -> pin all selected;
                                // all pinned -> unpin all. Selection
                                // stays so the state flip is visible.
                                val pin = !allPinned
                                for (key in selected) {
                                    val name = contacts
                                        .firstOrNull { it.lookupKey == key }
                                        ?.name ?: ""
                                    ContactMeta.setPinned(
                                        context, key, pin, name
                                    )
                                }
                                metaTick++
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                lephonoActionIcon(
                                    if (allPinned) "pin_off" else "pin"
                                ),
                                contentDescription = stringResource(
                                    if (allPinned) R.string.unpin_contact
                                    else R.string.pin_contact
                                ),
                                tint = if (allPinned) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(
                            enabled = selectedNumbers.isNotEmpty(),
                            onClick = { confirmingBlockSelected = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                lephonoActionIcon("block"),
                                contentDescription = stringResource(
                                    if (allBlocked) R.string.unblock_number
                                    else R.string.block_number
                                ),
                                tint = if (allBlocked) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        val anyHidden = selected.any { hiddenKeys.contains(it) }
                        IconButton(
                            onClick = {
                            val hide = !anyHidden
                            for (key in selected) {
                                val name = contacts.firstOrNull { it.lookupKey == key }?.name ?: ""
                                ContactMeta.update(context, key) {
                                    it.copy(hidden = hide, contactName = name)
                                }
                            }
                            selected = emptySet()
                            metaTick++
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                lephonoActionIcon(
                                    if (anyHidden) "eye" else "eye_off"
                                ),
                                contentDescription = stringResource(
                                    if (anyHidden) R.string.c18_unhide_contact
                                    else R.string.c18_hide_contact
                                )
                            )
                        }
                        IconButton(
                            onClick = { pickingGroup = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(lephonoActionIcon("group"), contentDescription = stringResource(R.string.add_to_group))
                        }
                        IconButton(
                            onClick = { confirmingDelete = true },
                            modifier = Modifier.size(48.dp)
                        ) {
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
                            for (snapshot in undo) {
                                ContactUndo.restore(context, snapshot)
                            }
                            undo = emptyList()
                            metaTick++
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
                            // Message-all only while the toggle is on; a
                            // single reachable number is not a group send
                            // and stays available either way.
                            if (reachable.size <= 1 || groupMessagingOn) TextButton(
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

                // 1.8: sorting tools (import/export is Settings-only).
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


                // One contact row, shared by the pinned section, the
                // normal list and search results (items 4 + 6): the
                // relationship tag sits next to the name (secondary
                // style, ellipsized, absent when none; other tags stay
                // hidden in rows), a pinned contact carries a clear
                // "Pinned" indicator, and pin/unpin lives in the
                // selection bar (long-press to select, 1.9.27) — no
                // three-dot row menu.
                @Composable
                fun ContactRow(c: Contact) {
                    val isSelected = selected.contains(c.lookupKey)
                    val isPinned = c.lookupKey in pinnedKeys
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = c.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                val relationLabels =
                                    com.lephono.bisto.core.ContactListCore
                                        .selectRelationLabels(
                                            com.lephono.bisto.core.Relations
                                                .labelsForContact(
                                                    relationEdges, c.lookupKey
                                                )
                                                .map { (kind, label) ->
                                                    relationKindLabel(kind, label)
                                                }
                                        )
                                if (relationLabels.isNotEmpty()) {
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        text = relationLabels
                                            .joinToString(" \u00b7 "),
                                        style = MaterialTheme.typography
                                            .labelSmall,
                                        color = MaterialTheme.colorScheme
                                            .primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                    )
                                }
                            }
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
                        }
                        if (isPinned) {
                            Text(
                                text = stringResource(R.string.pinned_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 4.dp)
                            )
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
                                            .size(width = 74.dp, height = 96.dp)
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
                                        // Item 4: relationship tag with the
                                        // name in Favourites too (secondary
                                        // style, nothing when none).
                                        val favRelation =
                                            com.lephono.bisto.core
                                                .ContactListCore
                                                .selectRelationLabels(
                                                    com.lephono.bisto.core
                                                        .Relations
                                                        .labelsForContact(
                                                            relationEdges,
                                                            c.lookupKey
                                                        )
                                                        .map { (kind, label) ->
                                                            relationKindLabel(
                                                                kind, label
                                                            )
                                                        }
                                                )
                                        if (favRelation.isNotEmpty()) {
                                            Text(
                                                favRelation.joinToString(
                                                    " \u00b7 "
                                                ),
                                                style = MaterialTheme
                                                    .typography.labelSmall,
                                                color = MaterialTheme
                                                    .colorScheme.primary,
                                                maxLines = 1,
                                                overflow =
                                                    TextOverflow.Ellipsis
                                            )
                                        }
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

                    // Item 6: pinned section at the top of the main
                    // list, above the normal list and separate from
                    // Favourites; pinned contacts are not repeated
                    // below, and in search/filtered views every match
                    // shows once with no section. Sorting is preserved
                    // inside each part (partitionPinned).
                    val (pinnedSection, normalSection) =
                        com.lephono.bisto.core.ContactListCore
                            .partitionPinned(
                                filtered, pinnedKeys,
                                searching = query.isNotBlank() ||
                                    effectiveGroupFilter >= 0
                            )
                    if (pinnedSection.isNotEmpty()) {
                        item(key = "pinned-header") {
                            Text(
                                stringResource(R.string.pinned_contacts),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.padding(
                                    start = 20.dp, top = 10.dp, bottom = 4.dp
                                )
                            )
                        }
                        items(
                            pinnedSection,
                            key = { "pinned-" + it.id }
                        ) { c -> ContactRow(c) }
                    }
                    items(normalSection, key = { it.id }) { c ->
                        ContactRow(c)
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

    if (showDuplicates) {
        DuplicateFinderDialog(
            contacts = contacts,
            onMerged = {
                metaTick++
                model.refreshContacts()
            },
            onDismiss = { showDuplicates = false }
        )
    }
    if (showQrImport) {
        QrScanImportDialog(
            onImported = {
                metaTick++
                model.refreshContacts()
            },
            onDismiss = { showQrImport = false }
        )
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
                    if (groupMessagingOn) TextButton(onClick = {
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
                    // Item 4: snapshot contact + pin/local meta BEFORE
                    // deleting; undo restores all of it onto the new
                    // lookup key. The pin is not cleared here — the
                    // snapshot carries it, and prunePinned cleans the
                    // ghost pin if undo is never tapped.
                    val snapshots = doomed.map {
                        ContactUndo.capture(context, it)
                    }
                    val deleted = ArrayList<ContactUndo.Snapshot>()
                    for ((c, snapshot) in doomed.zip(snapshots)) {
                        if (ContactsWriter.delete(context, c.lookupKey)) {
                            deleted.add(snapshot)
                        }
                    }
                    val snapshot = deleted
                    metaTick++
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
    // 1.9.28 item 1 belt-and-braces: the UI hides message-all while the
    // Group messaging toggle is off; refuse here too so no other caller
    // can send to a whole group. Single-recipient sends always pass.
    val featureOn = try {
        com.lephono.bisto.data.Prefs(context).load()
            .featureEnabled(com.lephono.bisto.core.Settings.FEATURE_GROUP_MESSAGING)
    } catch (t: Throwable) {
        true
    }
    if (!com.lephono.bisto.core.FeatureTogglesAudit.groupMessageAllowed(
            featureOn, clean.size
        )
    ) {
        return
    }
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
