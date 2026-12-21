package com.lephono.bisto.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.lephono.bisto.R
import com.lephono.bisto.core.Links

/**
 * Open [raw] (a contact website / custom-field value, or a link tapped in a
 * message or note) with ACTION_VIEW so the browser or the owning app takes
 * it. [Links.normalize] adds https:// to bare hosts and refuses every
 * scheme outside its allowlist. Returns false (and toasts) when there is
 * nothing safe to open or no app handles it.
 */
fun openLink(context: Context, raw: String?): Boolean {
    val url = Links.normalize(raw)
    if (url == null) {
        toastLinkFailed(context)
        return false
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (t: Throwable) {
        toastLinkFailed(context)
        false
    }
}

private fun toastLinkFailed(context: Context) {
    try {
        Toast.makeText(
            context, context.getString(R.string.l19_open_link_failed),
            Toast.LENGTH_SHORT
        ).show()
    } catch (t: Throwable) {
    }
}

/**
 * Free text with its safe links underlined and tappable (message bubbles,
 * notes). Text without links renders exactly like a plain Text.
 */
@Composable
fun LinkifiedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalContentColor.current,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val context = LocalContext.current
    val found = remember(text) { Links.find(text) }
    if (found.isEmpty()) {
        androidx.compose.material3.Text(
            text = text, modifier = modifier, style = style, color = color,
            maxLines = maxLines, overflow = overflow
        )
        return
    }
    val annotated = remember(text, found, color, linkColor) {
        buildAnnotatedString {
            var cursor = 0
            for (link in found) {
                if (link.start > cursor) {
                    withStyle(SpanStyle(color = color)) {
                        append(text.substring(cursor, link.start))
                    }
                }
                pushStringAnnotation(LINK_TAG, link.url)
                withStyle(
                    SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(text.substring(link.start, link.end))
                }
                pop()
                cursor = link.end
            }
            if (cursor < text.length) {
                withStyle(SpanStyle(color = color)) {
                    append(text.substring(cursor))
                }
            }
        }
    }
    @Suppress("DEPRECATION")
    ClickableText(
        text = annotated,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = maxLines,
        overflow = overflow,
        onClick = { offset ->
            annotated.getStringAnnotations(LINK_TAG, offset, offset)
                .firstOrNull()?.let { openLink(context, it.item) }
        }
    )
}

private const val LINK_TAG = "lephono_link"

/** Annotated-string helper kept for callers that build their own spans. */
fun AnnotatedString.Builder.appendLinkified(
    text: String,
    linkColor: Color
) {
    var cursor = 0
    for (link in Links.find(text)) {
        if (link.start > cursor) append(text.substring(cursor, link.start))
        pushStringAnnotation(LINK_TAG, link.url)
        withStyle(
            SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
        ) {
            append(text.substring(link.start, link.end))
        }
        pop()
        cursor = link.end
    }
    if (cursor < text.length) append(text.substring(cursor))
}
