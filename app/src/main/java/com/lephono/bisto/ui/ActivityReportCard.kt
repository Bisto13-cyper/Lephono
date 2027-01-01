package com.lephono.bisto.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.ActivityReportCore
import com.lephono.bisto.data.ActivityReportStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Activity report card for Recent > Extras (#28, 1.9.28): free
 * every-N-days period, optional notification, stored reports.
 * Opening Extras reconciles (catches up elapsed periods) — the
 * periodic alarm does the same while the app is closed.
 */
@Composable
fun ActivityReportCard() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var config by remember {
        mutableStateOf(ActivityReportStore.config(context))
    }
    var daysText by remember {
        mutableStateOf(config.intervalDays.toString())
    }
    var expandedId by remember { mutableStateOf<String?>(null) }
    val reports = remember(tick) { ActivityReportStore.reports(context) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            ActivityReportStore.reconcile(context)
        }
        config = ActivityReportStore.config(context)
        daysText = config.intervalDays.toString()
        tick++
    }

    fun save(enabled: Boolean, days: Int, notify: Boolean) {
        config = ActivityReportStore.saveConfig(
            context, enabled, days, notify
        )
        daysText = config.intervalDays.toString()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.i28e_report_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        stringResource(R.string.i28e_report_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { enabled ->
                        save(
                            enabled,
                            daysText.toIntOrNull() ?: config.intervalDays,
                            config.notify
                        )
                    }
                )
            }
            if (config.enabled) {
                Spacer(Modifier.size(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = daysText,
                        onValueChange = { input ->
                            daysText = input.filter { it.isDigit() }.take(3)
                        },
                        label = {
                            Text(stringResource(R.string.i28e_report_every_days))
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = daysText.toIntOrNull() != null &&
                            daysText.toInt() in
                            ActivityReportCore.MIN_INTERVAL_DAYS..
                            ActivityReportCore.MAX_INTERVAL_DAYS &&
                            daysText.toInt() != config.intervalDays,
                        onClick = {
                            save(true, daysText.toInt(), config.notify)
                        }
                    ) { Text(stringResource(R.string.save)) }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(7, 10, 14, 30).forEach { days ->
                        FilterChip(
                            selected = config.intervalDays == days,
                            onClick = { save(true, days, config.notify) },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.i28e_report_days_chip, days
                                    )
                                )
                            }
                        )
                    }
                }
                Text(
                    stringResource(R.string.i28e_report_restart_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.i28e_report_notify),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = config.notify,
                        onCheckedChange = { notify ->
                            save(true, config.intervalDays, notify)
                        }
                    )
                }
                val nextDue = config.nextDueAt()
                if (nextDue > 0L) {
                    Text(
                        stringResource(
                            R.string.i28e_report_next,
                            Format.dayLabel(nextDue) + " " +
                                Format.time(nextDue)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row {
                TextButton(onClick = {
                    ActivityReportStore.runNow(context)
                    tick++
                }) { Text(stringResource(R.string.i28e_report_run_now)) }
            }
            if (reports.isEmpty()) {
                Text(
                    stringResource(R.string.i28e_report_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            reports.forEach { report ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            expandedId = if (expandedId == report.id) {
                                null
                            } else {
                                report.id
                            }
                        }
                        .padding(vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                Format.dayLabel(report.periodStart) +
                                    " – " +
                                    Format.dayLabel(report.periodEnd),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                stringResource(
                                    R.string.i28e_report_summary,
                                    report.callsTotal,
                                    report.messagesIncoming +
                                        report.messagesOutgoing
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            ActivityReportStore.deleteReport(
                                context, report.id
                            )
                            tick++
                        }) {
                            Icon(
                                lephonoActionIcon("delete"),
                                contentDescription = stringResource(
                                    R.string.delete
                                )
                            )
                        }
                    }
                    if (expandedId == report.id) {
                        ReportDetails(report)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportDetails(report: ActivityReportCore.Report) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(
            stringResource(
                R.string.i28e_report_calls_detail,
                report.callsIncoming,
                report.callsOutgoing,
                report.callsMissed
            ),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            stringResource(
                R.string.i28e_report_talk_time,
                Format.talkTime(report.talkSeconds)
            ),
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            stringResource(
                R.string.i28e_report_messages_detail,
                report.messagesIncoming,
                report.messagesOutgoing
            ),
            style = MaterialTheme.typography.bodySmall
        )
        if (report.topContacts.isNotEmpty()) {
            Spacer(Modifier.size(6.dp))
            Text(
                stringResource(R.string.i28e_report_top_contacts),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            report.topContacts.forEach { top ->
                Text(
                    stringResource(
                        R.string.i28e_report_top_line,
                        top.name.ifBlank { top.number },
                        top.calls,
                        top.messages,
                        Format.talkTime(top.talkSeconds)
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
