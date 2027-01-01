package com.lephono.bisto.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.lephono.bisto.core.Settings

/**
 * Batch 9 (spec §12): Lephono's own icon family.
 *
 * material-icons-core (the only icon dependency) has no envelope-open,
 * person-with-hair, clock, mic, speaker, keypad, bluetooth or more
 * icons, and adding the extended set for a handful of glyphs would
 * bloat the APK — so the variants the spec asks for are drawn here as
 * ImageVectors on the same 24dp grid, same ~1.8 stroke and round
 * caps/joins as the material set, so filled and outlined forms sit
 * beside the stock icons without looking foreign. Every custom icon
 * has a filled and an outlined form; "rounded" uses the filled form
 * (its corners are already rounded by construction).
 *
 * Paths use only move/line/curve/close so the geometry stays easy to
 * audit; circles are four cubic segments.
 */

/** Icon appearance chosen by the owner, provided by LephonoTheme. */
data class LephonoIconAppearance(
    val style: String = Settings.ICON_FILLED,
    /** ARGB fill colour; 0 = inherit the accent. */
    val fillColor: Int = 0,
    val stateMode: String = Settings.ICON_STATE_CONTRAST
)

val LocalLephonoIconAppearance = staticCompositionLocalOf { LephonoIconAppearance() }

/**
 * In-screen action icon in the owner's chosen pack (search, add, edit,
 * delete, share, settings, close, …). Call sites keep their own tint,
 * so legibility rules (white on the call screen, error red, …) win
 * over the fill colour exactly as before.
 */
@Composable
fun lephonoActionIcon(name: String): ImageVector =
    lephonoIcon(name, LocalLephonoIconAppearance.current.style)

// ---- Vector building blocks ---------------------------------------------------

/** One path of a custom icon: solid fill, or a stroked outline. */
private class IconPath(
    val filled: Boolean,
    val evenOdd: Boolean = false,
    val strokeWidth: Float = 1.8f,
    val data: PathBuilder.() -> Unit
)

private fun fill(evenOdd: Boolean = false, data: PathBuilder.() -> Unit) =
    IconPath(filled = true, evenOdd = evenOdd, data = data)

private fun stroke(width: Float = 1.8f, data: PathBuilder.() -> Unit) =
    IconPath(filled = false, strokeWidth = width, data = data)

private fun vector(name: String, vararg paths: IconPath): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    )
    for (path in paths) {
        if (path.filled) {
            builder.path(
                fill = SolidColor(Color.Black),
                pathFillType = if (path.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                pathBuilder = path.data
            )
        } else {
            builder.path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = path.strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = path.data
            )
        }
    }
    return builder.build()
}

/** Full circle as four cubic segments (kappa approximation). */
private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    val k = r * 0.5523f
    moveTo(cx + r, cy)
    curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
    curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
    curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
    curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
    close()
}

private fun PathBuilder.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    moveTo(x + r, y)
    lineTo(x + w - r, y)
    curveTo(x + w, y, x + w, y, x + w, y + r)
    lineTo(x + w, y + h - r)
    curveTo(x + w, y + h, x + w, y + h, x + w - r, y + h)
    lineTo(x + r, y + h)
    curveTo(x, y + h, x, y + h, x, y + h - r)
    lineTo(x, y + r)
    curveTo(x, y, x, y, x + r, y)
    close()
}

/** Envelope body shared by the three mail variants. */
private fun PathBuilder.envelopeBody(top: Float) {
    roundRect(2.5f, top, 19f, 20.5f - top, 2f)
}

// ---- Main-section family variants ----------------------------------------------

