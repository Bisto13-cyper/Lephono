package com.lephono.bisto.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Batch 5: renders a SIM identity badge shape (core.SimBadges catalogue,
 * 24 shapes) in its colour. Drawn, not an icon font, so every shape stays
 * legible at pill size and needs no assets.
 */
@Composable
fun SimBadge(shape: String, color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) / 2f
        fun polygon(sides: Int, radius: Float = r, startDeg: Double = -90.0): Path {
            val path = Path()
            for (i in 0 until sides) {
                val a = Math.toRadians(startDeg + i * 360.0 / sides)
                val x = cx + (radius * cos(a)).toFloat()
                val y = cy + (radius * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            return path
        }
        when (shape) {
            "ring" -> drawCircle(color, r * 0.82f, style = Stroke(width = r * 0.36f))
            "square" -> drawRect(color, Offset(cx - r * 0.85f, cy - r * 0.85f), Size(r * 1.7f, r * 1.7f))
            "rounded" -> drawRoundRect(
                color, Offset(cx - r * 0.9f, cy - r * 0.9f),
                Size(r * 1.8f, r * 1.8f), CornerRadius(r * 0.45f, r * 0.45f)
            )
            "diamond" -> drawPath(polygon(4), color)
            "triangle" -> drawPath(polygon(3), color)
            "pentagon" -> drawPath(polygon(5), color)
            "hexagon" -> drawPath(polygon(6, startDeg = 0.0), color)
            "octagon" -> drawPath(polygon(8, startDeg = -67.5), color)
            "star", "burst" -> {
                val points = if (shape == "star") 5 else 8
                val path = Path()
                for (i in 0 until points * 2) {
                    val radius = if (i % 2 == 0) r else r * 0.48f
                    val a = Math.toRadians(-90.0 + i * 180.0 / points)
                    val x = cx + (radius * cos(a)).toFloat()
                    val y = cy + (radius * sin(a)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, color)
            }
            "heart" -> {
                val path = Path().apply {
                    moveTo(cx, cy + r * 0.85f)
                    cubicTo(cx - r * 1.3f, cy, cx - r * 0.7f, cy - r, cx, cy - r * 0.35f)
                    cubicTo(cx + r * 0.7f, cy - r, cx + r * 1.3f, cy, cx, cy + r * 0.85f)
                    close()
                }
                drawPath(path, color)
            }
            "shield" -> {
                val path = Path().apply {
                    moveTo(cx, cy - r)
                    lineTo(cx + r * 0.85f, cy - r * 0.7f)
                    lineTo(cx + r * 0.85f, cy + r * 0.2f)
                    quadraticBezierTo(cx + r * 0.85f, cy + r * 0.8f, cx, cy + r)
                    quadraticBezierTo(cx - r * 0.85f, cy + r * 0.8f, cx - r * 0.85f, cy + r * 0.2f)
                    lineTo(cx - r * 0.85f, cy - r * 0.7f)
                    close()
                }
                drawPath(path, color)
            }
            "leaf" -> {
                val path = Path().apply {
                    moveTo(cx - r * 0.8f, cy + r * 0.8f)
                    quadraticBezierTo(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy - r * 0.8f)
                    quadraticBezierTo(cx + r * 0.8f, cy + r * 0.8f, cx - r * 0.8f, cy + r * 0.8f)
                    close()
                }
                drawPath(path, color)
            }
            "drop" -> {
                val path = Path().apply {
                    moveTo(cx, cy - r)
                    quadraticBezierTo(cx + r * 0.9f, cy + r * 0.2f, cx + r * 0.62f, cy + r * 0.62f)
                    quadraticBezierTo(cx, cy + r * 1.05f, cx - r * 0.62f, cy + r * 0.62f)
                    quadraticBezierTo(cx - r * 0.9f, cy + r * 0.2f, cx, cy - r)
                    close()
                }
                drawPath(path, color)
            }
            "bolt" -> {
                val path = Path().apply {
                    moveTo(cx + r * 0.25f, cy - r)
                    lineTo(cx - r * 0.55f, cy + r * 0.15f)
                    lineTo(cx - r * 0.05f, cy + r * 0.15f)
                    lineTo(cx - r * 0.25f, cy + r)
                    lineTo(cx + r * 0.55f, cy - r * 0.15f)
                    lineTo(cx + r * 0.05f, cy - r * 0.15f)
                    close()
                }
                drawPath(path, color)
            }
            "moon" -> {
                // Crescent path, so it reads on any surface.
                val path = Path().apply {
                    moveTo(cx + r * 0.75f, cy - r * 0.75f)
                    quadraticBezierTo(cx - r * 0.9f, cy, cx + r * 0.75f, cy + r * 0.75f)
                    quadraticBezierTo(cx - r * 0.1f, cy, cx + r * 0.75f, cy - r * 0.75f)
                    close()
                }
                drawPath(path, color)
            }
            "sun" -> {
                drawCircle(color, r * 0.55f)
                for (i in 0 until 8) {
                    val a = i * PI / 4
                    drawLine(
                        color,
                        Offset(cx + (r * 0.68f * cos(a)).toFloat(), cy + (r * 0.68f * sin(a)).toFloat()),
                        Offset(cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat()),
                        strokeWidth = r * 0.18f
                    )
                }
            }
            "cross" -> {
                val t = r * 0.34f
                drawRect(color, Offset(cx - t, cy - r), Size(t * 2, r * 2))
                drawRect(color, Offset(cx - r, cy - t), Size(r * 2, t * 2))
            }
            "pill" -> drawRoundRect(
                color, Offset(cx - r, cy - r * 0.55f),
                Size(r * 2, r * 1.1f), CornerRadius(r * 0.55f, r * 0.55f)
            )
            "ticket" -> drawRoundRect(
                color, Offset(cx - r, cy - r * 0.65f),
                Size(r * 2, r * 1.3f), CornerRadius(r * 0.25f, r * 0.25f)
            )
            "arch" -> {
                val path = Path().apply {
                    moveTo(cx - r * 0.85f, cy + r)
                    lineTo(cx - r * 0.85f, cy - r * 0.15f)
                    quadraticBezierTo(cx, cy - r * 1.25f, cx + r * 0.85f, cy - r * 0.15f)
                    lineTo(cx + r * 0.85f, cy + r)
                    close()
                }
                drawPath(path, color)
            }
            "wave" -> {
                val path = Path().apply {
                    moveTo(cx - r, cy + r * 0.4f)
                    quadraticBezierTo(cx - r * 0.5f, cy - r * 0.7f, cx, cy + r * 0.1f)
                    quadraticBezierTo(cx + r * 0.5f, cy + r * 0.9f, cx + r, cy - r * 0.2f)
                    lineTo(cx + r, cy + r)
                    lineTo(cx - r, cy + r)
                    close()
                }
                drawPath(path, color)
            }
            "checker" -> {
                val cell = r * 0.85f
                drawRect(color, Offset(cx - cell, cy - cell), Size(cell, cell))
                drawRect(color, Offset(cx, cy), Size(cell, cell))
                drawRect(color, Offset(cx, cy - cell), Size(cell, cell), style = Stroke(r * 0.12f))
                drawRect(color, Offset(cx - cell, cy), Size(cell, cell), style = Stroke(r * 0.12f))
            }
            else -> drawCircle(color, r * 0.92f) // circle + unknown
        }
    }
}

/**
 * 1.9.18: every SIM a past call could have used — live lines (with the
 * phone-account handle ids mapped to them) plus stored identities of
 * SIMs no longer inserted. Blocking (subscription/account reads and
 * identity sync): call from IO, once per screen, then resolve each row
 * with the pure [com.lephono.bisto.core.CallSim.resolve].
 */
fun loadCallSimCandidates(
    context: android.content.Context
): List<com.lephono.bisto.core.CallSimCandidate> {
    val lines = try {
        com.lephono.bisto.platform.Lines.list(context)
    } catch (t: Throwable) {
        emptyList()
    }
    val options = try {
        com.lephono.bisto.platform.Lines.accountOptions(context)
    } catch (t: Throwable) {
        emptyList()
    }
    val currentKeys = HashSet<String>()
    val current = lines.map { line ->
        val badge = try {
            com.lephono.bisto.platform.Lines.badgeFor(context, line)
        } catch (t: Throwable) {
            null
        }
        val identity = try {
            com.lephono.bisto.data.SimIdentities.forLine(context, line)
        } catch (t: Throwable) {
            null
        }
        identity?.key?.let { currentKeys.add(it) }
        com.lephono.bisto.core.CallSimCandidate(
            subId = line.subId,
            slot = line.slot,
            label = badge?.label ?: identity?.displayName.orEmpty(),
            carrier = line.carrier,
            number = line.number,
            manualNumber = identity?.manualNumber.orEmpty(),
            iccidHash = line.iccidHash.ifBlank { identity?.iccidHash.orEmpty() },
            accountIds = options
                .filter { it.subId == line.subId }
                .map { it.handle.id }
                .toSet(),
            badgeShape = badge?.shape ?: identity?.badgeShape ?: "circle",
            badgeLabel = badge?.badgeLabel ?: identity?.badgeLabel.orEmpty(),
            badgeColor = badge?.colourArgb ?: identity?.badgeColor ?: 0,
            current = true,
            identityKey = identity?.key.orEmpty()
        )
    }
    val removed = try {
        com.lephono.bisto.data.SimIdentities
            .removedCallSimCandidates(context, currentKeys)
    } catch (t: Throwable) {
        emptyList()
    }
    return current + removed
}

/** [loadCallSimCandidates] loaded off the main thread, once per screen. */
@androidx.compose.runtime.Composable
fun rememberCallSimCandidates(
): List<com.lephono.bisto.core.CallSimCandidate> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = androidx.compose.runtime.produceState(
        initialValue = emptyList<com.lephono.bisto.core.CallSimCandidate>()
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            loadCallSimCandidates(context)
        }
    }
    return state.value
}

