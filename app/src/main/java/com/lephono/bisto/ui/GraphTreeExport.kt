package com.lephono.bisto.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.core.content.FileProvider
import com.lephono.bisto.R
import com.lephono.bisto.core.GraphExport
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Item 15 (1.9.28): export a Tree / Graph scene as a PNG image or a
 * PDF (Android PdfDocument). The scene is rendered from the layout
 * data, not screenshotted, so the whole tree/graph is in the file
 * however the canvas was panned/zoomed, and text stays vector-sharp
 * in the PDF. The owner chooses Save (system file picker) or Share;
 * nothing is written anywhere else. Share files live in cacheDir,
 * which the existing FileProvider already exposes.
 */
object GraphTreeExport {

    enum class Format(val mime: String, val extension: String) {
        PNG("image/png", "png"),
        PDF("application/pdf", "pdf")
    }

    /** Render [scene] as a PNG bitmap; null when the scene is empty. */
    fun bitmap(scene: GraphExport.Scene): Bitmap? {
        if (scene.isEmpty) return null
        val (width, height) = GraphExport.bitmapSize(scene)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawScene(canvas, scene, width.toFloat(), height.toFloat())
        return bitmap
    }

    /** Write [scene] in [format] to [out]; false on any failure. */
    fun write(scene: GraphExport.Scene, format: Format, out: OutputStream): Boolean {
        if (scene.isEmpty) return false
        return try {
            when (format) {
                Format.PNG -> {
                    val bitmap = bitmap(scene) ?: return false
                    val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    bitmap.recycle()
                    ok
                }
                Format.PDF -> {
                    val (pageWidth, pageHeight) = GraphExport.pdfPageSize(scene)
                    val document = PdfDocument()
                    try {
                        val page = document.startPage(
                            PdfDocument.PageInfo.Builder(
                                pageWidth, pageHeight, 1
                            ).create()
                        )
                        drawScene(
                            page.canvas, scene,
                            pageWidth.toFloat(), pageHeight.toFloat()
                        )
                        document.finishPage(page)
                        document.writeTo(out)
                        true
                    } finally {
                        document.close()
                    }
                }
            }
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * One drawing routine for bitmap and PDF page alike: white page,
     * title, connectors (arrowheads for directed graph edges, elbows
     * for tree child links), node discs with initials, title and
     * relation subtitle under each node. Fixed light palette on
     * purpose — an exported file must read the same in any viewer,
     * whatever the app theme was.
     */
    private fun drawScene(
        canvas: Canvas,
        scene: GraphExport.Scene,
        pageWidth: Float,
        pageHeight: Float
    ) {
        canvas.drawColor(AndroidColor.WHITE)
        val bounds = GraphExport.bounds(scene)
        val fit = GraphExport.fit(bounds, pageWidth, pageHeight)
        val unit = fit.scale

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(24, 28, 36)
            textSize = 22f
            isFakeBoldText = true
        }
        canvas.drawText(
            ellipsize(scene.title, titlePaint, pageWidth - 72f),
            36f, 52f, titlePaint
        )

        val byId = scene.nodes.associateBy { it.id }
        val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(91, 141, 239)
            strokeWidth = (2f * unit).coerceIn(1f, 4f)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(80, 88, 102)
            textSize = (13f * unit).coerceIn(9f, 26f)
            textAlign = Paint.Align.CENTER
        }
        for (edge in scene.edges) {
            val from = byId[edge.fromId] ?: continue
            val to = byId[edge.toId] ?: continue
            val x1 = fit.mapX(from.x)
            val y1 = fit.mapY(from.y)
            val x2 = fit.mapX(to.x)
            val y2 = fit.mapY(to.y)
            val radius = GraphExport.NODE_RADIUS * unit
            if (edge.elbow) {
                // Tree child connector: down from the parent, across
                // on a bus midway, into the top of the child disc.
                val busY = (y1 + y2) / 2f
                canvas.drawLine(x1, y1 + radius, x1, busY, edgePaint)
                canvas.drawLine(x1, busY, x2, busY, edgePaint)
                canvas.drawLine(x2, busY, x2, y2 - radius, edgePaint)
            } else {
                val angle = atan2(y2 - y1, x2 - x1)
                val startX = x1 + cos(angle) * radius
                val startY = y1 + sin(angle) * radius
                val endX = x2 - cos(angle) * (radius + 4f * unit)
                val endY = y2 - sin(angle) * (radius + 4f * unit)
                canvas.drawLine(startX, startY, endX, endY, edgePaint)
                if (edge.directed) {
                    val head = 11f * unit
                    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = edgePaint.color
                        style = Paint.Style.FILL
                    }
                    val path = android.graphics.Path().apply {
                        moveTo(endX, endY)
                        lineTo(
                            endX - cos(angle - 0.42f) * head,
                            endY - sin(angle - 0.42f) * head
                        )
                        lineTo(
                            endX - cos(angle + 0.42f) * head,
                            endY - sin(angle + 0.42f) * head
                        )
                        close()
                    }
                    canvas.drawPath(path, fill)
                }
            }
            if (edge.label.isNotBlank()) {
                val midX = (x1 + x2) / 2f
                val midY = (y1 + y2) / 2f
                val text = ellipsize(edge.label, labelPaint, 150f * unit)
                val half = labelPaint.measureText(text) / 2f + 6f
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AndroidColor.argb(235, 255, 255, 255)
                }
                canvas.drawRoundRect(
                    RectF(
                        midX - half, midY - labelPaint.textSize,
                        midX + half, midY + labelPaint.textSize * 0.45f
                    ),
                    8f, 8f, bg
                )
                canvas.drawText(text, midX, midY, labelPaint)
            }
        }

        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(91, 141, 239)
            style = Paint.Style.FILL
        }
        val initialsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = (24f * unit).coerceIn(14f, 48f)
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(24, 28, 36)
            textSize = (16f * unit).coerceIn(11f, 32f)
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(80, 88, 102)
            textSize = (13f * unit).coerceIn(9f, 26f)
            textAlign = Paint.Align.CENTER
        }
        for (node in scene.nodes) {
            val cx = fit.mapX(node.x)
            val cy = fit.mapY(node.y)
            val radius = GraphExport.NODE_RADIUS * unit
            canvas.drawCircle(cx, cy, radius, discPaint)
            val initials = node.title.trim()
                .split(Regex("\\s+")).filter { it.isNotEmpty() }
                .take(2).joinToString("") { it.take(1).uppercase() }
                .ifEmpty { "#" }
            val baseline = cy - (initialsPaint.descent() +
                initialsPaint.ascent()) / 2f
            canvas.drawText(initials, cx, baseline, initialsPaint)
            val labelWidth = GraphExport.LABEL_HALF_WIDTH * 2 * unit
            canvas.drawText(
                ellipsize(node.title, namePaint, labelWidth),
                cx, cy + radius + namePaint.textSize + 4f, namePaint
            )
            if (node.subtitle.isNotBlank()) {
                canvas.drawText(
                    ellipsize(node.subtitle, subPaint, labelWidth),
                    cx,
                    cy + radius + namePaint.textSize +
                        subPaint.textSize + 8f,
                    subPaint
                )
            }
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 &&
            paint.measureText(text.substring(0, end) + "…") > maxWidth
        ) {
            end--
        }
        return text.substring(0, end).trimEnd() + "…"
    }
}