private fun personHair(filled: Boolean): ImageVector = if (filled) {
    vector(
        "person_hair_filled",
        // Hair cap over the head.
        fill {
            moveTo(4.8f, 11f)
            curveTo(4.8f, 5.6f, 7.8f, 2.6f, 12f, 2.6f)
            curveTo(16.2f, 2.6f, 19.2f, 5.6f, 19.2f, 11f)
            lineTo(17f, 11f)
            curveTo(17f, 7.6f, 14.9f, 5.4f, 12f, 5.4f)
            curveTo(9.1f, 5.4f, 7f, 7.6f, 7f, 11f)
            close()
        },
        fill { circle(12f, 10.6f, 3.1f) },
        // Shoulders.
        fill {
            moveTo(3.8f, 21.4f)
            curveTo(3.8f, 17.2f, 7.4f, 15f, 12f, 15f)
            curveTo(16.6f, 15f, 20.2f, 17.2f, 20.2f, 21.4f)
            close()
        }
    )
} else {
    vector(
        "person_hair_outline",
        stroke {
            moveTo(4.8f, 11f)
            curveTo(4.8f, 5.6f, 7.8f, 2.6f, 12f, 2.6f)
            curveTo(16.2f, 2.6f, 19.2f, 5.6f, 19.2f, 11f)
        },
        stroke { circle(12f, 10.6f, 3.1f) },
        stroke {
            moveTo(4f, 21.2f)
            curveTo(4.4f, 17.4f, 7.8f, 15.2f, 12f, 15.2f)
            curveTo(16.2f, 15.2f, 19.6f, 17.4f, 20f, 21.2f)
        }
    )
}

private fun personPhone(filled: Boolean): ImageVector {
    // Person on the left, handset arc at the ear on the right.
    val head: IconPath
    val shoulders: IconPath
    if (filled) {
        head = fill { circle(9.5f, 8f, 3.6f) }
        shoulders = fill {
            moveTo(2.6f, 21.4f)
            curveTo(2.6f, 16.8f, 5.7f, 14.2f, 9.5f, 14.2f)
            curveTo(11.2f, 14.2f, 12.8f, 14.7f, 14f, 15.7f)
            curveTo(13f, 16.6f, 12.4f, 17.8f, 12.4f, 19.2f)
            lineTo(12.4f, 21.4f)
            close()
        }
    } else {
        head = stroke { circle(9.5f, 8f, 3.6f) }
        shoulders = stroke {
            moveTo(2.8f, 21.2f)
            curveTo(3.2f, 17.2f, 6f, 14.6f, 9.5f, 14.6f)
            curveTo(11f, 14.6f, 12.4f, 15f, 13.6f, 15.9f)
        }
    }
    return vector(
        if (filled) "person_phone_filled" else "person_phone_outline",
        head,
        shoulders,
        // Handset: thick arc with earpiece/mouthpiece ends.
        stroke(width = 2.4f) {
            moveTo(15.6f, 3.4f)
            curveTo(18.6f, 4.6f, 20.4f, 7.2f, 20.6f, 10.4f)
        },
        fill { circle(15.4f, 3.6f, 1.7f) },
        fill { circle(20.5f, 10.8f, 1.7f) },
        // Sound arcs from the handset.
        stroke {
            moveTo(16.8f, 13.8f)
            curveTo(18.4f, 14.8f, 19.4f, 16.4f, 19.6f, 18.2f)
        },
        stroke {
            moveTo(14.6f, 16.6f)
            curveTo(15.8f, 17.4f, 16.6f, 18.6f, 16.8f, 20f)
        }
    )
}

private fun mailOpen(filled: Boolean): ImageVector = if (filled) {
    vector(
        "mail_open_filled",
        // Letter peeking out, outlined so it reads against the body.
        stroke {
            moveTo(6.5f, 10.5f)
            lineTo(6.5f, 5f)
            lineTo(17.5f, 5f)
            lineTo(17.5f, 10.5f)
        },
        stroke {
            moveTo(9f, 7.8f)
            lineTo(15f, 7.8f)
        },
        // Open flap.
        fill {
            moveTo(2.5f, 10.5f)
            lineTo(12f, 2.8f)
            lineTo(21.5f, 10.5f)
            lineTo(19.6f, 10.5f)
            lineTo(12f, 4.9f)
            lineTo(4.4f, 10.5f)
            close()
        },
        // Body with the flap V cut out.
        fill(evenOdd = true) {
            envelopeBody(10.5f)
            moveTo(4.2f, 11.6f)
            lineTo(12f, 17f)
            lineTo(19.8f, 11.6f)
            lineTo(19.8f, 13.4f)
            lineTo(12f, 18.8f)
            lineTo(4.2f, 13.4f)
            close()
        }
    )
} else {
    vector(
        "mail_open_outline",
        stroke { envelopeBody(10.5f) },
        stroke {
            moveTo(2.5f, 10.5f)
            lineTo(12f, 2.8f)
            lineTo(21.5f, 10.5f)
        },
        stroke {
            moveTo(6.5f, 10.5f)
            lineTo(6.5f, 5.2f)
            lineTo(17.5f, 5.2f)
            lineTo(17.5f, 10.5f)
        },
        stroke {
            moveTo(4.2f, 11.8f)
            lineTo(12f, 17.2f)
            lineTo(19.8f, 11.8f)
        }
    )
}

