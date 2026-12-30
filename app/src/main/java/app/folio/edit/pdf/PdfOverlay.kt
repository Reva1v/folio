package app.folio.edit.pdf

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import app.folio.ui.EditTokens

/** Where a page lies on the screen: [corner] of the page as seen, [scale] pixels for a point, turned by [turn]. */
internal class OnScreen(val shape: PageShape, val turn: Int, val corner: Offset, val scale: Float) {
    fun at(p: Pt): Offset {
        val seen = p.turned(shape.width, shape.height, turn)
        return Offset(corner.x + seen.x * scale, corner.y + seen.y * scale)
    }

    fun rect(box: Box): Rect {
        val a = at(Pt(box.left, box.top))
        val b = at(Pt(box.right, box.bottom))
        return Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }

    /**
     * Something that reads upright when the page is turned by [own]: where its top left corner is now, how it is turned
     * on the screen, and its size in pixels.
     */
    fun upright(area: Box, own: Int): Upright {
        val seen = area.turned(shape.width, shape.height, own)
        val corner = at(Pt(seen.left, seen.top).unturned(shape.width, shape.height, own))
        return Upright(corner, ((turn - own + 360) % 360).toFloat(), seen.width * scale, seen.height * scale)
    }
}

internal class Upright(val corner: Offset, val angle: Float, val width: Float, val height: Float)

