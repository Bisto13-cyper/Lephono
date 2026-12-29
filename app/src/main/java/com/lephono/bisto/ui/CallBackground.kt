package com.lephono.bisto.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lephono.bisto.data.CallScreenPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Samsung-style call-screen backdrop: the resolved background photo (per-contact
 * first, then general — see [CallScreenPrefs.resolveBackgroundPath]) full-bleed
 * under a dark scrim, or a deep gradient when no photo is set. [content] is drawn
 * on top; it should use light colours.
 *
 * Blur uses Compose's render-effect blur on API 31+; below that the photo is
 * decoded tiny and scaled up with low filter quality, which reads as a soft
 * blur and is nearly free.
 */
// ProduceStateDoesNotAssignValue is a false positive here: value is assigned
// (null first, then the decoded bitmap) inside the producer below.
@Suppress("ProduceStateDoesNotAssignValue")
@Composable
fun CallScreenBackground(
    contactKey: String?,
    config: CallScreenPrefs.Config,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val path = remember(contactKey, config.generalBackgroundPath) {
        CallScreenPrefs.resolveBackgroundPath(context, contactKey)
    }
    val fakeBlur = config.blurRadiusDp > 0f && Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val bitmap by produceState<Bitmap?>(initialValue = null, path, fakeBlur) {
        value = null
        if (path != null) {
            value = withContext(Dispatchers.IO) {
                if (fakeBlur) {
                    CallScreenPrefs.loadCenterCropBitmap(path, 72, 128)
                } else {
                    CallScreenPrefs.loadCenterCropBitmap(path, 720, 1280)
                }
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        // Base gradient: also what shows while the photo decodes / when none is set.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1B2A4A), Color(0xFF0E3A3A), Color(0xFF101418))
                    )
                )
        )
        val bmp = bitmap
        if (bmp != null) {
            var imageModifier = Modifier.fillMaxSize()
            if (config.blurRadiusDp > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                imageModifier = imageModifier.blur(config.blurRadiusDp.dp)
            }
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = if (fakeBlur) FilterQuality.Low else FilterQuality.Medium,
                modifier = imageModifier
            )
        }
        // User dim + a fixed top/bottom gradient so status text and the end
        // button stay readable over any photo.
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = config.dim.coerceIn(0f, 0.8f)))
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.35f),
                        0.35f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f)
                    )
                )
        )
        content()
    }
}

/**
 * The big end/reject button, shaped and coloured by [CallScreenPrefs.Config]:
 * circle, pill or square (1.9.26 item 1.6; geometry in
 * core/EndButtonShape), custom colour and size, phone-down or X
 * icon, optional label. This one composable is every End/Close
 * button — in-call, incoming reject and the Settings preview — so
 * the chosen shape applies everywhere with the same hit area
 * (height is always the chosen size; square = circle footprint).
 */
@Composable
fun CallEndButton(
    config: CallScreenPrefs.Config,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colour = Color(config.endColorArgb)
    val size = config.endSizeDp.dp
    val geometry = com.lephono.bisto.core.EndButtonShape
        .geometryFor(config.endStyle.name)
    val shape = if (geometry.cornerPercent >= 50 &&
        config.endStyle == CallScreenPrefs.EndButtonStyle.CIRCLE
    ) {
        CircleShape
    } else {
        RoundedCornerShape(geometry.cornerPercent)
    }
    val boxModifier = modifier
        .width(size * geometry.widthFactor)
        .height(size)
    Box(
        modifier = boxModifier
            .clip(shape)
            .background(colour, shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        val iconSize = size * 0.44f
        if (geometry.labelBesideIcon && config.endShowLabel) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                EndIcon(config.endIcon, iconSize)
                Spacer(Modifier.width(10.dp))
                Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            }
        } else if (config.endShowLabel) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EndIcon(config.endIcon, size * 0.36f)
                Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            EndIcon(config.endIcon, iconSize)
        }
    }
}

@Composable
private fun EndIcon(icon: CallScreenPrefs.EndButtonIcon, size: androidx.compose.ui.unit.Dp) {
    when (icon) {
        CallScreenPrefs.EndButtonIcon.PHONE_DOWN -> Icon(
            imageVector = lephonoActionIcon("call"),
            contentDescription = null,
            tint = Color.White,
            // The stock handset points up-right; rotating it reads as "hang up".
            modifier = Modifier
                .size(size)
                .rotate(135f)
        )
        CallScreenPrefs.EndButtonIcon.X -> Icon(
            imageVector = lephonoActionIcon("close"),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size)
        )
    }
}

/** Big green answer button, sized to sit opposite [CallEndButton]. */
@Composable
fun CallAnswerButton(
    label: String,
    sizeDp: Int,
    showLabel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val size = sizeDp.dp
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFF2EAF4F), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (showLabel) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = lephonoActionIcon("call"),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.36f)
                )
                Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Icon(
                imageVector = lephonoActionIcon("call"),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.44f)
            )
        }
    }
}

/** Glyphs for the in-call grid. Drawn as Lephono's own vectors
 *  (ui/LephonoIcons.kt): material-icons-core has no mic/bluetooth/
 *  speaker/keypad icons, and adding the extended set just for this
 *  screen would bloat the APK. Batch 9: they now follow the owner's
 *  filled/outline pack like every other icon; the call site keeps
 *  control of the tint so they stay legible on the call backdrop. */
enum class CallGlyph {
    RECORD, MIC, MIC_OFF, BLUETOOTH, SPEAKER, KEYPAD, MORE,
    HOLD, ADD_CALL, SWAP, MERGE, SIM, NOTE, ROUTE
}

@Composable
fun CallGlyphIcon(glyph: CallGlyph, colour: Color, modifier: Modifier = Modifier) {
    Icon(
        imageVector = lephonoCallGlyphIcon(
            glyphName = glyph.name.lowercase(),
            iconStyle = LocalLephonoIconAppearance.current.style
        ),
        contentDescription = null,
        tint = colour,
        modifier = modifier
    )
}

/**
 * One Samsung-style grid button: translucent circle, glyph, label under it.
 * [active] inverts it (white circle, dark glyph) like Samsung's toggles.
 */
@Composable
fun CallActionButton(
    glyph: CallGlyph,
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    accent: Color? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val alpha = if (enabled) 1f else 0.4f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 6.dp, horizontal = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .background(
                    if (active) Color.White else Color.White.copy(alpha = 0.18f * alpha),
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            CallGlyphIcon(
                glyph = glyph,
                colour = (accent ?: if (active) Color(0xFF14181D) else Color.White)
                    .copy(alpha = alpha),
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.92f * alpha),
            fontSize = 12.sp,
            maxLines = 1
        )
    }
}