private fun mailHalf(filled: Boolean): ImageVector = if (filled) {
    vector(
        "mail_half_filled",
        // Half-open flap: raised, but not all the way.
        fill {
            moveTo(2.5f, 8.5f)
            lineTo(12f, 3.6f)
            lineTo(21.5f, 8.5f)
            lineTo(19.4f, 8.5f)
            lineTo(12f, 5.7f)
            lineTo(4.6f, 8.5f)
            close()
        },
        fill(evenOdd = true) {
            envelopeBody(8.5f)
            moveTo(4.2f, 9.8f)
            lineTo(12f, 15.2f)
            lineTo(19.8f, 9.8f)
            lineTo(19.8f, 11.6f)
            lineTo(12f, 17f)
            lineTo(4.2f, 11.6f)
            close()
        }
    )
} else {
    vector(
        "mail_half_outline",
        stroke { envelopeBody(8.5f) },
        stroke {
            moveTo(2.5f, 8.5f)
            lineTo(12f, 3.6f)
            lineTo(21.5f, 8.5f)
        },
        stroke {
            moveTo(4.2f, 9.8f)
            lineTo(12f, 15.2f)
            lineTo(19.8f, 9.8f)
        }
    )
}

private fun chat(filled: Boolean): ImageVector {
    val bubble: PathBuilder.() -> Unit = {
        moveTo(4f, 3.5f)
        lineTo(20f, 3.5f)
        curveTo(21.1f, 3.5f, 22f, 4.4f, 22f, 5.5f)
        lineTo(22f, 14.5f)
        curveTo(22f, 15.6f, 21.1f, 16.5f, 20f, 16.5f)
        lineTo(9f, 16.5f)
        lineTo(4.6f, 20.6f)
        lineTo(4.6f, 16.5f)
        curveTo(3.1f, 16.5f, 2f, 15.6f, 2f, 14.5f)
        lineTo(2f, 5.5f)
        curveTo(2f, 4.4f, 2.9f, 3.5f, 4f, 3.5f)
        close()
    }
    return if (filled) {
        vector(
            "chat_filled",
            fill(evenOdd = true) {
                bubble()
                circle(7.6f, 10f, 1.35f)
                circle(12f, 10f, 1.35f)
                circle(16.4f, 10f, 1.35f)
            }
        )
    } else {
        vector(
            "chat_outline",
            stroke { bubble() },
            fill { circle(7.6f, 10f, 1.25f) },
            fill { circle(12f, 10f, 1.25f) },
            fill { circle(16.4f, 10f, 1.25f) }
        )
    }
}

private fun dialpad(filled: Boolean): ImageVector {
    val dots: PathBuilder.() -> Unit = {
        for (row in 0..2) for (col in 0..2) {
            circle(7.4f + col * 4.6f, 7.4f + row * 4.6f, 1.45f)
        }
    }
    return if (filled) {
        vector(
            "dialpad_filled",
            fill(evenOdd = true) {
                roundRect(3f, 3f, 18f, 18f, 4f)
                dots()
            }
        )
    } else {
        vector(
            "dialpad_outline",
            stroke { roundRect(3f, 3f, 18f, 18f, 4f) },
            fill { dots() }
        )
    }
}