/**
 * Export chooser: PNG/PDF x Save (picker) / Share (chooser). The
 * hosting screen supplies the current scene; [onDone] fires after a
 * successful save/share so it can toast/refresh.
 */
@Composable
fun GraphTreeExportDialog(
    scene: GraphExport.Scene,
    onDismiss: () -> Unit,
    onDone: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(GraphTreeExport.Format.PNG) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val fallback = stringResource(R.string.i28d_export_file_fallback)
    val fileName = GraphExport.fileStem(scene.title, fallback) +
        "." + format.extension

    fun toastFailed() {
        failed = true
        busy = false
    }

    // One launcher per format: a CreateDocument contract's mime is
    // fixed at registration and cannot follow the chip selection.
    fun handleSave(uri: Uri?, saveFormat: GraphTreeExport.Format) {
        if (uri == null) {
            busy = false
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        GraphTreeExport.write(scene, saveFormat, out)
                    } ?: false
                } catch (t: Throwable) {
                    false
                }
            }
            busy = false
            if (ok) {
                onDone()
                onDismiss()
            } else {
                toastFailed()
            }
        }
    }
    val savePngLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            GraphTreeExport.Format.PNG.mime
        )
    ) { uri -> handleSave(uri, GraphTreeExport.Format.PNG) }
    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            GraphTreeExport.Format.PDF.mime
        )
    ) { uri -> handleSave(uri, GraphTreeExport.Format.PDF) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.i28d_export_title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        R.string.i28d_export_body, scene.nodes.size
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(12.dp))
                Row {
                    FilterChip(
                        selected = format == GraphTreeExport.Format.PNG,
                        onClick = { format = GraphTreeExport.Format.PNG },
                        label = { Text(stringResource(R.string.i28d_export_png)) }
                    )
                    Spacer(Modifier.size(8.dp))
                    FilterChip(
                        selected = format == GraphTreeExport.Format.PDF,
                        onClick = { format = GraphTreeExport.Format.PDF },
                        label = { Text(stringResource(R.string.i28d_export_pdf)) }
                    )
                }
                if (failed) {
                    Spacer(Modifier.size(10.dp))
                    Text(
                        stringResource(R.string.i28d_export_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(
                    enabled = !busy && !scene.isEmpty,
                    onClick = {
                        failed = false
                        busy = true
                        try {
                            if (format == GraphTreeExport.Format.PDF) {
                                savePdfLauncher.launch(fileName)
                            } else {
                                savePngLauncher.launch(fileName)
                            }
                        } catch (t: Throwable) {
                            toastFailed()
                        }
                    }
                ) { Text(stringResource(R.string.i28d_export_save)) }
                TextButton(
                    enabled = !busy && !scene.isEmpty,
                    onClick = {
                        failed = false
                        busy = true
                        scope.launch {
                            val shared = withContext(Dispatchers.IO) {
                                shareScene(context, scene, format, fileName)
                            }
                            busy = false
                            if (shared) {
                                onDone()
                                onDismiss()
                            } else {
                                toastFailed()
                            }
                        }
                    }
                ) { Text(stringResource(R.string.i28d_export_share)) }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun shareScene(
    context: Context,
    scene: GraphExport.Scene,
    format: GraphTreeExport.Format,
    fileName: String
): Boolean {
    return try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        val written = FileOutputStream(file).use { out ->
            GraphTreeExport.write(scene, format, out)
        }
        if (!written) return false
        val uri = FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, scene.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, scene.title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    } catch (t: Throwable) {
        false
    }
}
