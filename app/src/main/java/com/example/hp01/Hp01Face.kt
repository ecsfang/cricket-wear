package com.example.hp01

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText

/**
 * Geometry of the watch face. All values are pixels in a photo of the real HP-01
 * (534 x 573), so the drawing can be compared directly with that photo.
 */
object Geo {
    /** Panning is limited to this box: display top down to just below the bottom keys. */
    const val BOUNDS_L = 58f
    const val BOUNDS_T = 100f
    const val BOUNDS_R = 478f
    const val BOUNDS_B = 440f

    /**
     * Default view. The circle is deliberately smaller than the one that would contain the whole
     * display window, so the round screen cuts the window's top corners (like the round watch case)
     * while the digits and all keys, including the bottom row, stay fully visible.
     * View centre is the middle of the BOUNDS box.
     */
    const val VIEW_CX = 268f
    const val VIEW_CY = 270f
    const val VIEW_RADIUS = 228f

    val CASE = Rect(38f, 62f, 497f, 478f)
    val GLASS = Rect(58f, 98f, 478f, 462f)
    val WINDOW = Rect(64f, 104f, 472f, 180f)
    const val STRIP_BOTTOM = 212f
    // The window centre is 268; compose adds the letter spacing after the last letter too, so shift by half of it.
    const val BRAND_CX = 269f
    const val BRAND_CY = 196f

    // Keys are circles on a 50 px pitch.
    const val COL_X0 = 114f
    const val COL_PITCH = 50f
    val ROW_Y = floatArrayOf(249f, 303f, 358f, 412f)
    const val KEY_R = 15.5f
    const val LEGEND_Y = 330.5f
    private const val CELL_HALF_W = 25f
    private const val CELL_HALF_H = 27f

    // LED digits, measured on a sharper photo: the real segments are very thin lines.
    const val DIG_X0 = 118.7f // centre of the first (sign) cell; 9 cells
    const val DIG_PITCH = 35.8f
    const val DIG_W = 17f
    const val DIG_H = 25f
    const val DIG_TH = 2.4f
    const val DIG_TOP = 120.5f

    // Colon dots sit slightly right of the cell centre, near the top and bottom of the digit.
    const val COLON_DX = 1.5f
    const val COLON_FRAC_TOP = 0.17f
    const val COLON_FRAC_BOTTOM = 0.79f
    const val DOT_W = 5.2f
    const val DOT_H = 4.0f

    fun keyCenter(row: Int, col: Int) = Offset(COL_X0 + col * COL_PITCH, ROW_Y[row])

    /** Hit test on the whole grid cell around each key, so gaps between keys are not dead zones. */
    fun hitKey(x: Float, y: Float): KeyDef? {
        for ((r, row) in KeyLayout.rows.withIndex()) {
            for ((c, def) in row.withIndex()) {
                val k = keyCenter(r, c)
                if (kotlin.math.abs(x - k.x) <= CELL_HALF_W && kotlin.math.abs(y - k.y) <= CELL_HALF_H) return def
            }
        }
        return null
    }
}

/** Colours, picked from the photo. Kept in one place so they are easy to adjust. */
object Palette {
    // The case uses the same dark colours as the keypad panel (silver watch, no gold).
    val rimTop = Color(0xFF46474C)
    val rimBottom = Color(0xFF1E1F22)

    val glassTop = Color(0xFF17171A)
    val glassBottom = Color(0xFF0A0A0B)
    // The real window is almost black with a slight red tint, a bit redder under the digits.
    val windowTop = Color(0xFF160B11)
    val windowMid = Color(0xFF1C0306)
    val windowBottom = Color(0xFF2C0004)
    val windowShade = Color(0x40000000)
    val stripTop = Color(0xFF1B1B1F)
    val stripBottom = Color(0xFF141417)
    val panelTop = Color(0xFF151519)
    val panelBottom = Color(0xFF080809)
    val separator = Color(0xFF5A5A62)
    val brandText = Color(0xFFE2E2E6)

    val led = Color(0xFFEA2028)
    val ledGlow = Color(0x2AFF2030) // faint halo; a strong one makes thin segments look blurry
    val ledGhost = Color(0x16FF2030) // unlit segments are faintly visible in the real display

    val keyLabel = Color(0xFFF0F0F0)
    val goldLabel = Color(0xFFE8A63A)
    val legend = Color(0xFFD9A441)