/** Material handset, scaled down-left so the sound arcs fit. */
private fun PathBuilder.handset() {
    moveTo(5.76f, 12.82f)
    curveTo(6.89f, 15.02f, 8.7f, 16.83f, 10.9f, 17.96f)
    lineTo(12.62f, 16.24f)
    curveTo(12.83f, 16.03f, 13.14f, 15.96f, 13.42f, 16.05f)
    curveTo(14.29f, 16.34f, 15.23f, 16.5f, 16.2f, 16.5f)
    curveTo(16.63f, 16.5f, 16.98f, 16.85f, 16.98f, 17.28f)
    lineTo(16.98f, 20f)
    curveTo(16.98f, 20.43f, 16.63f, 20.78f, 16.2f, 20.78f)
    curveTo(8.88f, 20.78f, 2.94f, 14.84f, 2.94f, 7.52f)
    curveTo(2.94f, 7.09f, 3.29f, 6.74f, 3.72f, 6.74f)
    lineTo(6.45f, 6.74f)
    curveTo(6.88f, 6.74f, 7.23f, 7.09f, 7.23f, 7.52f)
    curveTo(7.23f, 8.5f, 7.39f, 9.43f, 7.67f, 10.3f)
    curveTo(7.76f, 10.58f, 7.7f, 10.88f, 7.48f, 11.1f)
    lineTo(5.76f, 12.82f)
    close()
}

private fun phoneWave(filled: Boolean): ImageVector = vector(
    if (filled) "phone_wave_filled" else "phone_wave_outline",
    if (filled) fill { handset() } else stroke { handset() },
    stroke {
        moveTo(13.5f, 3.2f)
        curveTo(16.8f, 4f, 19.4f, 6.6f, 20.2f, 9.9f)
    },
    stroke {
        moveTo(13.2f, 6.4f)
        curveTo(15.2f, 7f, 16.8f, 8.6f, 17.4f, 10.6f)
    }
)

private fun clock(filled: Boolean): ImageVector = if (filled) {
    vector(
        "clock_filled",
        fill(evenOdd = true) {
            circle(12f, 12f, 9f)
            circle(12f, 12f, 7.1f)
        },
        stroke(width = 2f) {
            moveTo(12f, 7.6f)
            lineTo(12f, 12f)
            lineTo(15.4f, 14.2f)
        }
    )
} else {
    vector(
        "clock_outline",
        stroke { circle(12f, 12f, 8.6f) },
        stroke {
            moveTo(12f, 7.4f)
            lineTo(12f, 12f)
            lineTo(15.4f, 14.2f)
        }
    )
}

private fun history(filled: Boolean): ImageVector = vector(
    if (filled) "history_filled" else "history_outline",
    // Counter-clockwise arc with an arrowhead at the top-left.
    stroke(width = if (filled) 2.2f else 1.8f) {
        moveTo(4.6f, 8.2f)
        curveTo(6.2f, 5.2f, 9f, 3.4f, 12.4f, 3.4f)
        curveTo(17.2f, 3.4f, 21f, 7.2f, 21f, 12f)
        curveTo(21f, 16.8f, 17.2f, 20.6f, 12.4f, 20.6f)
        curveTo(8.2f, 20.6f, 4.8f, 17.8f, 3.6f, 14f)
    },
    stroke(width = if (filled) 2.2f else 1.8f) {
        moveTo(3.4f, 3.6f)
        lineTo(4.4f, 8.4f)
        lineTo(9.2f, 7.4f)
    },
    stroke(width = 2f) {
        moveTo(12.4f, 8f)
        lineTo(12.4f, 12.4f)
        lineTo(15.6f, 14.4f)
    }
)

private fun notePage(filled: Boolean): ImageVector {
    val page: PathBuilder.() -> Unit = {
        moveTo(6f, 2.8f)
        lineTo(14.5f, 2.8f)
        lineTo(19f, 7.3f)
        lineTo(19f, 21.2f)
        lineTo(6f, 21.2f)
        close()
    }
    val fold: PathBuilder.() -> Unit = {
        moveTo(14.5f, 2.8f)
        lineTo(14.5f, 7.3f)
        lineTo(19f, 7.3f)
    }
    return if (filled) {
        vector(
            "note_page_filled",
            fill(evenOdd = true) {
                page()
                // Writing lines cut out of the filled page.
                roundRect(8.6f, 11f, 7.8f, 1.7f, 0.85f)
                roundRect(8.6f, 14.6f, 7.8f, 1.7f, 0.85f)
                roundRect(8.6f, 18.2f, 5.2f, 1.7f, 0.85f)
            },
            stroke { fold() }
        )
    } else {
        vector(
            "note_page_outline",
            stroke { page() },
            stroke { fold() },
            stroke {
                moveTo(8.8f, 11.8f)
                lineTo(16.2f, 11.8f)
                moveTo(8.8f, 15.4f)
                lineTo(16.2f, 15.4f)
                moveTo(8.8f, 19f)
                lineTo(13.6f, 19f)
            }
        )
    }
}

