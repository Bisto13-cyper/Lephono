package com.lephono.bisto.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.QrImport
import com.lephono.bisto.data.VCard
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Item 16 (1.9.28): QR scan import dialog. The CAMERA permission is
 * requested only when the owner taps Scan (never at app start or on
 * opening this dialog); capture itself is the system camera intent
 * writing to a cache file, with a picked-image fallback that needs
 * no permission. A decoded contact is previewed in full before any
 * save; a non-contact code and an unreadable image are reported as
 * exactly that.
 *
 * COORDINATOR / MANIFEST: this needs the CAMERA permission declared
 * (returned as a snippet with this slice) plus
 * `<uses-feature android:name="android.hardware.camera"
 * android:required="false" />` so camera-less devices still install.
 */
@Composable
fun QrScanImportDialog(
    onImported: (lookupKey: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<VCard.Parsed?>(null) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }

    fun handleScan(uri: Uri?) {
        if (uri == null) {
            busy = false
            return
        }
        busy = true
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                QrImport.scanUri(context, uri)
            }
            busy = false
            when (result) {
                is QrImport.ScanResult.Contact -> preview = result.parsed
                is QrImport.ScanResult.NotContact -> message =
                    context.getString(
                        R.string.i28d_qr_not_contact,
                        result.text.take(120)
                    )
                QrImport.ScanResult.NoCode -> message =
                    context.getString(R.string.i28d_qr_no_code)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { taken ->
        handleScan(if (taken) captureUri else null)
    }
    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> handleScan(uri) }

    fun launchCamera() {
        try {
            val dir = File(context.cacheDir, "qr-scan").apply { mkdirs() }
            val file = File(dir, "scan-" + System.currentTimeMillis() + ".jpg")
            val uri = FileProvider.getUriForFile(
                context, context.packageName + ".fileprovider", file
            )
            captureUri = uri
            busy = true
            cameraLauncher.launch(uri)
        } catch (t: Throwable) {
            busy = false
            message = context.getString(R.string.i28d_qr_camera_failed)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            // Honest refusal; the image picker still works.
            message = context.getString(R.string.i28d_qr_permission_denied)
        }
    }

    val currentPreview = preview
    if (currentPreview != null) {
        AlertDialog(
            onDismissRequest = { if (!busy) preview = null },
            title = { Text(stringResource(R.string.i28d_qr_preview_title)) },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    PreviewLine(
                        stringResource(R.string.i28d_qr_field_name),
                        currentPreview.name
                    )
                    currentPreview.numbers.forEach { number ->
                        PreviewLine(
                            stringResource(R.string.i28d_qr_field_phone),
                            Phones.format(number)
                        )
                    }
                    currentPreview.emails.forEach { email ->
                        PreviewLine(
                            stringResource(R.string.i28d_qr_field_email),
                            email
                        )
                    }
                    PreviewLine(
                        stringResource(R.string.birthday),
                        birthdayLabel(currentPreview.birthday ?: "") ?: ""
                    )
                    PreviewLine(
                        stringResource(R.string.i28d_merge_field_company),
                        currentPreview.company
                    )
                    currentPreview.urls.forEach { url ->
                        PreviewLine(stringResource(R.string.links), url)
                    }
                    currentPreview.customFields.forEach { field ->
                        PreviewLine(field.label, field.value)
                    }
                    if (currentPreview.groups.isNotEmpty()) {
                        PreviewLine(
                            stringResource(R.string.i28d_qr_field_groups),
                            currentPreview.groups.joinToString(", ")
                        )
                    }
                    if (currentPreview.tags.isNotEmpty()) {
                        PreviewLine(
                            stringResource(R.string.i28d_qr_field_tags),
                            currentPreview.tags.joinToString(", ") { it.name }
                        )
                    }
                    PreviewLine(
                        stringResource(R.string.notes),
                        currentPreview.note
                    )
                    message?.let { text ->
                        Spacer(Modifier.size(10.dp))
                        Text(
                            text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            val lookupKey = withContext(Dispatchers.IO) {
                                QrImport.save(context, currentPreview)
                            }
                            busy = false
                            if (lookupKey != null) {
                                android.widget.Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.i28d_qr_saved,
                                        currentPreview.name
                                    ),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                                onImported(lookupKey)
                                onDismiss()
                            } else {
                                message = context.getString(
                                    R.string.i28d_qr_save_failed
                                )
                            }
                        }
                    }
                ) {
                    Text(
                        stringResource(
                            if (busy) {
                                R.string.i28d_qr_saving
                            } else {
                                R.string.i28d_qr_save_contact
                            }
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { preview = null }) {
                    Text(stringResource(R.string.back))
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.i28d_qr_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.i28d_qr_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                message?.let { text ->
                    Spacer(Modifier.size(12.dp))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.size(16.dp))
                Button(
                    enabled = !busy,
                    onClick = {
                        message = null
                        val granted = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            launchCamera()
                        } else {
                            // Only now, on the Scan tap, is the
                            // camera permission ever requested.
                            permissionLauncher.launch(
                                Manifest.permission.CAMERA
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(
                            if (busy) {
                                R.string.i28d_qr_scanning
                            } else {
                                R.string.i28d_qr_scan
                            }
                        )
                    )
                }
                Spacer(Modifier.size(8.dp))
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        message = null
                        try {
                            imageLauncher.launch(arrayOf("image/*"))
                        } catch (t: Throwable) {
                            message = context.getString(
                                R.string.i28d_qr_camera_failed
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.i28d_qr_pick_image))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun PreviewLine(label: String, value: String) {
    if (value.isBlank()) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.6f)
        )
    }
}
