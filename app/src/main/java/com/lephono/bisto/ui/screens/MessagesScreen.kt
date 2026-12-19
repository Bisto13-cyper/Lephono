package com.lephono.bisto.ui.screens

import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Group
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.SmsThread
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.EmptyState
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.localizeDigits

@Composable
fun MessagesScreen(
    model: AppModel,
    groupsTab: Boolean,
    onGroupsTab: (Boolean) -> Unit,
    onOpenThread: (Long, String, String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var openGroup by remember { mutableStateOf<Group?>(null) }
    var grouping by remember { mutableStateOf<SmsThread?>(null) }
    val threads = model.threads.collectAsState().value
    val contacts = model.contacts.collectAsState().value
    val myGroups = model.myGroups.collectAsState().value
    val membership = model.myMembership.collectAsState().value
    val shown = remember(threads, query) { Search.threads(threads, query) }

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

    fun open(t: SmsThread) = onOpenThread(
        t.threadId,
        model.nameFor(t.address) ?: Phones.format(t.address),
        t.address
    )

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.FilterChip(
                selected = !groupsTab,
                onClick = { onGroupsTab(false); openGroup = null },
                label = { Text(stringResource(R.string.all_threads)) }
            )
            androidx.compose.material3.FilterChip(
                selected = groupsTab,
                onClick = { onGroupsTab(true) },
                label = { Text(stringResource(R.string.groups)) }
            )
        }

        if (groupsTab && openGroup == null) {
            val gridGroups = myGroups
            if (gridGroups.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.no_groups_yet),
                    body = stringResource(R.string.messages_groups_body)
                )
            } else {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(gridGroups.size) { index ->
                        val g = gridGroups[index]
                        val keys = membership[g.id] ?: emptySet()
                        val count = threads.count { t ->
                            val c = contactFor(t.address)
                            c != null && keys.contains(c.lookupKey)
                        }
                        MsgFolderCard(
                            title = g.title,
                            count = count,
                            image = g.image,
                            onClick = { openGroup = g }
                        )
                    }
                }
            }
        } else if (groupsTab && openGroup != null) {
            val g = openGroup!!
            val keys = membership[g.id] ?: emptySet()
            val groupThreads = threads.filter { t ->
                val c = contactFor(t.address)
                c != null && keys.contains(c.lookupKey)
            }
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
                            Text(g.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                localizeDigits(groupThreads.size.toString(), com.lephono.bisto.ui.LocalDigits.current) +
                                    " " + stringResource(R.string.conversations),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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

            if (threads.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.no_threads),
                    body = stringResource(R.string.no_threads_body)
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.threadId }) { t ->
                        ThreadRow(
                            thread = t,
                            name = model.nameFor(t.address),
                            onClick = { open(t) },
                            onLongClick = { grouping = t }
                        )
                    }
                }
            }
        }
    }

    val target = grouping
    if (target != null) {
        val c = contactFor(target.address)
        AlertDialog(
            onDismissRequest = { grouping = null },
            title = { Text(stringResource(R.string.add_to_group)) },
            text = {
                Column {
                    Text(
                        model.nameFor(target.address) ?: Phones.format(target.address),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.size(6.dp))
                    if (c == null) {
                        Text(
                            stringResource(R.string.group_needs_contact),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (myGroups.isEmpty()) {
                        Text(
                            stringResource(R.string.no_groups_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        myGroups.forEach { g ->
                            val keys = membership[g.id] ?: emptySet()
                            val inside = keys.contains(c.lookupKey)
                            TextButton(onClick = {
                                model.setMember(g.id, c.lookupKey, !inside)
                                grouping = null
                            }) {
                                Text((if (inside) "\u2713 " else "") + g.title)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { grouping = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun MsgFolderCard(
    title: String,
    count: Int,
    image: String?,
    onClick: () -> Unit
) {
    androidx.compose.material3.Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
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
        Avatar(
            initials = display.take(2),
            colour = ContactColours[Math.floorMod(display.hashCode(), ContactColours.size)],
            size = 44
        )
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(display, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(
                thread.snippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    val context = androidx.compose.ui.platform.LocalContext.current
    var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(threadId) {
        messages = model.messages(threadId)
        model.markThreadRead(threadId)
    }

    Column(
        Modifier
            .fillMaxSize()
            .imePadding()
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
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    text = if (model.smsRoleHeld.collectAsState().value) {
                        stringResource(R.string.sms_role_held)
                    } else {
                        stringResource(R.string.message_read_only)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (messages.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.no_messages),
                body = stringResource(R.string.message_read_only)
            )
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (m in messages) {
                    val mine = m.type == 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 300.dp)
                                .background(
                                    if (mine) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(16.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = m.body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (mine) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = Format.time(m.date),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (mine) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.write_message)) },
                    maxLines = 4
                )
                IconButton(
                    onClick = {
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            val ok = com.lephono.bisto.platform.SmsSender.send(context, address, text)
                            status = if (ok) null else context.getString(R.string.send_failed)
                            if (ok) {
                                draft = ""
                                scope.launch { messages = model.messages(threadId) }
                            }
                        }
                    }
                ) {
                    Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.send))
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
        }
    }
}