private fun noteSticky(filled: Boolean): ImageVector {
    // Square note with the bottom-right corner folded up.
    val body: PathBuilder.() -> Unit = {
        moveTo(4f, 3.5f)
        lineTo(20f, 3.5f)
        lineTo(20f, 14.5f)
        lineTo(14f, 20.5f)
        lineTo(4f, 20.5f)
        close()
    }
    val fold: PathBuilder.() -> Unit = {
        moveTo(20f, 14.5f)
        lineTo(14f, 14.5f)
        lineTo(14f, 20.5f)
    }
    return if (filled) {
        vector(
            "note_sticky_filled",
            fill(evenOdd = true) {
                body()
                roundRect(6.8f, 7.4f, 10.4f, 1.7f, 0.85f)
                roundRect(6.8f, 11f, 7.6f, 1.7f, 0.85f)
            },
            stroke { fold() }
        )
    } else {
        vector(
            "note_sticky_outline",
            stroke { body() },
            stroke { fold() },
            stroke {
                moveTo(7f, 8.2f)
                lineTo(17f, 8.2f)
                moveTo(7f, 11.8f)
                lineTo(14.2f, 11.8f)
            }
        )
    }
}

// ---- In-screen action icons (outlined forms material core lacks) ---------------

private fun actionOutline(name: String): ImageVector = when (name) {
    "add" -> vector(
        "add_outline",
        stroke(width = 2f) {
            moveTo(12f, 4.5f)
            lineTo(12f, 19.5f)
            moveTo(4.5f, 12f)
            lineTo(19.5f, 12f)
        }
    )
    "close" -> vector(
        "close_outline",
        stroke(width = 2f) {
            moveTo(5.5f, 5.5f)
            lineTo(18.5f, 18.5f)
            moveTo(18.5f, 5.5f)
            lineTo(5.5f, 18.5f)
        }
    )
    "check" -> vector(
        "check_outline",
        stroke(width = 2.2f) {
            moveTo(4f, 12.8f)
            lineTo(9.6f, 18.4f)
            lineTo(20f, 6.4f)
        }
    )
    "back" -> vector(
        "back_outline",
        stroke(width = 2f) {
            moveTo(19.5f, 12f)
            lineTo(5f, 12f)
            moveTo(11f, 5.5f)
            lineTo(4.8f, 12f)
            lineTo(11f, 18.5f)
        }
    )
    "dropdown" -> vector(
        "dropdown_outline",
        stroke(width = 2.2f) {
            moveTo(5f, 9f)
            lineTo(12f, 16f)
            lineTo(19f, 9f)
        }
    )
    "delete" -> vector(
        "delete_outline",
        stroke {
            moveTo(4f, 6.5f)
            lineTo(20f, 6.5f)
            moveTo(9.5f, 6.5f)
            lineTo(9.5f, 4f)
            lineTo(14.5f, 4f)
            lineTo(14.5f, 6.5f)
            moveTo(6f, 6.5f)
            lineTo(7f, 20f)
            lineTo(17f, 20f)
            lineTo(18f, 6.5f)
            moveTo(10f, 10.5f)
            lineTo(10.4f, 16.5f)
            moveTo(14f, 10.5f)
            lineTo(13.6f, 16.5f)
        }
    )
    "edit" -> vector(
        "edit_outline",
        stroke {
            moveTo(14.8f, 4.6f)
            lineTo(19.4f, 9.2f)
            lineTo(9.6f, 19f)
            lineTo(4.6f, 19.6f)
            lineTo(5.2f, 14.6f)
            close()
            moveTo(12.8f, 6.6f)
            lineTo(17.4f, 11.2f)
        }
    )
    "info" -> vector(
        "info_outline",
        stroke { circle(12f, 12f, 8.8f) },
        fill { circle(12f, 7.8f, 1.3f) },
        stroke(width = 2.2f) {
            moveTo(12f, 11f)
            lineTo(12f, 16.8f)
        }
    )
    "play" -> vector(
        "play_outline",
        stroke {
            moveTo(7.5f, 4.8f)
            lineTo(19f, 12f)
            lineTo(7.5f, 19.2f)
            close()
        }
    )
    "send" -> vector(
        "send_outline",
        stroke {
            moveTo(20.8f, 3.2f)
            lineTo(10.4f, 13.6f)
            moveTo(20.8f, 3.2f)
            lineTo(14.6f, 20.8f)
            lineTo(10.4f, 13.6f)
            lineTo(3.2f, 9.4f)
            close()
        }
    )
    "share" -> vector(
        "share_outline",
        stroke {
            moveTo(8.6f, 10.6f)
            lineTo(15.4f, 6.4f)
            moveTo(8.6f, 13.4f)
            lineTo(15.4f, 17.6f)
        },
        stroke { circle(6f, 12f, 2.9f) },
        stroke { circle(18f, 5f, 2.9f) },
        stroke { circle(18f, 19f, 2.9f) }
    )

    "pin" -> vector(
        "pin_outline",
        stroke {
            moveTo(14.5f, 3.5f)
            lineTo(20.5f, 9.5f)
            lineTo(16.8f, 10.2f)
            lineTo(13.8f, 13.2f)
            lineTo(14.2f, 17.2f)
            lineTo(10.8f, 13.8f)
            lineTo(7.8f, 16.8f)
            lineTo(7.2f, 13.2f)
            lineTo(4.2f, 10.2f)
            lineTo(8.2f, 9.5f)
            close()
            moveTo(10.8f, 13.8f)
            lineTo(4f, 20.5f)
        }
    )
    "pin_off" -> vector(
        "pin_off_outline",
        stroke {
            moveTo(14.5f, 3.5f)
            lineTo(20.5f, 9.5f)
            lineTo(16.8f, 10.2f)
            lineTo(13.8f, 13.2f)
            lineTo(14.2f, 17.2f)
            lineTo(10.8f, 13.8f)
            lineTo(7.8f, 16.8f)
            lineTo(7.2f, 13.2f)
            lineTo(4.2f, 10.2f)
            lineTo(8.2f, 9.5f)
            close()
            moveTo(4f, 4f)
            lineTo(20f, 20f)
        }
    )
    "block" -> vector(
        "block_outline",
        stroke { circle(12f, 12f, 8.8f) },
        stroke(width = 2f) {
            moveTo(5.8f, 5.8f)
            lineTo(18.2f, 18.2f)
        }
    )
    "eye" -> vector(
        "eye_outline",
        stroke {
            moveTo(2.5f, 12f)
            curveTo(5.5f, 6.8f, 8.8f, 4.8f, 12f, 4.8f)
            curveTo(15.2f, 4.8f, 18.5f, 6.8f, 21.5f, 12f)
            curveTo(18.5f, 17.2f, 15.2f, 19.2f, 12f, 19.2f)
            curveTo(8.8f, 19.2f, 5.5f, 17.2f, 2.5f, 12f)
            close()
        },
        stroke { circle(12f, 12f, 3.2f) }
    )
    "eye_off" -> vector(
        "eye_off_outline",
        stroke {
            moveTo(2.5f, 12f)
            curveTo(5.5f, 6.8f, 8.8f, 4.8f, 12f, 4.8f)
            curveTo(15.2f, 4.8f, 18.5f, 6.8f, 21.5f, 12f)
            curveTo(18.5f, 17.2f, 15.2f, 19.2f, 12f, 19.2f)
            curveTo(8.8f, 19.2f, 5.5f, 17.2f, 2.5f, 12f)
            close()
        },
        stroke { circle(12f, 12f, 3.2f) },
        stroke(width = 2f) {
            moveTo(4f, 4f)
            lineTo(20f, 20f)
        }
    )
    "group" -> vector(
        "group_outline",
        stroke { circle(9f, 8.5f, 3.4f) },
        stroke {
            moveTo(3f, 20f)
            curveTo(3.6f, 16.2f, 6f, 14.4f, 9f, 14.4f)
            curveTo(12f, 14.4f, 14.4f, 16.2f, 15f, 20f)
        },
        stroke {
            moveTo(15.5f, 5.6f)
            curveTo(17.8f, 6.2f, 19.2f, 8.2f, 18.6f, 10.6f)
            moveTo(16.8f, 14.9f)
            curveTo(19.2f, 15.6f, 20.7f, 17.4f, 21f, 20f)
        }
    )
    "more" -> vector(
        "more_outline",
        fill { circle(5f, 12f, 1.9f) },
        fill { circle(12f, 12f, 1.9f) },
        fill { circle(19f, 12f, 1.9f) }
    )
    else -> vector(
        "fallback_outline",
        stroke { circle(12f, 12f, 8.8f) }
    )
}