/**
 * Compact SIM pill for a call row / call details: identity badge shape
 * in its colour plus its label, ellipsised so it can never push the
 * row's time or actions off-screen. A null [result] is the honest
 * unavailable state ("SIM ?"), never a guessed SIM.
 */
@androidx.compose.runtime.Composable
fun CallSimBadge(
    result: com.lephono.bisto.core.CallSimResult?,
    modifier: Modifier = Modifier
) {
    val baseLabel = result?.label
        ?: androidx.compose.ui.res.stringResource(
            com.lephono.bisto.R.string.sim_unknown_short
        )
    // Batch D item 10: the owner's pinned badge label rides along.
    val label = if (!result?.badgeLabel.isNullOrBlank()) {
        "$baseLabel · ${result?.badgeLabel}"
    } else {
        baseLabel
    }
    val colour = when {
        result == null -> Color(0xFF9AA2AE)
        result.badgeColor != 0 -> Color(result.badgeColor)
        else -> Color(
            com.lephono.bisto.platform.Lines.colourForSlot(result.slot)
        )
    }
    val description = androidx.compose.ui.res.stringResource(
        com.lephono.bisto.R.string.sim_used
    ) + ": " + label
    androidx.compose.foundation.layout.Row(
        modifier = modifier
            .background(
                colour.copy(alpha = 0.18f),
                androidx.compose.foundation.shape.RoundedCornerShape(50)
            )
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .semantics { contentDescription = description },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        SimBadge(shape = result?.badgeShape ?: "circle", color = colour, size = 11.dp)
        androidx.compose.foundation.layout.Spacer(
            Modifier.size(width = 4.dp, height = 1.dp)
        )
        androidx.compose.material3.Text(
            text = label,
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 110.dp)
        )
    }
}

/**
 * Batch D item 10: shape/colour badge plus the owner's pinned text
 * label (SIM/eSIM/5G/Work/…) as one pill. With no label it is just the
 * shape badge, exactly as before.
 */
@androidx.compose.runtime.Composable
fun SimBadgePill(
    shape: String,
    color: Color,
    badgeLabel: String,
    modifier: Modifier = Modifier
) {
    if (badgeLabel.isBlank()) {
        SimBadge(shape, color, 22.dp, modifier)
        return
    }
    androidx.compose.foundation.layout.Row(
        modifier = modifier
            .background(color.copy(alpha = 0.18f), androidx.compose.foundation.shape.RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .semantics { contentDescription = badgeLabel },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        SimBadge(shape = shape, color = color, size = 13.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.size(width = 5.dp, height = 1.dp))
        androidx.compose.material3.Text(
            text = badgeLabel,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}
