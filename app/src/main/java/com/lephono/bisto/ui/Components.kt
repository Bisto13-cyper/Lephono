package com.lephono.bisto.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.R

val LocalDigits = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Initials sized to the circle, not to a fixed type style (1.9.18).
 * The old fixed titleMedium clipped inside small avatars (and at large
 * font scales) and sat tiny in big ones; two glyphs in a 40dp circle
 * at 16sp already overflow the chord. Font size now scales with the
 * avatar and shrinks for two glyphs, on one centred line that can
 * ellipsise instead of clipping, with a text colour chosen for
 * contrast against the avatar colour (light group colours included).
 */
@Composable
private fun AvatarInitials(initials: String, colour: Color, size: Int) {
    val glyphs = initials.trim().takeIf { it.isNotEmpty() } ?: "#"
    val count = glyphs.codePointCount(0, glyphs.length).coerceAtLeast(1)
    // Sized in dp terms (converted to sp) so a large system font
    // scale cannot push the glyphs out of the circle.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val fontSize = with(density) {
        (size * if (count >= 2) 0.34f else 0.42f).coerceIn(9f, 64f).dp.toSp()
    }
    val luminance = 0.2126f * colour.red + 0.7152f * colour.green +
        0.0722f * colour.blue
    Text(
        text = glyphs,
        color = if (luminance > 0.62f) Color(0xFF1B1E24) else Color(0xFFE8EAEF),
        fontSize = fontSize,
        lineHeight = fontSize,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = (size * 0.10f).dp)
    )
}

@Composable
fun Avatar(
    initials: String,
    colour: Color,
    size: Int = 44
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(colour, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AvatarInitials(initials, colour, size)
    }
}

@Composable
fun EmptyState(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

@Composable
fun SectionCard(content: @Composable () -> Unit) {
    // Batch 8: the builder's shadow colour is drawn here (card shadow),
    // plus surfaceTint/scrim in the colour scheme. Unspecified keeps the
    // flat platform look exactly as before.
    val shadow = LocalLephonoShadow.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (shadow == Color.Unspecified) Modifier
                else Modifier.shadow(
                    elevation = 6.dp,
                    shape = RoundedCornerShape(18.dp),
                    ambientColor = shadow,
                    spotColor = shadow
                )
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable { onClick() }
                } else {
                    Modifier
                }
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.size(12.dp))
            trailing()
        }
    }
}

@Composable
fun PermissionCard(title: String, body: String, button: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onClick) { Text(button) }
        }
    }
}

/**
 * Rectangular "Blocked" label shown beside a blocked number wherever one
 * is displayed (Contacts, Recent, Phone, Messages, detail, call details).
 * Callers decide membership with BlocklistRepo.matches so national and
 * international forms of the same number both get the label.
 */
@Composable
fun BlockedLabel(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.call_blocked),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
        maxLines = 1,
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.errorContainer,
                RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

fun toArabicDigits(input: String): String {
    val map = charArrayOf('٠', '١', '٢', '٣', '٤', '٥', '٦', '٧', '٨', '٩')
    val sb = StringBuilder(input.length)
    for (c in input) {
        if (c in '0'..'9') sb.append(map[c - '0']) else sb.append(c)
    }
    return sb.toString()
}

fun localizeDigits(text: String, arabic: Boolean): String =
    if (arabic) toArabicDigits(text) else text

/**
 * Photo avatar (1.9.18): the photo fills the circle (Crop) and the
 * initials are drawn only when there is no photo to show — never over
 * the photo, and not as a flash while it loads either (a loading photo
 * shows the plain colour disc; a failed/absent photo shows initials).
 * An optional [overlayLabel] sits on a bottom scrim inside the circle,
 * one centred ellipsised line, so label text stays readable over any
 * photo instead of being drawn raw across it. Image data is untouched.
 */
@Composable
fun PhotoAvatar(
    photoUri: String?,
    initials: String,
    colour: Color,
    size: Int = 44,
    overlayLabel: String? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var bitmap by androidx.compose.runtime.remember(photoUri) {
        androidx.compose.runtime.mutableStateOf<android.graphics.Bitmap?>(null)
    }
    var loadFinished by androidx.compose.runtime.remember(photoUri) {
        androidx.compose.runtime.mutableStateOf(photoUri.isNullOrBlank())
    }
    androidx.compose.runtime.LaunchedEffect(photoUri) {
        if (photoUri.isNullOrBlank()) {
            bitmap = null
            loadFinished = true
        } else {
            loadFinished = false
            bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.lephono.bisto.data.PhotoLoader.load(context, photoUri)
            }
            loadFinished = true
        }
    }
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(colour, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (loadFinished) {
            AvatarInitials(initials, colour, size)
        }
        if (!overlayLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))
                        )
                    )
                    .padding(
                        horizontal = (size * 0.14f).dp,
                        vertical = (size * 0.07f).dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = overlayLabel,
                    color = Color.White,
                    fontSize = with(
                        androidx.compose.ui.platform.LocalDensity.current
                    ) { (size * 0.20f).coerceIn(9f, 20f).dp.toSp() },
                    lineHeight = with(
                        androidx.compose.ui.platform.LocalDensity.current
                    ) { (size * 0.24f).coerceIn(11f, 24f).dp.toSp() },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}


/** One-click history list toggle: tap the header to close/open the list. */
@Composable
fun HistoryToggleHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            if (expanded) "\u25B2" else "\u25BC",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
