package com.lephono.bisto.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
