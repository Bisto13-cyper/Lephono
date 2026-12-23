package com.lephono.bisto.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.LoadGeneration
import com.lephono.bisto.core.MessageSend
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.ProviderMessage
import com.lephono.bisto.core.SendFailure
import com.lephono.bisto.core.SendState
import com.lephono.bisto.core.SmsThread
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.GroupImages
import com.lephono.bisto.data.MessageDrafts
import com.lephono.bisto.data.OutgoingMessages
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.MessageGroup
import com.lephono.bisto.data.MessageGroups
import com.lephono.bisto.data.SmsRepo
import com.lephono.bisto.platform.SmsSender
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.EmptyState
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.LinkifiedText
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import com.lephono.bisto.ui.lephonoActionIcon

@Composable
fun MessagesScreen(
    model: AppModel,
    groupsTab: Boolean,
    onGroupsTab: (Boolean) -> Unit,
    onOpenThread: (Long, String, String) -> Unit
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    // Smart-search filters: scope 0=all 1=content 2=number;
    // dateRange 0=any 1=today 2=this week 3=this month.
    var scope by rememberSaveable { mutableStateOf(0) }
    var dateRange by rememberSaveable { mutableStateOf(0) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showBubbleStyle by remember { mutableStateOf(false) }
    var openGroup by remember { mutableStateOf<MessageGroup?>(null) }
    // Message-group editor (create id=0 / edit) + delete confirmation.
    var editingGroup by remember { mutableStateOf<MessageGroup?>(null) }
    var deletingGroup by remember { mutableStateOf<MessageGroup?>(null) }
    var grouping by remember { mutableStateOf<SmsThread?>(null) }
    var metaTick by remember { mutableStateOf(0) }
    var hits by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    val blockedNow = model.blocked.collectAsState().value
    val threads = model.threads.collectAsState().value
    val contacts = model.contacts.collectAsState().value
    // Batch 3 (spec \u00a74.2): message groups are their own model/store,
    // separate from Contact Groups. Contact-group visibility, renaming or
    // deletion never affects them. One-time seed copies the old
    // contact-group view of Messages so nothing the user saw disappears.
    val contactsLoaded = model.contactsLoaded.collectAsState().value
    val localLoaded = model.localLoaded.collectAsState().value
    val legacyGroups = model.myGroups.collectAsState().value
    val legacyMembership = model.myMembership.collectAsState().value
    LaunchedEffect(contactsLoaded, localLoaded) {
        if (contactsLoaded && localLoaded && !MessageGroups.isSeeded(context)) {
            val byLookup = contacts.associateBy { it.lookupKey }
            val seed = legacyGroups.map { g ->
                val keys = legacyMembership[g.id] ?: emptySet()
                val addresses = HashSet<String>()
                for (key in keys) {
                    if (key.startsWith("number:")) {
                        addresses.add(key.removePrefix("number:"))
                    } else {
                        byLookup[key]?.numbers?.forEach { addresses.add(it.number) }
                    }
                }
                g.title to addresses
            }
            if (MessageGroups.seedIfNeeded(context, seed)) metaTick++
        }
    }
    val messageGroups = remember(metaTick) { MessageGroups.all(context) }
    val meta = remember(metaTick, threads) { ConversationMeta.all(context) }
    fun metaOf(t: SmsThread) = meta[t.threadId] ?: ConversationMeta.Meta()
    val archivedCount = threads.count { metaOf(it).archived }

    val sinceMillis = remember(dateRange) { startOfRange(dateRange) }

    // Full-store search (body/number/date) behind the thread list; the list
    // itself only holds the newest snippet per thread.
    LaunchedEffect(query, scope, dateRange) {
        if (query.isBlank()) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        val repoScope = when (scope) {
            1 -> SmsRepo.SearchScope.CONTENT
            2 -> SmsRepo.SearchScope.NUMBER
            else -> SmsRepo.SearchScope.ALL
        }
        hits = withContext(Dispatchers.IO) {
            SmsRepo(context).search(query, repoScope, sinceMillis)
        }
    }

    val visibleThreads = remember(threads, meta, showArchived, query, scope, sinceMillis) {
        val base = threads.filter { metaOf(it).archived == showArchived }
        val matched = when {
            query.isBlank() -> base
            scope == 2 -> base.filter {
                Phones.digits(it.address).contains(Phones.digits(query)) ||
                    it.address.contains(query.trim())
            }
            scope == 1 -> base.filter {
                it.snippet.contains(query.trim(), ignoreCase = true)
            }
            else -> Search.threads(base, query)
        }
        matched
            .filter { sinceMillis <= 0L || it.date >= sinceMillis }
            .sortedWith(
                compareByDescending<SmsThread> { metaOf(it).pinned }
                    .thenByDescending { it.date }
            )
    }
    val visibleHits = remember(hits, meta, showArchived) {
        hits.filter { (meta[it.threadId]?.archived ?: false) == showArchived }
    }

    val byNumber = remember(contacts) {
        val map = HashMap<String, Contact>()
        for (c in contacts) for (n in c.numbers) map[n.normalized] = c
        map
    }
    fun contactFor(address: String): Contact? {
        val norm = Phones.normalize(address)
        byNumber[norm]?.let { return it }
        val tail = Phones.tail(norm)
        if (tail.length < 7) return null
        return contacts.firstOrNull { c -> c.numbers.any { it.normalized.endsWith(tail) } }
    }

    fun open(t: SmsThread) {
        ActivityLogStore.record(
            context, ActivityLog.MESSAGE,
            model.nameFor(t.address) ?: Phones.format(t.address),
            subtitle = t.snippet.take(80),
            route = ActivityLog.ROUTE_THREAD,
            arg = t.threadId.toString(), number = t.address,
            threadId = t.threadId
        )
        onOpenThread(
            t.threadId,
            model.nameFor(t.address) ?: Phones.format(t.address),
            t.address
        )
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !groupsTab && !showArchived,
                onClick = { onGroupsTab(false); showArchived = false; openGroup = null },
                label = { Text(stringResource(R.string.all_threads), maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = groupsTab,
                onClick = { onGroupsTab(true) },
                label = { Text(stringResource(R.string.groups), maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = !groupsTab && showArchived,
                onClick = { onGroupsTab(false); showArchived = true; openGroup = null },
                label = {
                    Text(
                        stringResource(R.string.m18_archived) +
                            if (archivedCount > 0) " ($archivedCount)" else ""
                    )
                }
            )
            FilterChip(
                selected = false,
                onClick = { showBubbleStyle = true },
                label = { Text(stringResource(R.string.m18_bubble_style), maxLines = 1, softWrap = false) }
            )
        }

        if (groupsTab && openGroup == null) {
            // Message groups only (own store); create lives here in Messages.
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.b3_message_groups_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (messageGroups.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.b3_no_message_groups),
                        body = stringResource(R.string.messages_groups_body)
                    )
                } else {
                    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                        columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 14.dp, end = 14.dp, top = 14.dp, bottom = 96.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(messageGroups.size) { index ->
                            val g = messageGroups[index]
                            val count = threads.count { t -> g.contains(t.address) }
                            MsgFolderCard(
                                title = g.title,
                                count = count,
                                image = g.backgroundImage.ifBlank { null },
                                backgroundColorArgb = g.backgroundColorArgb,
                                onClick = { openGroup = g },
                                onLongClick = { editingGroup = g }
                            )
                        }
                    }
                }
            }
        } else if (groupsTab && openGroup != null) {
            // Re-read so rename/membership changes show at once.
            val g = messageGroups.firstOrNull { it.id == openGroup!!.id } ?: openGroup!!
            val groupThreads = threads.filter { t -> g.contains(t.address) }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    bottom = 96.dp
                )
            ) {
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
                        Column(Modifier.weight(1f)) {
                            Text(g.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                localizeDigits(groupThreads.size.toString(), com.lephono.bisto.ui.LocalDigits.current) +
                                    " " + stringResource(R.string.conversations),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { editingGroup = g }) {
                            Text(stringResource(R.string.edit_group))
                        }
                        TextButton(onClick = { deletingGroup = g }) {
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
                if (groupThreads.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.group_no_threads),
                            modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(groupThreads, key = { it.threadId }) { t ->
                    ThreadRow(
                        thread = t,
                        name = model.nameFor(t.address),
                        blocked = com.lephono.bisto.data.BlocklistRepo
                            .matches(t.address, blockedNow),
                        meta = metaOf(t),
                        onClick = { open(t) },
                        onLongClick = { grouping = t }
                    )
                }
            }
        } else {
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.search_messages)) },
                singleLine = true
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(scope == 0, { scope = 0 }, label = { Text(stringResource(R.string.m18_search_all), maxLines = 1, softWrap = false) })
                FilterChip(scope == 1, { scope = 1 }, label = { Text(stringResource(R.string.m18_search_content), maxLines = 1, softWrap = false) })
                FilterChip(scope == 2, { scope = 2 }, label = { Text(stringResource(R.string.m18_search_number), maxLines = 1, softWrap = false) })
                FilterChip(dateRange == 0, { dateRange = 0 }, label = { Text(stringResource(R.string.m18_date_any), maxLines = 1, softWrap = false) })
                FilterChip(dateRange == 1, { dateRange = 1 }, label = { Text(stringResource(R.string.m18_date_today), maxLines = 1, softWrap = false) })
                FilterChip(dateRange == 2, { dateRange = 2 }, label = { Text(stringResource(R.string.m18_date_week), maxLines = 1, softWrap = false) })
                FilterChip(dateRange == 3, { dateRange = 3 }, label = { Text(stringResource(R.string.m18_date_month), maxLines = 1, softWrap = false) })
            }

            when {
                threads.isEmpty() -> EmptyState(
                    title = stringResource(R.string.no_threads),
                    body = stringResource(R.string.no_threads_body)
                )
                showArchived && query.isBlank() && visibleThreads.isEmpty() -> EmptyState(
                    title = stringResource(R.string.m18_archived),
                    body = stringResource(R.string.m18_no_archived)
                )
                query.isNotBlank() && visibleThreads.isEmpty() && visibleHits.isEmpty() ->
                    EmptyState(
                        title = stringResource(R.string.search_messages),
                        body = stringResource(R.string.m18_search_no_results)
                    )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (query.isNotBlank() && visibleThreads.isNotEmpty()) {
                        item { SectionLabel(stringResource(R.string.m18_search_conversations)) }
                    }
                    items(visibleThreads, key = { "t" + it.threadId }) { t ->
                        ThreadRow(
                            thread = t,
                            name = model.nameFor(t.address),
                            blocked = com.lephono.bisto.data.BlocklistRepo
                                .matches(t.address, blockedNow),
                            meta = metaOf(t),
                            onClick = { open(t) },
                            onLongClick = { grouping = t }
                        )
                    }
                    if (query.isNotBlank() && visibleHits.isNotEmpty()) {
                        item { SectionLabel(stringResource(R.string.m18_search_messages_section)) }
                        items(visibleHits, key = { "m" + it.id }) { m ->
                            SearchHitRow(
                                message = m,
                                name = model.nameFor(m.address),
                                blocked = com.lephono.bisto.data.BlocklistRepo
                                    .matches(m.address, blockedNow),
                                onClick = {
                                    onOpenThread(
                                        m.threadId,
                                        model.nameFor(m.address) ?: Phones.format(m.address),
                                        m.address
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    if (groupsTab) {
        // Bottom-right FAB: create a group from the list, edit the open
        // group from inside it. Long-pressing a card also edits.
        FloatingActionButton(
            onClick = {
                editingGroup = openGroup?.let { current ->
                    messageGroups.firstOrNull { it.id == current.id } ?: current
                } ?: MessageGroup(id = 0, title = "")
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(
                lephonoActionIcon(if (openGroup == null) "add" else "edit"),
                contentDescription = stringResource(
                    if (openGroup == null) R.string.b3_new_message_group
                    else R.string.edit_group
                )
            )
        }
    }
    }

    if (showBubbleStyle) {
        BubbleStyleDialog(onDismiss = { showBubbleStyle = false; metaTick++ })
    }

    val target = grouping
    if (target != null) {
        val targetMeta = metaOf(target)
        AlertDialog(
            onDismissRequest = { grouping = null },
            title = {
                Text(model.nameFor(target.address) ?: Phones.format(target.address))
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState())
                ) {
                    TextButton(onClick = {
                        ConversationMeta.setPinned(
                            context, target.threadId, !targetMeta.pinned, target.address
                        )
                        metaTick++; grouping = null
                    }) {
                        Text(
                            stringResource(
                                if (targetMeta.pinned) R.string.m18_unpin else R.string.m18_pin
                            )
                        )
                    }
                    TextButton(onClick = {
                        ConversationMeta.setArchived(
                            context, target.threadId, !targetMeta.archived, target.address
                        )
                        metaTick++; grouping = null
                    }) {
                        Text(
                            stringResource(
                                if (targetMeta.archived) R.string.m18_unarchive
                                else R.string.m18_archive
                            )
                        )
                    }
                    Spacer(Modifier.size(6.dp))
                    Text(
                        stringResource(R.string.m18_conversation_colour),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(6.dp))
                    ColourSwatches(selected = targetMeta.colorArgb) { colour ->
                        ConversationMeta.setColor(
                            context, target.threadId, colour, target.address
                        )
                        metaTick++
                    }
                    Spacer(Modifier.size(10.dp))
                    Text(
                        stringResource(R.string.b3_add_to_message_group),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(R.string.b3_message_groups_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Membership is by conversation address: no saved
                    // contact needed, and Contact Groups are untouched.
                    if (messageGroups.isEmpty()) {
                        Text(
                            stringResource(R.string.b3_no_message_groups),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        messageGroups.forEach { g ->
                            val inside = g.contains(target.address)
                            TextButton(onClick = {
                                MessageGroups.setMember(
                                    context, g.id, target.address, !inside
                                )
                                ActivityLogStore.record(
                                    context, ActivityLog.MESSAGE_GROUP, g.title,
                                    route = ActivityLog.ROUTE_MESSAGES_GROUPS,
                                    arg = g.id.toString(), number = target.address
                                )
                                metaTick++
                                grouping = null
                            }) {
                                Text((if (inside) "\u2713 " else "") + g.title)
                            }
                        }
                    }
                    TextButton(onClick = {
                        editingGroup = MessageGroup(
                            id = 0, title = "",
                            addresses = setOf(Phones.normalize(target.address))
                        )
                        grouping = null
                    }) { Text(stringResource(R.string.b3_new_message_group)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { grouping = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    editingGroup?.let { initial ->
        val candidates = remember(threads, contacts) {
            val seen = HashSet<String>()
            val out = ArrayList<Pair<String, String>>()
            fun offer(address: String, label: String) {
                val norm = Phones.normalize(address)
                if (norm.isEmpty()) return
                val tail = Phones.tail(norm)
                val key = if (tail.length >= 7) tail else norm
                if (seen.add(key)) out.add(norm to label)
            }
            for (t in threads) {
                offer(t.address, model.nameFor(t.address) ?: Phones.format(t.address))
            }
            for (c in contacts) {
                c.primary?.let { offer(it.number, c.name) }
            }
            out.sortedBy { it.second.lowercase() }
        }
        MessageGroupEditorDialog(
            initial = initial,
            candidates = candidates,
            onDismiss = { editingGroup = null },
            onSave = { saved ->
                val stored = MessageGroups.saveGroup(context, saved)
                if (stored != null) {
                    if (initial.backgroundImage.isNotBlank() &&
                        initial.backgroundImage != stored.backgroundImage
                    ) {
                        GroupImages.delete(context, initial.backgroundImage)
                    }
                    ActivityLogStore.record(
                        context, ActivityLog.MESSAGE_GROUP, stored.title,
                        subtitle = stored.addresses.size.toString() + " " +
                            context.getString(R.string.members),
                        route = ActivityLog.ROUTE_MESSAGES_GROUPS,
                        arg = stored.id.toString()
                    )
                    if (openGroup?.id == stored.id) openGroup = stored
                    metaTick++
                }
                editingGroup = null
            }
        )
    }

    val deleting = deletingGroup
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { deletingGroup = null },
            title = { Text(stringResource(R.string.delete)) },
            text = {
                Text(
                    stringResource(
                        R.string.b3_delete_message_group_body, deleting.title
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    MessageGroups.delete(context, deleting.id)
                    GroupImages.delete(context, deleting.backgroundImage)
                    ActivityLogStore.record(
                        context, ActivityLog.MESSAGE_GROUP, deleting.title,
                        subtitle = context.getString(R.string.delete),
                        route = ActivityLog.ROUTE_MESSAGES_GROUPS,
                        arg = deleting.id.toString()
                    )
                    deletingGroup = null
                    openGroup = null
                    metaTick++
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingGroup = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/**
 * Create/edit a message group in one place: name, background (colour
 * and/or image) and members. Independent of Contact Groups — saving here
 * only ever writes [MessageGroups]. Members are conversation addresses;
 * candidates come from existing threads and contacts, de-duplicated.
 */
@Composable
private fun MessageGroupEditorDialog(
    initial: MessageGroup,
    candidates: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSave: (MessageGroup) -> Unit
) {
    val context = LocalContext.current
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var colour by remember(initial.id) {
        mutableStateOf(initial.backgroundColorArgb)
    }
    var image by remember(initial.id) { mutableStateOf(initial.backgroundImage) }
    var members by remember(initial.id) {
        mutableStateOf(
            initial.addresses.map { Phones.normalize(it) }
                .filter { it.isNotEmpty() }.toSet()
        )
    }
    var memberQuery by remember { mutableStateOf("") }
    // Image picked during this edit; deleted again if the edit is cancelled
    // so cancelled picks never leave orphan files behind.
    var pickedImage by remember { mutableStateOf<String?>(null) }
    val imageLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val saved = GroupImages.save(context, uri)
            if (saved != null) {
                pickedImage?.let { GroupImages.delete(context, it) }
                pickedImage = saved
                image = saved
            }
        }
    }
    fun cancel() {
        pickedImage?.let { GroupImages.delete(context, it) }
        onDismiss()
    }
    val visibleCandidates = remember(candidates, memberQuery, members) {
        val q = memberQuery.trim()
        val selected = candidates.filter { (address, _) ->
            members.any { Phones.tail(it) == Phones.tail(address) }
        }
        val rest = candidates.filter { candidate ->
            candidate !in selected &&
                (q.isBlank() ||
                    candidate.second.contains(q, ignoreCase = true) ||
                    candidate.first.contains(q))
        }
        (selected + rest).take(80)
    }

    AlertDialog(
        onDismissRequest = { cancel() },
        title = {
            Text(
                stringResource(
                    if (initial.id == 0L) R.string.b3_new_message_group
                    else R.string.edit_group
                )
            )
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.b3_message_groups_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.b3_group_name), maxLines = 1, softWrap = false) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.message_group_background),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ColourSwatches(selected = colour) { colour = it }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (image.isNotBlank()) {
                        com.lephono.bisto.ui.PhotoAvatar(
                            photoUri = image,
                            initials = title.take(1).ifBlank { "?" },
                            colour = if (colour != 0) Color(colour)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            size = 44
                        )
                    }
                    TextButton(onClick = {
                        imageLauncher.launch(arrayOf("image/*"))
                    }) {
                        Text(
                            stringResource(
                                if (image.isBlank()) {
                                    R.string.message_group_background_image
                                } else {
                                    R.string.call_background_change
                                }
                            )
                        )
                    }
                    if (image.isNotBlank()) {
                        TextButton(onClick = {
                            pickedImage?.let {
                                GroupImages.delete(context, it)
                                pickedImage = null
                            }
                            image = ""
                        }) { Text(stringResource(R.string.message_group_background_none)) }
                    }
                }
                Text(
                    stringResource(R.string.members) + " (" + members.size + ")",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = memberQuery,
                    onValueChange = { memberQuery = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.search_contacts), maxLines = 1, softWrap = false) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (visibleCandidates.isEmpty()) {
                    Text(
                        stringResource(R.string.contact_picker_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                visibleCandidates.forEach { (address, label) ->
                    val inside = members.any {
                        Phones.tail(it) == Phones.tail(address)
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                members = if (inside) {
                                    members.filter {
                                        Phones.tail(it) != Phones.tail(address)
                                    }.toSet()
                                } else {
                                    members + address
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                Phones.format(address),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = inside,
                            onCheckedChange = { checked ->
                                members = if (checked) {
                                    members + address
                                } else {
                                    members.filter {
                                        Phones.tail(it) != Phones.tail(address)
                                    }.toSet()
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = {
                    onSave(
                        initial.copy(
                            title = title.trim(),
                            addresses = members,
                            backgroundColorArgb = colour,
                            backgroundImage = image
                        )
                    )
                }
            ) {
                Text(
                    stringResource(
                        if (initial.id == 0L) R.string.b3_create else R.string.save
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { cancel() }) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/** Start of today / this week (Monday) / this month, or 0 for "any time". */
private fun startOfRange(dateRange: Int): Long {
    if (dateRange == 0) return 0L
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    when (dateRange) {
        2 -> {
            // Walk back to Monday regardless of locale first-day settings.
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val back = (dow - Calendar.MONDAY + 7) % 7
            cal.add(Calendar.DAY_OF_YEAR, -back)
        }
        3 -> cal.set(Calendar.DAY_OF_MONTH, 1)
    }
    return cal.timeInMillis
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)
    )
}

@Composable
private fun ColourSwatches(selected: Int, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                .border(
                    width = if (selected == 0) 3.dp else 1.dp,
                    color = if (selected == 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .clickable { onPick(0) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                stringResource(R.string.m18_colour_default).take(1),
                style = MaterialTheme.typography.labelSmall
            )
        }
        for (colour in ConversationMeta.PALETTE) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(Color(colour), CircleShape)
                    .border(
                        width = if (selected == colour) 3.dp else 0.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                        shape = CircleShape
                    )
                    .clickable { onPick(colour) }
            )
        }
    }
}

/**
 * Global bubble style: in-app shape + own-bubble colour, and the opt-in for
 * Android Bubbles on incoming-SMS notifications (see SmsBubbles). Lives here
 * rather than Settings because it is a Messages concern.
 */
@Composable
private fun BubbleStyleDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var shape by remember { mutableStateOf(ConversationMeta.bubbleShape(context)) }
    var colour by remember { mutableStateOf(ConversationMeta.defaultBubbleColor(context)) }
    // Batch 6: this toggle is the BUBBLES notification mode; keep it in
    // step with Settings > Messages > Notifications (one stored choice).
    var bubbles by remember {
        mutableStateOf(Prefs(context).notificationMode() == NotificationMode.BUBBLES)
    }
    val shapes = listOf(
        ConversationMeta.BubbleShape.ROUNDED to R.string.m18_bubble_shape_rounded,
        ConversationMeta.BubbleShape.SQUARE to R.string.m18_bubble_shape_square,
        ConversationMeta.BubbleShape.PILL to R.string.m18_bubble_shape_pill,
        ConversationMeta.BubbleShape.TAIL to R.string.m18_bubble_shape_tail
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.m18_bubble_style)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((value, label) in shapes) {
                        FilterChip(
                            selected = shape == value,
                            onClick = {
                                shape = value
                                ConversationMeta.setBubbleShape(context, value)
                            },
                            label = { Text(stringResource(label)) }
                        )
                    }
                }
                // Live preview of the chosen shape/colour.
                Spacer(Modifier.size(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    val bg = if (colour != 0) Color(colour)
                    else MaterialTheme.colorScheme.primary
                    Box(
                        Modifier
                            .background(bg, bubbleShape(shape, mine = true))
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            stringResource(R.string.m18_new_message_from),
                            color = readableOn(bg),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Spacer(Modifier.size(14.dp))
                Text(
                    stringResource(R.string.m18_bubble_default_colour),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(6.dp))
                ColourSwatches(selected = colour) { picked ->
                    colour = picked
                    ConversationMeta.setDefaultBubbleColor(context, picked)
                }
                Spacer(Modifier.size(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.m18_android_bubbles),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            stringResource(R.string.m18_android_bubbles_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = bubbles,
                        onCheckedChange = {
                            bubbles = it
                            Prefs(context).setNotificationMode(
                                if (it) {
                                    NotificationMode.BUBBLES
                                } else {
                                    NotificationMode.STANDARD
                                }
                            )
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

private fun bubbleShape(
    shape: ConversationMeta.BubbleShape,
    mine: Boolean
): RoundedCornerShape = when (shape) {
    ConversationMeta.BubbleShape.ROUNDED -> RoundedCornerShape(16.dp)
    ConversationMeta.BubbleShape.SQUARE -> RoundedCornerShape(4.dp)
    ConversationMeta.BubbleShape.PILL -> RoundedCornerShape(24.dp)
    ConversationMeta.BubbleShape.TAIL -> if (mine) {
        RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
    } else {
        RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    }
}

/** Black or white, whichever reads on [bg] (relative luminance). */
private fun readableOn(bg: Color): Color {
    fun channel(c: Float): Float =
        if (c <= 0.03928f) c / 12.92f
        else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    val luminance = 0.2126f * channel(bg.red) +
        0.7152f * channel(bg.green) + 0.0722f * channel(bg.blue)
    return if (luminance > 0.45f) Color.Black else Color.White
}

@Composable
private fun SearchHitRow(
    message: SmsMessage, name: String?, blocked: Boolean = false,
    onClick: () -> Unit
) {
    val display = name ?: Phones.format(message.address)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                display,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (blocked) {
                Spacer(Modifier.size(8.dp))
                BlockedLabel()
            }
            Spacer(Modifier.weight(1f))
            Text(
                localizeDigits(
                    Format.dayLabel(message.date) + " " + Format.time(message.date),
                    com.lephono.bisto.ui.LocalDigits.current
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            message.body.replace('\n', ' '),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MsgFolderCard(
    title: String,
    count: Int,
    image: String?,
    backgroundColorArgb: Int = 0,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val background = if (backgroundColorArgb != 0) {
        Color(backgroundColorArgb)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    androidx.compose.material3.Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(18.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = background
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .size(76.dp)
                    .background(
                        MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (image != null) {
                    com.lephono.bisto.ui.PhotoAvatar(
                        photoUri = image,
                        initials = title.take(1),
                        colour = MaterialTheme.colorScheme.surfaceVariant,
                        size = 76
                    )
                } else {
                    Text(
                        title.take(2),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                localizeDigits(count.toString(), com.lephono.bisto.ui.LocalDigits.current) + " " +
                    stringResource(R.string.conversations),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(
    thread: SmsThread,
    name: String?,
    blocked: Boolean = false,
    meta: ConversationMeta.Meta = ConversationMeta.Meta(),
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val display = name ?: Phones.format(thread.address)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Avatar(
                initials = display.take(2),
                colour = if (meta.colorArgb != 0) Color(meta.colorArgb)
                else ContactColours[Math.floorMod(display.hashCode(), ContactColours.size)],
                size = 44
            )
            if (meta.pinned) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(12.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                )
            }
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    display, style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (blocked) {
                    Spacer(Modifier.size(8.dp))
                    BlockedLabel()
                }
            }
            Text(
                thread.snippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (meta.pinned || meta.archived) {
                Text(
                    text = listOfNotNull(
                        if (meta.pinned) stringResource(R.string.m18_pinned) else null,
                        if (meta.archived) stringResource(R.string.m18_archived) else null
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Text(
            localizeDigits(Format.time(thread.date), com.lephono.bisto.ui.LocalDigits.current),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ThreadScreen(
    model: AppModel,
    threadId: Long,
    title: String,
    address: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    // Draft is hoisted, keyed per conversation and persisted on every
    // keystroke (1.9.18). Before, it was a plain unkeyed remember inside
    // the non-empty-messages branch: the composer leaving composition
    // (empty<->non-empty flip on load/refresh, navigation, rotation)
    // disposed the state and the typed text vanished mid-typing.
    var draft by rememberSaveable(threadId, address) {
        mutableStateOf(MessageDrafts.get(context, threadId, address))
    }
    var bubbles by remember(threadId, address) {
        mutableStateOf<List<ThreadBubble>>(emptyList())
    }
    var optimistic by remember(threadId, address) {
        mutableStateOf<List<PendingMessage>>(emptyList())
    }
    var status by remember(threadId, address) { mutableStateOf<String?>(null) }
    var metaTick by remember { mutableStateOf(0) }
    var showColourPicker by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val loadGeneration = remember(threadId, address) { LoadGeneration() }
    // The polling effect below outlives recompositions; read the latest
    // optimistic/bubble state through these instead of a stale closure.
    val currentOptimistic by rememberUpdatedState(optimistic)
    val currentBubbles by rememberUpdatedState(bubbles)
    val meta = remember(metaTick, threadId) { ConversationMeta.get(context, threadId) }
    val shape = remember(metaTick) { ConversationMeta.bubbleShape(context) }
    val defaultColour = remember(metaTick) { ConversationMeta.defaultBubbleColor(context) }
    val blocked = com.lephono.bisto.data.BlocklistRepo.matches(
        address, model.blocked.collectAsState().value
    )
    val smsRoleHeld = model.smsRoleHeld.collectAsState().value

    // Merge provider rows with locally tracked outgoing records. The
    // generation guard means only the newest load may apply, so a slow
    // stale query can never overwrite a fresher thread and make a sent
    // bubble disappear.
    suspend fun refresh() {
        val generation = loadGeneration.next()
        val loaded = withContext(Dispatchers.IO) {
            val provider = model.messages(threadId)
            val outgoing = OutgoingMessages.forThread(context, threadId, address)
            val unmatched = MessageSend.unmatchedPending(
                provider.map { ProviderMessage(it.id, it.body, it.date, it.type) },
                outgoing + currentOptimistic
            )
            val byProviderId = outgoing
                .filter { it.providerId > 0 }
                .associateBy { it.providerId }
            val rows = provider.map { m ->
                val record = byProviderId[m.id]
                ThreadBubble(
                    key = "p" + m.id,
                    body = m.body,
                    date = m.date,
                    mine = MessageSend.isMineType(m.type),
                    state = record?.state
                        ?: MessageSend.stateForProviderType(m.type),
                    failure = record?.failure,
                    record = record,
                    providerId = m.id,
                    showState = record != null ||
                        m.type == MessageSend.TYPE_OUTBOX ||
                        m.type == MessageSend.TYPE_QUEUED ||
                        m.type == MessageSend.TYPE_FAILED
                )
            }
            val local = unmatched.map { record ->
                ThreadBubble(
                    key = "c" + record.clientId,
                    body = record.body,
                    date = record.date,
                    mine = true,
                    state = record.state,
                    failure = record.failure,
                    record = record,
                    providerId = record.providerId,
                    showState = true
                )
            }
            (rows + local).sortedWith(
                compareBy<ThreadBubble> { it.date }.thenBy { it.key }
            )
        }
        if (loadGeneration.isCurrent(generation)) bubbles = loaded
    }

    LaunchedEffect(threadId, address) {
        model.markThreadRead(threadId)
        // Poll while the thread is open: picks up sentIntent results and
        // incoming messages; faster while something is still sending.
        while (true) {
            refresh()
            delay(
                if (currentBubbles.any { it.state == SendState.SENDING }) 1500 else 4000
            )
        }
    }
    LaunchedEffect(refreshTick) {
        if (refreshTick > 0) refresh()
    }

    fun sendDraft() {
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        sending = true
        val clientId = SmsSender.newClientId()
        optimistic = optimistic + PendingMessage(
            clientId = clientId,
            threadId = threadId,
            address = address,
            body = text,
            date = System.currentTimeMillis()
        )
        refreshTick++
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                SmsSender.sendTracked(context, threadId, address, text, clientId)
            }
            optimistic = optimistic.filter { it.clientId != clientId }
            when (result) {
                is SmsSender.Result.Accepted -> {
                    status = null
                    // Clear only after the send was accepted, and only if
                    // the user has not typed something new meanwhile.
                    if (MessageSend.shouldClearDraft(true) &&
                        draft.trim() == text
                    ) {
                        draft = ""
                        MessageDrafts.clear(context, threadId, address)
                    }
                    ActivityLogStore.record(
                        context, ActivityLog.MESSAGE, title,
                        subtitle = text.take(80),
                        route = ActivityLog.ROUTE_THREAD,
                        arg = threadId.toString(), number = address,
                        threadId = threadId
                    )
                }
                is SmsSender.Result.Rejected -> {
                    // Draft stays exactly as typed; the failed bubble and
                    // this banner both say why.
                    status = context.getString(failureTextRes(result.failure))
                }
            }
            sending = false
            refreshTick++
        }
    }

    fun retryBubble(bubble: ThreadBubble) {
        if (sending) return
        val record = bubble.record ?: PendingMessage(
            clientId = "p" + bubble.providerId,
            threadId = threadId,
            address = address,
            body = bubble.body,
            date = bubble.date,
            state = SendState.FAILED,
            providerId = bubble.providerId
        )
        sending = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                SmsSender.retry(context, record)
            }
            status = when (result) {
                is SmsSender.Result.Accepted -> null
                is SmsSender.Result.Rejected ->
                    context.getString(failureTextRes(result.failure))
            }
            sending = false
            refreshTick++
        }
    }

    fun editBubble(bubble: ThreadBubble) {
        // Failed text goes back into the composer (and the persisted
        // draft); the failed bubble/record is removed so it cannot be
        // sent twice by accident.
        draft = bubble.body
        MessageDrafts.put(context, threadId, address, bubble.body)
        status = null
        scope.launch {
            withContext(Dispatchers.IO) {
                bubble.record?.let { OutgoingMessages.remove(context, it.clientId) }
                SmsRepo(context).deleteMessage(bubble.providerId)
            }
            refreshTick++
        }
    }

    if (showColourPicker) {
        AlertDialog(
            onDismissRequest = { showColourPicker = false },
            title = { Text(stringResource(R.string.m18_conversation_colour)) },
            text = {
                ColourSwatches(selected = meta.colorArgb) { colour ->
                    ConversationMeta.setColor(context, threadId, colour, address)
                    metaTick++
                }
            },
            confirmButton = {
                TextButton(onClick = { showColourPicker = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Header: back + name only. Colour/Pin/Archive live in the
        // overflow menu — as chips beside the title they were squeezed
        // until "Archive" wrapped letter by letter.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            if (meta.colorArgb != 0) {
                Box(
                    Modifier
                        .size(12.dp)
                        .background(Color(meta.colorArgb), CircleShape)
                )
                Spacer(Modifier.size(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (blocked) {
                        Spacer(Modifier.size(8.dp))
                        BlockedLabel()
                    }
                }
                Text(
                    text = stringResource(
                        if (smsRoleHeld) R.string.sms_role_held
                        else R.string.message_read_only
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { showOptions = true }) {
                    Icon(
                        lephonoActionIcon("more"),
                        contentDescription = stringResource(
                            R.string.msg_conversation_options
                        )
                    )
                }
                DropdownMenu(
                    expanded = showOptions,
                    onDismissRequest = { showOptions = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (meta.colorArgb != 0) "✓ " else "") +
                                    stringResource(R.string.m18_conversation_colour),
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        onClick = {
                            showOptions = false
                            showColourPicker = true
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (meta.pinned) R.string.m18_unpin
                                    else R.string.m18_pin
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        onClick = {
                            ConversationMeta.setPinned(
                                context, threadId, !meta.pinned, address
                            )
                            metaTick++
                            showOptions = false
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (meta.archived) R.string.m18_unarchive
                                    else R.string.m18_archive
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        onClick = {
                            ConversationMeta.setArchived(
                                context, threadId, !meta.archived, address
                            )
                            metaTick++
                            showOptions = false
                        }
                    )
                }
            }
        }

        // Thread fills the space between header and composer; reverse
        // layout anchors the newest message at the bottom instead of
        // leaving a huge empty area under a top-aligned list.
        if (bubbles.isEmpty()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    title = stringResource(R.string.no_messages),
                    body = stringResource(R.string.message_read_only)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                reverseLayout = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 14.dp, vertical = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(bubbles.asReversed(), key = { it.key }) { bubble ->
                    MessageBubble(
                        bubble = bubble,
                        shape = shape,
                        conversationColour = meta.colorArgb,
                        defaultColour = defaultColour,
                        actionsEnabled = !sending,
                        onRetry = { retryBubble(bubble) },
                        onEdit = { editBubble(bubble) }
                    )
                }
            }
        }

        if (status != null) {
            Text(
                text = status ?: "",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        // Composer is always composed and pinned below the thread (above
        // the keyboard via imePadding and above the nav bar via the
        // scaffold padding), including for an empty conversation.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = {
                    draft = it
                    MessageDrafts.put(context, threadId, address, it)
                },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        stringResource(R.string.write_message),
                        maxLines = 1,
                        softWrap = false
                    )
                },
                maxLines = 4
            )
            IconButton(
                onClick = { sendDraft() },
                enabled = draft.isNotBlank() && !sending
            ) {
                Icon(
                    lephonoActionIcon("send"),
                    contentDescription = stringResource(R.string.send)
                )
            }
        }
    }
}

/** One rendered bubble: a provider row and/or a tracked outgoing record. */
private data class ThreadBubble(
    val key: String,
    val body: String,
    val date: Long,
    val mine: Boolean,
    val state: SendState?,
    val failure: SendFailure?,
    val record: PendingMessage?,
    val providerId: Long,
    val showState: Boolean
)

private fun failureTextRes(failure: SendFailure?): Int = when (failure) {
    SendFailure.NO_SERVICE -> R.string.msg_fail_no_service
    SendFailure.RADIO_OFF -> R.string.msg_fail_radio_off
    SendFailure.LIMIT_EXCEEDED -> R.string.msg_fail_limit
    SendFailure.INVALID_DESTINATION -> R.string.msg_fail_invalid
    SendFailure.PERMISSION -> R.string.msg_fail_permission
    SendFailure.GENERIC, null -> R.string.msg_fail_generic
}

@Composable
private fun MessageBubble(
    bubble: ThreadBubble,
    shape: ConversationMeta.BubbleShape,
    conversationColour: Int,
    defaultColour: Int,
    actionsEnabled: Boolean,
    onRetry: () -> Unit,
    onEdit: () -> Unit
) {
    val mine = bubble.mine
    val failed = mine && bubble.state == SendState.FAILED
    val bg = when {
        failed -> MaterialTheme.colorScheme.errorContainer
        mine && conversationColour != 0 -> Color(conversationColour)
        mine && defaultColour != 0 -> Color(defaultColour)
        mine -> MaterialTheme.colorScheme.primary
        conversationColour != 0 -> Color(conversationColour).copy(alpha = 0.18f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        failed -> MaterialTheme.colorScheme.onErrorContainer
        mine -> readableOn(bg)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .background(bg, bubbleShape(shape, mine))
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                LinkifiedText(
                    text = bubble.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = fg,
                    linkColor = if (mine) fg else MaterialTheme.colorScheme.primary
                )
                Text(
                    text = Format.time(bubble.date),
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.75f),
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (mine && bubble.showState && bubble.state != null) {
                val stateText = when (bubble.state) {
                    SendState.SENDING -> stringResource(R.string.msg_sending)
                    SendState.SENT -> stringResource(R.string.msg_sent)
                    SendState.FAILED -> stringResource(R.string.msg_not_sent) +
                        " · " + stringResource(failureTextRes(bubble.failure))
                }
                Text(
                    text = stateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = 300.dp)
                        .padding(top = 2.dp, start = 4.dp, end = 4.dp)
                )
                if (failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onRetry, enabled = actionsEnabled) {
                            Text(
                                stringResource(R.string.msg_retry),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        TextButton(onClick = onEdit, enabled = actionsEnabled) {
                            Text(
                                stringResource(R.string.msg_edit_failed),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}
