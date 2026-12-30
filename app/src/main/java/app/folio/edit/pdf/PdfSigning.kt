package app.folio.edit.pdf

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.Palette
import app.folio.edit.SheetAction
import app.folio.ui.EditTokens
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Tone
import app.folio.ui.Type
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/* A signature is a drawing kept on this phone, not an electronic signature. */

internal class KeptSignature(val file: File?, val shape: SignatureShape, val color: Int)

/** In a folder that Android never copies to a backup or to another phone. */
internal object Signatures {
    private fun folder(context: Context) = File(context.noBackupFilesDir, "signatures")

    fun list(context: Context): List<KeptSignature> =
        folder(context).listFiles()?.sortedBy { it.lastModified() }?.mapNotNull { read(it) }.orEmpty()

    private fun read(file: File): KeptSignature? = runCatching {
        val json = JSONObject(file.readText())
        val strokes = json.getJSONArray("strokes")
        val lines = List(strokes.length()) { i ->
            val line = strokes.getJSONArray(i)
            List(line.length() / 2) { Pt(line.getDouble(2 * it).toFloat(), line.getDouble(2 * it + 1).toFloat()) }
        }
        KeptSignature(file, SignatureShape(lines, json.getDouble("ratio").toFloat(), json.getDouble("line").toFloat()), json.getInt("color"))
    }.getOrNull()

    fun keep(context: Context, shape: SignatureShape, color: Int) {
        val strokes = JSONArray()
        shape.strokes.forEach { line ->
            val numbers = JSONArray()
            line.forEach {
                numbers.put(it.x.toDouble())
                numbers.put(it.y.toDouble())
            }
            strokes.put(numbers)
        }
        val json = JSONObject().put("ratio", shape.ratio.toDouble()).put("line", shape.line.toDouble()).put("color", color).put("strokes", strokes)
        runCatching {
            folder(context).mkdirs()
            File(folder(context), "${UUID.randomUUID()}.json").writeText(json.toString())
        }
    }

    fun drop(signature: KeptSignature) {
        signature.file?.delete()
    }
}

/** The strokes as drawn, brought into a frame of their own with room for the line's thickness. */
private fun shapeOf(strokes: List<List<Offset>>, width: Float): SignatureShape? {
    val points = strokes.flatten()
    if (points.isEmpty()) return null
    var left = points.minOf { it.x } - width
    var top = points.minOf { it.y } - width
    var wide = points.maxOf { it.x } + width - left
    var tall = points.maxOf { it.y } + width - top
    // A dot or a straight stroke must still make a frame that can be seen and taken
    if (tall < wide / 6) {
        top -= (wide / 6 - tall) / 2
        tall = wide / 6
    }
    if (wide < tall / 2) {
        left -= (tall / 2 - wide) / 2
        wide = tall / 2
    }
    return SignatureShape(strokes.map { line -> line.map { Pt((it.x - left) / wide, (it.y - top) / tall) } }, wide / tall, width / wide)
}

internal fun PdfEditor.openSigning() {
    finishTyping()
    selected = null
    signatures = Signatures.list(context)
    sheet = if (signatures.isEmpty()) Sheet.PAD else Sheet.SIGNATURES
}

/** Puts a signature in the middle of what is seen, chosen so that it can be moved and sized at once. */
internal fun PdfEditor.place(shape: SignatureShape, color: Int) {
    sheet = null
    val pages = view ?: return
    val index = pages.current
    val middle = place(Offset(pages.width / 2f, pages.height * .45f), index) ?: return
    val page = middle.shape
    val turn = middle.ref.turn
    val wide = if (turn % 180 == 0) page.width else page.height
    val tall = if (turn % 180 == 0) page.height else page.width
    var width = minOf(150f, wide * .38f)
    var height = width / shape.ratio
    if (height > tall * .3f) {
        height = tall * .3f
        width = height * shape.ratio
    }
    val centre = middle.point.turned(page.width, page.height, turn)
    val x = (centre.x - width / 2).coerceIn(0f, maxOf(0f, wide - width))
    val y = (centre.y - height / 2).coerceIn(0f, maxOf(0f, tall - height))
    val area = Box(x, y, x + width, y + height).unturned(page.width, page.height, turn)
    val id = newId()
    settle()
    change(AddMarks(listOf(Signature(id, middle.ref.id, area, shape, color, turn))))
    selected = id
}

