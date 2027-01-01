package com.lephono.bisto.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.ConversationExportCore
import com.lephono.bisto.data.ConversationExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Conversation export dialog (#21, 1.9.28): TXT or PDF, saved through
 * the system document picker or shared. Chronological, direction
 * labelled (see core.ConversationExportCore).
 */
@Composable
fun ConversationExportDialog(
    threadId: Long,
    title: String,
    address: String,
    onDismiss: () -> Unit,
    onResult: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(ConversationExport.Format.TXT) }
    var busy by remember { mutableStateOf(false) }

    fun buildLines(): List<String>? {
        val loaded = ConversationExport.load(context, threadId)
        val stamp = SimpleDateFormat(
            "yyyy-MM-dd HH:mm", Locale.getDefault()
        )
        val labels = ConversationExportCore.Labels(
            title = context.getString(
                R.string.i28e_export_title,
                title.ifBlank { address }, address
            ),
            exportedAt = context.getString(
                R.string.i28e_export_exported_at,
                stamp.format(Date())
            ),
            messageCount = context.getString(
                R.string.i28e_export_count, loaded.messages.size
            ),
            incoming = title.ifBlank { address },
            outgoing = context.getString(R.string.i28e_export_me),
            draft = context.getString(R.string.i28e_export_draft),
            failed = context.getString(R.string.i28e_export_failed),
            truncatedNote = context.getString(
                R.string.i28e_export_truncated,
                ConversationExport.MAX_MESSAGES
            )
        )
        return ConversationExportCore.lines(
            loaded.messages, labels,
            formatTime = { stamp.format(Date(it)) },
            truncated = loaded.truncated
        )
    }

    val stem = ConversationExportCore.fileStem(title, address)
    // Two launchers because CreateDocument's MIME type is fixed per
    // contract instance.
    val txtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val lines = buildLines()
                lines != null && ConversationExport.writeTo(
                    context, uri, ConversationExport.Format.TXT, lines
                )
            }
            busy = false
            onResult(ok)
            if (ok) onDismiss()
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val lines = buildLines()
                lines != null && ConversationExport.writeTo(
                    context, uri, ConversationExport.Format.PDF, lines
                )
            }
            busy = false
            onResult(ok)
            if (ok) onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28e_export_dialog_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.i28e_export_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = format == ConversationExport.Format.TXT,
                        onClick = { format = ConversationExport.Format.TXT },
                        label = { Text(stringResource(R.string.i28e_export_txt)) }
                    )
                    FilterChip(
                        selected = format == ConversationExport.Format.PDF,
                        onClick = { format = ConversationExport.Format.PDF },
                        label = { Text(stringResource(R.string.i28e_export_pdf)) }
                    )
                }
                Spacer(Modifier.size(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            val name = "$stem.${format.extension}"
                            if (format == ConversationExport.Format.TXT) {
                                txtLauncher.launch(name)
                            } else {
                                pdfLauncher.launch(name)
                            }
                        }
                    ) { Text(stringResource(R.string.i28e_export_save)) }
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                val lines = withContext(Dispatchers.IO) {
                                    buildLines()
                                }
                                val ok = lines != null &&
                                    ConversationExport.share(
                                        context, format, stem, lines,
                                        context.getString(
                                            R.string
                                                .i28e_export_dialog_title
                                        )
                                    )
                                busy = false
                                onResult(ok)
                                if (ok) onDismiss()
                            }
                        }
                    ) { Text(stringResource(R.string.i28e_export_share)) }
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