    val collarTop = Color(0xFF4A4E56)
    val collarBottom = Color(0xFF9CA1AA)
    val collarInner = Color(0xFF07080B)
    val fingerRing = Color(0xC86A6E78)
    val discCenter = Color(0xFF5A6280)
    val discMid = Color(0xFF242938)
    val discEdge = Color(0xFF0C0D13)
    val discPressedCenter = Color(0xFF2A2D36)
    val discPressedEdge = Color(0xFF0B0C10)
}

class FaceStyles(
    val key: TextStyle,
    val legend: TextStyle,
    val brand: TextStyle,
)

fun DrawScope.drawFace(
    lit: Boolean,
    cells: List<Cell>,
    pressedId: String?,
    measurer: TextMeasurer,
    styles: FaceStyles,
) {
    drawCase()
    drawGlass(measurer, styles.brand)
    drawDigits(cells, lit)
    for ((r, row) in KeyLayout.rows.withIndex()) {
        for ((c, def) in row.withIndex()) {
            drawKey(Geo.keyCenter(r, c), def, def.id == pressedId, measurer, styles.key)
        }
    }
    for ((c, spec) in KeyLayout.legendsUnderRow2.withIndex()) {
        drawLegend(Geo.COL_X0 + c * Geo.COL_PITCH, Geo.LEGEND_Y, spec, measurer, styles.legend)
    }
}

/**
 * Case: the same dark background as the keypad panel, with a thin darker-grey rim.
 * The fill reaches far beyond the face so the whole round screen is always covered.
 */
private fun DrawScope.drawCase() {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Palette.panelTop, Palette.panelBottom),
            startY = Geo.STRIP_BOTTOM,
            endY = Geo.GLASS.bottom,
        ),
        topLeft = Offset(-400f, -400f),
        size = Size(1300f, 1300f),
    )
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Palette.rimTop, Palette.rimBottom),
            startY = Geo.CASE.top,
            endY = Geo.CASE.bottom,
        ),
        topLeft = Geo.CASE.topLeft,
        size = Geo.CASE.size,
        cornerRadius = CornerRadius(52f),
        style = Stroke(width = 5f),
    )
}

/** Black glass with the red display window, brand strip and the keypad panel. */
private fun DrawScope.drawGlass(measurer: TextMeasurer, brandStyle: TextStyle) {
    val glass = Geo.GLASS
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Palette.glassTop, Palette.glassBottom),
            startY = glass.top,
            endY = glass.bottom,
        ),
        topLeft = glass.topLeft,
        size = glass.size,
        cornerRadius = CornerRadius(28f),
    )

    val win = Geo.WINDOW
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Palette.windowTop,
            0.5f to Palette.windowMid,
            1f to Palette.windowBottom,
            startY = win.top,
            endY = win.bottom,
        ),
        topLeft = win.topLeft,
        size = win.size,
        cornerRadius = CornerRadius(10f),
    )
    // Darker top edge of the red window.
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Palette.windowShade,
            0.25f to Color.Transparent,
            1f to Color.Transparent,
            startY = win.top,
            endY = win.bottom,
        ),
        topLeft = win.topLeft,
        size = win.size,
        cornerRadius = CornerRadius(10f),
    )

    val glassPath = Path().apply { addRoundRect(RoundRect(glass, CornerRadius(28f))) }
    clipPath(glassPath) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Palette.stripTop, Palette.stripBottom),
                startY = win.bottom,
                endY = Geo.STRIP_BOTTOM,
            ),
            topLeft = Offset(glass.left, win.bottom),
            size = Size(glass.width, Geo.STRIP_BOTTOM - win.bottom),
        )
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Palette.panelTop, Palette.panelBottom),
                startY = Geo.STRIP_BOTTOM,
                endY = glass.bottom,
            ),
            topLeft = Offset(glass.left, Geo.STRIP_BOTTOM),
            size = Size(glass.width, glass.bottom - Geo.STRIP_BOTTOM),
        )
        drawRect(
            color = Palette.separator,
            topLeft = Offset(glass.left, Geo.STRIP_BOTTOM),
            size = Size(glass.width, 1.6f),
        )
    }

    val brand = measurer.measure("HEWLETT  \u2022  PACKARD", brandStyle)
    drawText(
        textLayoutResult = brand,
        topLeft = Offset(
            Geo.BRAND_CX - brand.size.width / 2f,
            Geo.BRAND_CY - brand.size.height / 2f,
        ),
    )
}

/**
 * Draws the nine LED cells. Unlit segments are drawn very faintly (visible in the real display),
 * lit segments are thin crisp shapes with only a faint halo.
 */
