package com.lephono.bisto.data

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.lephono.bisto.core.ConversationExportCore
import com.lephono.bisto.core.SmsMessage
import java.io.File
import java.io.OutputStream

/**
 * Conversation export writer (#21, 1.9.28): TXT and PDF from the same
 * [ConversationExportCore] lines, chronological with direction
 * labels. Saving goes through the system document picker (the
 * caller launches CreateDocument and hands the Uri here); sharing
 * writes to cache and shares via the existing FileProvider — the
 * file leaves the phone only where the owner sends it.
 *
 * PDF is rendered with the framework PdfDocument (no dependency, no
 * network): A4 pages, wrapped lines, page breaks between lines.
 * Android's text stack shapes Arabic/Hebrew correctly; mixed
 * bidirectional lines follow the platform bidi algorithm.
 */
object ConversationExport {

    enum class Format(val mimeType: String, val extension: String) {
        TXT("text/plain", "txt"),
        PDF("application/pdf", "pdf")
    }

    /** Cap so a huge thread cannot OOM the export; header says so. */
    const val MAX_MESSAGES = 20_000

    data class Loaded(
        val messages: List<SmsMessage>,
        val truncated: Boolean
    )

    /** All provider messages of a thread, oldest first. */
    fun load(context: Context, threadId: Long): Loaded {
        val rows = SmsRepo(context).messages(threadId, MAX_MESSAGES)
        return Loaded(rows, truncated = rows.size >= MAX_MESSAGES)
    }

    fun writeTo(
        context: Context,
        uri: Uri,
        format: Format,
        lines: List<String>
    ): Boolean = try {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: return false
        stream.use { write(it, format, lines) }
        true
    } catch (t: Throwable) {
        false
    }

    fun write(stream: OutputStream, format: Format, lines: List<String>) {
        when (format) {
            Format.TXT -> stream.write(
                (lines.joinToString("\n").trimEnd() + "\n")
                    .toByteArray(Charsets.UTF_8)
            )
            Format.PDF -> writePdf(stream, lines)
        }
        stream.flush()
    }

    /**
     * Write to cache and open the system share sheet. Returns false
     * when no app can receive it or the write failed.
     */
    fun share(
        context: Context,
        format: Format,
        fileStem: String,
        lines: List<String>,
        chooserTitle: String
    ): Boolean = try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "$fileStem.${format.extension}")
        file.outputStream().use { write(it, format, lines) }
        val uri = FileProvider.getUriForFile(
            context, context.packageName + ".fileprovider", file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, chooserTitle)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        true
    } catch (t: Throwable) {
        false
    }

    private fun writePdf(stream: OutputStream, lines: List<String>) {
        // A4 at 72dpi points, comfortable margins.
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            isFakeBoldText = true
        }
        val lineHeight = 15f
        val maxWidth = pageWidth - margin * 2

        // Wrap first so pagination counts real rendered lines.
        data class RenderLine(val text: String, val header: Boolean)
        val rendered = ArrayList<RenderLine>()
        for (line in lines) {
            val header = line.startsWith("[") && line.endsWith("]")
            val paint = if (header) headerPaint else textPaint
            if (line.isEmpty()) {
                rendered.add(RenderLine("", false))
                continue
            }
            var rest = line
            while (rest.isNotEmpty()) {
                val count = paint.breakText(rest, true, maxWidth, null)
                if (count <= 0) break
                // Prefer breaking at the last space inside the fit.
                var cut = count
                if (count < rest.length) {
                    val space = rest.lastIndexOf(' ', count)
                    if (space > count / 2) cut = space
                }
                rendered.add(RenderLine(rest.substring(0, cut).trimEnd(), header))
                rest = rest.substring(cut).trimStart()
            }
        }

        val document = PdfDocument()
        try {
            var pageNumber = 1
            var index = 0
            while (index < rendered.size || pageNumber == 1) {
                val page = document.startPage(
                    PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber)
                        .create()
                )
                val canvas = page.canvas
                var y = margin + lineHeight
                while (index < rendered.size &&
                    y <= pageHeight - margin
                ) {
                    val line = rendered[index]
                    if (line.text.isNotEmpty()) {
                        canvas.drawText(
                            line.text, margin, y,
                            if (line.header) headerPaint else textPaint
                        )
                    }
                    y += lineHeight
                    index++
                }
                document.finishPage(page)
                pageNumber++
                if (index >= rendered.size) break
            }
            document.writeTo(stream)
        } finally {
            document.close()
        }
    }
}
