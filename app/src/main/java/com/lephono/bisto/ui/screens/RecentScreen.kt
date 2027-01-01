package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.imePadding

import android.provider.CallLog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CallSim
import com.lephono.bisto.core.CallSimResult
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.CallNotes
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.UssdHistoryStore
import com.lephono.bisto.data.CallReminders
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.data.SmsRepo
import com.lephono.bisto.data.VoicemailRepo
import com.lephono.bisto.platform.Share
import com.lephono.bisto.platform.SmsCompose
import com.lephono.bisto.ui.ActivityReportCard
import com.lephono.bisto.ui.Avatar
import com.lephono.bisto.ui.CallSimBadge
import com.lephono.bisto.ui.rememberCallSimCandidates
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.ReputationRowLabel
import com.lephono.bisto.ui.HistoryToggleHeader
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.Format
import com.lephono.bisto.ui.LinkifiedText
import com.lephono.bisto.ui.ReminderPickerDialog
import com.lephono.bisto.ui.RemindersListDialog
import com.lephono.bisto.ui.localizeDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import com.lephono.bisto.ui.lephonoActionIcon

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecentScreen(
    model: AppModel,
    onOpenCodes: () -> Unit,
    onCall: (String) -> Unit,
    // Kept for call-site compatibility; the Blocked tab now lives in
    // Contacts, so Recent no longer shows a blocked entry point.
    @Suppress("UNUSED_PARAMETER") onOpenBlocked: (() -> Unit)? = null,
    // Activity revisit routes (Recent > Activities): open the place the
    // activity belongs to, never repeat its consequence.
    onOpenContact: (Long) -> Unit = {},
    onOpenThread: (Long, String, String) -> Unit = { _, _, _ -> },
    onOpenNote: (String) -> Unit = {},
    onOpenMessagesGroups: () -> Unit = {},
    onOpenFamilyTree: () -> Unit = {},
    onOpenPhoneInput: (String) -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    var filter by rememberSaveable { mutableStateOf(0) }
    // Recent tabs: Calls (the phone call log only), Activities
    // (app-wide), Extras (voicemail, quick contacts, talk time, codes,
    // reminders) and Events (upcoming birthdays + reminders, 1.9.23).
    // Events is appended last so a saved tab index keeps its meaning.
    var recentTab by rememberSaveable { mutableStateOf(0) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var clearingHistory by remember { mutableStateOf(false) }
    val clearScope = rememberCoroutineScope()
    var callsHistoryExpanded by rememberSaveable { mutableStateOf(true) }
    var activitiesHistoryExpanded by rememberSaveable { mutableStateOf(true) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var message by remember { mutableStateOf<String?>(null) }
    var showActions by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var noteFor by remember { mutableStateOf<CallRow?>(null) }
    var remindFor by remember { mutableStateOf<CallRow?>(null) }
    var showReminders by remember { mutableStateOf(false) }
    var detailsFor by remember { mutableStateOf<CallRow?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    val context = LocalContext.current
    val calls = model.calls.collectAsState().value
    // SIMs a past call could have used (live + removed identities),
    // loaded once; each row resolves its own recorded SIM purely.
    val simCandidates = rememberCallSimCandidates()
    val blockedNow = model.blocked.collectAsState().value
    val settings = model.settings.collectAsState().value
    val arabic = settings.arabicDigits
    var notes by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var recentSms by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var reminderLog by remember {
        mutableStateOf<List<RecentActivityLog.ReminderEntry>>(emptyList())
    }
    var activityTick by remember { mutableStateOf(0) }
    var storedActivities by remember {
        mutableStateOf<List<ActivityLog.Entry>>(emptyList())
    }
    var ussdAttempts by remember {
        mutableStateOf<List<com.lephono.bisto.core.UssdHistoryEntry>>(emptyList())
    }
    var allNotes by remember { mutableStateOf<List<NotesStore.Note>>(emptyList()) }
    var activityDetail by remember { mutableStateOf<ActivityLog.Entry?>(null) }
    LaunchedEffect(activityTick, recentTab) {
        notes = withContext(Dispatchers.IO) { CallNotes.all(context) }
        recentSms = withContext(Dispatchers.IO) { SmsRepo(context).recentMessages(50) }
        reminderLog = withContext(Dispatchers.IO) { RecentActivityLog.reminders(context) }
        storedActivities = withContext(Dispatchers.IO) {
            ActivityLogStore.all(context)
        }
        ussdAttempts = withContext(Dispatchers.IO) {
            UssdHistoryStore.all(context)
        }
        allNotes = withContext(Dispatchers.IO) { NotesStore.all(context) }
    }

    // Blocked calls stay visible, labelled Blocked beside the number.
    val visible = calls
    val filtered = remember(visible, filter) {
        when (filter) {
            1 -> visible.filter { it.type == CallLog.Calls.MISSED_TYPE }
            2 -> visible.filter { it.type == CallLog.Calls.INCOMING_TYPE }
            3 -> visible.filter { it.type == CallLog.Calls.OUTGOING_TYPE }
            else -> visible
        }
    }
    val groups = remember(filtered, settings.groupRecents) {
        if (!settings.groupRecents) {
            filtered.map { CallGroup(it.normalized.ifBlank { it.number } + "|" + it.id, listOf(it)) }
        } else {
            // Same number, same calendar day -> one row. Order follows the
            // newest call in each group because the log arrives newest-first.
            val byKey = LinkedHashMap<String, MutableList<CallRow>>()
            for (call in filtered) {
                val day = Calendar.getInstance().apply { timeInMillis = call.date }
                val key = (call.normalized.ifBlank { call.number }) + "|" +
                    day.get(Calendar.YEAR) + "-" + day.get(Calendar.DAY_OF_YEAR)
                byKey.getOrPut(key) { ArrayList() }.add(call)
            }
            byKey.map { (key, rows) -> CallGroup(key, rows) }
        }
    }
    val withDays = remember(groups) { groups.map { it to Format.dayLabel(it.latest.date) } }
    // 1.9.28 caller reputation for history rows: one history load for
    // the whole list; saved contacts are never labelled.
    var reputationByNumber by remember {
        mutableStateOf<Map<String, com.lephono.bisto.core.CallerReputation.Assessment>>(
            emptyMap()
        )
    }
    LaunchedEffect(groups) {
        reputationByNumber = withContext(Dispatchers.IO) {
            try {
                val numbers = groups.map { it.latest.number }
                    .filter { it.isNotBlank() }.distinct()
                val contactNumbers = numbers.filter {
                    model.nameFor(it) != null
                }.toSet()
                com.lephono.bisto.data.ReputationLookup.assessAll(
                    context, numbers, contactNumbers
                )
            } catch (t: Throwable) {
                emptyMap()
            }
        }
    }

    // Missed-call repeat reminder: once per missed call (watermark in
    // CallNotes), scheduled when Recent is opened. The in-call service could
    // schedule this at ring time instead; see CallReminders.
    LaunchedEffect(calls, settings.missedCallReminder, settings.missedReminderMinutes) {
        if (!settings.missedCallReminder) return@LaunchedEffect
        val missed = calls.firstOrNull {
            it.type == CallLog.Calls.MISSED_TYPE && it.isNew &&
                !com.lephono.bisto.data.BlocklistRepo.matches(it.number, blockedNow)
        } ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (CallNotes.lastMissedReminded(context) != missed.id) {
                val who = model.nameFor(missed.number, missed.name) ?: missed.number
                val code = ("missed" + missed.id).hashCode()
                val body = who + " · " + Phones.format(missed.number)
                val ok = CallReminders.scheduleInMinutes(
                    context, missed.number,
                    context.getString(R.string.missed_reminder),
                    body,
                    settings.missedReminderMinutes,
                    code
                )
                if (ok) {
                    CallNotes.markMissedReminded(context, missed.id)
                    RecentActivityLog.recordReminder(
                        context, missed.number, who,
                        System.currentTimeMillis() +
                            settings.missedReminderMinutes.coerceAtLeast(1) * 60_000L,
                        requestCode = code,
                        body = body
                    )
                }
            }
        }
    }

    // Back clears a multi-selection before it leaves Recent; the call
    // details screen and dialogs register their own handlers after this
    // one and therefore win while they are showing.
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    // Call details replaces the list (internal state; back returns here).
    val details = detailsFor
    if (details != null) {
        CallDetailsScreen(
            model = model,
            call = details,
            onBack = { detailsFor = null },
            onCall = onCall
        )
        return
    }

    // ---- Activities tab data: stored app-wide log merged with derived
    // history (calls, SMS, reminders, USSD, notes) so it is useful from
    // first open. Blocked numbers never appear.
    val derivedActivities = remember(
        visible, recentSms, reminderLog, ussdAttempts, allNotes
    ) {
        val out = ArrayList<ActivityLog.Entry>()
        for (call in visible.take(60)) {
            out.add(
                ActivityLog.Entry(
                    id = "call-" + call.id,
                    timeMillis = call.date,
                    kind = ActivityLog.CALL,
                    title = model.nameFor(call.number, call.name)
                        ?: Phones.format(call.number),
                    subtitle = Phones.format(call.number),
                    route = ActivityLog.ROUTE_CALL_DETAILS,
                    number = call.number,
                    callId = call.id
                )
            )
        }
        for (sms in recentSms.take(60)) {
            out.add(
                ActivityLog.Entry(
                    id = "sms-" + sms.id,
                    timeMillis = sms.date,
                    kind = ActivityLog.MESSAGE,
                    title = model.nameFor(sms.address)
                        ?: Phones.format(sms.address),
                    subtitle = sms.body.replace('\n', ' ').take(80),
                    route = ActivityLog.ROUTE_THREAD,
                    arg = sms.threadId.toString(),
                    number = sms.address,
                    threadId = sms.threadId
                )
            )
        }
        for (reminder in reminderLog) {
            out.add(
                ActivityLog.Entry(
                    id = "reminder-" + reminder.id,
                    timeMillis = reminder.createdAt,
                    kind = ActivityLog.REMINDER,
                    title = reminder.title,
                    subtitle = Phones.format(reminder.number),
                    route = ActivityLog.ROUTE_PHONE_INPUT,
                    arg = reminder.number,
                    number = reminder.number
                )
            )
        }
        for (attempt in ussdAttempts.take(50)) {
            out.add(
                ActivityLog.Entry(
                    id = "ussd-" + attempt.timeMillis + "-" + attempt.code,
                    timeMillis = attempt.timeMillis,
                    kind = ActivityLog.USSD,
                    title = attempt.code,
                    subtitle = attempt.result.take(80),
                    route = ActivityLog.ROUTE_PHONE_INPUT,
                    arg = attempt.code,
                    number = attempt.code
                )
            )
        }
        for (note in allNotes.take(50)) {
            out.add(
                ActivityLog.Entry(
                    id = "note-" + note.id,
                    timeMillis = note.updatedAt,
                    kind = ActivityLog.NOTE,
                    title = note.title.ifBlank { note.body.take(60) },
                    subtitle = note.contactName,
                    route = ActivityLog.ROUTE_NOTE,
                    arg = note.id,
                    number = note.number
                )
            )
        }
        out
    }
    val activities = remember(storedActivities, derivedActivities, blockedNow) {
        ActivityLog.visible(
            ActivityLog.merged(storedActivities, derivedActivities),
            blockedNow
        )
    }

    // Revisit only: open the place the activity belongs to. Nothing here
    // calls, sends, re-runs a code, deletes, or repeats any consequence.
    // Clear History (item 13): call log only, confirmed first, honest
    // failure, UI refreshed either way.
    fun doClearHistory() {
        if (clearingHistory) return
        clearingHistory = true
        clearScope.launch {
            // Verified result (item 13): success only when the log is
            // re-read empty, never on a partial delete count.
            val result = withContext(Dispatchers.IO) {
                com.lephono.bisto.data.CallLogRepo(context)
                    .clearHistoryResult()
            }
            clearingHistory = false
            confirmClearHistory = false
            selected = emptySet()
            expanded = emptySet()
            if (result.outcome ==
                com.lephono.bisto.core.CallHistoryClear.Outcome.SUCCESS
            ) {
                // Verified empty: clear the visible list immediately,
                // then refresh from the provider so nothing reappears.
                model.calls.value = emptyList()
            }
            model.refreshCalls()
            message = when (result.outcome) {
                com.lephono.bisto.core.CallHistoryClear.Outcome.SUCCESS ->
                    context.getString(
                        R.string.clear_call_history_done, result.deleted
                    )
                com.lephono.bisto.core.CallHistoryClear.Outcome.PARTIAL ->
                    context.getString(
                        R.string.ft13_clear_partial, result.remaining
                    )
                com.lephono.bisto.core.CallHistoryClear.Outcome.FAILED ->
                    context.getString(R.string.clear_call_history_failed)
            }
        }
    }
    val clearHistoryPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { doClearHistory() }

    fun revisit(entry: ActivityLog.Entry) {
        when (entry.route) {
            ActivityLog.ROUTE_CALL_DETAILS -> {
                val call = calls.firstOrNull { it.id == entry.callId }
                    ?: calls.firstOrNull {
                        Phones.normalize(it.number) ==
                            Phones.normalize(entry.number)
                    }
                if (call != null) detailsFor = call else activityDetail = entry
            }
            ActivityLog.ROUTE_THREAD -> {
                if (entry.threadId > 0) {
                    onOpenThread(entry.threadId, entry.title, entry.number)
                } else if (entry.number.isNotBlank()) {
                    SmsCompose.open(context, entry.number)
                } else {
                    activityDetail = entry
                }
            }
            ActivityLog.ROUTE_PHONE_INPUT ->
                onOpenPhoneInput(entry.arg.ifBlank { entry.number })
            ActivityLog.ROUTE_NOTE -> onOpenNote(entry.arg)
            ActivityLog.ROUTE_CONTACT -> {
                val contact = model.contacts.value.firstOrNull {
                    it.id == entry.contactId || it.lookupKey == entry.arg
                }
                if (contact != null) onOpenContact(contact.id)
                else activityDetail = entry
            }
            ActivityLog.ROUTE_MESSAGES_GROUPS -> onOpenMessagesGroups()
            ActivityLog.ROUTE_FAMILY_TREE -> onOpenFamilyTree()
            ActivityLog.ROUTE_CODES -> onOpenCodes()
            ActivityLog.ROUTE_SETTINGS -> onOpenSettings()
            else -> activityDetail = entry
        }
    }

    if (recentTab == 1) {
        LazyColumn(Modifier.fillMaxSize().imePadding()) {
            item {
                RecentTabs(
                    selected = 1,
                    onSelect = { recentTab = it }
                )
            }
            item {
                HistoryToggleHeader(
                    title = stringResource(R.string.activities_tab),
                    expanded = activitiesHistoryExpanded,
                    onToggle = {
                        activitiesHistoryExpanded = !activitiesHistoryExpanded
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            if (!activitiesHistoryExpanded) {
                // Closed by one click.
            } else if (activities.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.activities_empty),
                        modifier = Modifier.padding(24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (activitiesHistoryExpanded) items(activities, key = { it.id + "|" + it.timeMillis }) { entry ->
                ActivityRow(
                    entry = entry,
                    arabic = arabic,
                    onClick = { revisit(entry) }
                )
            }
        }
        activityDetail?.let { entry ->
            AlertDialog(
                onDismissRequest = { activityDetail = null },
                title = { Text(entry.title) },
                text = {
                    Text(
                        listOf(
                            entry.subtitle,
                            Format.dayLabel(entry.timeMillis) + " " +
                                Format.time(entry.timeMillis)
                        ).filter { it.isNotBlank() }.joinToString("\n")
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activityDetail = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            )
        }
        return
    }

    if (recentTab == 2) {
        // Extras (item 4): everything that used to sit on top of the call
        // log — voicemail, quick contacts and talk time first, then the
        // codes card and reminders that also left the Calls tab.
        LazyColumn(Modifier.fillMaxSize().imePadding()) {
            item {
                RecentTabs(
                    selected = 2,
                    onSelect = { recentTab = it }
                )
            }
            item { VoicemailCard(model = model, onCall = onCall, arabic = arabic) }
            item {
                QuickContactsStrip(
                    model = model,
                    onCall = onCall,
                    onMessage = { SmsCompose.open(context, it) }
                )
            }
            item { TalkTimeCard(model = model, calls = visible, arabic = arabic) }
            // #28 periodic activity report (every N days, owner's
            // choice) with stored reports.
            item { ActivityReportCard() }
            // 1.9.28 item 1: no vault entry while its feature toggle is off.
            if (settings.featureEnabled(
                    com.lephono.bisto.core.Settings.FEATURE_CODES_VAULT
                )
            ) item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .clickable { onOpenCodes() },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            lephonoActionIcon("lock"),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.size(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.important_codes),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                stringResource(R.string.codes_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            model.codes.collectAsState().value.size.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    val upcoming = reminderLog.count {
                        it.triggerAt > System.currentTimeMillis()
                    }
                    FilterChip(
                        selected = false,
                        onClick = { showReminders = true },
                        label = {
                            Text(
                                stringResource(R.string.l19_reminders) +
                                    if (upcoming == 0) ""
                                    else " (" + localizeDigits(
                                        upcoming.toString(), arabic
                                    ) + ")"
                            )
                        }
                    )
                }
            }
        }
        if (showReminders) {
            val contactsNow = model.contacts.collectAsState().value
            RemindersListDialog(
                nameForLookup = { key ->
                    contactsNow.firstOrNull { it.lookupKey == key }?.name
                },
                onChanged = { activityTick++ },
                onDismiss = { showReminders = false }
            )
        }
        return
    }

    if (recentTab == 3) {
        RecentEventsTab(
            model = model,
            arabic = arabic,
            onOpenContact = onOpenContact,
            header = {
                RecentTabs(
                    selected = 3,
                    onSelect = { recentTab = it }
                )
            }
        )
        return
    }

    // Calls tab (item 4): the phone call log only — filters, clear
    // history and the log rows. Nothing else lives here any more.
    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        if (selected.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizeDigits(selected.size.toString(), arabic) + " " +
                            stringResource(R.string.selected),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showActions = true }) {
                        Text(stringResource(R.string.actions))
                    }
                    TextButton(onClick = { selected = emptySet() }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        }
        if (selected.isEmpty()) {
            item {
                RecentTabs(
                    selected = 0,
                    onSelect = { recentTab = it }
                )
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == 0,
                        onClick = { filter = 0 },
                        label = { Text(stringResource(R.string.filter_all)) }
                    )
                    FilterChip(
                        selected = filter == 1,
                        onClick = { filter = 1 },
                        label = { Text(stringResource(R.string.filter_missed)) }
                    )
                    FilterChip(
                        selected = filter == 2,
                        onClick = { filter = 2 },
                        label = { Text(stringResource(R.string.filter_incoming)) }
                    )
                    FilterChip(
                        selected = filter == 3,
                        onClick = { filter = 3 },
                        label = { Text(stringResource(R.string.filter_outgoing)) }
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { confirmClearHistory = true },
                        enabled = !clearingHistory && calls.isNotEmpty()
                    ) {
                        Text(
                            stringResource(R.string.clear_call_history),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = localizeDigits(selected.size.toString(), arabic),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { selected = emptySet() }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }

        item {
            HistoryToggleHeader(
                title = stringResource(R.string.phone_history),
                expanded = callsHistoryExpanded,
                onToggle = { callsHistoryExpanded = !callsHistoryExpanded },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        if (!callsHistoryExpanded) {
            // Closed by one click.
        } else if (filtered.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.no_calls_body),
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (callsHistoryExpanded) itemsIndexed(withDays, key = { _, item -> item.first.key }) { index, item ->
            val group = item.first
            val call = group.latest
            val day = item.second
            if (index == 0 || withDays[index - 1].second != day) {
                Text(
                    text = day,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)
                )
            }
            val isExpanded = expanded.contains(group.key)
            SwipeCallRow(
                enabled = selected.isEmpty(),
                onSwipeCall = { onCall(call.number) },
                onSwipeMessage = { SmsCompose.open(context, call.number) }
            ) {
                val rowName = model.nameFor(call.number, call.name)
                CallRowItem(
                    call = call,
                    simResult = CallSim.resolve(call.simRef, simCandidates),
                    name = rowName,
                    blocked = com.lephono.bisto.data.BlocklistRepo
                        .matches(call.number, blockedNow),
                    unknown = rowName == null,
                    reputation = reputationByNumber[call.number],
                    onDetails = { detailsFor = call },
                    selected = selected.contains(call.id),
                    count = group.calls.size,
                    expanded = isExpanded,
                    note = notes[call.id],
                    onToggleExpand = {
                        expanded = if (isExpanded) expanded - group.key else expanded + group.key
                    },
                    onClick = {
                        if (selected.isEmpty()) {
                            onCall(call.number)
                        } else {
                            selected = if (selected.contains(call.id)) selected - call.id
                            else selected + call.id
                        }
                    },
                    onLongClick = {
                        selected = if (selected.contains(call.id)) selected - call.id
                        else selected + call.id
                    }
                )
            }
            if (isExpanded && group.calls.size > 1) {
                group.calls.drop(1).forEach { sub ->
                    val subName = model.nameFor(sub.number, sub.name)
                    CallRowItem(
                        call = sub,
                        simResult = CallSim.resolve(sub.simRef, simCandidates),
                        name = subName,
                        blocked = com.lephono.bisto.data.BlocklistRepo
                            .matches(sub.number, blockedNow),
                        unknown = subName == null,
                        onDetails = { detailsFor = sub },
                        selected = selected.contains(sub.id),
                        count = 1,
                        expanded = false,
                        note = notes[sub.id],
                        indent = true,
                        onToggleExpand = { },
                        onClick = {
                            if (selected.isEmpty()) {
                                onCall(sub.number)
                            } else {
                                selected = if (selected.contains(sub.id)) selected - sub.id
                                else selected + sub.id
                            }
                        },
                        onLongClick = {
                            selected = if (selected.contains(sub.id)) selected - sub.id
                            else selected + sub.id
                        }
                    )
                }
            }
        }
    }

    val chosen = calls.filter { selected.contains(it.id) }
    if (chosen.isNotEmpty() && showActions) {
        AlertDialog(
            onDismissRequest = { selected = emptySet(); showActions = false },
            title = {
                Text(
                    text = localizeDigits(chosen.size.toString(), arabic) + " " +
                        stringResource(R.string.selected)
                )
            },
            text = {
                Column {
                    if (chosen.size == 1) {
                        TextButton(onClick = {
                            detailsFor = chosen.first()
                            selected = emptySet(); showActions = false
                        }) { Text(stringResource(R.string.details)) }
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            onCall(n)
                        }) { Text(stringResource(R.string.call_again)) }
                        TextButton(onClick = {
                            noteFor = chosen.first()
                            noteDraft = notes[chosen.first().id] ?: ""
                            showActions = false
                        }) { Text(stringResource(R.string.add_note)) }
                        TextButton(onClick = {
                            remindFor = chosen.first()
                            showActions = false
                        }) { Text(stringResource(R.string.remind_me)) }
                    }
                    TextButton(onClick = {
                        var saved = 0
                        for (c in chosen) {
                            if (ContactsWriter.add(context, Phones.format(c.number), c.number)) saved++
                        }
                        message = if (saved > 0) context.getString(R.string.saved)
                        else context.getString(R.string.save_failed)
                        selected = emptySet(); showActions = false
                        model.refreshContacts()
                    }) { Text(stringResource(R.string.save_to_contacts)) }
                    TextButton(onClick = {
                        val n = chosen.first().number
                        selected = emptySet(); showActions = false
                        SmsCompose.open(context, n)
                    }) { Text(stringResource(R.string.send_a_message)) }
                    if (chosen.size == 1) {
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            Share.whatsapp(context, n)
                        }) { Text("WhatsApp") }
                        TextButton(onClick = {
                            val n = chosen.first().number
                            selected = emptySet(); showActions = false
                            Share.telegram(context, n)
                        }) { Text("Telegram") }
                    }
                    TextButton(onClick = {
                        Share.copy(context, chosen.joinToString(" ") { it.number })
                        message = context.getString(R.string.copied)
                        selected = emptySet(); showActions = false
                    }) { Text(stringResource(R.string.copy_numbers)) }
                    TextButton(onClick = {
                        chosen.forEach { model.block(it.number) }
                        message = context.getString(R.string.blocked_count, chosen.size)
                        selected = emptySet(); showActions = false
                    }) { Text(stringResource(R.string.block_number)) }
                    TextButton(onClick = {
                        var removed = 0
                        for (c in chosen) {
                            try {
                                val ok = context.contentResolver.delete(
                                    CallLog.Calls.CONTENT_URI,
                                    "${CallLog.Calls._ID} = ?",
                                    arrayOf(c.id.toString())
                                ) > 0
                                if (ok) removed++
                            } catch (t: Throwable) {
                            }
                        }
                        message = if (removed > 0) context.getString(R.string.deleted_count, removed)
                        else context.getString(R.string.call_log_read_only)
                        selected = emptySet(); showActions = false
                        model.refreshCalls()
                    }) { Text(stringResource(R.string.delete)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = emptySet() }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    noteFor?.let { target ->
        AlertDialog(
            onDismissRequest = { noteFor = null; selected = emptySet() },
            title = { Text(stringResource(R.string.call_note)) },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = {
                        Text(model.nameFor(target.number, target.name) ?: Phones.format(target.number))
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    CallNotes.setNote(context, target.id, noteDraft)
                    ActivityLogStore.record(
                        context, ActivityLog.NOTE,
                        model.nameFor(target.number, target.name)
                            ?: Phones.format(target.number),
                        subtitle = noteDraft.take(80),
                        route = ActivityLog.ROUTE_CALL_DETAILS,
                        number = target.number, callId = target.id
                    )
                    notes = CallNotes.all(context)
                    noteFor = null; selected = emptySet()
                    message = context.getString(R.string.saved)
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { noteFor = null; selected = emptySet() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    remindFor?.let { target ->
        val who = model.nameFor(target.number, target.name) ?: Phones.format(target.number)
        ReminderPickerDialog(
            title = stringResource(R.string.remind_me),
            subtitle = who,
            quickMinutes = listOf(5, 15, 30, 60, 120),
            onDismiss = { remindFor = null; selected = emptySet() },
            onConfirm = { _, triggerAt ->
                val body = who + " · " + Phones.format(target.number) +
                    (notes[target.id]?.let { "\n" + it } ?: "")
                val code = ("remind" + target.id + triggerAt).hashCode()
                val ok = CallReminders.schedule(
                    context, target.number,
                    context.getString(R.string.remind_me),
                    body,
                    triggerAt,
                    code
                )
                if (ok) {
                    RecentActivityLog.recordReminder(
                        context, target.number, who, triggerAt,
                        requestCode = code, body = body
                    )
                    activityTick++
                }
                message = context.getString(
                    if (ok) R.string.reminder_set else R.string.reminder_failed
                )
                remindFor = null; selected = emptySet()
            }
        )
    }

    if (showReminders) {
        val contactsNow = model.contacts.collectAsState().value
        RemindersListDialog(
            nameForLookup = { key ->
                contactsNow.firstOrNull { it.lookupKey == key }?.name
            },
            onChanged = { activityTick++ },
            onDismiss = { showReminders = false }
        )
    }

    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { if (!clearingHistory) confirmClearHistory = false },
            title = { Text(stringResource(R.string.clear_call_history)) },
            text = { Text(stringResource(R.string.clear_call_history_body)) },
            confirmButton = {
                TextButton(
                    enabled = !clearingHistory,
                    onClick = {
                        val granted = androidx.core.content.ContextCompat
                            .checkSelfPermission(
                                context,
                                android.Manifest.permission.WRITE_CALL_LOG
                            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            doClearHistory()
                        } else {
                            // Ask once, then attempt either way: a refusal
                            // lands in the honest-failure message, and the
                            // list refreshes so nothing is hidden.
                            clearHistoryPermission.launch(
                                android.Manifest.permission.WRITE_CALL_LOG
                            )
                        }
                    }
                ) {
                    Text(
                        stringResource(R.string.clear_call_history),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !clearingHistory,
                    onClick = { confirmClearHistory = false }
                ) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (message != null) {
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(message ?: "") },
            confirmButton = {
                TextButton(onClick = { message = null }) { Text(stringResource(R.string.ok)) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CallRowItem(
    call: CallRow,
    simResult: CallSimResult? = null,
    name: String?,
    blocked: Boolean = false,
    unknown: Boolean = false,
    reputation: com.lephono.bisto.core.CallerReputation.Assessment? = null,
    onDetails: (() -> Unit)? = null,
    selected: Boolean,
    count: Int = 1,
    expanded: Boolean = false,
    note: String? = null,
    indent: Boolean = false,
    onToggleExpand: () -> Unit = { },
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val label = when (call.type) {
        CallLog.Calls.MISSED_TYPE -> stringResource(R.string.call_missed)
        CallLog.Calls.INCOMING_TYPE -> stringResource(R.string.call_incoming)
        CallLog.Calls.OUTGOING_TYPE -> stringResource(R.string.call_outgoing)
        CallLog.Calls.REJECTED_TYPE -> stringResource(R.string.call_rejected)
        CallLog.Calls.BLOCKED_TYPE -> stringResource(R.string.call_blocked)
        CallLog.Calls.VOICEMAIL_TYPE -> stringResource(R.string.call_voicemail)
        else -> ""
    }
    val labelColour = when (call.type) {
        CallLog.Calls.MISSED_TYPE -> MaterialTheme.colorScheme.error
        CallLog.Calls.INCOMING_TYPE -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val arabic = com.lephono.bisto.ui.LocalDigits.current
    val display = name ?: localizeDigits(Phones.format(call.number), arabic)
    // Initials only from a name; a bare number's first digits ("+2",
    // "01") are not initials and clipped oddly in the circle.
    val initials = name?.trim()?.split(Regex("\\s+"))
        ?.filter { it.isNotEmpty() }
        ?.take(2)?.joinToString("") { it.take(1) }
        ?.takeIf { it.isNotBlank() } ?: "#"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            // Opaque, always: the swipe background (call/message) is
            // drawn behind this row, and a transparent row let its
            // "Send a message" text show through over the time/info
            // icon even when settled (1.9.18 screenshot).
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceVariant
                else MaterialTheme.colorScheme.background
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = if (indent) 72.dp else 18.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(
            initials = initials,
            colour = ContactColours[Math.floorMod(display.hashCode(), ContactColours.size)],
            size = 40
        )
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = display,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (blocked) {
                    Spacer(Modifier.size(8.dp))
                    BlockedLabel()
                }
                if (unknown) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.call_unknown),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.errorContainer,
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColour,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (call.duration > 0) {
                    Text(
                        text = localizeDigits(Format.duration(call.duration), arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (count > 1) {
                    Text(
                        text = "(" + localizeDigits(count.toString(), arabic) + ") " +
                            if (expanded) "\u25B2" else "\u25BC",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clickable { onToggleExpand() }
                    )
                }
                // Which SIM this call used; "SIM ?" when the log did
                // not record one — never a guess.
                CallSimBadge(result = simResult)
                if (reputation != null && !blocked) {
                    ReputationRowLabel(reputation)
                }
            }
            if (!note.isNullOrBlank()) {
                LinkifiedText(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = localizeDigits(Format.time(call.date), arabic),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            if (call.isNew) {
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        if (onDetails != null) {
            IconButton(onClick = onDetails, modifier = Modifier.size(40.dp)) {
                Icon(
                    lephonoActionIcon("info"),
                    contentDescription = stringResource(R.string.details),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Same number on the same day, newest first; [latest] is the visible row. */
private data class CallGroup(val key: String, val calls: List<CallRow>) {
    val latest: CallRow get() = calls.first()
}

/**
 * Swipe one way to call, the other to message. The row is never actually
 * dismissed (confirmValueChange returns false), it just snaps back after
 * firing the action. SwipeToDismissBox ships in Material3 1.2+, and the
 * Compose BOM here (2024.09.03, Material3 1.3) has it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeCallRow(
    enabled: Boolean,
    onSwipeCall: () -> Unit,
    onSwipeMessage: () -> Unit,
    content: @Composable () -> Unit
) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> onSwipeCall()
                SwipeToDismissBoxValue.EndToStart -> onSwipeMessage()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false
        },
        positionalThreshold = { it * 0.35f }
    )
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        backgroundContent = {
            val calling = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (calling) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = if (calling) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                // Icon only (1.9.18): the old "Send a message" text sat
                // behind the row's time/info icon and overlapped them
                // while swiping (and showed through the transparent
                // row when settled). The description keeps it spoken.
                Icon(
                    lephonoActionIcon(if (calling) "call" else "send"),
                    contentDescription = stringResource(
                        if (calling) R.string.call else R.string.send_a_message
                    ),
                    tint = if (calling) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(26.dp)
                )
            }
        },
        content = { content() }
    )
}

@Composable
private fun TalkTimeCard(model: AppModel, calls: List<CallRow>, arabic: Boolean) {
    // Always shown in Extras, even with an empty log (0s / 0 calls).
    val stats = remember(calls) {
        val talked = calls.filter { it.duration > 0 }
        val total = talked.sumOf { it.duration }
        val missed = calls.count { it.type == CallLog.Calls.MISSED_TYPE }
        val top = talked.groupBy { it.normalized.ifBlank { it.number } }
            .maxByOrNull { entry -> entry.value.sumOf { it.duration } }
        Triple(total, missed, top)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.talk_time),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = localizeDigits(
                    stringResource(
                        R.string.talk_time_body,
                        Format.talkTime(stats.first), calls.size, stats.second
                    ),
                    arabic
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            stats.third?.let { top ->
                val sample = top.value.first()
                val who = model.nameFor(sample.number, sample.name)
                    ?: Phones.format(sample.number)
                Text(
                    text = localizeDigits(
                        stringResource(
                            R.string.top_caller, who,
                            Format.talkTime(top.value.sumOf { it.duration })
                        ),
                        arabic
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Voicemail section. Lists visual-voicemail rows when the platform actually
 * serves them (rare; see VoicemailRepo), otherwise explains the limit and
 * offers to call the carrier number / speed-dial 1.
 */
@Composable
private fun VoicemailCard(model: AppModel, onCall: (String) -> Unit, arabic: Boolean) {
    val context = LocalContext.current
    val data by produceState<Pair<List<com.lephono.bisto.data.VoicemailRow>, String?>>(
        initialValue = emptyList<com.lephono.bisto.data.VoicemailRow>() to null
    ) {
        value = withContext(Dispatchers.IO) {
            VoicemailRepo.load(context) to VoicemailRepo.carrierNumber(context)
        }
    }
    val rows = data.first
    val blockedNow = model.blocked.collectAsState().value
    val number = data.second ?: model.voicemailNumber
    val unread = rows.count { !it.isRead }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.call_voicemail),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (unread > 0) {
                    Text(
                        localizeDigits(stringResource(R.string.voicemail_unread, unread), arabic),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Spacer(Modifier.size(4.dp))
            if (rows.isEmpty()) {
                Text(
                    stringResource(R.string.voicemail_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                rows.take(5).forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { number?.let(onCall) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    model.nameFor(row.number) ?: Phones.format(row.number),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (com.lephono.bisto.data.BlocklistRepo
                                        .matches(row.number, blockedNow)
                                ) {
                                    Spacer(Modifier.size(8.dp))
                                    BlockedLabel()
                                }
                            }
                            Text(
                                text = localizeDigits(
                                    Format.dayLabel(row.date) + " " + Format.time(row.date) +
                                        if (row.durationSeconds > 0) {
                                            " · " + Format.duration(row.durationSeconds)
                                        } else {
                                            ""
                                        },
                                    arabic
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!row.isRead) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            if (number != null) {
                Button(onClick = { onCall(number) }) {
                    Text(
                        stringResource(R.string.voicemail_call) + " · " +
                            localizeDigits(Phones.format(number), arabic)
                    )
                }
            } else {
                Text(
                    stringResource(R.string.voicemail_no_number),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}


/**
 * Favourite (starred) contacts as a horizontal strip: tap to call, long-press
 * to message. Same favourites the Phone tab shows; repeated here so Recent
 * is a one-tap launchpad too.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickContactsStrip(
    model: AppModel,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val blockedNow = model.blocked.collectAsState().value
    val favourites = model.contacts.collectAsState().value
        .filter { it.starred && it.primary != null }
        .take(12)
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            stringResource(R.string.m18_quick_contacts),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        if (favourites.isEmpty()) {
            Text(
                stringResource(R.string.m18_no_favourites),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(favourites, key = { it.lookupKey }) { c ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .combinedClickable(
                                onClick = { c.primary?.let { onCall(it.number) } },
                                onLongClick = { c.primary?.let { onMessage(it.number) } }
                            )
                            .padding(vertical = 4.dp)
                    ) {
                        com.lephono.bisto.ui.PhotoAvatar(
                            photoUri = c.photoUri,
                            initials = c.initials,
                            colour = ContactColours[
                                Math.floorMod(c.name.hashCode(), ContactColours.size)
                            ],
                            size = 52
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            c.name.substringBefore(" "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                        val primary = c.primary
                        if (primary != null &&
                            com.lephono.bisto.data.BlocklistRepo
                                .matches(primary.number, blockedNow)
                        ) {
                            BlockedLabel()
                        }
                    }
                }
            }
        }
    }
}

/** Calls | Activities | Extras | Events tabs at the top of Recent. */
@Composable
private fun RecentTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selected == 0,
            onClick = { onSelect(0) },
            label = { Text(stringResource(R.string.activities_tab_calls)) }
        )
        FilterChip(
            selected = selected == 1,
            onClick = { onSelect(1) },
            label = { Text(stringResource(R.string.activities_tab)) }
        )
        FilterChip(
            selected = selected == 2,
            onClick = { onSelect(2) },
            label = { Text(stringResource(R.string.recent_extras_tab)) }
        )
        FilterChip(
            selected = selected == 3,
            onClick = { onSelect(3) },
            label = { Text(stringResource(R.string.ft1_events_tab)) }
        )
    }
}

@Composable
private fun ActivityRow(
    entry: ActivityLog.Entry,
    arabic: Boolean,
    onClick: () -> Unit
) {
    val kindLabel = stringResource(
        when (entry.kind) {
            ActivityLog.CALL -> R.string.m18_activity_call
            ActivityLog.MESSAGE -> R.string.m18_activity_message
            ActivityLog.REMINDER -> R.string.m18_activity_reminder
            ActivityLog.USSD -> R.string.phone_history_ussd
            ActivityLog.NOTE -> R.string.tab_notes
            ActivityLog.CONTACT -> R.string.tab_contacts
            ActivityLog.MESSAGE_GROUP -> R.string.groups
            ActivityLog.RELATIONSHIP -> R.string.rg_title
            ActivityLog.FAMILY_TREE -> R.string.family_tree_title
            ActivityLog.CODES -> R.string.important_codes
            ActivityLog.SETTINGS -> R.string.tab_settings
            else -> R.string.activities_tab
        }
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            kindLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier = Modifier
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.title.ifBlank { Phones.format(entry.number) },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            localizeDigits(
                Format.dayLabel(entry.timeMillis) + " " +
                    Format.time(entry.timeMillis),
                arabic
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

