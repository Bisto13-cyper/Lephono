package com.lephono.bisto.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * circle or pill, custom colour and size, phone-down or X icon, optional label.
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
    val shape = if (config.endStyle == CallScreenPrefs.EndButtonStyle.PILL) {
        RoundedCornerShape(50)
    } else {
        CircleShape
    }
    val boxModifier = if (config.endStyle == CallScreenPrefs.EndButtonStyle.PILL) {
        modifier
            .width(size * 2.3f)
            .height(size)
    } else {
        modifier.size(size)
    }
    Box(
        modifier = boxModifier
            .clip(shape)
            .background(colour, shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        val iconSize = size * 0.44f
        if (config.endStyle == CallScreenPrefs.EndButtonStyle.PILL && config.endShowLabel) {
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
            imageVector = Icons.Filled.Call,
            contentDescription = null,
            tint = Color.White,
            // The stock handset points up-right; rotating it reads as "hang up".
            modifier = Modifier
                .size(size)
                .rotate(135f)
        )
        CallScreenPrefs.EndButtonIcon.X -> Icon(
            imageVector = Icons.Filled.Close,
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
                    imageVector = Icons.Filled.Call,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.36f)
                )
                Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
        } else {
            Icon(
                imageVector = Icons.Filled.Call,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.44f)
            )
        }
    }
}

/** Glyphs for the in-call grid. Drawn by hand: material-icons-core (the only icon
 *  dependency) has no mic/bluetooth/speaker/keypad icons, and adding the extended
 *  set just for this screen would bloat the APK. */
enum class CallGlyph {
    RECORD, MIC, MIC_OFF, BLUETOOTH, SPEAKER, KEYPAD, MORE,
    HOLD, ADD_CALL, SWAP, MERGE, SIM, NOTE, ROUTE
}

@Composable
fun CallGlyphIcon(glyph: CallGlyph, colour: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.09f
        fun p(x: Float, y: Float) = Offset(w * x, h * y)
        fun line(a: Offset, b: Offset, width: Float = stroke) =
            drawLine(colour, a, b, strokeWidth = width, cap = StrokeCap.Round)

        when (glyph) {
            CallGlyph.RECORD -> {
                drawCircle(colour, radius = w * 0.30f, center = center, style = Stroke(stroke))
                drawCircle(colour, radius = w * 0.17f, center = center)
            }
            CallGlyph.MIC, CallGlyph.MIC_OFF -> {
                drawRoundRect(
                    colour,
                    topLeft = p(0.38f, 0.08f),
                    size = Size(w * 0.24f, h * 0.44f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
                )
                drawArc(
                    colour, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                    topLeft = p(0.22f, 0.30f), size = Size(w * 0.56f, h * 0.44f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                line(p(0.5f, 0.74f), p(0.5f, 0.92f))
                if (glyph == CallGlyph.MIC_OFF) line(p(0.14f, 0.86f), p(0.86f, 0.14f))
            }
            CallGlyph.BLUETOOTH -> {
                line(p(0.5f, 0.10f), p(0.5f, 0.90f))
                line(p(0.5f, 0.10f), p(0.76f, 0.30f))
                line(p(0.76f, 0.30f), p(0.30f, 0.62f))
                line(p(0.30f, 0.38f), p(0.76f, 0.70f))
                line(p(0.76f, 0.70f), p(0.5f, 0.90f))
            }
            CallGlyph.SPEAKER, CallGlyph.ROUTE -> {
                // Horn: small rect + trapezoid, then sound arcs.
                drawRect(colour, topLeft = p(0.10f, 0.40f), size = Size(w * 0.16f, h * 0.20f))
                val horn = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.26f, h * 0.40f)
                    lineTo(w * 0.52f, h * 0.20f)
                    lineTo(w * 0.52f, h * 0.80f)
                    lineTo(w * 0.26f, h * 0.60f)
                    close()
                }
                drawPath(horn, colour)
                drawArc(
                    colour, startAngle = -55f, sweepAngle = 110f, useCenter = false,
                    topLeft = p(0.52f, 0.28f), size = Size(w * 0.34f, h * 0.44f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                drawArc(
                    colour, startAngle = -55f, sweepAngle = 110f, useCenter = false,
                    topLeft = p(0.60f, 0.16f), size = Size(w * 0.42f, h * 0.68f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            CallGlyph.KEYPAD -> {
                for (row in 0..2) for (col in 0..2) {
                    drawCircle(
                        colour, radius = w * 0.075f,
                        center = p(0.26f + col * 0.24f, 0.26f + row * 0.24f)
                    )
                }
            }
            CallGlyph.MORE -> {
                for (col in 0..2) {
                    drawCircle(colour, radius = w * 0.09f, center = p(0.22f + col * 0.28f, 0.5f))
                }
            }
            CallGlyph.HOLD -> {
                line(p(0.36f, 0.18f), p(0.36f, 0.82f), stroke * 1.6f)
                line(p(0.64f, 0.18f), p(0.64f, 0.82f), stroke * 1.6f)
            }
            CallGlyph.ADD_CALL -> {
                line(p(0.5f, 0.16f), p(0.5f, 0.84f), stroke * 1.3f)
                line(p(0.16f, 0.5f), p(0.84f, 0.5f), stroke * 1.3f)
            }
            CallGlyph.SWAP -> {
                line(p(0.16f, 0.34f), p(0.78f, 0.34f))
                line(p(0.62f, 0.18f), p(0.80f, 0.34f))
                line(p(0.62f, 0.50f), p(0.80f, 0.34f))
                line(p(0.84f, 0.68f), p(0.22f, 0.68f))
                line(p(0.38f, 0.52f), p(0.20f, 0.68f))
                line(p(0.38f, 0.84f), p(0.20f, 0.68f))
            }
            CallGlyph.MERGE -> {
                line(p(0.24f, 0.14f), p(0.5f, 0.52f))
                line(p(0.76f, 0.14f), p(0.5f, 0.52f))
                line(p(0.5f, 0.52f), p(0.5f, 0.88f))
                drawCircle(colour, radius = w * 0.08f, center = p(0.24f, 0.14f))
                drawCircle(colour, radius = w * 0.08f, center = p(0.76f, 0.14f))
            }
            CallGlyph.SIM -> {
                drawRoundRect(
                    colour, topLeft = p(0.24f, 0.10f), size = Size(w * 0.52f, h * 0.80f),
                    cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
                    style = Stroke(stroke)
                )
                drawRoundRect(
                    colour, topLeft = p(0.38f, 0.38f), size = Size(w * 0.24f, h * 0.28f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                    style = Stroke(stroke * 0.8f)
                )
            }
            CallGlyph.NOTE -> {
                line(p(0.22f, 0.26f), p(0.78f, 0.26f))
                line(p(0.22f, 0.5f), p(0.78f, 0.5f))
                line(p(0.22f, 0.74f), p(0.58f, 0.74f))
            }
        }
    }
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