private fun DrawScope.drawDigits(cells: List<Cell>, lit: Boolean) {
    val litPaths = ArrayList<Path>()
    val ghostPaths = ArrayList<Path>()
    val litDots = ArrayList<Offset>()
    val ghostDots = ArrayList<Offset>()

    for ((i, cell) in cells.withIndex()) {
        val cx = Geo.DIG_X0 + i * Geo.DIG_PITCH
        // Every LED module has two dots (upper and lower); they are faintly visible when unlit.
        val upper = Offset(cx + Geo.COLON_DX, Geo.DIG_TOP + Geo.DIG_H * Geo.COLON_FRAC_TOP)
        val lower = Offset(cx + Geo.COLON_DX, Geo.DIG_TOP + Geo.DIG_H * Geo.COLON_FRAC_BOTTOM)
        ghostDots += upper
        ghostDots += lower
        when (cell.glyph) {
            ':' -> { litDots += upper; litDots += lower }
            '.' -> litDots += lower
            else -> {
                val left = cx - Geo.DIG_W / 2f
                for (seg in "abcdefg") {
                    ghostPaths += segmentPath(seg, left, Geo.DIG_TOP, Geo.DIG_W, Geo.DIG_H, Geo.DIG_TH)
                }
                for (seg in SEGMENTS[cell.glyph].orEmpty()) {
                    litPaths += segmentPath(seg, left, Geo.DIG_TOP, Geo.DIG_W, Geo.DIG_H, Geo.DIG_TH)
                }
            }
        }
    }

    for (p in ghostPaths) drawPath(p, Palette.ledGhost)
    for (d in ghostDots) drawDot(d, Palette.ledGhost, 1f)
    if (!lit) return

    for (p in litPaths) {
        drawPath(p, Palette.ledGlow, style = Stroke(width = Geo.DIG_TH * 2.4f, join = StrokeJoin.Round))
    }
    for (d in litDots) drawDot(d, Palette.ledGlow, 1.8f)
    for (p in litPaths) drawPath(p, Palette.led)
    for (d in litDots) drawDot(d, Palette.led, 1f)
}

private fun DrawScope.drawDot(center: Offset, color: Color, scale: Float) {
    val w = Geo.DOT_W * scale
    val h = Geo.DOT_H * scale
    drawOval(color, topLeft = Offset(center.x - w / 2f, center.y - h / 2f), size = Size(w, h))
}

private fun DrawScope.drawKey(
    c: Offset,
    def: KeyDef,
    pressed: Boolean,
    measurer: TextMeasurer,
    style: TextStyle,
) {
    val ctr = if (pressed) c + Offset(0f, 1.2f) else c
    val rad: Float
    if (def.kind == KeyKind.COLLAR) {
        // Recessed key sitting in a metal collar.
        drawCircle(
            brush = Brush.verticalGradient(
                listOf(Palette.collarTop, Palette.collarBottom),
                startY = ctr.y - 20f,
                endY = ctr.y + 20f,
            ),
            radius = 20f,
            center = ctr,
        )
        drawCircle(Palette.collarInner, radius = 17.6f, center = ctr)
        rad = 15.6f
    } else {
        drawCircle(Color.Black.copy(alpha = 0.63f), radius = Geo.KEY_R + 2f, center = ctr + Offset(0f, 1f))
        if (def.kind == KeyKind.FINGER) {
            drawCircle(Palette.fingerRing, radius = Geo.KEY_R + 1.5f, center = ctr, style = Stroke(width = 1.4f))
        }
        rad = Geo.KEY_R
    }

    val stops = if (pressed) {
        arrayOf(0f to Palette.discPressedCenter, 1f to Palette.discPressedEdge)
    } else {
        arrayOf(0f to Palette.discCenter, 0.55f to Palette.discMid, 1f to Palette.discEdge)
    }
    drawCircle(
        brush = Brush.radialGradient(
            *stops,
            center = Offset(ctr.x - 4f, ctr.y - 6f),
            radius = rad * 1.5f,
        ),
        radius = rad,
        center = ctr,
    )
    // Glossy highlight near the top of the key.
    drawOval(
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.28f), Color.Transparent),
            startY = ctr.y - 16f,
            endY = ctr.y - 1f,
        ),
        topLeft = Offset(ctr.x - 8.5f, ctr.y - 15.5f),
        size = Size(15f, 14f),
    )
    // Dark upper edge, light lower edge.
    drawCircle(
        brush = Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.78f),
            0.6f to Color.Transparent,
            1f to Color(0x789AA0B8),
            startY = ctr.y - rad,
            endY = ctr.y + rad,
        ),
        radius = rad - 0.5f,
        center = ctr,
        style = Stroke(width = 1.2f),
    )

    if (def.kind == KeyKind.SHIFT) {
        val tri = Path().apply {
            moveTo(ctr.x, ctr.y - 7.5f)
            lineTo(ctr.x + 8f, ctr.y + 6f)
            lineTo(ctr.x - 8f, ctr.y + 6f)
            close()
        }
        drawPath(tri, Palette.goldLabel, style = Stroke(width = 2.3f, join = StrokeJoin.Round))
    } else {
        val labelStyle = if (def.kind == KeyKind.FINGER) style.copy(color = Palette.goldLabel) else style
        val layout = measurer.measure(def.label, labelStyle)
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(
                ctr.x - layout.size.width / 2f,
                ctr.y + 0.5f - layout.size.height / 2f,
            ),
        )
    }
}