/** Draws marks over a page the way their appearances in the file draw them. */
internal class Painter(typeface: Typeface, private val widths: FontWidths) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }

    fun DrawScope.mark(mark: PdfMark, page: OnScreen) {
        when (mark) {
            is TextMark -> text(mark, page)
            is Ink -> mark.strokes.forEach { line(it.map(page::at), Color(mark.color), mark.width * page.scale) }
            is TextBox -> typed(mark, page)
            is Note -> pin(page.at(mark.at), page.scale)
            is Signature -> signature(mark, page)
        }
    }

    private fun DrawScope.text(mark: TextMark, page: OnScreen) {
        val color = Color(mark.color)
        for (quad in mark.quads) {
            if (mark.kind == TextKind.HIGHLIGHT) {
                val rect = page.rect(quad)
                drawRect(color, rect.topLeft, rect.size, blendMode = BlendMode.Multiply)
                continue
            }
            val shape = page.shape
            val seen = quad.turned(shape.width, shape.height, mark.turn)
            val y = if (mark.kind == TextKind.UNDERLINE) seen.bottom - seen.height * .08f else seen.top + seen.height * .55f
            drawLine(
                color, page.at(Pt(seen.left, y).unturned(shape.width, shape.height, mark.turn)),
                page.at(Pt(seen.right, y).unturned(shape.width, shape.height, mark.turn)),
                (seen.height * .075f).coerceAtLeast(.7f) * page.scale,
            )
        }
    }

    private fun DrawScope.line(points: List<Offset>, color: Color, width: Float) {
        if (points.size == 1) {
            drawCircle(color, width / 2, points[0])
            return
        }
        drawPath(smooth(points), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.typed(mark: TextBox, page: OnScreen) {
        val box = page.upright(mark.area, mark.turn)
        val seen = mark.area.turned(page.shape.width, page.shape.height, mark.turn)
        words(widths.wrap(mark.text, mark.size, seen.width - 2 * TextSet.PAD_X), box, mark.size * page.scale, mark.color, page.scale)
    }

    /** Lines of text set as [TextSet] says, in an upright box. */
    fun DrawScope.words(lines: List<String>, box: Upright, size: Float, color: Int, scale: Float) {
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.translate(box.corner.x, box.corner.y)
            native.rotate(box.angle)
            paint.textSize = size
            paint.color = color
            lines.forEachIndexed { i, line ->
                native.drawText(line, TextSet.PAD_X * scale, TextSet.PAD_Y * scale + size * (TextSet.BASE + i * TextSet.LINE), paint)
            }
            native.restore()
        }
    }

    private fun DrawScope.pin(at: Offset, scale: Float) {
        val side = PIN * scale
        val s = side / 20
        val origin = Offset(at.x - side / 2, at.y - side / 2)
        drawRoundRect(EditTokens.pin, origin + Offset(s, s), Size(18 * s, 18 * s), CornerRadius(6 * s))
        for ((y, end) in listOf(7f to 15f, 10f to 15f, 13f to 11f)) {
            drawLine(EditTokens.noteInk, origin + Offset(5 * s, y * s), origin + Offset(end * s, y * s), 1.4f * s, StrokeCap.Round)
        }
    }

    private fun DrawScope.signature(mark: Signature, page: OnScreen) {
        val box = page.upright(mark.area, mark.turn)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.translate(box.corner.x, box.corner.y)
            native.rotate(box.angle)
            strokes(native, mark.shape, box.width, box.height, mark.color)
            native.restore()
        }
    }

    /** A signature filling a frame of this size. */
    fun strokes(canvas: android.graphics.Canvas, shape: SignatureShape, width: Float, height: Float, color: Int) {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = shape.line * width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        for (stroke in shape.strokes) {
            val points = stroke.map { Offset(it.x * width, it.y * height) }
            if (points.isEmpty()) continue
            val path = android.graphics.Path()
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size - 1) {
                path.quadTo(points[i].x, points[i].y, (points[i].x + points[i + 1].x) / 2, (points[i].y + points[i + 1].y) / 2)
            }
            path.lineTo(points.last().x, points.last().y)
            canvas.drawPath(path, pen)
        }
    }

    fun DrawScope.fieldFrame(rect: Rect, focused: Boolean, check: Boolean) {
        val corner = CornerRadius(if (check) 3f * density else 2f * density)
        drawRoundRect(EditTokens.formFill, rect.topLeft, rect.size, corner)
        drawRoundRect(
            if (focused) EditTokens.handle else if (check) EditTokens.checkLine else EditTokens.formLine,
            rect.topLeft, rect.size, corner, Stroke((if (focused) 2f else 1f) * density),
        )
    }

    /** A form field as it stands now, over the picture of the page. */
    fun DrawScope.field(spot: FieldSpot, value: String, page: OnScreen, typed: Boolean) {
        val rect = page.rect(spot.box)
        val check = spot.kind == FieldKind.CHECK || spot.kind == FieldKind.RADIO
        fieldFrame(rect, typed, check)
        if (check) {
            if (value == spot.state) tick(rect)
            return
        }
        if (typed || value.isEmpty()) return
        val box = page.upright(spot.box, spot.turn)
        val wide = box.width / page.scale
        val tall = box.height / page.scale
        var text = if (spot.kind == FieldKind.CHOICE) spot.labels.getOrNull(spot.options.indexOf(value)) ?: value else value
        if (spot.secret) text = "*".repeat(text.length)
        var points = spot.size
        if (points <= 0) {
            points = if (spot.multiline) 10f else minOf(tall * .66f, 14f)
            while (!spot.multiline && points > 4 && widths.of(text, points) > wide - 4) points -= .5f
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.translate(box.corner.x, box.corner.y)
            native.rotate(box.angle)
            native.clipRect(0f, 0f, box.width, box.height)
            paint.textSize = points * page.scale
            paint.color = EditTokens.formInk.toArgb()
            if (spot.multiline) {
                widths.wrap(text, points, wide - 4).forEachIndexed { i, line ->
                    native.drawText(line, 2 * page.scale, (2 + points * (.95f + i * 1.2f)) * page.scale, paint)
                }
            } else {
                native.drawText(text.replace('\n', ' '), 2 * page.scale, box.height / 2 + points * page.scale * .34f, paint)
            }
            native.restore()
        }
    }

    fun DrawScope.tick(rect: Rect) {
        val side = minOf(rect.width, rect.height)
        val o = rect.center - Offset(side / 2, side / 2)
        line(listOf(o + Offset(side * .2f, side * .52f), o + Offset(side * .42f, side * .74f), o + Offset(side * .82f, side * .26f)), Color(EditTokens.formInk.toArgb()), side * .12f)
    }
}

/** The curve the file draws: through the middles of the segments, the points pulling it. */
private fun smooth(points: List<Offset>) = Path().apply {
    moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size - 1) {
        quadraticTo(points[i].x, points[i].y, (points[i].x + points[i + 1].x) / 2, (points[i].y + points[i + 1].y) / 2)
    }
    lineTo(points.last().x, points.last().y)
}
