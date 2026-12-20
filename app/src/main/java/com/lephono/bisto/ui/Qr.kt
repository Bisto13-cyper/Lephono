package com.lephono.bisto.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.lephono.bisto.R

/**
 * QR contact sharing (the contact's vCard as a QR code another phone can scan).
 *
 * COORDINATOR WIRING: this needs the ZXing core dependency, which was not in
 * the version catalog when this was written. Add to gradle/libs.versions.toml:
 *   zxing = "3.5.3"                                                    [versions]
 *   zxing-core = { group = "com.google.zxing", name = "core", version.ref = "zxing" }
 * and to app/build.gradle.kts dependencies:
 *   implementation(libs.zxing.core)
 * Until then this file will not compile. No camera/scanner side is included:
 * the other phone scans with whatever it already has.
 */
object Qr {

    /** Null when the text is too long for a QR code at this error level. */
    fun bitmap(text: String, sizePx: Int = 720): Bitmap? {
        if (text.isBlank()) return null
        return try {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val matrix = MultiFormatWriter().encode(
                text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints
            )
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                for (x in 0 until sizePx) {
                    pixels[y * sizePx + x] =
                        if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        } catch (t: Throwable) {
            null
        }
    }
}

@Composable
fun ContactQrDialog(name: String, vcard: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val bitmap = remember(vcard) { Qr.bitmap(vcard) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (bitmap != null) {
                    // Always black on white, whatever the app theme: scanners
                    // (and dark mode) do not mix.
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.qr_code),
                        modifier = Modifier
                            .size(240.dp)
                            .background(Color.White)
                            .padding(8.dp)
                    )
                    Spacer(Modifier.size(10.dp))
                    Text(
                        stringResource(R.string.qr_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        stringResource(R.string.qr_too_long),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/x-vcard"
                    putExtra(Intent.EXTRA_TEXT, vcard)
                    putExtra(Intent.EXTRA_SUBJECT, name)
                }
                try {
                    context.startActivity(Intent.createChooser(send, name))
                } catch (t: Throwable) {
                }
            }) { Text(stringResource(R.string.share_contact)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}
