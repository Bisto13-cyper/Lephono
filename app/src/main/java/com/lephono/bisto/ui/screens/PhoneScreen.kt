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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.ui.toArabicDigits
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.Ussd
import androidx.compose.ui.res.stringResource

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
    var number by rememberSaveable(initialNumber) { mutableStateOf(initialNumber) }
    val lines = model.lines.collectAsState().value
    var selectedSubId by rememberSaveable { mutableStateOf<Int?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var showDiag by remember { mutableStateOf(false) }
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

    val results: List<Contact> = remember(number, contacts) {
        if (number.length >= 2) Search.contacts(contacts, number).take(8) else emptyList()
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

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 20.dp)
        ) {
            if (results.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(results, key = { it.id }) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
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
                                Text(c.initials, style = MaterialTheme.typography.labelLarge)
                            }
                            Spacer(Modifier.size(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    Phones.format(c.primary?.number ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                c.primary?.let { onCallNumber(it.number) }
                            }) {
                                Icon(Icons.Filled.Call, contentDescription = null)
                            }
                        }
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (number.isEmpty()) stringResource(R.string.t9_hint)
                        else if (number.length < 2) stringResource(R.string.dialpad_hint)
                        else stringResource(R.string.t9_no_results),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        }

        Text(
            text = if (useArabicDigits) toArabicDigits(Phones.format(number)) else Phones.format(number),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            textAlign = TextAlign.Center,
            fontSize = if (number.length > 12) 24.sp else 32.sp,
            fontWeight = FontWeight.Light,
            maxLines = 1
        )

        if (!pasted && number.isEmpty() && clipNumber != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                androidx.compose.material3.AssistChip(
                    onClick = {
                        number = Phones.digits(clipNumber)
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

        if (lines.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = selectedSubId == null,
                    onClick = { selectedSubId = null },
                    label = { Text("SIM: Auto") }
                )
                lines.forEach { line ->
                    androidx.compose.material3.FilterChip(
                        selected = selectedSubId == line.subId,
                        onClick = { selectedSubId = line.subId },
                        label = { Text("SIM ${line.slot + 1} · " + line.label) }
                    )
                }
            }
        }

        DialpadGrid(
            keys = keys,
            useArabicDigits = useArabicDigits,
            onDigit = { number = number + it },
            onLongZero = { number = number + "+" },
            onLongDigit = { d ->
                val target = if (d == "1") (speedDial["1"] ?: voicemail) else speedDial[d]
                if (target.isNullOrBlank()) {
                    message = context.getString(R.string.speed_dial_unset, d)
                } else {
                    onCallNumber(target)
                }
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onOpenCodes) {
                Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.important_codes))
            }
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .combinedClickable(
                        onClick = {
                            if (number.isBlank()) return@combinedClickable
                            if (Phones.isCode(number)) {
                                Ussd.send(context, number) { response ->
                                    message = if (response.isNullOrBlank())
                                        context.getString(R.string.ussd_failed)
                                    else response
                                }
                            } else {
                                onCallNumberOnLine(number, selectedSubId)
                            }
                        },
                        onLongClick = {
                            if (number.isNotEmpty()) {
                                number = number.dropLast(1)
                            }
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Call,
                    contentDescription = stringResource(R.string.call),
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            IconButton(onClick = { if (number.isNotEmpty()) number = number.dropLast(1) }) {
                Text(
                    "⌫",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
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
