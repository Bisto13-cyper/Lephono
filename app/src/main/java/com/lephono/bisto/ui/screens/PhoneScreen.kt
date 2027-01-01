package com.lephono.bisto.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UssdDiagnosis
import com.lephono.bisto.core.UssdProblem
import com.lephono.bisto.core.NumberKnowledge
import com.lephono.bisto.core.Search
import com.lephono.bisto.core.SmartSearch
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.CallNotes
import com.lephono.bisto.data.PostCall
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.DialpadInput
import com.lephono.bisto.core.PhoneHistory
import com.lephono.bisto.core.PhoneKeyboard
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.UssdHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lephono.bisto.ui.BlockedLabel
import com.lephono.bisto.ui.HistoryToggleHeader
import com.lephono.bisto.ui.toArabicDigits
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.platform.Ussd
import androidx.compose.ui.res.stringResource
import com.lephono.bisto.ui.lephonoActionIcon

private val KEYS = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF",
    "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    "*" to "", "0" to "+", "#" to ""
)

private val KEYS_AR = listOf(
    "1" to "", "2" to "أبج", "3" to "دعص", "4" to "حخه",
    "5" to "عغف", "6" to "قكل", "7" to "منو", "8" to "سي",
    "9" to "طظض", "*" to "", "0" to "+", "#" to ""
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhoneScreen(
    model: AppModel,
    useArabicDigits: Boolean,
    onOpenCodes: () -> Unit,
    onCallNumber: (String) -> Unit,
    roleHeld: Boolean,
    roleAvailable: Boolean,
    onRequestRole: () -> Unit,
    onOpenRoleSettings: () -> Unit,
    favourites: List<Contact>,
    speedDial: Map<String, String>,
    voicemail: String?,
    initialNumber: String = "",
    onCallNumberOnLine: (String, Int?) -> Unit = { n, _ -> onCallNumber(n) }
) {
    val context = LocalContext.current
    val contacts = model.contacts.collectAsState().value
    val blockedNow = model.blocked.collectAsState().value
    // Selection-aware entry (1.9.14): cursor anywhere, select-all, insert
    // and delete all honour the selection (core/DialpadInput).
    var input by rememberSaveable(
        initialNumber,
        stateSaver = androidx.compose.runtime.saveable.listSaver<DialpadInput.State, String>(
            save = { listOf(it.text, it.selectionStart.toString(), it.selectionEnd.toString()) },
            restore = {
                DialpadInput.State(
                    it[0], it[1].toIntOrNull() ?: it[0].length,
                    it[2].toIntOrNull() ?: it[0].length
                )
            }
        )
    ) { mutableStateOf(DialpadInput.restored(initialNumber)) }
    val number: String = input.text
    fun setNumber(text: String) { input = DialpadInput.restored(text) }
    // Entry focus lives up here so every dialpad-adjacent control
    // (speed-dial strip, toolbar chips, backspace, keys) can hand focus
    // straight back after a tap; a tap that steals focus is exactly
    // what makes the cursor vanish (item 11).
    val entryFocus = remember {
        androidx.compose.ui.focus.FocusRequester()
    }
    fun refocusEntry() {
        try { entryFocus.requestFocus() } catch (t: Throwable) { }
    }
    // No system keyboard in Phone (item 2): the dialpad is the keyboard.
    // Root cause of the keyboard opening anyway: the entry field is
    // genuinely editable (item 11, for the blinking cursor), and an
    // editable BasicTextField asks the software keyboard to show on
    // focus gain and on tap. The old guard, providing a null
    // LocalTextInputService around the field, no longer does anything:
    // since Compose 1.7 the field reads LocalSoftwareKeyboardController
    // (and a platform text-input node), not that local, so its show()
    // request reached the real controller every time refocusEntry()
    // ran — on entering Phone, on every digit, on resume.
    //
    // Three layers, all scoped to this tab:
    // 1. The entry field alone gets a keyboard controller whose show()
    //    is a no-op (see the CompositionLocalProvider at the field), so
    //    the field's own show requests can never open the IME. Focus,
    //    cursor, selection and copy/paste are untouched: hiding the IME
    //    never clears focus, and the text-input session stays alive
    //    for hardware keys and system paste/cut.
    // 2. While Phone is composed the activity window runs
    //    stateAlwaysHidden|adjustResize (core/PhoneKeyboard), so the
    //    system also cannot auto-show the IME for the focused entry on
    //    window-focus/resume. Leaving Phone — another tab, or an
    //    overlay replacing the pager — restores the manifest mode
    //    (adjustResize, state unspecified), so search, messages, notes
    //    and forms get the normal keyboard again. Dialogs over the
    //    dialpad (USSD reply, post-call note) are separate windows and
    //    keep their keyboard.
    // 3. Entering Phone, resuming, and the entry gaining focus hide
    //    any keyboard left open from another tab.
    val realKeyboard = LocalSoftwareKeyboardController.current
    fun hideSystemKeyboard() {
        try { realKeyboard?.hide() } catch (t: Throwable) { }
    }
    // 1.9.26 item 1.2: re-applied on entry, resume and dialog return,
    // not only first composition. Gaps this closes: key(phonePrefill)
    // recreation could dispose the old PhoneScreen (restoring the
    // window mode) after the new one applied suppression; returning
    // from a role/permission screen or a USSD-reply dialog (own
    // window, real keyboard) could leave the IME up over the dialpad
    // with the entry still focused, so no focus-change hide fired.
    fun applyKeyboardSuppression() {
        val window = (context as? android.app.Activity)?.window
        window?.setSoftInputMode(
            PhoneKeyboard.suppressedMode(window.attributes.softInputMode)
        )
        hideSystemKeyboard()
    }
    DisposableEffect(Unit) {
        applyKeyboardSuppression()
        onDispose {
            val window = (context as? android.app.Activity)?.window
            window?.setSoftInputMode(
                PhoneKeyboard.restoredMode(window.attributes.softInputMode)
            )
        }
    }
    LaunchedEffect(Unit) { applyKeyboardSuppression() }
    val lines = model.lines.collectAsState().value
    // Dialpad SIM choice, persisted across launches; null is Auto. A saved
    // subId whose SIM is gone resolves to Auto (and is then cleared below,
    // once the line list is known to be loaded rather than still empty).
    var selectedSubId by rememberSaveable { mutableStateOf(model.prefs.dialpadSimSubId()) }
    val effectiveSubId = Phones.resolveSimSelection(selectedSubId, lines.map { it.subId })
    fun selectSim(subId: Int?) {
        selectedSubId = subId
        model.prefs.setDialpadSimSubId(subId)
    }
    LaunchedEffect(lines) {
        if (lines.isNotEmpty() && selectedSubId != null && effectiveSubId == null) {
            selectSim(null)
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var ussdDialog by remember { mutableStateOf<UssdDialog?>(null) }
    // Bumped per request so a late answer cannot reopen a dismissed dialog.
    var ussdSession by remember { mutableStateOf(0) }
    var pendingUssd by remember { mutableStateOf<String?>(null) }
    // SIM the current USSD run/reply belongs to (manual pick, picker
    // choice, or Auto=null resolved inside Ussd), so a menu reply and
    // the system-dialer button stay on the same line (item 1.5).
    var ussdSubId by remember { mutableStateOf<Int?>(null) }
    // USSD dialogs are separate windows with a real keyboard; when one
    // closes over the dialpad, the IME must not stay up (item 1.2).
    LaunchedEffect(ussdDialog) {
        if (ussdDialog == null) applyKeyboardSuppression()
    }

    fun runUssd(code: String, originalCode: String, isReply: Boolean, subId: Int? = effectiveSubId) {
        ussdSession += 1
        val session = ussdSession
        ussdSubId = subId
        ussdDialog = UssdDialog.Running(code, originalCode)
        val onResult: (Ussd.Result) -> Unit = { result ->
            if (!isReply) {
                ActivityLogStore.record(
                    context, ActivityLog.USSD, originalCode,
                    subtitle = when (result) {
                        is Ussd.Result.Response -> result.text.take(80)
                        else -> ""
                    },
                    route = ActivityLog.ROUTE_PHONE_INPUT,
                    arg = originalCode, number = originalCode
                )
            }
            if (session == ussdSession) {
                // Batch 6: every failure is diagnosed and named distinctly
                // (invalid / permission / no telephony / SIM inactive / no
                // service / carrier rejection / platform restriction / …).
                val diagnosis = Ussd.diagnosisOf(result)
                // 1.9.26 item 1.5: failures are shown with their
                // diagnosis — never silently handed to Telecom/system
                // dialer, which could surface the code as a voice
                // call. Auto with no reliable SIM asks via the picker.
                ussdDialog = when {
                    result is Ussd.Result.NeedsSimChoice ->
                        UssdDialog.ChooseSim(originalCode)
                    result is Ussd.Result.Response && diagnosis == null ->
                        UssdDialog.Response(originalCode, result.text)
                    result is Ussd.Result.HandedOff -> null
                    diagnosis != null -> UssdDialog.Failed(
                        originalCode,
                        ussdProblemMessage(context, diagnosis),
                        diagnosis = diagnosis
                    )
                    else -> UssdDialog.Failed(
                        originalCode, context.getString(R.string.ussd_failed)
                    )
                }
            }
        }
        if (isReply) {
            Ussd.sendReply(context, code, subId, originalCode, onResult)
        } else {
            Ussd.send(context, code, subId, onResult)
        }
    }

    // Same CALL_PHONE flow MainActivity uses for voice calls: ask once.
    // Refusal lands in the failure dialog (whose explicit
    // system-dialer button needs no permission); the code is never
    // auto-handed anywhere (item 1.5).
    val ussdPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val code = pendingUssd
        pendingUssd = null
        if (code != null) {
            if (granted) {
                runUssd(code, code, isReply = false)
            } else {
                ussdDialog = UssdDialog.Failed(
                    code,
                    context.getString(R.string.b6_ussd_permission),
                    diagnosis = com.lephono.bisto.core.UssdDiagnosisMapper.of(
                        UssdProblem.PERMISSION_MISSING
                    )
                )
            }
        }
    }

    fun startUssd(code: String) {
        if (Ussd.hasCallPermission(context)) {
            runUssd(code, code, isReply = false)
        } else {
            pendingUssd = code
            ussdPermissionLauncher.launch(android.Manifest.permission.CALL_PHONE)
        }
    }
    // Speed dial (Batch C item 7): tap a slot (strip below) or long-press
    // its digit. Numbers call on the picked line, complete codes run as
    // USSD in Lephono, half-typed codes dial nothing, empty slots (the
    // default for all nine) just say so.
    fun runSpeedDial(slot: String) {
        val target = speedDial[slot]
        when (com.lephono.bisto.core.SpeedDial.actionFor(target)) {
            com.lephono.bisto.core.SpeedDial.Action.EMPTY ->
                message = context.getString(R.string.speed_dial_unset, slot)
            com.lephono.bisto.core.SpeedDial.Action.USSD ->
                Phones.ussdCode(target.orEmpty())?.let { startUssd(it) }
            com.lephono.bisto.core.SpeedDial.Action.INVALID_CODE ->
                message = context.getString(R.string.speed_dial_invalid)
            com.lephono.bisto.core.SpeedDial.Action.CALL ->
                onCallNumberOnLine(target.orEmpty(), effectiveSubId)
        }
    }
    var showDiag by remember { mutableStateOf(false) }
    var showPhoneHistory by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf(false) }
    val clipNumber = remember {
        try {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            text?.takeIf { Phones.digits(it).length >= 3 && Phones.digits(it).length <= 18 }
        } catch (t: Throwable) {
            null
        }
    }
    val isArabic = LocalConfiguration.current.locales[0].language == "ar"
    val keys = if (isArabic) KEYS_AR else KEYS

    val calls = model.calls.collectAsState().value
    val settings = model.settings.collectAsState().value
    // 1.9.28 item 1: the Smart search feature toggle genuinely gates
    // SmartSearch. While off, no smart hits are computed or shown, the
    // filter chips disappear, and plain T9 contact search (below) is
    // the whole search - exactly the pre-smart-search behaviour.
    val smartSearchOn = com.lephono.bisto.core.FeatureTogglesAudit.smartSearchActive(
        settings.featureEnabled(
            com.lephono.bisto.core.Settings.FEATURE_SMART_SEARCH
        )
    )
    // Existing T9 contact search, kept as a safety net under SmartSearch.
    val results: List<Contact> = remember(number, contacts) {
        if (number.length >= 2) Search.contacts(contacts, number).take(8) else emptyList()
    }
    // 1.9 smart search: contacts + recents + notes + unknown numbers, ranked
    // by core/SmartSearch. Notes are (callId, text): the per-call notes from
    // CallNotes, plus timed notes from CallExtras mapped to their call.
    var searchFilter by rememberSaveable { mutableStateOf(0) }
    var callNotes by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    // (callStart, number, text) for every timed note; mapped to a call-log
    // id below so SmartSearch can attach the hit to that call's number.
    var timedNotes by remember {
        mutableStateOf<List<Triple<Long, String, String>>>(emptyList())
    }
    LaunchedEffect(number, smartSearchOn) {
        if (smartSearchOn && number.length >= 2) {
            callNotes = withContext(Dispatchers.IO) {
                runCatching { CallNotes.all(context) }.getOrDefault(emptyMap())
            }
            timedNotes = withContext(Dispatchers.IO) {
                runCatching { CallExtras.allTimedNotes(context) }
                    .getOrDefault(emptyList())
                    .map { Triple(it.callStart, it.number, it.text) }
            }
        }
    }
    val smartHits = remember(number, contacts, calls, callNotes, timedNotes, smartSearchOn) {
        if (!smartSearchOn || number.length < 2) {
            emptyList()
        } else {
            val noteNumbers = HashMap<Long, String>()
            val notes = callNotes.entries.map { it.key to it.value } +
                timedNotes.mapIndexed { index, (callStart, noteNumber, text) ->
                    val callId = calls.firstOrNull { row ->
                        Phones.tail(row.normalized) ==
                            Phones.tail(Phones.normalize(noteNumber)) &&
                            kotlin.math.abs(row.date - callStart) <= 5 * 60_000L
                    }?.id ?: (-2L - index).also { noteNumbers[it] = noteNumber }
                    callId to text
                }
            runCatching {
                SmartSearch.search(number, contacts, calls, notes, noteNumbers = noteNumbers)
            }
                .getOrDefault(emptyList())
        }
    }
    val visibleHits = remember(smartHits, searchFilter) {
        when (searchFilter) {
            1 -> smartHits.filter { it.kind == SmartSearch.Kind.CONTACT }
            2 -> smartHits.filter { it.kind == SmartSearch.Kind.RECENT }
            3 -> smartHits.filter { it.kind == SmartSearch.Kind.NOTE }
            4 -> smartHits.filter { it.kind == SmartSearch.Kind.UNKNOWN }
            else -> smartHits
        }
    }
    // T9 contacts SmartSearch did not already surface (by lookup or number).
    // Smart search off: plain T9 is the whole result list.
    val extraT9 = remember(results, smartHits, searchFilter, smartSearchOn) {
        if (!smartSearchOn) {
            results
        } else if (searchFilter != 0 && searchFilter != 1) {
            emptyList()
        } else {
            val hitLookups = smartHits.map { it.contactLookup }.filter { it.isNotBlank() }.toSet()
            val hitNumbers = smartHits.map { Phones.normalize(it.number) }.toSet()
            results.filter { c ->
                c.lookupKey !in hitLookups &&
                    c.numbers.none { it.normalized in hitNumbers }
            }
        }
    }
    // Fast reconnect: the last call (number + SIM it ran on), refreshed
    // whenever the call log reloads.
    var lastCall by remember { mutableStateOf<PostCall.Info?>(null) }
    LaunchedEffect(calls) {
        val saved = withContext(Dispatchers.IO) {
            runCatching { PostCall.lastCall(context) }.getOrNull()
        }
        // Fall back to (or prefer, when newer) the latest call-log row, so
        // redial-last also works for calls Lephono did not handle. That
        // path has no SIM to reuse, so it dials on the selected line.
        val latest = calls.maxByOrNull { it.date }
        lastCall = when {
            saved == null && latest != null -> PostCall.Info(
                number = latest.number,
                name = latest.name.orEmpty(),
                startedAt = latest.date
            )
            saved != null && latest != null &&
                latest.date > maxOf(saved.startedAt, saved.endedAt) + 60_000L &&
                Phones.normalize(latest.number) != Phones.normalize(saved.number) ->
                PostCall.Info(
                    number = latest.number,
                    name = latest.name.orEmpty(),
                    startedAt = latest.date
                )
            else -> saved
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        if (!roleHeld) {
            RoleCard(
                available = roleAvailable,
                showDiag = showDiag,
                onToggleDiag = { showDiag = !showDiag },
                onRequestRole = onRequestRole,
                onOpenSettings = onOpenRoleSettings
            )
        }
        if (number.isEmpty() && favourites.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(favourites, key = { it.lookupKey }) { c ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable { c.primary?.let { onCallNumber(it.number) } }
                            .padding(vertical = 4.dp)
                    ) {
                        com.lephono.bisto.ui.PhotoAvatar(
                            photoUri = c.photoUri,
                            initials = c.initials,
                            colour = com.lephono.bisto.ui.ContactColours[
                                Math.floorMod(c.name.hashCode(), com.lephono.bisto.ui.ContactColours.size)
                            ],
                            size = 52
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            c.name.substringBefore(" "),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Speed-dial slots 1..9: tap to call / run USSD. Empty slots are
        // muted (all nine start empty); filled ones show who/what they
        // reach. Editing lives in Phone settings > Speed dial.
        if (number.isEmpty() && settings.showSpeedDialStrip &&
            settings.featureEnabled(
                com.lephono.bisto.core.Settings.FEATURE_SPEED_DIAL
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                com.lephono.bisto.core.SpeedDial.SLOTS.forEach { slot ->
                    val target = speedDial[slot]
                    val filled = !target.isNullOrBlank()
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable { runSpeedDial(slot); refocusEntry() }
                            .padding(vertical = 2.dp)
                            .semantics {
                                contentDescription = context.getString(
                                    R.string.speed_dial_tap_slot, slot
                                )
                            }
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .background(
                                    if (filled) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                            .copy(alpha = 0.5f)
                                    },
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (useArabicDigits) {
                                    com.lephono.bisto.ui.toArabicDigits(slot)
                                } else {
                                    slot
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = if (filled) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                        .copy(alpha = 0.6f)
                                }
                            )
                        }
                        Text(
                            text = if (!filled) {
                                "—"
                            } else {
                                model.nameFor(target.orEmpty())
                                    ?.substringBefore(" ")
                                    ?: Phones.format(target.orEmpty())
                            },
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(52.dp),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 20.dp)
        ) {
            if (number.length >= 2) {
                Column(Modifier.fillMaxSize()) {
                    // Smart-search filter chips: All / Contacts / Recents /
                    // Notes / Unknown. Hidden while the Smart search
                    // feature toggle is off (plain T9 needs no filters).
                    if (smartSearchOn) Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val chipLabels = listOf(
                            R.string.search_all,
                            R.string.tab_contacts,
                            R.string.search_recents,
                            R.string.search_notes,
                            R.string.search_unknown
                        )
                        chipLabels.forEachIndexed { index, label ->
                            FilterChip(
                                selected = searchFilter == index,
                                onClick = { searchFilter = index },
                                label = { Text(stringResource(label)) }
                            )
                        }
                    }
                    if (visibleHits.isEmpty() && extraT9.isEmpty()) {
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.t9_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(
                                visibleHits,
                                key = {
                                    it.kind.name + "|" + it.number + "|" +
                                        it.callId + "|" + it.title
                                }
                            ) { hit ->
                                val hitNumber = hit.number.ifBlank { number }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { setNumber(hitNumber) }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(38.dp)
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            hit.title.ifBlank { hitNumber }.take(2),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    Spacer(Modifier.size(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                hit.title.ifBlank {
                                                    Phones.format(hitNumber)
                                                },
                                                style = MaterialTheme.typography.bodyLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (com.lephono.bisto.data.BlocklistRepo
                                                    .matches(hitNumber, blockedNow)
                                            ) {
                                                Spacer(Modifier.size(8.dp))
                                                BlockedLabel()
                                            }
                                        }
                                        val kindLabel = stringResource(
                                            when (hit.kind) {
                                                SmartSearch.Kind.CONTACT ->
                                                    R.string.tab_contacts
                                                SmartSearch.Kind.RECENT ->
                                                    R.string.search_recents
                                                SmartSearch.Kind.NOTE ->
                                                    R.string.search_notes
                                                SmartSearch.Kind.UNKNOWN ->
                                                    R.string.search_unknown
                                            }
                                        )
                                        Text(
                                            listOf(kindLabel, hit.subtitle)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (hit.kind == SmartSearch.Kind.UNKNOWN) {
                                            val knowledge = remember(hitNumber, calls) {
                                                val mine = calls.filter {
                                                    Phones.tail(it.normalized) ==
                                                        Phones.tail(
                                                            Phones.normalize(hitNumber)
                                                        )
                                                }
                                                NumberKnowledge.analyze(
                                                    hitNumber,
                                                    knownContact = false,
                                                    callCount = mine.size,
                                                    missedCount = mine.count {
                                                        it.type ==
                                                            android.provider.CallLog.Calls
                                                                .MISSED_TYPE
                                                    }
                                                )
                                            }
                                            val riskLabel = stringResource(
                                                when {
                                                    knowledge.riskScore >= 66 ->
                                                        R.string.risk_high
                                                    knowledge.riskScore >= 33 ->
                                                        R.string.risk_medium
                                                    else -> R.string.risk_low
                                                }
                                            )
                                            Text(
                                                listOf(
                                                    knowledge.carrier,
                                                    knowledge.region,
                                                    knowledge.country,
                                                    stringResource(R.string.spam_risk) +
                                                        ": " + riskLabel
                                                ).filter { it.isNotBlank() }
                                                    .joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (knowledge.riskScore >= 66) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme
                                                        .onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onCallNumber(hitNumber) }) {
                                        Icon(lephonoActionIcon("call"), contentDescription = null)
                                    }
                                }
                            }
                            // T9 contacts SmartSearch did not surface.
                            items(extraT9, key = { "t9|" + it.id }) { c ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            c.primary?.let { setNumber(it.number) }
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(38.dp)
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            c.initials,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    Spacer(Modifier.size(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                Phones.format(c.primary?.number ?: ""),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            val primary = c.primary
                                            if (primary != null &&
                                                com.lephono.bisto.data.BlocklistRepo
                                                    .matches(primary.number, blockedNow)
                                            ) {
                                                Spacer(Modifier.size(8.dp))
                                                BlockedLabel()
                                            }
                                        }
                                    }
                                    IconButton(onClick = {
                                        c.primary?.let { onCallNumber(it.number) }
                                    }) {
                                        Icon(lephonoActionIcon("call"), contentDescription = null)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // No placeholder text: the entry field below is the
                // affordance, with its cursor ready anywhere in the input.
                Box(Modifier.fillMaxSize())
            }
        }

        // Entry field + backspace. Item 11 root cause: this field used
        // to be readOnly = true, and Compose does not draw a blinking
        // cursor in a read-only field at all — focus requests and the
        // cursor brush were never the problem, the cursor simply was
        // not rendered. The field is now genuinely editable (typing,
        // insert/delete at the cursor, selection, system copy/paste),
        // with its keyboard-show requests swallowed below so no IME
        // opens: the dialpad below stays the keyboard. Tap to place the
        // cursor anywhere, long-press for system selection. No
        // placeholder when empty. Backspace: tap deletes the selection
        // or the character before the cursor; long-press clears all.
        // Always rendered so the row height never jumps.
        // Keep the entry focused so the blinking cursor is visible
        // while writing: on first show, after every dialpad edit, and
        // when returning to the app.
        LaunchedEffect(number) { refocusEntry(); hideSystemKeyboard() }
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    applyKeyboardSuppression()
                    refocusEntry()
                    hideSystemKeyboard()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp)
        ) {
            val formatted = remember(number, useArabicDigits) {
                DialpadInput.formatted(number, useArabicDigits)
            }
            // Cursor/selection contrast (item 14): the accent can sit too
            // close to the entry background in some themes, so fall back
            // to onSurface when the luminance gap is small.
            val entryBg = MaterialTheme.colorScheme.surfaceVariant
            val cursorColor = if (
                kotlin.math.abs(
                    MaterialTheme.colorScheme.primary.luminance() -
                        entryBg.luminance()
                ) < 0.25f
            ) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.primary
            }
            // Item 2, layer 1: this field alone sees a keyboard
            // controller whose show() does nothing, so the show
            // requests BasicTextField makes on focus gain and on tap
            // can never open the system keyboard — the dialpad is the
            // keyboard. hide() still delegates, so anything that asks
            // to dismiss the IME really dismisses it. Everything
            // outside this provider (USSD reply dialog, toolbar chips,
            // every other tab) keeps the real controller. The field
            // stays editable, which is what makes Compose draw the
            // blinking cursor; selection handles/menu, copy/paste and
            // hardware-key typing are unaffected.
            val dialpadKeyboard = remember(realKeyboard) {
                object : SoftwareKeyboardController {
                    override fun show() {
                        // Deliberately nothing: no IME in Phone.
                    }

                    override fun hide() {
                        realKeyboard?.hide()
                    }
                }
            }
            CompositionLocalProvider(
                LocalSoftwareKeyboardController provides dialpadKeyboard,
                LocalTextSelectionColors provides TextSelectionColors(
                    handleColor = cursorColor,
                    backgroundColor = cursorColor.copy(alpha = 0.35f)
                )
            ) {
            androidx.compose.foundation.text.BasicTextField(
                value = androidx.compose.ui.text.input.TextFieldValue(
                    text = number,
                    selection = androidx.compose.ui.text.TextRange(
                        input.start, input.end
                    )
                ),
                onValueChange = { next ->
                    // Real edits (hardware typing, system paste/cut)
                    // and cursor/selection moves alike, filtered to
                    // dialable characters with the cursor remapped.
                    input = DialpadInput.applyEdit(
                        next.text, next.selection.start, next.selection.end
                    )
                },
                readOnly = false,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone
                ),
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = if (number.length > 12) 24.sp else 32.sp,
                    fontWeight = FontWeight.Light,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(cursorColor),
                visualTransformation = remember(formatted) {
                    androidx.compose.ui.text.input.VisualTransformation {
                        androidx.compose.ui.text.input.TransformedText(
                            androidx.compose.ui.text.AnnotatedString(formatted.text),
                            object : androidx.compose.ui.text.input.OffsetMapping {
                                override fun originalToTransformed(offset: Int) =
                                    formatted.toDisplay(offset)
                                override fun transformedToOriginal(offset: Int) =
                                    formatted.toRaw(offset)
                            }
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 52.dp, vertical = 2.dp)
                    .align(Alignment.Center)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    // Item 2, layer 3: gaining focus hides any IME
                    // left over from another tab. Hiding never clears
                    // focus, so the cursor keeps blinking.
                    .onFocusChanged { if (it.isFocused) hideSystemKeyboard() }
                    .focusRequester(entryFocus)
                    .semantics {
                        contentDescription =
                            context.getString(R.string.phone_entry_description)
                    }
            )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(48.dp)
                    .combinedClickable(
                        onClick = {
                            input = DialpadInput.delete(input)
                            refocusEntry()
                        },
                        onLongClick = {
                            input = DialpadInput.clear()
                            refocusEntry()
                        }
                    )
                    .semantics {
                        contentDescription =
                            context.getString(R.string.delete_digit)
                        onLongClick(
                            context.getString(R.string.phone_entry_clear_all)
                        ) {
                            input = DialpadInput.clear()
                            true
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "\u232b",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (number.isEmpty()) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        // Copy / select-all / paste for the entry (item 14): copy takes
        // the selection (or the whole number), paste inserts the
        // clipboard at the cursor replacing any selection. Item 12:
        // the row can be hidden in Settings; system long-press
        // selection on the field itself keeps working either way.
        if (number.isNotEmpty() && settings.showDialpadEditToolbar) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.AssistChip(
                    onClick = {
                        val text = if (input.hasSelection) {
                            number.substring(input.start, input.end)
                        } else {
                            number
                        }
                        com.lephono.bisto.platform.Share.copy(context, text)
                        message = context.getString(R.string.copied)
                        refocusEntry()
                    },
                    label = { Text(stringResource(R.string.copy)) }
                )
                Spacer(Modifier.size(8.dp))
                androidx.compose.material3.AssistChip(
                    onClick = {
                        input = DialpadInput.selectAll(input)
                        refocusEntry()
                    },
                    label = { Text(stringResource(R.string.dialer_select_all)) }
                )
                Spacer(Modifier.size(8.dp))
                androidx.compose.material3.AssistChip(
                    onClick = {
                        val clip = try {
                            val cm = context.getSystemService(
                                android.content.ClipboardManager::class.java
                            )
                            cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.text?.toString()
                        } catch (t: Throwable) {
                            null
                        }
                        val clean = DialpadInput.sanitizedPaste(clip)
                        if (clean.isNotEmpty()) {
                            input = DialpadInput.insert(input, clean)
                        }
                        refocusEntry()
                    },
                    label = { Text(stringResource(R.string.dialer_paste)) }
                )
            }
        }

        if (number.isNotBlank() &&
            com.lephono.bisto.data.BlocklistRepo.matches(number, blockedNow)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) { BlockedLabel() }
        }

        if (!pasted && number.isEmpty() && clipNumber != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.AssistChip(
                    onClick = {
                        input = DialpadInput.insert(
                            input, DialpadInput.sanitizedPaste(clipNumber)
                        )
                        pasted = true
                    },
                    label = { Text(stringResource(R.string.paste_number)) }
                )
            }
        }

        if (message != null) {
            Text(
                text = message ?: "",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        // Fast reconnect: one tap redials the last call on the SIM it used.
        val reconnect = lastCall
        if (settings.reconnectPrompt && number.isEmpty() && reconnect != null &&
            reconnect.number.isNotBlank()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.AssistChip(
                    onClick = {
                        onCallNumberOnLine(
                            reconnect.number,
                            reconnect.subId.takeIf { it >= 0 }
                        )
                    },
                    leadingIcon = {
                        Icon(
                            lephonoActionIcon("call"),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            listOf(
                                stringResource(R.string.recall),
                                reconnect.name.takeIf { it.isNotBlank() }
                                    ?: Phones.format(reconnect.number),
                                reconnect.simLabel
                            ).filter { it.isNotBlank() }.joinToString(" · "),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                if (com.lephono.bisto.data.BlocklistRepo
                        .matches(reconnect.number, blockedNow)
                ) {
                    Spacer(Modifier.size(8.dp))
                    BlockedLabel()
                }
            }
        }

        DialpadGrid(
            keys = keys,
            useArabicDigits = useArabicDigits,
            onDigit = {
                input = DialpadInput.insert(input, it)
                refocusEntry()
            },
            onLongZero = {
                input = DialpadInput.insert(input, "+")
                refocusEntry()
            },
            onLongDigit = { d ->
                if (settings.featureEnabled(
                        com.lephono.bisto.core.Settings.FEATURE_SPEED_DIAL
                    )
                ) {
                    runSpeedDial(d)
                }
                refocusEntry()
            }
        )

        // Bottom row: lock | call | SIM selector. Forced LTR like the grid,
        // and the side slots carry equal weight so the call button stays
        // centred whether or not the selector is shown (single SIM: hidden,
        // the empty slot keeps the layout balanced).
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Row {
                    // 1.9.28 item 1: no vault entry while its toggle is off.
                    if (settings.featureEnabled(
                            com.lephono.bisto.core.Settings.FEATURE_CODES_VAULT
                        )
                    ) IconButton(onClick = onOpenCodes) {
                        Icon(
                            lephonoActionIcon("lock"),
                            contentDescription = stringResource(R.string.important_codes)
                        )
                    }
                    IconButton(onClick = { showPhoneHistory = true }) {
                        Icon(
                            lephonoActionIcon("list"),
                            contentDescription = stringResource(R.string.phone_history)
                        )
                    }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .combinedClickable(
                            onClick = {
                                if (number.isBlank()) return@combinedClickable
                                val code = Phones.ussdCode(number)
                                when {
                                    code != null -> startUssd(code)
                                    Phones.isCode(number) -> {
                                        // Half-typed code: never voice-dial its digits.
                                        message =
                                            context.getString(R.string.ussd_incomplete)
                                    }
                                    else -> onCallNumberOnLine(number, effectiveSubId)
                                }
                            },
                            onLongClick = {
                                input = DialpadInput.delete(input)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        lephonoActionIcon("call"),
                        contentDescription = stringResource(R.string.call),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (lines.size > 1) {
                        SimSelector(
                            simColors = settings.simColors,
                            lines = lines,
                            selectedSubId = effectiveSubId,
                            defaultSubId = remember(lines) { Lines.defaultSubId(context) },
                            onSelect = { selectSim(it) }
                        )
                    } else {
                        Spacer(Modifier.size(width = 88.dp, height = 52.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    ussdDialog?.let { dialog ->
        UssdDialogView(
            dialog = dialog,
            onDismiss = {
                ussdSession += 1
                ussdDialog = null
            },
            onReply = { reply ->
                runUssd(
                    reply, dialog.originalCode, isReply = true,
                    subId = ussdSubId ?: effectiveSubId
                )
            },
            onOpenSystemDialer = {
                ussdSession += 1
                ussdDialog = null
                Ussd.openInSystemDialer(
                    context, dialog.originalCode,
                    ussdSubId ?: effectiveSubId
                )
            },
            simLines = lines,
            onChooseSim = { subId ->
                runUssd(
                    dialog.originalCode, dialog.originalCode,
                    isReply = false, subId = subId
                )
            },
            // Dual SIM: a code that fails on the picked line often works on
            // the other carrier, so offer a one-tap retry there (and make it
            // the dialpad's line, since that is evidently the right one).
            retryOtherSimLabel = if (
                dialog is UssdDialog.Failed && !dialog.handedOff &&
                dialog.diagnosis?.canRetryOtherSim != false && lines.size > 1
            ) {
                lines.firstOrNull { it.subId != effectiveSubId }?.let { other ->
                    // Batch 5 identity name, not just the carrier label.
                    val badge = Lines.badgeFor(context, other)
                    badge.shortLabel + " · " + badge.label
                }
            } else {
                null
            },
            retryOtherSimBadge = if (
                dialog is UssdDialog.Failed && !dialog.handedOff &&
                dialog.diagnosis?.canRetryOtherSim != false && lines.size > 1
            ) {
                lines.firstOrNull { it.subId != effectiveSubId }
                    ?.let { Lines.badgeFor(context, it) }
            } else {
                null
            },
            onRetryOtherSim = {
                val other = lines.firstOrNull { it.subId != effectiveSubId }
                if (other != null) {
                    selectSim(other.subId)
                    runUssd(
                        dialog.originalCode, dialog.originalCode,
                        isReply = false, subId = other.subId
                    )
                }
            }
        )
    }

    if (showPhoneHistory) {
        PhoneHistoryDialog(
            model = model,
            onDismiss = { showPhoneHistory = false },
            onRestore = { text ->
                // Restore into the entry only: never dial, never re-run.
                setNumber(text)
                showPhoneHistory = false
            }
        )
    }
}

/**
 * Phone History: calls and USSD attempts merged newest-first (blocked
 * numbers excluded). Tapping an entry restores its number/code into the
 * dialpad entry and nothing more — no call is placed, no code re-runs.
 */
@Composable
private fun PhoneHistoryDialog(
    model: AppModel,
    onDismiss: () -> Unit,
    onRestore: (String) -> Unit
) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var historyExpanded by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(true)
    }
    val calls = model.calls.collectAsState().value
    val blocked = model.blocked.collectAsState().value
    val ussd = remember(tick) { UssdHistoryStore.all(context) }
    val entries = remember(calls, ussd, blocked) {
        PhoneHistory.merged(calls, ussd, blocked)
    }
    val timeFormat = remember {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.phone_history)) },
        text = {
            Column {
            HistoryToggleHeader(
                title = stringResource(R.string.phone_history),
                expanded = historyExpanded,
                onToggle = { historyExpanded = !historyExpanded }
            )
            if (!historyExpanded) {
                // Closed by one click on the header.
            } else if (entries.isEmpty()) {
                Text(stringResource(R.string.phone_history_empty))
            } else {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        stringResource(R.string.phone_history_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    entries.forEach { entry ->
                        val title: String
                        val subtitle: String
                        when (entry) {
                            is PhoneHistory.Entry.Call -> {
                                val call = entry.call
                                title = model.nameFor(call.number, call.name)
                                    ?: Phones.format(call.number)
                                subtitle = listOf(
                                    stringResource(R.string.phone_history_call),
                                    Phones.format(call.number),
                                    timeFormat.format(java.util.Date(call.date))
                                ).joinToString(" \u00b7 ")
                            }
                            is PhoneHistory.Entry.Ussd -> {
                                val attempt = entry.attempt
                                title = attempt.code
                                subtitle = listOf(
                                    stringResource(R.string.phone_history_ussd),
                                    attempt.simLabel,
                                    timeFormat.format(
                                        java.util.Date(attempt.timeMillis)
                                    ),
                                    attempt.result
                                ).filter { it.isNotBlank() }
                                    .joinToString(" \u00b7 ")
                            }
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onRestore(entry.restoreText) }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
        dismissButton = {
            if (ussd.isNotEmpty()) {
                androidx.compose.material3.TextButton(onClick = {
                    UssdHistoryStore.clear(context)
                    tick++
                }) {
                    Text(stringResource(R.string.ussd_clear_history))
                }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialKey(
    digit: String,
    letters: String,
    useArabicDigits: Boolean,
    modifier: Modifier = Modifier,
    onDigit: (String) -> Unit,
    onLongZero: () -> Unit,
    onLongDigit: (String) -> Unit
) {
    Box(
        modifier = modifier
            .padding(4.dp)
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = { onDigit(digit) },
                onLongClick = { if (digit == "0") onLongZero() else onLongDigit(digit) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (useArabicDigits) toArabicDigits(digit) else digit,
                fontSize = 24.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (letters.isNotEmpty()) {
                Text(
                    letters,
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * The grid is forced LTR on purpose: a dialpad that mirrors to 3-2-1 under an Arabic UI
 * reads as broken. Everything else on the screen keeps the language's direction.
 */
@Composable
private fun DialpadGrid(
    keys: List<Pair<String, String>>,
    useArabicDigits: Boolean,
    onDigit: (String) -> Unit,
    onLongZero: () -> Unit,
    onLongDigit: (String) -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            var index = 0
            for (row in 0 until 4) {
                Row(Modifier.fillMaxWidth()) {
                    for (col in 0 until 3) {
                        val key = keys[index]
                        index++
                        DialKey(
                            digit = key.first,
                            letters = key.second,
                            useArabicDigits = useArabicDigits,
                            modifier = Modifier.weight(1f),
                            onDigit = onDigit,
                            onLongZero = onLongZero,
                            onLongDigit = onLongDigit
                        )
                    }
                }
            }
        }
    }
}

/**
 * The role card sits at the top of the Phone tab, not inside Settings, because a dialer
 * that cannot become the dialer is the one thing a person needs to see first.
 */
@Composable
private fun RoleCard(
    available: Boolean,
    showDiag: Boolean,
    onToggleDiag: () -> Unit,
    onRequestRole: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    androidx.compose.material3.Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.role_card_title),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                stringResource(R.string.role_card_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = onRequestRole) {
                    Text(stringResource(R.string.role_request))
                }
                androidx.compose.material3.TextButton(onClick = onOpenSettings) {
                    Text(stringResource(R.string.role_open_settings))
                }
            }
            Text(
                stringResource(R.string.diag_check),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable { onToggleDiag() }
                    .padding(top = 6.dp)
            )
            if (showDiag) {
                val report = com.lephono.bisto.platform.Role.diagnose(context)
                Text(
                    stringResource(R.string.diag_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                RoleLine(R.string.diag_available, report.available)
                RoleLine(R.string.diag_handles_dial, report.handlesDial)
                RoleLine(R.string.diag_incall, report.hasInCallService)
                RoleLine(R.string.diag_call_perm, report.callPermission)
                RoleLine(R.string.diag_phone_state, report.phoneStatePermission)
                RoleLine(R.string.diag_call_log, report.callLogPermission)
                if (!available) {
                    Text(
                        stringResource(R.string.role_not_available),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun RoleLine(label: Int, ok: Boolean) {
    Text(
        text = (if (ok) "\u2713 " else "\u2717 ") + stringResource(label),
        style = MaterialTheme.typography.bodySmall,
        color = if (ok) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.error
    )
}

/**
 * The SIM selector beside the call button. Tap cycles Auto -> SIM 1 -> SIM 2
 * (-> SIM 3 …) -> Auto; long-press opens a menu with each line's name and
 * number. Only shown with more than one line; the caller keeps an empty
 * slot of the same size otherwise so the call button stays centred.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SimSelector(
    lines: List<LineInfo>,
    simColors: Map<String, Int> = emptyMap(),
    selectedSubId: Int?,
    defaultSubId: Int,
    onSelect: (Int?) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val selected = lines.firstOrNull { it.subId == selectedSubId }
    val defaultLine = lines.firstOrNull { it.subId == defaultSubId }
    // Batch 5: pill shows the SIM identity badge (shape/colour/name).
    val badges = remember(lines, simColors) {
        lines.associate { it.subId to Lines.badgeFor(context, it) }
    }
    // Line names themselves come from the subscription.
    val autoLabel = stringResource(R.string.sim_auto)
    val title = if (selected == null) autoLabel else Lines.shortLabelForSlot(selected.slot)
    val selectorDesc = stringResource(R.string.sim_selector_desc, title)
    val subtitle = selected?.let { badges[it.subId]?.label } ?: defaultLine?.let { badges[it.subId]?.label } ?: ""

    Box {
        Column(
            modifier = Modifier
                .width(88.dp)
                .height(52.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(26.dp)
                )
                .combinedClickable(
                    onClick = {
                        onSelect(Phones.nextSimSelection(selectedSubId, lines.map { it.subId }))
                    },
                    onLongClick = { menuOpen = true }
                )
                .semantics {
                    contentDescription = selectorDesc
                }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                com.lephono.bisto.ui.SimBadge(
                    selected?.let { badges[it.subId]?.shape } ?: "circle",
                    Color(selected?.let { badges[it.subId]?.colourArgb } ?: Lines.colourForSlot(-1)),
                    14.dp
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false }
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = {
                    Column {
                        Text(autoLabel)
                        if (defaultLine != null) {
                            Text(
                                Lines.shortLabelForSlot(defaultLine.slot) +
                                    " · " + (badges[defaultLine.subId]?.label ?: defaultLine.label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                leadingIcon = {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(Color(Lines.colourForSlot(-1)), CircleShape)
                    )
                },
                trailingIcon = { if (selected == null) Text("✓") },
                onClick = {
                    menuOpen = false
                    onSelect(null)
                }
            )
            lines.forEach { line ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                Lines.shortLabelForSlot(line.slot) + " · " +
                                    (badges[line.subId]?.label ?: line.label),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (line.number.isNotBlank()) {
                                Text(
                                    Phones.format(line.number),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        com.lephono.bisto.ui.SimBadge(
                            badges[line.subId]?.shape ?: "circle",
                            Color(badges[line.subId]?.colourArgb ?: Lines.colourForSlot(line.slot)),
                            16.dp
                        )
                    },
                    trailingIcon = { if (selected?.subId == line.subId) Text("✓") },
                    onClick = {
                        menuOpen = false
                        onSelect(line.subId)
                    }
                )
            }
        }
    }
}

/** USSD progress / answer / failure, shown over the dialpad. */
private sealed class UssdDialog {
    /** The code the owner originally dialled; the fallback re-runs this one. */
    abstract val originalCode: String

    data class Running(val code: String, override val originalCode: String) : UssdDialog()
    data class Response(override val originalCode: String, val text: String) : UssdDialog()

    /** Auto SIM with no reliable choice: pick a line, then it runs. */
    data class ChooseSim(override val originalCode: String) : UssdDialog()
    data class Failed(
        override val originalCode: String,
        val message: String,
        val diagnosis: UssdDiagnosis? = null,
        /** Already handed to the system dialer; offer no further actions. */
        val handedOff: Boolean = false
    ) : UssdDialog()
}

@Composable
private fun UssdDialogView(
    dialog: UssdDialog,
    onDismiss: () -> Unit,
    onReply: (String) -> Unit,
    onOpenSystemDialer: () -> Unit,
    retryOtherSimLabel: String? = null,
    retryOtherSimBadge: Lines.LineBadge? = null,
    onRetryOtherSim: () -> Unit = {},
    simLines: List<LineInfo> = emptyList(),
    onChooseSim: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    when (dialog) {
        // 1.9.26 item 1.5: Auto + several lines + no reliable choice.
        // Same badge rows as the call SIM picker; tapping a line runs
        // the code on that subscription via sendUssdRequest.
        is UssdDialog.ChooseSim -> androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.ussd_choose_sim_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ussd_choose_sim_body))
                    simLines.forEach { line ->
                        val badge = Lines.badgeFor(context, line)
                        androidx.compose.material3.OutlinedButton(
                            onClick = { onChooseSim(line.subId) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            com.lephono.bisto.ui.SimBadge(
                                badge.shape, Color(badge.colourArgb), 16.dp
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(badge.shortLabel + " · " + badge.label)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
        is UssdDialog.Running -> androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.kind_ussd) + "  " + dialog.code) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(24.dp)
                    )
                    Text(stringResource(R.string.ussd_running))
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )

        is UssdDialog.Response -> {
            var reply by remember(dialog.originalCode, dialog.text) { mutableStateOf("") }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.kind_ussd) + "  " + dialog.originalCode) },
                text = {
                    Column {
                        Text(
                            dialog.text,
                            modifier = Modifier
                                .heightIn(max = 240.dp)
                                .verticalScroll(rememberScrollState())
                        )
                        Spacer(Modifier.size(12.dp))
                        // A menu answer goes out as a new single-shot request
                        // (see Ussd.sendReply); the system-dialer button below
                        // is the reliable path when a carrier will not take it.
                        androidx.compose.material3.OutlinedTextField(
                            value = reply,
                            onValueChange = { reply = it },
                            label = { Text(stringResource(R.string.reply)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        // Honest limit (spec §8): Android's public USSD API
                        // is single-shot, so a menu reply is a new request,
                        // not a continued session. The system dialer's
                        // privileged session walks menus properly.
                        Text(
                            stringResource(R.string.b6_ussd_session_limit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        androidx.compose.material3.TextButton(onClick = onOpenSystemDialer) {
                            Text(stringResource(R.string.open_system_dialer))
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.Button(
                        onClick = { onReply(reply.trim()) },
                        enabled = reply.isNotBlank()
                    ) {
                        Text(stringResource(R.string.send))
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
            )
        }

        is UssdDialog.Failed -> androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.kind_ussd) + "  " + dialog.originalCode) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dialog.message)
                    if (dialog.diagnosis?.problem in setOf(
                            UssdProblem.CARRIER_REJECTED,
                            UssdProblem.EMPTY_RESPONSE,
                            UssdProblem.TIMED_OUT,
                            UssdProblem.UNKNOWN
                        )
                    ) {
                        Text(
                            stringResource(R.string.b6_ussd_session_limit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (retryOtherSimLabel != null) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = onRetryOtherSim
                        ) {
                            if (retryOtherSimBadge != null) {
                                com.lephono.bisto.ui.SimBadge(
                                    retryOtherSimBadge.shape,
                                    Color(retryOtherSimBadge.colourArgb),
                                    16.dp
                                )
                                Spacer(Modifier.size(8.dp))
                            }
                            Text(
                                stringResource(
                                    R.string.ussd_retry_other_sim, retryOtherSimLabel
                                )
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (!dialog.handedOff &&
                    dialog.diagnosis?.canOpenSystemDialer != false
                ) {
                    androidx.compose.material3.Button(onClick = onOpenSystemDialer) {
                        Text(stringResource(R.string.open_system_dialer))
                    }
                } else {
                    androidx.compose.material3.Button(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
            },
            dismissButton = {
                if (!dialog.handedOff &&
                    dialog.diagnosis?.canOpenSystemDialer != false
                ) {
                    androidx.compose.material3.TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }
}