// ---- Call-screen glyphs ---------------------------------------------------------
// Same designs the call screen used to draw on Canvas, now real vectors so
// they follow the owner's filled/outline pack like every other icon.

private fun callGlyph(name: String, filled: Boolean): ImageVector {
    val w = if (filled) 2.2f else 1.8f
    return when (name) {
        "record" -> vector(
            "call_record",
            stroke(width = w) { circle(12f, 12f, 7.4f) },
            fill { circle(12f, 12f, 4.1f) }
        )
        "mic", "mic_off" -> {
            val body: PathBuilder.() -> Unit = { roundRect(9f, 2.6f, 6f, 10.4f, 3f) }
            val parts = mutableListOf(
                if (filled) fill { body() } else stroke { body() },
                stroke(width = w) {
                    moveTo(5.6f, 11f)
                    curveTo(5.6f, 15.4f, 8.4f, 18f, 12f, 18f)
                    curveTo(15.6f, 18f, 18.4f, 15.4f, 18.4f, 11f)
                    moveTo(12f, 18f)
                    lineTo(12f, 21.4f)
                }
            )
            if (name == "mic_off") {
                parts += stroke(width = 2.2f) {
                    moveTo(4f, 20f)
                    lineTo(20f, 4f)
                }
            }
            vector("call_$name", *parts.toTypedArray())
        }
        "bluetooth" -> vector(
            "call_bluetooth",
            stroke(width = w) {
                moveTo(12f, 3f)
                lineTo(12f, 21f)
                moveTo(12f, 3f)
                lineTo(18f, 7.6f)
                lineTo(7.2f, 15.2f)
                moveTo(7.2f, 8.8f)
                lineTo(18f, 16.4f)
                lineTo(12f, 21f)
            }
        )
        "speaker", "route" -> vector(
            "call_$name",
            if (filled) {
                fill {
                    moveTo(3.4f, 9.6f)
                    lineTo(7.4f, 9.6f)
                    lineTo(12.6f, 5f)
                    lineTo(12.6f, 19f)
                    lineTo(7.4f, 14.4f)
                    lineTo(3.4f, 14.4f)
                    close()
                }
            } else {
                stroke {
                    moveTo(3.4f, 9.6f)
                    lineTo(7.4f, 9.6f)
                    lineTo(12.6f, 5f)
                    lineTo(12.6f, 19f)
                    lineTo(7.4f, 14.4f)
                    lineTo(3.4f, 14.4f)
                    close()
                }
            },
            stroke(width = w) {
                moveTo(15.6f, 9f)
                curveTo(17.2f, 10.4f, 17.2f, 13.6f, 15.6f, 15f)
            },
            stroke(width = w) {
                moveTo(18f, 6.6f)
                curveTo(20.6f, 9.2f, 20.6f, 14.8f, 18f, 17.4f)
            }
        )
        "keypad" -> vector(
            "call_keypad",
            fill {
                for (row in 0..2) for (col in 0..2) {
                    circle(6.2f + col * 5.8f, 6.2f + row * 5.8f, 1.8f)
                }
            }
        )
        "more" -> vector(
            "call_more",
            fill { circle(5f, 12f, 2.1f) },
            fill { circle(12f, 12f, 2.1f) },
            fill { circle(19f, 12f, 2.1f) }
        )
        "hold" -> vector(
            "call_hold",
            stroke(width = 3f) {
                moveTo(8.6f, 4.6f)
                lineTo(8.6f, 19.4f)
                moveTo(15.4f, 4.6f)
                lineTo(15.4f, 19.4f)
            }
        )
        "add_call" -> vector(
            "call_add_call",
            stroke(width = 2.4f) {
                moveTo(12f, 4.4f)
                lineTo(12f, 19.6f)
                moveTo(4.4f, 12f)
                lineTo(19.6f, 12f)
            }
        )
        "swap" -> vector(
            "call_swap",
            stroke(width = w) {
                moveTo(4f, 8.2f)
                lineTo(18.6f, 8.2f)
                moveTo(15f, 4.6f)
                lineTo(19f, 8.2f)
                lineTo(15f, 11.8f)
                moveTo(20f, 15.8f)
                lineTo(5.4f, 15.8f)
                moveTo(9f, 12.2f)
                lineTo(5f, 15.8f)
                lineTo(9f, 19.4f)
            }
        )
        "merge" -> vector(
            "call_merge",
            stroke(width = w) {
                moveTo(5.8f, 5f)
                curveTo(5.8f, 10f, 9f, 11.4f, 12f, 13f)
                lineTo(12f, 20.4f)
                moveTo(18.2f, 5f)
                curveTo(18.2f, 10f, 15f, 11.4f, 12f, 13f)
            },
            fill { circle(5.8f, 4.2f, 1.9f) },
            fill { circle(18.2f, 4.2f, 1.9f) }
        )
        "sim" -> vector(
            "call_sim",
            if (filled) {
                fill(evenOdd = true) {
                    roundRect(6f, 2.8f, 12f, 18.4f, 2.4f)
                    roundRect(9.2f, 9f, 5.6f, 6.4f, 1.2f)
                }
            } else {
                stroke { roundRect(6f, 2.8f, 12f, 18.4f, 2.4f) }
            },
            if (filled) {
                stroke(width = 1.4f) { roundRect(9.2f, 9f, 5.6f, 6.4f, 1.2f) }
            } else {
                stroke(width = 1.4f) { roundRect(9.2f, 9f, 5.6f, 6.4f, 1.2f) }
            }
        )
        "note" -> vector(
            "call_note",
            stroke(width = w) {
                moveTo(5f, 6.4f)
                lineTo(19f, 6.4f)
                moveTo(5f, 12f)
                lineTo(19f, 12f)
                moveTo(5f, 17.6f)
                lineTo(14f, 17.6f)
            }
        )
        else -> actionOutline("more")
    }
}

