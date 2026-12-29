package com.lephono.bisto.core

/**
 * 1.9.26 item 1.6: pure geometry for the End/Close call button shapes.
 *
 * The persisted style names live in CallScreenPrefs.EndButtonStyle
 * (CIRCLE / PILL / SQUARE); this maps a style name to how
 * ui.CallEndButton draws it, so the shape rules are unit-tested
 * without Compose. Unknown/legacy names fall back to CIRCLE, exactly
 * like the prefs loader. Every shape keeps the same height (the
 * owner's chosen size) and therefore the same vertical hit area;
 * PILL is wider, CIRCLE and SQUARE are size x size.
 */
object EndButtonShape {

    data class Geometry(
        /** Width as a multiple of the chosen size (height is 1x). */
        val widthFactor: Float,
        /** Corner radius as a percent of the smaller side; 50 = round. */
        val cornerPercent: Int,
        /** Label beside the icon (pill) vs under it (circle/square). */
        val labelBesideIcon: Boolean
    )

    fun geometryFor(styleName: String?): Geometry = when (styleName) {
        "PILL" -> Geometry(widthFactor = 2.3f, cornerPercent = 50, labelBesideIcon = true)
        // A square with lightly rounded corners: same footprint and hit
        // area as the circle, visibly square, not a sharp-edged box.
        "SQUARE" -> Geometry(widthFactor = 1f, cornerPercent = 18, labelBesideIcon = false)
        else -> Geometry(widthFactor = 1f, cornerPercent = 50, labelBesideIcon = false)
    }

    fun isSquare(styleName: String?): Boolean = styleName == "SQUARE"
}
