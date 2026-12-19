package com.lephono.bisto.ui.screens

import androidx.compose.foundation.layout.imePadding

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
    onCallNumber: (String) -> Unit
) {
    val context = LocalContext.current
    val contacts = model.contacts.collectAsState().value
    var number by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val isArabic = LocalConfiguration.current.locales[0].language == "ar"
    val keys = if (isArabic) KEYS_AR else KEYS

    val results: List<Contact> = remember(number, contacts) {
        if (number.length >= 2) Search.contacts(contacts, number).take(8) else emptyList()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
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

        DialpadGrid(
            keys = keys,
            onDigit = { number = number + it },
            onLongZero = { number = number + "+" }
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
                                onCallNumber(number)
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
    modifier: Modifier = Modifier,
    onDigit: (String) -> Unit,
    onLongZero: () -> Unit
) {
    Box(
        modifier = modifier
            .padding(4.dp)
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = { onDigit(digit) },
                onLongClick = { if (digit == "0") onLongZero() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(digit, fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurface)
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
    onDigit: (String) -> Unit,
    onLongZero: () -> Unit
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
                            modifier = Modifier.weight(1f),
                            onDigit = onDigit,
                            onLongZero = onLongZero
                        )
                    }
                }
            }
        }
    }
}