internal fun PdfEditor.resizeSignature(factor: Float) {
    val mark = model.marks.find { it.id == selected } as? Signature ?: return
    val shape = shapeOf(mark.page) ?: return
    val area = mark.area
    val x = (area.left + area.right) / 2
    val y = (area.top + area.bottom) / 2
    val half = (area.width * factor).coerceIn(24f, shape.width) / area.width
    change(ChangeMark(mark.copy(area = Box(x - area.width * half / 2, y - area.height * half / 2, x + area.width * half / 2, y + area.height * half / 2))), "sig:${mark.id}")
}

@Composable
internal fun SigningSheets(editor: PdfEditor) {
    when (editor.sheet) {
        Sheet.SIGNATURES -> Kept(editor)
        Sheet.PAD -> Pad(editor)
        else -> Unit
    }
}

@Composable
private fun Kept(editor: PdfEditor) {
    val context = LocalContext.current
    ActionSheet(
        stringResource(R.string.pdf_sign_title),
        listOf(SheetAction(stringResource(R.string.pdf_sign_new)) { editor.sheet = Sheet.PAD }),
        { editor.sheet = null }, icon = Icons.Signature,
    ) {
        val use = stringResource(R.string.pdf_sign_use)
        editor.signatures.forEach { kept ->
            Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).height(104.dp).clip(RoundedCornerShape(18.dp)).background(EditTokens.pad)
                        .clickable { editor.place(kept.shape, kept.color) }.semantics { contentDescription = use }.padding(10.dp),
                ) {
                    Drawn(editor, kept)
                }
                IconButton(Icons.Trash, stringResource(R.string.pdf_sign_delete)) {
                    Signatures.drop(kept)
                    editor.signatures = Signatures.list(context)
                }
            }
        }
        Text(stringResource(R.string.pdf_sign_private), Modifier.padding(top = 12.dp), Folio.textDim, style = Type.small)
    }
}

@Composable
private fun Drawn(editor: PdfEditor, kept: KeptSignature) {
    val context = LocalContext.current
    val painter = remember { Painter(context.resources.getFont(R.font.onest), editor.widths) }
    Canvas(Modifier.fillMaxSize()) {
        val width = minOf(size.width, size.height * kept.shape.ratio)
        val height = width / kept.shape.ratio
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            canvas.translate((size.width - width) / 2, (size.height - height) / 2)
            painter.strokes(canvas, kept.shape, width, height, kept.color)
            canvas.restore()
        }
    }
}

/** The white field to sign on with a finger. */
@Composable
private fun Pad(editor: PdfEditor) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val line = with(density) { 3.dp.toPx() }
    val strokes = remember { ArrayList<ArrayList<Offset>>() }
    var drawn by remember { mutableIntStateOf(0) }
    var color by remember { mutableIntStateOf(Inks.pen[0]) }
    var keep by remember { mutableStateOf(true) }
    ActionSheet(
        stringResource(R.string.pdf_sign_draw),
        listOf(
            SheetAction(stringResource(R.string.pdf_sign_place), Tone.MAIN) {
                shapeOf(strokes, line)?.let {
                    if (keep) Signatures.keep(context, it, color)
                    editor.place(it, color)
                }
            },
            SheetAction(stringResource(R.string.pdf_sign_clear)) {
                strokes.clear()
                drawn++
            },
        ),
        { editor.sheet = null },
    ) {
        val label = stringResource(R.string.pdf_sign_pad)
        Canvas(
            Modifier.padding(top = 14.dp).fillMaxWidth().height(190.dp).clip(RoundedCornerShape(18.dp)).background(EditTokens.pad).clipToBounds()
                .semantics { contentDescription = label }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // Every move is taken, or the sheet would slide under the finger
                        down.consume()
                        val stroke = arrayListOf(down.position)
                        strokes.add(stroke)
                        drawn++
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            stroke.add(change.position)
                            drawn++
                        }
                    }
                },
        ) {
            drawn
            val y = size.height * .77f
            drawLine(
                EditTokens.padLine, Offset(24.dp.toPx(), y), Offset(size.width - 24.dp.toPx(), y), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx())),
            )
            for (stroke in strokes) {
                if (stroke.size == 1) drawCircle(Color(color), line / 2, stroke[0])
                for (i in 1 until stroke.size) drawLine(Color(color), stroke[i - 1], stroke[i], line, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        Row(Modifier.padding(top = 8.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val names = listOf(stringResource(R.string.pdf_colour_blue), stringResource(R.string.pdf_colour_black))
            val two = Inks.pen.take(2)
            Palette(two.map(::Color), Color(color), { picked -> color = two.first { Color(it) == picked } }, Modifier.width(112.dp), names)
            Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
                val words = stringResource(R.string.pdf_sign_keep)
                Text(words, color = Folio.text, style = Type.body)
                Switch(keep, { keep = it }, Modifier.semantics { contentDescription = words })
            }
        }
    }
}
