package com.lephono.bisto.core

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Item 15 (1.9.28): Tree & Graph export scene, pure geometry. Both
 * screens hand over the nodes/edges they already laid out (graph
 * positions, tree layout) in their own coordinate space; this turns
 * that into a bounded, printable scene the Android renderer
 * (ui.GraphTreeExport) draws identically to a PNG bitmap and to a
 * PdfDocument page. No Android types here, so bounds/scaling are
 * unit-testable.
 */
object GraphExport {

    data class Node(
        val id: String,
        val title: String,
        /** Relation wording under the title; "" when none. */
        val subtitle: String = "",
        val x: Float,
        val y: Float
    )

    data class Edge(
        val fromId: String,
        val toId: String,
        val label: String = "",
        /** Arrowhead at the target (graph) vs plain connector (tree). */
        val directed: Boolean = false,
        /** Orthogonal elbow routing (tree child connectors). */
        val elbow: Boolean = false
    )

    data class Scene(
        val title: String,
        val nodes: List<Node>,
        val edges: List<Edge>
    ) {
        val isEmpty: Boolean get() = nodes.isEmpty()
    }

    data class Bounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /** Node disc radius + label room reserved around every centre. */
    const val NODE_RADIUS = 34f
    const val LABEL_HALF_WIDTH = 78f
    const val LABEL_BELOW = 62f

    /** Scene bounds including node discs and their labels. */
    fun bounds(scene: Scene): Bounds {
        if (scene.nodes.isEmpty()) return Bounds(0f, 0f, 1f, 1f)
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (node in scene.nodes) {
            left = min(left, node.x - LABEL_HALF_WIDTH)
            right = max(right, node.x + LABEL_HALF_WIDTH)
            top = min(top, node.y - NODE_RADIUS)
            bottom = max(bottom, node.y + LABEL_BELOW)
        }
        return Bounds(left, top, right, bottom)
    }

    data class Fit(
        val scale: Float,
        val offsetX: Float,
        val offsetY: Float,
        val contentWidth: Float,
        val contentHeight: Float
    ) {
        fun mapX(x: Float): Float = offsetX + x * scale
        fun mapY(y: Float): Float = offsetY + y * scale
    }

    /**
     * Fit [bounds] into a page of [pageWidth] x [pageHeight] with
     * [margin] on every side and [titleHeight] reserved at the top,
     * centred in the remaining space. Never upscales past
     * [maxScale], so a two-node graph is not a wall poster.
     */
    fun fit(
        bounds: Bounds,
        pageWidth: Float,
        pageHeight: Float,
        margin: Float = 36f,
        titleHeight: Float = 44f,
        maxScale: Float = 2.2f
    ): Fit {
        val availW = max(1f, pageWidth - margin * 2)
        val availH = max(1f, pageHeight - margin * 2 - titleHeight)
        val scale = min(
            min(availW / max(1f, bounds.width), availH / max(1f, bounds.height)),
            maxScale
        )
        val contentW = bounds.width * scale
        val contentH = bounds.height * scale
        return Fit(
            scale = scale,
            offsetX = margin + (availW - contentW) / 2f - bounds.left * scale,
            offsetY = margin + titleHeight +
                (availH - contentH) / 2f - bounds.top * scale,
            contentWidth = contentW,
            contentHeight = contentH
        )
    }

    /**
     * Bitmap size for a PNG export: the scene at [pxPerUnit], capped
     * so a huge tree cannot allocate an unbounded bitmap (the cap
     * shrinks the whole image proportionally instead).
     */
    fun bitmapSize(
        scene: Scene,
        pxPerUnit: Float = 2f,
        maxSide: Int = 4096,
        margin: Float = 36f,
        titleHeight: Float = 44f
    ): Pair<Int, Int> {
        val b = bounds(scene)
        var width = ceil(b.width * pxPerUnit + margin * 2).toInt()
        var height = ceil(
            b.height * pxPerUnit + margin * 2 + titleHeight
        ).toInt()
        width = max(width, 320)
        height = max(height, 320)
        val longest = max(width, height)
        if (longest > maxSide) {
            val shrink = maxSide.toFloat() / longest
            width = max(1, (width * shrink).toInt())
            height = max(1, (height * shrink).toInt())
        }
        return width to height
    }

    /** A4-ish portrait/landscape choice by scene aspect (points). */
    fun pdfPageSize(scene: Scene): Pair<Int, Int> {
        val b = bounds(scene)
        return if (b.width > b.height * 1.15f) {
            842 to 595 // A4 landscape
        } else {
            595 to 842 // A4 portrait
        }
    }

    /** Safe file name stem from a tree/graph title. */
    fun fileStem(title: String, fallback: String): String {
        val clean = title.trim()
            .map { c ->
                when {
                    c.isLetterOrDigit() || c == '-' || c == '_' -> c
                    c.isWhitespace() -> '-'
                    else -> '-'
                }
            }
            .joinToString("")
            .replace(Regex("-+"), "-")
            .trim('-')
            .take(60)
            .trim('-')
        return clean.ifEmpty { fallback }
    }
}