private fun DrawScope.drawLegend(
    x: Float,
    y: Float,
    spec: String,
    measurer: TextMeasurer,
    style: TextStyle,
) {
    val gold = Palette.legend

    fun text(t: String, cx: Float) {
        val layout = measurer.measure(t, style)
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(cx - layout.size.width / 2f, y - layout.size.height / 2f),
        )
    }

    fun triangle(cx: Float) {
        val p = Path().apply {
            moveTo(cx - 3.2f, y - 3.8f)
            lineTo(cx + 3.2f, y)
            lineTo(cx - 3.2f, y + 3.8f)
            close()
        }
        drawPath(p, gold)
    }

    when (spec) {
        "<>" -> {
            // Exchange arrows: one pointing right, one pointing left.
            for ((yy, dir) in listOf((y - 3.2f) to 1f, (y + 3.2f) to -1f)) {
                drawLine(gold, Offset(x - 6f, yy), Offset(x + 6f, yy), strokeWidth = 1.4f)
                val hx = x + 6f * dir
                val head = Path().apply {
                    moveTo(hx, yy)
                    lineTo(hx - 3.5f * dir, yy - 2.8f)
                    lineTo(hx - 3.5f * dir, yy + 2.8f)
                    close()
                }
                drawPath(head, gold)
            }
        }
        "T>" -> {
            text("T", x - 4f)
            triangle(x + 6f)
        }
        ">T" -> {
            triangle(x - 7f)
            text("T", x + 3f)
        }
        else -> text(spec, x)
    }
}

// ---- Seven-segment glyphs ---------------------------------------------------------

private val SEGMENTS: Map<Char, String> = mapOf(
    '0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg",
    '5' to "acdfg", '6' to "acdefg", '7' to "abc", '8' to "abcdefg", '9' to "abcdfg",
    '-' to "g", ' ' to "",
)

private fun segmentPath(seg: Char, l: Float, t: Float, w: Float, h: Float, th: Float): Path {
    val ht = th / 2f
    val g = 0.6f
    val yMid = t + h / 2f
    return when (seg) {
        'a' -> hSeg(l + ht + g, l + w - ht - g, t + ht, ht)
        'g' -> hSeg(l + ht + g, l + w - ht - g, yMid, ht)
        'd' -> hSeg(l + ht + g, l + w - ht - g, t + h - ht, ht)
        'f' -> vSeg(l + ht, t + ht + g, yMid - g, ht)
        'b' -> vSeg(l + w - ht, t + ht + g, yMid - g, ht)
        'e' -> vSeg(l + ht, yMid + g, t + h - ht - g, ht)
        else -> vSeg(l + w - ht, yMid + g, t + h - ht - g, ht) // 'c'
    }
}

private fun hSeg(x1: Float, x2: Float, yc: Float, ht: Float): Path = Path().apply {
    moveTo(x1, yc)
    lineTo(x1 + ht, yc - ht)
    lineTo(x2 - ht, yc - ht)
    lineTo(x2, yc)
    lineTo(x2 - ht, yc + ht)
    lineTo(x1 + ht, yc + ht)
    close()
}

private fun vSeg(xc: Float, y1: Float, y2: Float, ht: Float): Path = Path().apply {
    moveTo(xc, y1)
    lineTo(xc + ht, y1 + ht)
    lineTo(xc + ht, y2 - ht)
    lineTo(xc, y2)
    lineTo(xc - ht, y2 - ht)
    lineTo(xc - ht, y1 + ht)
    close()
}
