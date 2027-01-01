package com.lephono.bisto.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import android.content.Intent
import android.net.Uri
import android.telephony.SmsMessage as AndroidSmsMessage
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.ripple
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.MessageKeys
import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartSpan
import com.lephono.bisto.core.SmartTextRecognizer
import com.lephono.bisto.core.Links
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
import com.lephono.bisto.data.MessageMetaStore
import com.lephono.bisto.data.SmsEvents
import com.lephono.bisto.data.SmsRepo
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.platform.Ussd
import com.lephono.bisto.platform.Share
import com.lephono.bisto.platform.SmsBubbles
import com.lephono.bisto.platform.SmsSender
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.ConversationExportDialog
import com.lephono.bisto.ui.ScheduleSmsDialog
import com.lephono.bisto.ui.ScheduledSmsListDialog
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.EmptyState
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.openLink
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
    // threadId, title, address, highlightMessageId (-1 = none; set when a
    // search hit is tapped so the thread jumps to that message).
    onOpenThread: (Long, String, String, Long) -> Unit
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    // Smart-search filters: scope 0=all 1=content 2=number 3=OTP 4=links
    // 5=starred;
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
    // 1.9.20: multi-select conversations, new-message compose, bulk delete.
    var selectedThreads by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showCompose by remember { mutableStateOf(false) }
    var confirmBulkDelete by remember { mutableStateOf(false) }
    var listStatus by remember { mutableStateOf<String?>(null) }
    val listScope = rememberCoroutineScope()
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
    val mutedIds = remember(metaTick, threads) {
        MessageMetaStore.mutedThreadIds(context)
    }
    fun metaOf(t: SmsThread): ConversationMeta.Meta {
        val base = meta[t.threadId] ?: ConversationMeta.Meta()
        return if (base.muted == (t.threadId in mutedIds)) base
        else base.copy(muted = t.threadId in mutedIds)
    }

    // Live list refresh: Lephono's own writes emit on SmsEvents; the
    // provider observer catches writes by other apps. Debounced by the
    // refresh itself being a single re-query in AppModel.
    LaunchedEffect(Unit) {
        SmsEvents.changes.collect { model.refreshSms() }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val repo = SmsRepo(context)
        val observer = repo.observeProvider { model.refreshSms() }
        onDispose { repo.stopObservingProvider(observer) }
    }
    val archivedCount = threads.count { metaOf(it).archived }

    val sinceMillis = remember(dateRange) { startOfRange(dateRange) }

    // Full-store search (body/number/date) behind the thread list; the list
    // itself only holds the newest snippet per thread.
    LaunchedEffect(query, scope, dateRange) {
        // OTP/Links/Starred list matching messages even with no query text.
        if (query.isBlank() && scope < 3) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        val repoScope = when (scope) {
            1 -> SmsRepo.SearchScope.CONTENT
            2 -> SmsRepo.SearchScope.NUMBER
            3 -> SmsRepo.SearchScope.OTP
            4 -> SmsRepo.SearchScope.LINK
            5 -> SmsRepo.SearchScope.STARRED
            else -> SmsRepo.SearchScope.ALL
        }
        hits = withContext(Dispatchers.IO) {
            SmsRepo(context).search(query, repoScope, sinceMillis)
        }
    }

    val visibleThreads = remember(threads, meta, showArchived, query, scope, sinceMillis) {
        val base = threads.filter { metaOf(it).archived == showArchived }
        val matched = when {
            scope >= 3 && query.isBlank() -> emptyList()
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

    fun open(t: SmsThread, highlightId: Long = -1L) {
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
            t.address,
            highlightId
        )
    }

    // ---- 1.9.20 multi-select conversations --------------------------------
    fun toggleThreadSelected(t: SmsThread) {
        selectedThreads = if (t.threadId in selectedThreads) {
            selectedThreads - t.threadId
        } else {
            selectedThreads + t.threadId
        }
    }

    fun bulkApply(action: (SmsThread) -> Unit) {
        val targets = threads.filter { it.threadId in selectedThreads }
        targets.forEach(action)
        listStatus = context.getString(R.string.mm_bulk_done, targets.size)
        selectedThreads = emptySet()
        metaTick++
        model.refreshSms()
    }

    fun bulkDelete() {
        val targets = threads.filter { it.threadId in selectedThreads }
        listScope.launch {
            var deleted = 0
            var refused = false
            withContext(Dispatchers.IO) {
                val repo = SmsRepo(context)
                for (t in targets) {
                    val rows = repo.deleteConversation(t.threadId)
                    if (rows > 0) deleted++ else if (rows < 0) refused = true
                }
            }
            listStatus = when {
                refused && deleted == 0 ->
                    context.getString(R.string.mm_delete_refused)
                else -> context.getString(
                    R.string.mm_deleted_conversations, deleted
                )
            }
            selectedThreads = emptySet()
            metaTick++
            model.refreshSms()
        }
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

        // Multi-select bar: visible in every tab once a long-press starts
        // a selection (bulk archive/pin/mute/delete, honest delete below).
        if (selectedThreads.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    stringResource(R.string.mm_selected_count, selectedThreads.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, softWrap = false
                )
                TextButton(onClick = {
                    bulkApply { t ->
                        ConversationMeta.setArchived(
                            context, t.threadId, !showArchived, t.address
                        )
                    }
                }) {
                    Text(
                        stringResource(
                            if (showArchived) R.string.m18_unarchive
                            else R.string.m18_archive
                        ), maxLines = 1, softWrap = false
                    )
                }
                TextButton(onClick = {
                    bulkApply { t ->
                        ConversationMeta.setPinned(
                            context, t.threadId, true, t.address
                        )
                    }
                }) { Text(stringResource(R.string.m18_pin), maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    bulkApply { t ->
                        ConversationMeta.setMuted(
                            context, t.threadId, true, t.address
                        )
                    }
                }) { Text(stringResource(R.string.mm_mute), maxLines = 1, softWrap = false) }
                TextButton(onClick = {
                    bulkApply { t ->
                        ConversationMeta.setMuted(
                            context, t.threadId, false, t.address
                        )
                    }
                }) { Text(stringResource(R.string.mm_unmute), maxLines = 1, softWrap = false) }
                if (selectedThreads.size == 1) {
                    TextButton(onClick = {
                        grouping = threads.firstOrNull {
                            it.threadId in selectedThreads
                        }
                    }) {
                        Text(
                            stringResource(R.string.mm_more_actions),
                            maxLines = 1, softWrap = false
                        )
                    }
                }
                TextButton(onClick = { confirmBulkDelete = true }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1, softWrap = false
                    )
                }
                TextButton(onClick = { selectedThreads = emptySet() }) {
                    Text(stringResource(R.string.cancel), maxLines = 1, softWrap = false)
                }
            }
        }
        if (listStatus != null) {
            Text(
                listStatus ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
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
                        selected = t.threadId in selectedThreads,
                        onClick = {
                            if (selectedThreads.isNotEmpty()) {
                                toggleThreadSelected(t)
                            } else {
                                open(t)
                            }
                        },
                        onLongClick = { toggleThreadSelected(t) }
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
                FilterChip(scope == 3, { scope = 3 }, label = { Text(stringResource(R.string.mm_search_otp), maxLines = 1, softWrap = false) })
                FilterChip(scope == 4, { scope = 4 }, label = { Text(stringResource(R.string.mm_search_links), maxLines = 1, softWrap = false) })
                FilterChip(scope == 5, { scope = 5 }, label = { Text(stringResource(R.string.mm_search_starred), maxLines = 1, softWrap = false) })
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
                showArchived && query.isBlank() && scope < 3 && visibleThreads.isEmpty() -> EmptyState(
                    title = stringResource(R.string.m18_archived),
                    body = stringResource(R.string.m18_no_archived)
                )
                (query.isNotBlank() || scope >= 3) && visibleThreads.isEmpty() && visibleHits.isEmpty() ->
                    EmptyState(
                        title = stringResource(R.string.search_messages),
                        body = stringResource(R.string.m18_search_no_results)
                    )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if ((query.isNotBlank() || scope >= 3) && visibleThreads.isNotEmpty()) {
                        item { SectionLabel(stringResource(R.string.m18_search_conversations)) }
                    }
                    items(visibleThreads, key = { "t" + it.threadId }) { t ->
                        ThreadRow(
                            thread = t,
                            name = model.nameFor(t.address),
                            blocked = com.lephono.bisto.data.BlocklistRepo
                                .matches(t.address, blockedNow),
                            meta = metaOf(t),
                            selected = t.threadId in selectedThreads,
                            onClick = {
                                if (selectedThreads.isNotEmpty()) {
                                    toggleThreadSelected(t)
                                } else {
                                    open(t)
                                }
                            },
                            onLongClick = { toggleThreadSelected(t) }
                        )
                    }
                    if ((query.isNotBlank() || scope >= 3) && visibleHits.isNotEmpty()) {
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
                                        m.address,
                                        m.id
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    if (!groupsTab) {
        FloatingActionButton(
            onClick = { showCompose = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(
                lephonoActionIcon("edit"),
                contentDescription = stringResource(R.string.mm_new_message)
            )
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

    if (showCompose) {
        ComposeDialog(
            model = model,
            onDismiss = { showCompose = false },
            onSent = { status ->
                showCompose = false
                listStatus = status
                metaTick++
                model.refreshSms()
            },
            onOpenSingle = { address, name ->
                showCompose = false
                listScope.launch {
                    val threadId = withContext(Dispatchers.IO) {
                        SmsRepo(context).threadIdForAddress(address)
                    }
                    onOpenThread(threadId, name, address, -1L)
                }
            }
        )
    }

    if (confirmBulkDelete) {
        AlertDialog(
            onDismissRequest = { confirmBulkDelete = false },
            title = {
                Text(
                    stringResource(
                        R.string.mm_delete_conversations, selectedThreads.size
                    )
                )
            },
            text = { Text(stringResource(R.string.mm_delete_conversation_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBulkDelete = false
                    bulkDelete()
                }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmBulkDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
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
                    TextButton(onClick = {
                        ConversationMeta.setMuted(
                            context, target.threadId, !targetMeta.muted,
                            target.address
                        )
                        metaTick++; grouping = null
                        selectedThreads = emptySet()
                    }) {
                        Text(
                            stringResource(
                                if (targetMeta.muted) R.string.mm_unmute
                                else R.string.mm_mute
                            )
                        )
                    }
                    TextButton(onClick = {
                        grouping = null
                        selectedThreads = setOf(target.threadId)
                        confirmBulkDelete = true
                    }) {
                        Text(
                            stringResource(R.string.mm_delete_conversation),
                            color = MaterialTheme.colorScheme.error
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
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val display = name ?: Phones.format(thread.address)
    val unread = thread.unreadCount > 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                when {
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    unread -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    else -> Color.Transparent
                }
            )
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
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        lephonoActionIcon("check"),
                        contentDescription = stringResource(R.string.selected),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    display,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal
                    ),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (blocked) {
                    Spacer(Modifier.size(8.dp))
                    BlockedLabel()
                }
                if (meta.muted) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.mm_muted),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false
                    )
                }
            }
            Text(
                thread.snippet,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (unread) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (meta.pinned || meta.archived || unread) {
                Text(
                    text = listOfNotNull(
                        if (unread) stringResource(
                            R.string.mm_unread_count, thread.unreadCount
                        ) else null,
                        if (meta.pinned) stringResource(R.string.m18_pinned) else null,
                        if (meta.archived) stringResource(R.string.m18_archived) else null
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                localizeDigits(Format.time(thread.date), com.lephono.bisto.ui.LocalDigits.current),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal
                ),
                color = if (unread) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (unread) {
                Spacer(Modifier.size(4.dp))
                Box(
                    Modifier
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                ) {
                    Text(
                        localizeDigits(
                            thread.unreadCount.toString(),
                            com.lephono.bisto.ui.LocalDigits.current
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1, softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
fun ThreadScreen(
    model: AppModel,
    threadId: Long,
    title: String,
    address: String,
    onBack: () -> Unit,
    highlightMessageId: Long = -1L,
    /**
     * True inside the expanded chat-bubble window (1.9.26 item 1.1):
     * opening marks read but must NOT cancel the notification, or
     * Android removes the bubble the owner is looking at. Dismissing
     * the bubble stays the owner's separate action.
     */
    inBubbleWindow: Boolean = false
) {
    val context = LocalContext.current
    // Draft is hoisted, keyed per conversation and persisted on every
    // keystroke (1.9.18), unless Settings > Messages > Draft behavior
    // turned automatic saving off (then it lives only in this state).
    val saveDrafts = remember { MessageMetaStore.saveDrafts(context) }
    var draft by rememberSaveable(threadId, address) {
        mutableStateOf(
            if (saveDrafts) MessageDrafts.get(context, threadId, address) else ""
        )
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
    // 1.9.20 thread state: selection, actions, search, highlight, SIM.
    var selectedKeys by remember(threadId, address) {
        mutableStateOf<Set<String>>(emptySet())
    }
    var actionBubble by remember { mutableStateOf<ThreadBubble?>(null) }
    var detailsBubble by remember { mutableStateOf<ThreadBubble?>(null) }
    var forwardBubble by remember { mutableStateOf<ThreadBubble?>(null) }
    var deleteTargets by remember { mutableStateOf<List<ThreadBubble>>(emptyList()) }
    var spanAction by remember { mutableStateOf<SmartSpan?>(null) }
    var textSelectionKey by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchIndex by remember { mutableStateOf(0) }
    var highlightKey by remember(threadId, address) {
        mutableStateOf<String?>(null)
    }
    // Highlight target already jumped to, so refresh polls do not
    // re-scroll, but a target arriving in a later load still jumps.
    var jumpedHighlight by remember(threadId, address) {
        mutableStateOf(-1L)
    }
    var chosenSim by rememberSaveable(threadId, address) {
        mutableStateOf<Int?>(null)
    }
    var confirmDeleteConversation by remember { mutableStateOf(false) }
    // #19 scheduled SMS + #21 conversation export.
    var showScheduleSms by remember { mutableStateOf(false) }
    var showScheduledList by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val loadGeneration = remember(threadId, address) { LoadGeneration() }
    val currentOptimistic by rememberUpdatedState(optimistic)
    val currentBubbles by rememberUpdatedState(bubbles)
    val meta = remember(metaTick, threadId) { ConversationMeta.get(context, threadId) }
    val shape = remember(metaTick) { ConversationMeta.bubbleShape(context) }
    val defaultColour = remember(metaTick) { ConversationMeta.defaultBubbleColor(context) }
    val incomingColour = remember(metaTick) {
        MessageMetaStore.incomingBubbleColor(context)
    }
    // Re-read message settings when returning to the thread (e.g. from
    // Settings): metaTick alone left stale kinds/colours in a thread
    // that stayed composed underneath.
    var resumeTick by remember { mutableStateOf(0) }
    androidx.compose.runtime.DisposableEffect(context) {
        val activity = context as? androidx.activity.ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    val smartKinds = remember(metaTick, resumeTick) {
        // Phone/USSD are always recognized in bubbles (dial targets,
        // like links); smart settings govern the other kinds.
        SmartTextRecognizer.bubbleKinds(
            MessageMetaStore.smartEnabledKinds(context)
        )
    }
    val textSizePercent = remember(metaTick) {
        MessageMetaStore.messageTextSizePercent(context)
    }
    val partialSelection = remember(metaTick) {
        MessageMetaStore.partialSelection(context)
    }
    val starredKeys = remember(metaTick, bubbles) {
        MessageMetaStore.starredKeys(context)
    }
    val pinnedKeys = remember(metaTick, bubbles) {
        MessageMetaStore.pinnedKeys(context)
    }
    val lines = remember(metaTick) {
        try {
            Lines.list(context)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    val blocked = com.lephono.bisto.data.BlocklistRepo.matches(
        address, model.blocked.collectAsState().value
    )
    val smsRoleHeld = model.smsRoleHeld.collectAsState().value

    fun keyOf(bubble: ThreadBubble): String? =
        MessageKeys.of(bubble.providerId, bubble.record?.clientId)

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
                    showState = record != null || m.delivered ||
                        m.type == MessageSend.TYPE_OUTBOX ||
                        m.type == MessageSend.TYPE_QUEUED ||
                        m.type == MessageSend.TYPE_FAILED,
                    type = m.type,
                    read = m.read,
                    subscriptionId = if (m.subscriptionId >= 0) {
                        m.subscriptionId
                    } else {
                        record?.subscriptionId ?: -1
                    },
                    delivered = m.delivered || record?.delivered == true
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
                    showState = true,
                    type = when (record.state) {
                        SendState.SENT -> MessageSend.TYPE_SENT
                        SendState.FAILED -> MessageSend.TYPE_FAILED
                        SendState.SENDING -> MessageSend.TYPE_OUTBOX
                    },
                    read = true,
                    subscriptionId = record.subscriptionId,
                    delivered = record.delivered
                )
            }
            (rows + local).sortedWith(
                compareBy<ThreadBubble> { it.date }.thenBy { it.key }
            )
        }
        if (loadGeneration.isCurrent(generation)) bubbles = loaded
    }

    fun markReadAndCancel() {
        model.markThreadRead(threadId)
        // Full-screen: navigation is handled, so the notification can
        // go now (it is not auto-cancel; see SmsBubbles). In the
        // bubble window cancelling would remove the bubble itself.
        if (!inBubbleWindow) {
            SmsBubbles.cancelForThread(context, threadId, address)
        }
    }

    LaunchedEffect(threadId, address) {
        markReadAndCancel()
        refresh()
    }
    // Live updates: Lephono's own writes emit on SmsEvents the moment they
    // happen; the provider observer catches other apps' writes. The slow
    // poll stays as a fallback for sent-result changes nothing emitted.
    LaunchedEffect(threadId, address) {
        SmsEvents.changes.collect { change ->
            val mine = change.threadId == threadId ||
                (change.address.isNotBlank() &&
                    Phones.tail(Phones.normalize(change.address)) ==
                    Phones.tail(Phones.normalize(address)))
            if (mine) {
                if (change.kind == SmsEvents.Kind.INCOMING) {
                    markReadAndCancel()
                }
                refresh()
                model.refreshSms()
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(threadId, address) {
        val repo = SmsRepo(context)
        val observer = repo.observeProvider { refreshTick++ }
        onDispose { repo.stopObservingProvider(observer) }
    }
    LaunchedEffect(threadId, address) {
        while (true) {
            delay(
                if (currentBubbles.any { it.state == SendState.SENDING }) 1500
                else 6000
            )
            refresh()
        }
    }
    LaunchedEffect(refreshTick) {
        if (refreshTick > 0) refresh()
    }

    // Chronological items with day separators, reversed for the
    // reverseLayout list (newest anchored at the bottom).
    val displayItems = remember(bubbles) {
        val chronological = ArrayList<ThreadListItem>()
        var lastDay = Long.MIN_VALUE
        for (bubble in bubbles) {
            val day = dayStart(bubble.date)
            if (day != lastDay) {
                chronological.add(
                    ThreadListItem(
                        key = "day$day",
                        bubble = null,
                        dayLabel = dayLabelText(context, bubble.date)
                    )
                )
                lastDay = day
            }
            chronological.add(
                ThreadListItem(key = bubble.key, bubble = bubble, dayLabel = null)
            )
        }
        chronological.asReversed()
    }

    fun jumpToKey(key: String) {
        highlightKey = key
        val index = displayItems.indexOfFirst { it.key == key }
        if (index >= 0) {
            scope.launch { listState.animateScrollToItem(index) }
        }
    }

    // Search-hit / pinned / notification jump target (1.9.26 item
    // 1.1): jump once, when that exact message is actually loaded.
    LaunchedEffect(highlightMessageId, bubbles) {
        if (highlightMessageId > 0 &&
            jumpedHighlight != highlightMessageId &&
            bubbles.any { it.providerId == highlightMessageId }
        ) {
            jumpedHighlight = highlightMessageId
            jumpToKey("p$highlightMessageId")
        }
    }

    val searchMatches = remember(bubbles, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else bubbles.filter { it.body.contains(q, ignoreCase = true) }
    }
    LaunchedEffect(searchQuery) {
        searchIndex = 0
        if (searchMatches.isNotEmpty()) {
            jumpToKey(searchMatches.first().key)
        }
    }

    val pinnedBubbles = remember(bubbles, pinnedKeys) {
        bubbles.filter { bubble ->
            keyOf(bubble)?.let { it in pinnedKeys } == true
        }
    }

    fun persistDraft(text: String) {
        if (saveDrafts) MessageDrafts.put(context, threadId, address, text)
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
            date = System.currentTimeMillis(),
            subscriptionId = SmsSender.resolveSubscriptionId(context, chosenSim)
        )
        refreshTick++
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                SmsSender.sendTracked(
                    context, threadId, address, text, clientId,
                    subscriptionId = chosenSim
                )
            }
            optimistic = optimistic.filter { it.clientId != clientId }
            when (result) {
                is SmsSender.Result.Accepted -> {
                    status = null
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
                    status = context.getString(failureTextRes(result.failure))
                }
            }
            sending = false
            refreshTick++
            model.refreshSms()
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
        draft = bubble.body
        persistDraft(bubble.body)
        status = null
        scope.launch {
            withContext(Dispatchers.IO) {
                bubble.record?.let { OutgoingMessages.remove(context, it.clientId) }
                SmsRepo(context).deleteMessage(bubble.providerId)
            }
            refreshTick++
        }
    }

    fun deleteBubbles(targets: List<ThreadBubble>) {
        scope.launch {
            var deleted = 0
            var refused = false
            withContext(Dispatchers.IO) {
                val repo = SmsRepo(context)
                for (bubble in targets) {
                    var ok = true
                    if (bubble.providerId > 0) {
                        ok = repo.deleteMessage(bubble.providerId)
                        if (!ok) refused = true
                    }
                    if (ok) {
                        bubble.record?.let {
                            OutgoingMessages.remove(context, it.clientId)
                        }
                        deleted++
                    }
                }
            }
            status = when {
                refused && deleted == 0 ->
                    context.getString(R.string.mm_delete_refused)
                deleted > 0 -> context.getString(
                    R.string.mm_message_deleted
                )
                else -> null
            }
            selectedKeys = emptySet()
            metaTick++
            refreshTick++
            model.refreshSms()
        }
    }

    fun combinedText(targets: List<ThreadBubble>): String {
        val includeSender = MessageMetaStore.copyIncludesSender(context)
        return targets.sortedBy { it.date }.joinToString("\n\n") { bubble ->
            if (includeSender) {
                val who = if (bubble.mine) {
                    context.getString(R.string.mm_detail_to) + " " + title
                } else {
                    title
                }
                who + " · " + Format.dayLabel(bubble.date) + " " +
                    Format.time(bubble.date) + "\n" + bubble.body
            } else {
                bubble.body
            }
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

    // ---- Dialogs -----------------------------------------------------------
    actionBubble?.let { bubble ->
        val key = keyOf(bubble)
        val starred = key != null && key in starredKeys
        val pinned = key != null && key in pinnedKeys
        AlertDialog(
            onDismissRequest = { actionBubble = null },
            title = { Text(stringResource(R.string.mm_more_actions)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ActionRow(R.string.mm_copy) {
                        Share.copy(context, bubble.body)
                        toast(context, R.string.mm_copied)
                        actionBubble = null
                    }
                    if (partialSelection) {
                        ActionRow(R.string.mm_select_text) {
                            textSelectionKey = bubble.key
                            actionBubble = null
                        }
                    }
                    ActionRow(R.string.mm_forward) {
                        forwardBubble = bubble
                        actionBubble = null
                    }
                    ActionRow(R.string.mm_share) {
                        shareText(context, bubble.body)
                        actionBubble = null
                    }
                    ActionRow(R.string.mm_reply) {
                        val quoted = bubble.body.lineSequence()
                            .joinToString("\n") { "> $it" }
                        draft = if (draft.isBlank()) quoted + "\n"
                        else quoted + "\n" + draft
                        persistDraft(draft)
                        actionBubble = null
                    }
                    if (key != null) {
                        ActionRow(
                            if (starred) R.string.mm_unstar else R.string.mm_star
                        ) {
                            MessageMetaStore.setStarred(context, key, !starred)
                            metaTick++
                            actionBubble = null
                        }
                        ActionRow(
                            if (pinned) R.string.mm_unpin_message
                            else R.string.mm_pin_message
                        ) {
                            MessageMetaStore.setPinnedMessage(
                                context, key, !pinned
                            )
                            metaTick++
                            actionBubble = null
                        }
                    }
                    ActionRow(R.string.mm_select) {
                        selectedKeys = selectedKeys + bubble.key
                        actionBubble = null
                    }
                    ActionRow(R.string.mm_details) {
                        detailsBubble = bubble
                        actionBubble = null
                    }
                    ActionRow(R.string.mm_delete_message, danger = true) {
                        deleteTargets = listOf(bubble)
                        actionBubble = null
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionBubble = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    detailsBubble?.let { bubble ->
        val simLabel = if (bubble.subscriptionId >= 0) {
            Lines.labelFor(context, bubble.subscriptionId)
                .ifBlank { stringResource(R.string.mm_sim_unavailable) }
        } else {
            stringResource(R.string.mm_sim_unavailable)
        }
        AlertDialog(
            onDismissRequest = { detailsBubble = null },
            title = { Text(stringResource(R.string.mm_message_details)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailRow(
                        R.string.mm_detail_date,
                        Format.dayLabel(bubble.date) + " " + Format.time(bubble.date)
                    )
                    DetailRow(
                        if (bubble.mine) R.string.mm_detail_to
                        else R.string.mm_detail_from,
                        title + " (" + Phones.format(address) + ")"
                    )
                    DetailRow(
                        R.string.mm_detail_status,
                        stringResource(
                            when {
                                bubble.delivered -> R.string.mm_delivered
                                bubble.state == SendState.SENDING ->
                                    R.string.msg_sending
                                bubble.state == SendState.FAILED ->
                                    R.string.msg_not_sent
                                bubble.mine -> R.string.msg_sent
                                bubble.read -> R.string.mm_status_received
                                else -> R.string.mm_status_unread
                            }
                        )
                    )
                    DetailRow(
                        R.string.mm_detail_type,
                        stringResource(
                            when (bubble.type) {
                                MessageSend.TYPE_INBOX -> R.string.mm_type_received
                                MessageSend.TYPE_SENT -> R.string.mm_type_sent
                                MessageSend.TYPE_OUTBOX, MessageSend.TYPE_QUEUED ->
                                    R.string.mm_type_sending
                                MessageSend.TYPE_FAILED -> R.string.mm_type_failed
                                MessageSend.TYPE_DRAFT -> R.string.mm_type_draft
                                else -> R.string.mm_type_other
                            }
                        )
                    )
                    DetailRow(R.string.mm_detail_sim, simLabel)
                    if (keyOf(bubble)?.let { it in starredKeys } == true) {
                        DetailRow(R.string.mm_starred, "★")
                    }
                    if (keyOf(bubble)?.let { it in pinnedKeys } == true) {
                        DetailRow(R.string.mm_pinned_label, "📌")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsBubble = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    forwardBubble?.let { bubble ->
        ForwardDialog(
            model = model,
            body = bubble.body,
            onDismiss = { forwardBubble = null },
            onDone = { label ->
                forwardBubble = null
                status = context.getString(R.string.mm_forwarded_draft, label)
            }
        )
    }

    if (deleteTargets.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleteTargets = emptyList() },
            title = {
                Text(
                    stringResource(
                        R.string.mm_delete_messages, deleteTargets.size
                    )
                )
            },
            text = { Text(stringResource(R.string.mm_delete_message_body)) },
            confirmButton = {
                TextButton(onClick = {
                    val targets = deleteTargets
                    deleteTargets = emptyList()
                    deleteBubbles(targets)
                }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargets = emptyList() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showScheduleSms) {
        // #19: compose-schedule from this conversation; the current
        // draft seeds the body and is consumed once scheduled.
        ScheduleSmsDialog(
            initialAddress = address,
            initialBody = draft,
            displayName = title,
            threadId = threadId,
            initialSubscriptionId = chosenSim
                ?: com.lephono.bisto.core.ScheduledSmsCore
                    .SIM_DEFAULT_SETTING,
            onDismiss = { showScheduleSms = false },
            onScheduled = {
                showScheduleSms = false
                if (draft.isNotBlank()) {
                    draft = ""
                    MessageDrafts.clear(context, threadId, address)
                }
                status = context.getString(R.string.i28e_sched_done)
            }
        )
    }
    if (showScheduledList) {
        ScheduledSmsListDialog(
            addressFilter = address,
            onDismiss = { showScheduledList = false }
        )
    }
    if (showExport) {
        ConversationExportDialog(
            threadId = threadId,
            title = title,
            address = address,
            onDismiss = { showExport = false },
            onResult = { ok ->
                status = context.getString(
                    if (ok) R.string.i28e_export_done
                    else R.string.i28e_export_failed_status
                )
            }
        )
    }

    if (confirmDeleteConversation) {
        AlertDialog(
            onDismissRequest = { confirmDeleteConversation = false },
            title = { Text(stringResource(R.string.mm_delete_conversation)) },
            text = { Text(stringResource(R.string.mm_delete_conversation_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteConversation = false
                    scope.launch {
                        val rows = withContext(Dispatchers.IO) {
                            SmsRepo(context).deleteConversation(threadId)
                        }
                        if (rows >= 0) {
                            model.refreshSms()
                            onBack()
                        } else {
                            status = context.getString(
                                R.string.mm_delete_refused
                            )
                        }
                    }
                }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteConversation = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    spanAction?.let { span ->
        SpanActionDialog(span = span, onDismiss = { spanAction = null })
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Header: avatar + name + address; actions in the overflow menu.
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
            Avatar(
                initials = title.take(2),
                colour = if (meta.colorArgb != 0) Color(meta.colorArgb)
                else ContactColours[
                    Math.floorMod(title.hashCode(), ContactColours.size)
                ],
                size = 40
            )
            Spacer(Modifier.size(10.dp))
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
                    if (meta.muted) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            stringResource(R.string.mm_muted),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, softWrap = false
                        )
                    }
                }
                Text(
                    text = Phones.format(address) + " · " + stringResource(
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
            IconButton(onClick = { searchOpen = !searchOpen }) {
                Icon(
                    lephonoActionIcon("search"),
                    contentDescription = stringResource(
                        R.string.mm_search_in_conversation
                    )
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
                        text = { Text(stringResource(R.string.mm_search_in_conversation)) },
                        onClick = { showOptions = false; searchOpen = true }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (meta.muted) R.string.mm_unmute
                                    else R.string.mm_mute
                                )
                            )
                        },
                        onClick = {
                            ConversationMeta.setMuted(
                                context, threadId, !meta.muted, address
                            )
                            metaTick++
                            showOptions = false
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (meta.colorArgb != 0) "✓ " else "") +
                                    stringResource(R.string.m18_conversation_colour)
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
                                )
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
                                )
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
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(R.string.i28e_sched_title))
                        },
                        onClick = {
                            showOptions = false
                            showScheduleSms = true
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.i28e_sched_list_title
                                )
                            )
                        },
                        onClick = {
                            showOptions = false
                            showScheduledList = true
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.i28e_export_dialog_title
                                )
                            )
                        },
                        onClick = {
                            showOptions = false
                            showExport = true
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.mm_delete_conversation)) },
                        onClick = {
                            showOptions = false
                            confirmDeleteConversation = true
                        }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.mm_mms_not_supported),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        onClick = {},
                        enabled = false
                    )
                }
            }
        }

        if (searchOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            stringResource(R.string.mm_search_in_conversation),
                            maxLines = 1, softWrap = false
                        )
                    },
                    singleLine = true
                )
                Text(
                    if (searchQuery.isBlank()) ""
                    else if (searchMatches.isEmpty()) {
                        stringResource(R.string.mm_no_search_results)
                    } else {
                        stringResource(
                            R.string.mm_search_results_count, searchMatches.size
                        ) + " (" + (searchIndex + 1) + "/" +
                            searchMatches.size + ")"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
                TextButton(
                    enabled = searchMatches.isNotEmpty(),
                    onClick = {
                        searchIndex = (searchIndex - 1 + searchMatches.size) %
                            searchMatches.size
                        jumpToKey(searchMatches[searchIndex].key)
                    }
                ) { Text(stringResource(R.string.mm_previous)) }
                TextButton(
                    enabled = searchMatches.isNotEmpty(),
                    onClick = {
                        searchIndex = (searchIndex + 1) % searchMatches.size
                        jumpToKey(searchMatches[searchIndex].key)
                    }
                ) { Text(stringResource(R.string.mm_next)) }
                IconButton(onClick = {
                    searchOpen = false
                    searchQuery = ""
                    highlightKey = null
                }) {
                    Icon(
                        lephonoActionIcon("close"),
                        contentDescription = stringResource(R.string.close)
                    )
                }
            }
        }

        if (pinnedBubbles.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    stringResource(R.string.mm_pinned_messages),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                pinnedBubbles.forEach { bubble ->
                    Text(
                        "📌 " + bubble.body.replace('\n', ' '),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { jumpToKey(bubble.key) }
                            .padding(vertical = 3.dp)
                    )
                }
            }
        }

        if (selectedKeys.isNotEmpty()) {
            val selectedBubbles = bubbles.filter { it.key in selectedKeys }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    stringResource(R.string.mm_selected_count, selectedKeys.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, softWrap = false
                )
                TextButton(onClick = {
                    Share.copy(context, combinedText(selectedBubbles))
                    toast(context, R.string.mm_copied)
                    selectedKeys = emptySet()
                }) { Text(stringResource(R.string.mm_copy)) }
                TextButton(onClick = {
                    shareText(context, combinedText(selectedBubbles))
                    selectedKeys = emptySet()
                }) { Text(stringResource(R.string.mm_share)) }
                TextButton(onClick = {
                    selectedBubbles.forEach { bubble ->
                        keyOf(bubble)?.let { key ->
                            MessageMetaStore.setStarred(context, key, true)
                        }
                    }
                    metaTick++
                    selectedKeys = emptySet()
                }) { Text(stringResource(R.string.mm_star)) }
                TextButton(onClick = { deleteTargets = selectedBubbles }) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                TextButton(onClick = { selectedKeys = emptySet() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        }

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
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                reverseLayout = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 14.dp, vertical = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(displayItems, key = { it.key }) { item ->
                    val bubble = item.bubble
                    if (bubble == null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                item.dayLabel ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    } else {
                        val key = keyOf(bubble)
                        MessageBubble(
                            bubble = bubble,
                            shape = shape,
                            conversationColour = meta.colorArgb,
                            defaultColour = defaultColour,
                            incomingColour = incomingColour,
                            smartKinds = smartKinds,
                            textSizePercent = textSizePercent,
                            starred = key != null && key in starredKeys,
                            pinned = key != null && key in pinnedKeys,
                            selected = bubble.key in selectedKeys,
                            highlighted = bubble.key == highlightKey,
                            textSelection = textSelectionKey == bubble.key,
                            actionsEnabled = !sending,
                            onRetry = { retryBubble(bubble) },
                            onEdit = { editBubble(bubble) },
                            onLongClick = {
                                if (selectedKeys.isNotEmpty()) {
                                    selectedKeys = if (bubble.key in selectedKeys) {
                                        selectedKeys - bubble.key
                                    } else {
                                        selectedKeys + bubble.key
                                    }
                                } else {
                                    actionBubble = bubble
                                }
                            },
                            onClick = {
                                if (selectedKeys.isNotEmpty()) {
                                    selectedKeys = if (bubble.key in selectedKeys) {
                                        selectedKeys - bubble.key
                                    } else {
                                        selectedKeys + bubble.key
                                    }
                                }
                            },
                            onSpan = { span -> spanAction = span },
                            onExitTextSelection = { textSelectionKey = null }
                        )
                    }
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

        // SIM selector + character/part count above the composer.
        if (lines.size > 1 || draft.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (lines.size > 1) {
                    Text(
                        stringResource(R.string.mm_send_via),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false
                    )
                    FilterChip(
                        selected = chosenSim == null,
                        onClick = { chosenSim = null },
                        label = {
                            Text(
                                stringResource(R.string.mm_sim_auto),
                                maxLines = 1, softWrap = false
                            )
                        }
                    )
                    lines.forEach { line ->
                        val badge = Lines.badgeFor(context, line)
                        FilterChip(
                            selected = chosenSim == line.subId,
                            onClick = { chosenSim = line.subId },
                            label = {
                                Text(
                                    badge.shortLabel +
                                        if (badge.label.isNotBlank() &&
                                            badge.label != badge.shortLabel
                                        ) {
                                            " · " + badge.label
                                        } else {
                                            ""
                                        },
                                    maxLines = 1, softWrap = false
                                )
                            }
                        )
                    }
                }
                if (draft.isNotEmpty()) {
                    val parts = smsParts(draft)
                    Text(
                        stringResource(
                            R.string.mm_chars_parts, draft.length, parts
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false
                    )
                }
            }
        }

        // Composer is always composed and pinned below the thread.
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
                    persistDraft(it)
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
    val showState: Boolean,
    val type: Int = 0,
    val read: Boolean = true,
    val subscriptionId: Int = -1,
    val delivered: Boolean = false
)

private data class ThreadListItem(
    val key: String,
    val bubble: ThreadBubble?,
    val dayLabel: String?
)

private fun failureTextRes(failure: SendFailure?): Int = when (failure) {
    SendFailure.NO_SERVICE -> R.string.msg_fail_no_service
    SendFailure.RADIO_OFF -> R.string.msg_fail_radio_off
    SendFailure.LIMIT_EXCEEDED -> R.string.msg_fail_limit
    SendFailure.INVALID_DESTINATION -> R.string.msg_fail_invalid
    SendFailure.PERMISSION -> R.string.msg_fail_permission
    SendFailure.GENERIC, null -> R.string.msg_fail_generic
}

private fun toast(context: android.content.Context, res: Int) {
    try {
        Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
    } catch (t: Throwable) {
    }
}

private fun shareText(context: android.content.Context, text: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(
            Intent.createChooser(intent, null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (t: Throwable) {
    }
}

private fun dayStart(ts: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = ts
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}

private fun dayLabelText(context: android.content.Context, ts: Long): String {
    val today = dayStart(System.currentTimeMillis())
    val day = dayStart(ts)
    return when (day) {
        today -> context.getString(R.string.mm_today)
        today - 24L * 60 * 60 * 1000 -> context.getString(R.string.mm_yesterday)
        else -> Format.dayLabel(ts)
    }
}

/** SMS part count via the platform, with a GSM/UCS-2 approximation fallback. */
private fun smsParts(text: String): Int {
    if (text.isEmpty()) return 0
    try {
        val result = AndroidSmsMessage.calculateLength(text, false)
        if (result != null && result.isNotEmpty() && result[0] > 0) {
            return result[0]
        }
    } catch (t: Throwable) {
    }
    val gsm = text.all { it.code < 128 }
    return if (gsm) {
        if (text.length <= 160) 1 else (text.length + 152) / 153
    } else {
        if (text.length <= 70) 1 else (text.length + 66) / 67
    }
}

@Composable
private fun ActionRow(
    labelRes: Int,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(labelRes),
            color = if (danger) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DetailRow(labelRes: Int, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 90.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun smartKindLabelRes(kind: SmartKind): Int = when (kind) {
    SmartKind.OTP -> R.string.mm_smart_otp
    SmartKind.PHONE -> R.string.mm_smart_phone
    SmartKind.URL -> R.string.mm_smart_url
    SmartKind.EMAIL -> R.string.mm_smart_email
    SmartKind.TRACKING -> R.string.mm_smart_tracking
    SmartKind.DATE_TIME -> R.string.mm_smart_datetime
    SmartKind.CURRENCY -> R.string.mm_smart_currency
    SmartKind.USSD -> R.string.mm_smart_ussd
    SmartKind.ADDRESS -> R.string.mm_smart_address
    SmartKind.TECH_CODE -> R.string.mm_smart_tech
}

/**
 * Tap actions for a recognized span. Nothing runs automatically: opening,
 * calling and emailing happen only from these explicit buttons. Batch D
 * item 12: a phone number asks first and offers the SIM to call with; a
 * USSD code runs only from its explicit Run button, on the picked SIM,
 * and only when it is a supported complete code (Phones.ussdCode, the
 * same validator the dialer uses).
 */
@Composable
private fun SpanActionDialog(span: SmartSpan, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val simBadges = remember(span) {
        if (span.kind == SmartKind.PHONE || span.kind == SmartKind.USSD) {
            try {
                Lines.badges(context)
            } catch (t: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }
    var ussdRunning by remember(span) { mutableStateOf(false) }
    var ussdOutcome by remember(span) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(smartKindLabelRes(span.kind))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(span.text, style = MaterialTheme.typography.bodyLarge)
                if (span.normalized != span.text) {
                    Text(
                        span.normalized,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(8.dp))
                ActionRow(
                    if (span.kind == SmartKind.PHONE) {
                        R.string.ft10_copy_number
                    } else {
                        R.string.mm_copy
                    }
                ) {
                    Share.copy(context, span.normalized)
                    toast(
                        context,
                        if (span.kind == SmartKind.OTP) R.string.mm_code_copied
                        else R.string.mm_copied
                    )
                    onDismiss()
                }
                when (span.kind) {
                    SmartKind.URL -> ActionRow(R.string.mm_open_link) {
                        openLink(context, span.normalized)
                        onDismiss()
                    }
                    SmartKind.PHONE -> {
                        // Confirm first, with the SIM choice explicit:
                        // one button per inserted SIM (badge included),
                        // plus system-choice when there is no SIM to pick.
                        Text(
                            stringResource(
                                R.string.mm_call_confirm, span.normalized
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            stringResource(R.string.ft10_phone_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (simBadges.isEmpty()) {
                            TextButton(
                                onClick = {
                                    Dialer.place(context, span.normalized)
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    stringResource(R.string.mm_call_auto_sim),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        simBadges.forEach { badge ->
                            TextButton(
                                onClick = {
                                    Dialer.place(
                                        context, span.normalized,
                                        subId = badge.subId
                                    )
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    com.lephono.bisto.ui.SimBadgePill(
                                        badge.shape,
                                        Color(badge.colourArgb),
                                        badge.badgeLabel
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        stringResource(
                                            R.string.mm_call_with_sim,
                                            badge.shortLabel + " · " + badge.label
                                        )
                                    )
                                }
                            }
                        }
                    }
                    SmartKind.EMAIL -> {
                        TextButton(
                            onClick = {
                                try {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_SENDTO,
                                            Uri.parse("mailto:" + span.normalized)
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (t: Throwable) {
                                }
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(
                                    R.string.mm_send_email, span.normalized
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    SmartKind.USSD -> {
                        Text(
                            stringResource(R.string.mm_ussd_confirm_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            stringResource(R.string.ft10_ussd_may_charge),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // Run only on this tap, only a supported complete
                        // code, on the SIM the owner picks.
                        val supported = Phones.ussdCode(span.normalized) != null
                        if (supported && !ussdRunning) {
                            if (simBadges.isEmpty()) {
                                TextButton(
                                    onClick = {
                                        ussdRunning = true
                                        ussdOutcome = null
                                        Ussd.send(
                                            context, span.normalized, null
                                        ) { result ->
                                            ussdRunning = false
                                            ussdOutcome = ussdOutcomeText(
                                                context, result
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        stringResource(
                                            R.string.mm_ussd_run, span.normalized
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            simBadges.forEach { badge ->
                                TextButton(
                                    onClick = {
                                        ussdRunning = true
                                        ussdOutcome = null
                                        Ussd.send(
                                            context, span.normalized,
                                            badge.subId
                                        ) { result ->
                                            ussdRunning = false
                                            ussdOutcome = ussdOutcomeText(
                                                context, result
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment =
                                            Alignment.CenterVertically
                                    ) {
                                        com.lephono.bisto.ui.SimBadgePill(
                                            badge.shape,
                                            Color(badge.colourArgb),
                                            badge.badgeLabel
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(
                                            stringResource(
                                                R.string.mm_ussd_run_with_sim,
                                                badge.shortLabel + " · " +
                                                    badge.label
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        if (ussdRunning) {
                            Text(
                                stringResource(R.string.mm_ussd_running),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        ussdOutcome?.let { outcome ->
                            Spacer(Modifier.size(6.dp))
                            Text(outcome, style = MaterialTheme.typography.bodyMedium)
                        }
                        ActionRow(R.string.mm_copy_ussd) {
                            Share.copy(context, span.normalized)
                            toast(context, R.string.mm_copied)
                            onDismiss()
                        }
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

/** Batch D item 12: carrier reply / honest failure for a tapped USSD code. */
private fun ussdOutcomeText(
    context: android.content.Context,
    result: Ussd.Result
): String = when (result) {
    is Ussd.Result.Response ->
        if (result.text.isBlank()) {
            context.getString(
                R.string.mm_ussd_failed,
                Ussd.diagnosisOf(result)?.let {
                    ussdProblemMessage(context, it)
                } ?: ""
            )
        } else {
            context.getString(R.string.mm_ussd_result) + "\n" + result.text
        }
    Ussd.Result.HandedOff -> context.getString(R.string.mm_ussd_handed_off)
    // Per-SIM Run buttons above are the picker; this only surfaces
    // when no line list was readable (item 1.5).
    Ussd.Result.NeedsSimChoice ->
        context.getString(R.string.ussd_choose_sim_body)
    else -> context.getString(
        R.string.mm_ussd_failed,
        Ussd.diagnosisOf(result)?.let { ussdProblemMessage(context, it) }
            ?: result.javaClass.simpleName
    )
}

/** Recipient candidates from existing threads + contacts, de-duplicated. */
private fun recipientCandidates(
    model: AppModel
): List<Pair<String, String>> {
    val seen = HashSet<String>()
    val out = ArrayList<Pair<String, String>>()
    fun offer(address: String, label: String) {
        val norm = Phones.normalize(address)
        if (norm.isEmpty()) return
        val tail = Phones.tail(norm)
        val key = if (tail.length >= 7) tail else norm
        if (seen.add(key)) out.add(address to label)
    }
    for (t in model.threads.value) {
        offer(t.address, model.nameFor(t.address) ?: Phones.format(t.address))
    }
    for (c in model.contacts.value) {
        c.primary?.let { offer(it.number, c.name) }
    }
    return out.sortedBy { it.second.lowercase() }
}

/**
 * Forward = place the text in the chosen conversation's draft. Nothing is
 * sent until the user opens that conversation and presses Send.
 */
@Composable
private fun ForwardDialog(
    model: AppModel,
    body: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val candidates = remember(model.threads.collectAsState().value) {
        recipientCandidates(model)
    }
    val visible = candidates.filter {
        query.isBlank() || it.second.contains(query, ignoreCase = true) ||
            it.first.contains(query)
    }.take(60)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mm_forward_to)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    stringResource(R.string.mm_forward_draft_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            stringResource(R.string.search_contacts),
                            maxLines = 1, softWrap = false
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                visible.forEach { (address, label) ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        val threadId = SmsRepo(context)
                                            .threadIdForAddress(address)
                                        val existing = MessageDrafts.get(
                                            context, threadId, address
                                        )
                                        MessageDrafts.put(
                                            context, threadId, address,
                                            if (existing.isBlank()) body
                                            else existing + "\n" + body
                                        )
                                    }
                                    onDone(label)
                                }
                            }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            Phones.format(address),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * New message: one or more recipients (contacts, existing threads, or a
 * typed number). Each recipient gets an individual SMS in their own
 * conversation via sendTracked — never a group MMS.
 */
@Composable
private fun ComposeDialog(
    model: AppModel,
    onDismiss: () -> Unit,
    onSent: (String) -> Unit,
    onOpenSingle: (String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var recipients by remember {
        mutableStateOf<List<Pair<String, String>>>(emptyList())
    }
    var chosenSim by remember { mutableStateOf<Int?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val lines = remember {
        try {
            Lines.list(context)
        } catch (t: Throwable) {
            emptyList()
        }
    }
    val candidates = remember(model.threads.collectAsState().value) {
        recipientCandidates(model)
    }
    val visible = candidates.filter { candidate ->
        recipients.none {
            Phones.tail(Phones.normalize(it.first)) ==
                Phones.tail(Phones.normalize(candidate.first))
        } && (query.isBlank() ||
            candidate.second.contains(query, ignoreCase = true) ||
            candidate.first.contains(query))
    }.take(40)

    fun addRecipient(address: String, label: String) {
        val norm = Phones.normalize(address)
        if (norm.isEmpty()) return
        if (recipients.any {
                Phones.tail(Phones.normalize(it.first)) == Phones.tail(norm)
            }
        ) {
            return
        }
        recipients = recipients + (address to label)
        query = ""
        error = null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mm_new_message)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.mm_recipients),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (recipients.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        recipients.forEach { (address, label) ->
                            FilterChip(
                                selected = true,
                                onClick = {
                                    recipients = recipients.filter {
                                        it.first != address
                                    }
                                },
                                label = {
                                    Text(
                                        label + " ✕",
                                        maxLines = 1, softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = {
                            Text(
                                stringResource(R.string.mm_add_recipient_hint),
                                maxLines = 1, softWrap = false
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = query.trim().length >= 3,
                        onClick = {
                            addRecipient(
                                query.trim(), Phones.format(query.trim())
                            )
                        }
                    ) { Text(stringResource(R.string.mm_add)) }
                }
                visible.forEach { (address, label) ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { addRecipient(address, label) }
                            .padding(vertical = 6.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            Phones.format(address),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.write_message),
                            maxLines = 1, softWrap = false
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 5
                )
                if (body.isNotEmpty()) {
                    Text(
                        stringResource(
                            R.string.mm_chars_parts, body.length, smsParts(body)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (lines.size > 1) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.mm_send_via),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = chosenSim == null,
                            onClick = { chosenSim = null },
                            label = {
                                Text(
                                    stringResource(R.string.mm_sim_auto),
                                    maxLines = 1, softWrap = false
                                )
                            }
                        )
                        lines.forEach { line ->
                            val badge = Lines.badgeFor(context, line)
                            FilterChip(
                                selected = chosenSim == line.subId,
                                onClick = { chosenSim = line.subId },
                                label = {
                                    Text(
                                        badge.shortLabel +
                                            if (badge.label.isNotBlank() &&
                                                badge.label != badge.shortLabel
                                            ) {
                                                " · " + badge.label
                                            } else {
                                                ""
                                            },
                                        maxLines = 1, softWrap = false
                                    )
                                }
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.mm_individual_sms_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (error != null) {
                    Text(
                        error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !sending,
                onClick = {
                    if (recipients.isEmpty()) {
                        error = context.getString(R.string.mm_no_recipients)
                        return@TextButton
                    }
                    if (body.isBlank()) {
                        // One recipient and no text: just open the thread.
                        if (recipients.size == 1) {
                            onOpenSingle(
                                recipients.first().first,
                                recipients.first().second
                            )
                        }
                        return@TextButton
                    }
                    sending = true
                    val text = body.trim()
                    val targets = recipients
                    scope.launch {
                        var sent = 0
                        val failed = ArrayList<String>()
                        withContext(Dispatchers.IO) {
                            val repo = SmsRepo(context)
                            for ((address, label) in targets) {
                                val threadId = repo.threadIdForAddress(address)
                                val result = SmsSender.sendTracked(
                                    context, threadId, address, text,
                                    subscriptionId = chosenSim
                                )
                                when (result) {
                                    is SmsSender.Result.Accepted -> sent++
                                    is SmsSender.Result.Rejected ->
                                        failed.add(label)
                                }
                            }
                        }
                        sending = false
                        onSent(
                            if (failed.isEmpty()) {
                                context.getString(
                                    R.string.mm_sent_to_all, sent
                                )
                            } else {
                                context.getString(
                                    R.string.mm_sent_to_some,
                                    sent, targets.size,
                                    failed.joinToString(", ")
                                )
                            }
                        )
                    }
                }
            ) {
                Text(
                    if (recipients.size > 1) {
                        stringResource(R.string.mm_send_to_count, recipients.size)
                    } else {
                        stringResource(R.string.send)
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    bubble: ThreadBubble,
    shape: ConversationMeta.BubbleShape,
    conversationColour: Int,
    defaultColour: Int,
    incomingColour: Int = 0,
    smartKinds: Set<SmartKind> = emptySet(),
    textSizePercent: Int = 100,
    starred: Boolean = false,
    pinned: Boolean = false,
    selected: Boolean = false,
    highlighted: Boolean = false,
    textSelection: Boolean = false,
    actionsEnabled: Boolean,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    onLongClick: () -> Unit = {},
    onClick: () -> Unit = {},
    onSpan: (SmartSpan) -> Unit = {},
    onExitTextSelection: () -> Unit = {}
) {
    val context = LocalContext.current
    val mine = bubble.mine
    val failed = mine && bubble.state == SendState.FAILED
    val bg = when {
        failed -> MaterialTheme.colorScheme.errorContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        mine && conversationColour != 0 -> Color(conversationColour)
        mine && defaultColour != 0 -> Color(defaultColour)
        mine -> MaterialTheme.colorScheme.primary
        conversationColour != 0 -> Color(conversationColour).copy(alpha = 0.18f)
        incomingColour != 0 -> Color(incomingColour)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        failed -> MaterialTheme.colorScheme.onErrorContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        mine -> readableOn(bg)
        incomingColour != 0 && conversationColour == 0 -> readableOn(bg)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val accent = if (mine || selected) fg else MaterialTheme.colorScheme.primary
    val spans = remember(bubble.body, smartKinds) {
        val smart = SmartTextRecognizer.recognize(
            bubble.body,
            SmartTextRecognizer.bubbleKinds(smartKinds)
        )
        // Links were always tappable (the old link-only fallback path);
        // fold them into the same span list so there is exactly one
        // rendering and tap path for every actionable span, incoming
        // and own bubbles alike. A link already covered by a smart
        // span (URL/e-mail) is not duplicated.
        val links = Links.find(bubble.body)
            .filter { link ->
                smart.none { link.start < it.end && it.start < link.end }
            }
            .map { link ->
                SmartSpan(
                    SmartKind.URL, link.start, link.end,
                    bubble.body.substring(link.start, link.end), link.url
                )
            }
        (smart + links).sortedBy { it.start }
    }
    val otpSpan = spans.firstOrNull { it.kind == SmartKind.OTP }
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = MaterialTheme.typography.bodyMedium.fontSize *
            (textSizePercent / 100f)
    )
    // Annotated form of the raw body: span text is appended verbatim,
    // so selection/copy always yields the original message text.
    val annotated = remember(bubble.body, spans, fg, accent) {
        if (spans.isEmpty()) {
            null
        } else {
            buildAnnotatedString {
                var cursor = 0
                spans.forEach { span ->
                    if (span.start > cursor) {
                        withStyle(SpanStyle(color = fg)) {
                            append(bubble.body.substring(cursor, span.start))
                        }
                    }
                    withStyle(
                        SpanStyle(
                            color = accent,
                            fontWeight = if (span.kind == SmartKind.OTP) {
                                FontWeight.Bold
                            } else {
                                FontWeight.SemiBold
                            },
                            textDecoration = when (span.kind) {
                                SmartKind.URL, SmartKind.EMAIL,
                                SmartKind.PHONE, SmartKind.USSD ->
                                    TextDecoration.Underline
                                else -> TextDecoration.None
                            },
                            // Phone/USSD get a tint as well as the
                            // underline: in an own (mine) bubble
                            // accent == fg, so colour alone made them
                            // look like plain text (item 10).
                            background = when (span.kind) {
                                SmartKind.OTP -> accent.copy(alpha = 0.18f)
                                SmartKind.PHONE, SmartKind.USSD ->
                                    accent.copy(alpha = 0.22f)
                                else -> Color.Transparent
                            }
                        )
                    ) {
                        append(span.text)
                    }
                    cursor = span.end
                }
                if (cursor < bubble.body.length) {
                    withStyle(SpanStyle(color = fg)) {
                        append(bubble.body.substring(cursor))
                    }
                }
            }
        }
    }
    // One gesture detector owns the whole bubble (tap + long-press).
    // The old shape nested ClickableText inside the bubble's
    // combinedClickable: two competing tap detectors, and span taps
    // could be swallowed by the bubble's own click/selection handling,
    // so a highlighted code did nothing on tap. Here the tap position
    // is resolved against the text layout and SmartTextRecognizer
    // .spanAt; a span tap opens its confirmation dialog, any other
    // tap is the bubble click, long-press is the bubble menu.
    var textLayout by remember(bubble.body, spans) {
        mutableStateOf<TextLayoutResult?>(null)
    }
    var bubbleWindowPos by remember { mutableStateOf(Offset.Zero) }
    var textWindowPos by remember { mutableStateOf(Offset.Zero) }
    val currentSpans by rememberUpdatedState(spans)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val currentOnSpan by rememberUpdatedState(onSpan)
    val interactionSource = remember { MutableInteractionSource() }
    val gestureScope = rememberCoroutineScope()
    val bubbleRipple = ripple()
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
                    .then(
                        if (highlighted) {
                            Modifier.border(
                                2.dp, MaterialTheme.colorScheme.primary,
                                bubbleShape(shape, mine)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .onGloballyPositioned {
                        bubbleWindowPos = it.positionInWindow()
                    }
                    .then(
                        if (textSelection) {
                            Modifier
                        } else {
                            Modifier
                                .indication(interactionSource, bubbleRipple)
                                .semantics {
                                    onClick {
                                        currentOnClick()
                                        true
                                    }
                                    onLongClick {
                                        currentOnLongClick()
                                        true
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = { pos ->
                                            val press =
                                                PressInteraction.Press(pos)
                                            gestureScope.launch {
                                                interactionSource.emit(press)
                                            }
                                            val released = tryAwaitRelease()
                                            gestureScope.launch {
                                                interactionSource.emit(
                                                    if (released) {
                                                        PressInteraction
                                                            .Release(press)
                                                    } else {
                                                        PressInteraction
                                                            .Cancel(press)
                                                    }
                                                )
                                            }
                                        },
                                        onTap = { pos ->
                                            val layout = textLayout
                                            val span = if (layout == null) {
                                                null
                                            } else {
                                                val textPos = pos +
                                                    bubbleWindowPos -
                                                    textWindowPos
                                                if (textPos.x < 0f ||
                                                    textPos.y < 0f ||
                                                    textPos.x >
                                                    layout.size.width ||
                                                    textPos.y >
                                                    layout.size.height
                                                ) {
                                                    null
                                                } else {
                                                    val offset = layout
                                                        .getOffsetForPosition(
                                                            textPos
                                                        )
                                                    SmartTextRecognizer
                                                        .spanAt(
                                                            currentSpans,
                                                            offset
                                                        ) ?: currentSpans
                                                        .firstOrNull { sp ->
                                                            offset == sp.end &&
                                                                layout
                                                                    .getBoundingBox(
                                                                        sp.end - 1
                                                                    )
                                                                    .contains(
                                                                        textPos
                                                                    )
                                                        }
                                                }
                                            }
                                            if (span != null) {
                                                currentOnSpan(span)
                                            } else {
                                                currentOnClick()
                                            }
                                        },
                                        onLongPress = {
                                            currentOnLongClick()
                                        }
                                    )
                                }
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                if (textSelection) {
                    // Partial selection: system handles + Copy. Long-press
                    // menu is reached again after Done.
                    SelectionContainer {
                        // Styled (phone/USSD still distinguished) but the
                        // text itself is the raw body, so partial
                        // selection and Copy are unchanged.
                        if (annotated != null) {
                            Text(annotated, style = textStyle, color = fg)
                        } else {
                            Text(bubble.body, style = textStyle, color = fg)
                        }
                    }
                    Text(
                        stringResource(R.string.mm_select_text_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = fg.copy(alpha = 0.75f)
                    )
                    TextButton(onClick = onExitTextSelection) {
                        Text(stringResource(R.string.mm_done), color = fg)
                    }
                } else {
                    // Plain and spanned bodies render through the same
                    // Text; the bubble detector above resolves span
                    // taps from this layout.
                    Text(
                        text = annotated ?: AnnotatedString(bubble.body),
                        style = textStyle.copy(color = fg),
                        onTextLayout = { textLayout = it },
                        modifier = Modifier.onGloballyPositioned {
                            textWindowPos = it.positionInWindow()
                        }
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = Format.time(bubble.date),
                        style = MaterialTheme.typography.labelSmall,
                        color = fg.copy(alpha = 0.75f),
                        maxLines = 1,
                        softWrap = false
                    )
                    if (starred) {
                        Text(
                            "★",
                            style = MaterialTheme.typography.labelSmall,
                            color = fg.copy(alpha = 0.9f)
                        )
                    }
                    if (pinned) {
                        Text(
                            "📌",
                            style = MaterialTheme.typography.labelSmall,
                            color = fg.copy(alpha = 0.9f)
                        )
                    }
                    if (selected) {
                        Icon(
                            lephonoActionIcon("check"),
                            contentDescription = stringResource(R.string.selected),
                            tint = fg,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            // Explicit Call/Run chips for phone/USSD spans: a visible,
            // unambiguous tap target that opens the same confirmation
            // dialog as tapping the highlighted code itself. Nothing
            // dials or runs from the chip directly.
            if (!textSelection) {
                spans.filter {
                    it.kind == SmartKind.PHONE || it.kind == SmartKind.USSD
                }.distinctBy { it.kind to it.normalized }
                    .take(3)
                    .forEach { span ->
                        TextButton(onClick = { onSpan(span) }) {
                            Text(
                                stringResource(
                                    if (span.kind == SmartKind.USSD) {
                                        R.string.mm_ussd_run
                                    } else {
                                        R.string.mm_call_number
                                    },
                                    span.normalized
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
            }
            if (otpSpan != null && !textSelection) {
                TextButton(
                    onClick = {
                        Share.copy(context, otpSpan.normalized)
                        toast(context, R.string.mm_code_copied)
                    }
                ) {
                    Text(
                        stringResource(
                            R.string.mm_copy_code, otpSpan.normalized
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            // SIM badge (only when Android recorded one) + send state.
            val simLabel = if (bubble.subscriptionId >= 0) {
                Lines.labelFor(context, bubble.subscriptionId)
            } else {
                ""
            }
            if (simLabel.isNotBlank() ||
                (mine && bubble.showState && bubble.state != null)
            ) {
                val stateText = when {
                    bubble.delivered -> stringResource(R.string.mm_delivered)
                    mine && bubble.showState && bubble.state != null ->
                        when (bubble.state) {
                            SendState.SENDING ->
                                stringResource(R.string.msg_sending)
                            SendState.SENT -> stringResource(R.string.msg_sent)
                            SendState.FAILED ->
                                stringResource(R.string.msg_not_sent) + " · " +
                                    stringResource(
                                        failureTextRes(bubble.failure)
                                    )
                        }
                    else -> ""
                }
                Text(
                    text = listOf(simLabel, stateText)
                        .filter { it.isNotBlank() }.joinToString(" · "),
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