// ---- Dispatch -------------------------------------------------------------------

private val customCache = mutableMapOf<String, ImageVector>()

/**
 * A custom Lephono icon by name, or null when the name is a stock
 * material icon (ui/Theme.kt handles those). [filled] false = the
 * outlined form; rounded uses the filled form.
 */
fun lephonoCustomIcon(name: String, filled: Boolean): ImageVector? {
    val builder: ((Boolean) -> ImageVector)? = when (name) {
        "person_hair" -> ::personHair
        "person_phone" -> ::personPhone
        "mail_open" -> ::mailOpen
        "mail_half" -> ::mailHalf
        "chat" -> ::chat
        "dialpad" -> ::dialpad
        "phone_wave" -> ::phoneWave
        "clock" -> ::clock
        "history" -> ::history
        "note_page" -> ::notePage
        "note_sticky" -> ::noteSticky
        else -> null
    }
    if (builder != null) {
        return customCache.getOrPut("$name/${if (filled) "f" else "o"}") { builder(filled) }
    }
    // Action icons: only the outlined form is custom; filled/rounded
    // come from material in ui/Theme.kt.
    // Selection-action glyphs material core lacks in every pack:
    // always the custom drawing, filled or outline alike.
    if (name in SELECTION_ICON_NAMES ||
        name == "more" || (!filled && name in ACTION_OUTLINE_NAMES)
    ) {
        return customCache.getOrPut("$name/o") { actionOutline(name) }
    }
    return null
}

private val SELECTION_ICON_NAMES = setOf(
    "pin", "pin_off", "block", "eye", "eye_off", "group"
)

private val ACTION_OUTLINE_NAMES = setOf(
    "add", "close", "check", "back", "dropdown", "delete", "edit",
    "info", "play", "send", "share", "more"
)

/** Call-screen glyph vector in the chosen pack. */
fun lephonoCallGlyphIcon(glyphName: String, iconStyle: String): ImageVector {
    val filled = iconStyle != Settings.ICON_OUTLINE
    return customCache.getOrPut("glyph/$glyphName/${if (filled) "f" else "o"}") {
        callGlyph(glyphName, filled)
    }
}
