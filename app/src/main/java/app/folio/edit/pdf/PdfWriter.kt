package app.folio.edit.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Calendar
import java.util.Collections
import java.util.IdentityHashMap
import java.util.UUID

/**
 * Applies a [PdfModel] to the working copy and writes a new file. Marks and fields alone are appended to the original
 * bytes; changed pages or an encrypted file make the file written anew. [font] is the app's own: PDF's standard fonts
 * have no Cyrillic.
 */
class PdfWriter(private val font: ByteArray) {
    val widths = FontWidths(font)

    /**
     * [added] are the files pages were added from, in the order of their source numbers. [bare] writes only the pages,
     * without any mark we can edit: what the screen lays its own marks over.
     */
    fun write(
        work: File, password: String?, content: PdfContent, added: List<File>, model: PdfModel, target: File, bare: Boolean = false,
    ) {
        val anew = content.encrypted || bare || model.pages != content.start.pages
        if (!anew) {
            val expected = attempt(work, password, content, added, model, target, anew = false, bare = false)
            // PDFs are often broken in small ways that an appended change cannot live with: read it back
            if (runCatching { reads(target, password, expected) }.getOrDefault(false)) return
            target.delete()
        }
        attempt(work, password, content, added, model, target, anew = true, bare = bare)
    }

    private fun reads(file: File, password: String?, expected: Map<Int, Int>) = openPdf(file, password).use { document ->
        expected.all { (page, count) -> (document.getPage(page).cosObject.array(COSName.ANNOTS)?.size() ?: 0) == count }
    }

    /** Returns how many annotations each touched page has now. */
    private fun attempt(
        work: File, password: String?, content: PdfContent, added: List<File>, model: PdfModel, target: File,
        anew: Boolean, bare: Boolean,
    ): Map<Int, Int> {
        val others = HashMap<Int, PDDocument>()
        openPdf(work, password).use { document ->
            try {
                // Others may go on typing into a filled form, so it gets the whole font; words alone take only their letters
                val write = Writing(document, subset = model.fields.isEmpty())
                val original = (0 until document.numberOfPages).map { document.getPage(it) }

                // What has to leave the file is found by its old places, before anything moves
                val now = model.marks.associateBy { it.id }
                val dropped = identitySet<COSDictionary>()
                val kept = HashSet<Int>()
                val touched = LinkedHashSet<Int>()
                for ((id, origin) in content.origins) {
                    val mark = now[id]
                    if (!bare && mark === origin.mark) {
                        kept += id
                        continue
                    }
                    val dict = original[origin.page].cosObject.array(COSName.ANNOTS)?.getObject(origin.slot) as? COSDictionary ?: continue
                    if (!bare && mark is Note && origin.mark is Note) {
                        // Changed in place: what another program knows about the note stays
                        val turn = model.pages.find { it.id == mark.page }?.turn ?: 0
                        write.moveNote(dict, mark, content.shapes[origin.page], turn)
                        kept += id
                    } else {
                        dropped.add(dict)
                        dict.getDictionaryObject(Keys.POPUP)?.let { if (it is COSDictionary) dropped.add(it) }
                    }
                    touched += origin.page
                }

                val pageOf = HashMap<Int, PDPage>()
                val shapeOf = HashMap<Int, PageShape>()
                if (model.pages == content.start.pages) {
                    for (ref in model.pages) {
                        pageOf[ref.id] = original[ref.index]
                        shapeOf[ref.id] = content.shapes[ref.index]
                    }
                } else {
                    arrange(document, original, content, added, model, others, pageOf, shapeOf)
                }

                val fresh = if (bare) emptyList() else model.marks.filter { it.id !in kept && it.page in pageOf }
                val byPage = fresh.groupBy { it.page }
                val turnOf = model.pages.associate { it.id to it.turn }
                val indexOf = IdentityHashMap<COSDictionary, Int>()
                document.pages.forEachIndexed { i, page -> indexOf[page.cosObject] = i }

                val expected = HashMap<Int, Int>()
                val pagesToRewrite = LinkedHashSet<PDPage>()
                touched.forEach { pagesToRewrite += original[it] }
                byPage.keys.forEach { pagesToRewrite += pageOf.getValue(it) }
                val ids = pageOf.entries.associate { it.value to it.key }
                for (page in pagesToRewrite) {
                    val index = indexOf[page.cosObject] ?: continue
                    val old = page.cosObject.array(COSName.ANNOTS)
                    val next = COSArray()
                    if (old != null) {
                        for (i in 0 until old.size()) {
                            val dict = old.getObject(i) as? COSDictionary
                            if (dict != null && (dict in dropped || dict.getDictionaryObject(Keys.REPLY)?.let { it in dropped } == true)) continue
                            next.add(old.get(i))
                        }
                    }
                    val id = ids[page]
                    byPage[id]?.forEach { mark -> next.add(write.annotation(mark, page, shapeOf.getValue(mark.page), turnOf.getValue(mark.page))) }
                    // Always a list of the page's own: an appended change then needs only the page written again
                    if (next.size() == 0) page.cosObject.removeItem(COSName.ANNOTS) else page.cosObject.setItem(COSName.ANNOTS, next)
                    write.changed.add(page.cosObject)
                    expected[index] = next.size()
                }

                if (!bare && model.fields.isNotEmpty()) write.fields(model.fields)

                if (anew) {
                    if (content.encrypted) protectAgain(document, password)
                    target.outputStream().buffered().use { document.save(it) }
                } else {
                    // A full save cuts the font down by itself, an appended one has to be asked
                    write.subsetFont()
                    write.date()
                    write.changed.forEach { it.isNeedToBeUpdated = true }
                    target.outputStream().buffered().use { document.saveIncremental(it, write.changed) }
                }
                return expected
            } finally {
                others.values.forEach { runCatching { it.close() } }
            }
        }
    }

    /** The pages in the order and with the turns of the model; pages of other files are copied in. */
    private fun arrange(
        document: PDDocument, original: List<PDPage>, content: PdfContent, added: List<File>, model: PdfModel,
        others: HashMap<Int, PDDocument>, pageOf: HashMap<Int, PDPage>, shapeOf: HashMap<Int, PageShape>,
    ) {
        // What a page takes from the nodes above it must be its own before the tree is rebuilt
        for (page in original) {
            page.mediaBox = page.mediaBox
            page.cropBox = page.cropBox
            page.rotation = page.rotation
            page.resources?.let { page.resources = it }
        }
        val root = document.documentCatalog.cosObject.getDictionaryObject(COSName.PAGES) as COSDictionary
        root.setItem(COSName.KIDS, COSArray())
        root.setInt(COSName.COUNT, 0)

        for (ref in model.pages) {
            val page: PDPage
            val shape: PageShape
            if (ref.source == 0) {
                page = original[ref.index]
                shape = content.shapes[ref.index]
                document.addPage(page)
            } else {
                val from = others.getOrPut(ref.source) {
                    openPdf(added[ref.source - 1], null).also { other ->
                        // Filled fields become part of the drawing: their form stays behind
                        runCatching { other.documentCatalog.getAcroForm(null)?.flatten() }
                    }
                }
                val source = from.getPage(ref.index)
                shape = source.shape()
                page = bring(document, source)
            }
            page.rotation = (shape.rotation + ref.turn) % 360
            pageOf[ref.id] = page
            shapeOf[ref.id] = shape
        }

        val staying = identitySet<COSDictionary>().also { set -> pageOf.values.forEach { set.add(it.cosObject) } }
        val gone = original.filter { it.cosObject !in staying }
        if (gone.isNotEmpty()) forget(document, gone)
    }

    private fun bring(document: PDDocument, source: PDPage): PDPage {
        val page = document.importPage(source)
        page.mediaBox = source.mediaBox
        page.cropBox = source.cropBox
        source.resources?.let { page.resources = it }
        val annots = COSArray()
        source.cosObject.array(COSName.ANNOTS)?.let { old ->
            for (i in 0 until old.size()) {
                val dict = old.getObject(i) as? COSDictionary ?: continue
                if (dict.getNameAsString(COSName.SUBTYPE) !in DRAWN) continue
                // Without the ties that would drag the whole other file along
                val copy = COSDictionary(dict)
                listOf("P", "Popup", "IRT", "Parent", "A", "Dest", "StructParent").forEach { copy.removeItem(COSName.getPDFName(it)) }
                annots.add(copy)
            }
        }
        page.cosObject.setItem(COSName.ANNOTS, annots)
        listOf("B", "AA", "StructParents").forEach { page.cosObject.removeItem(COSName.getPDFName(it)) }
        return page
    }

    /** A deleted page must not stay readable inside the file, where links and the form may still point at it. */
    private fun forget(document: PDDocument, gone: List<PDPage>) {
        val widgets = identitySet<COSDictionary>()
        for (page in gone) {
            page.cosObject.array(COSName.ANNOTS)?.let { list ->
                for (i in 0 until list.size()) (list.getObject(i) as? COSDictionary)?.let { widgets.add(it) }
            }
            listOf("Contents", "Resources", "Annots", "Thumb", "B", "AA", "Metadata", "StructParents", "Parent")
                .forEach { page.cosObject.removeItem(COSName.getPDFName(it)) }
        }
        val catalog = document.documentCatalog.cosObject
        // The tags of an accessible file may quote the text of the pages
        catalog.removeItem(COSName.getPDFName("StructTreeRoot"))
        catalog.removeItem(COSName.getPDFName("MarkInfo"))
        val form = catalog.getDictionaryObject(COSName.ACRO_FORM) as? COSDictionary ?: return
        form.array(COSName.FIELDS)?.let { prune(it, widgets, 0) }
        form.array(COSName.getPDFName("CO"))?.let { order ->
            for (i in order.size() - 1 downTo 0) if ((order.getObject(i) as? COSDictionary)?.let { it in widgets } == true) order.remove(i)
        }
    }

    private fun prune(fields: COSArray, gone: Set<COSDictionary>, depth: Int) {
        for (i in fields.size() - 1 downTo 0) {
            val field = fields.getObject(i) as? COSDictionary ?: continue
            val kids = field.array(COSName.KIDS)
            if (kids != null && depth < 32) prune(kids, gone, depth + 1)
            if (field in gone || (kids != null && kids.size() == 0)) fields.remove(i)
        }
    }

    private fun protectAgain(document: PDDocument, password: String?) {
        val length = runCatching { document.encryption.length }.getOrDefault(128)
        val policy = StandardProtectionPolicy(
            password?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString(), password.orEmpty(), document.currentAccessPermission,
        )
        policy.encryptionKeyLength = if (length >= 256) 256 else 128
        policy.isPreferAES = true
        document.protect(policy)
    }

    /** The state of one writing: the font once loaded and the objects an appended change must hold. */
    private inner class Writing(val document: PDDocument, private val subset: Boolean) {
        val changed = LinkedHashSet<COSDictionary>()
        private var loaded: PDFont? = null
        private val letters: PDFont get() = loaded ?: PDType0Font.load(document, ByteArrayInputStream(font), subset).also { loaded = it }

        fun subsetFont() {
            loaded?.takeIf { it.willBeSubset() }?.subset()
        }

        /**
         * The date of the change, as a new object. It is also what keeps an appended save sound: PdfBox takes the
         * trailer's /Size from the highest number it writes, which without a new object is too small for the file.
         */
        fun date() {
            val trailer = document.document.trailer
            val old = trailer.getDictionaryObject(COSName.INFO) as? COSDictionary
            val info = if (old == null) COSDictionary() else COSDictionary(old)
            info.setDate(COSName.getPDFName("ModDate"), Calendar.getInstance())
            trailer.setItem(COSName.INFO, info)
            changed.add(info)
        }

        fun moveNote(dict: COSDictionary, note: Note, shape: PageShape, turn: Int) {
            dict.setString(COSName.CONTENTS, note.text)
            dict.setItem(COSName.RECT, noteRect(note.at, shape, turn))
            dict.removeItem(COSName.getPDFName("RC"))
            changed.add(dict)
        }

        /** [turn] is how the page is turned by this writing. */
        fun annotation(mark: PdfMark, page: PDPage, shape: PageShape, turn: Int): COSDictionary {
            val dict = COSDictionary()
            dict.setName(COSName.TYPE, "Annot")
            dict.setString(Keys.NAME, Keys.OURS + UUID.randomUUID())
            dict.setInt(COSName.F, 4)          // printed
            dict.setItem(COSName.P, page.cosObject)
            when (mark) {
                is TextMark -> textMark(dict, mark, shape)
                is Ink -> ink(dict, mark, shape)
                is TextBox -> textBox(dict, mark, shape)
                is Note -> note(dict, mark, shape, turn)
                is Signature -> signature(dict, mark, shape)
            }
            return dict
        }

        private fun textMark(dict: COSDictionary, mark: TextMark, shape: PageShape) {
            // The corners of every line: top left, top right, bottom left, bottom right, as the line is read
            val lines = mark.quads.map { quad ->
                val seen = quad.turned(shape.width, shape.height, mark.turn)
                fun at(x: Float, y: Float) = shape.toFile(Pt(x, y).unturned(shape.width, shape.height, mark.turn))
                val height = seen.height
                val across = when (mark.kind) {
                    TextKind.HIGHLIGHT -> null
                    TextKind.UNDERLINE -> seen.bottom - height * .08f
                    TextKind.STRIKE -> seen.top + height * .55f
                }
                Line(
                    listOf(at(seen.left, seen.top), at(seen.right, seen.top), at(seen.left, seen.bottom), at(seen.right, seen.bottom)),
                    across?.let { at(seen.left, it) to at(seen.right, it) },
                    (height * .075f).coerceAtLeast(.7f),
                )
            }
            val area = rect(lines.flatMap { it.corners }, 1f)
            dict.setName(
                COSName.SUBTYPE,
                when (mark.kind) {
                    TextKind.HIGHLIGHT -> "Highlight"
                    TextKind.UNDERLINE -> "Underline"
                    TextKind.STRIKE -> "StrikeOut"
                },
            )
            dict.setItem(COSName.RECT, area)
            dict.setItem(COSName.C, color(mark.color))
            dict.setItem(Keys.QUADS, numbers(lines.flatMap { l -> l.corners.flatMap { listOf(it.x, it.y) } }))
            val resources = PDResources()
            appearance(dict, area, resources) {
                if (mark.kind == TextKind.HIGHLIGHT) {
                    val multiply = PDExtendedGraphicsState()
                    multiply.blendMode = BlendMode.MULTIPLY
                    setGraphicsStateParameters(multiply)
                    fill(mark.color)
                    for (line in lines) {
                        val (tl, tr, bl, br) = line.corners
                        moveTo(tl.x, tl.y)
                        lineTo(tr.x, tr.y)
                        lineTo(br.x, br.y)
                        lineTo(bl.x, bl.y)
                        closePath()
                    }
                    fill()
                } else {
                    stroke(mark.color)
                    for (line in lines) {
                        val (from, to) = line.across!!
                        setLineWidth(line.thickness)
                        moveTo(from.x, from.y)
                        lineTo(to.x, to.y)
                        stroke()
                    }
                }
            }
        }

        private fun ink(dict: COSDictionary, mark: Ink, shape: PageShape) {
            val strokes = mark.strokes.map { line -> line.map(shape::toFile) }
            val area = rect(strokes.flatten(), mark.width)
            dict.setName(COSName.SUBTYPE, "Ink")
            dict.setItem(COSName.RECT, area)
            dict.setItem(COSName.C, color(mark.color))
            dict.setItem(Keys.INK, COSArray().also { list -> strokes.forEach { line -> list.add(numbers(line.flatMap { listOf(it.x, it.y) })) } })
            dict.setItem(COSName.BS, COSDictionary().apply { setItem(COSName.W, COSFloat(mark.width)); setName(COSName.S, "S") })
            appearance(dict, area, PDResources()) {
                stroke(mark.color)
                setLineWidth(mark.width)
                setLineCapStyle(1)
                setLineJoinStyle(1)
                strokes.forEach { line ->
                    path(line)
                    stroke()
                }
            }
        }

        private fun textBox(dict: COSDictionary, mark: TextBox, shape: PageShape) {
            val frame = Frame(shape, mark.area, mark.turn)
            val area = rect(frame.corners())
            val resources = PDResources()
            val name = resources.add(letters)
            val lines = widths.wrap(widths.clean(mark.text), mark.size, frame.width - 2 * TextSet.PAD_X)
            dict.setName(COSName.SUBTYPE, "FreeText")
            dict.setName(COSName.getPDFName("IT"), "FreeTextTypeWriter")
            dict.setItem(COSName.RECT, area)
            dict.setString(COSName.CONTENTS, mark.text)
            dict.setString(COSName.DA, "/${name.name} ${mark.size} Tf ${parts(mark.color)} rg")
            dict.setItem(COSName.BS, COSDictionary().apply { setInt(COSName.W, 0) })
            own(dict, shape, mark.turn, mark.color)
            dict.setFloat(Keys.SIZE, mark.size)
            appearance(dict, area, resources) {
                transform(frame.matrix)
                fill(mark.color)
                lines.forEachIndexed { i, line ->
                    if (line.isEmpty()) return@forEachIndexed
                    beginText()
                    setFont(letters, mark.size)
                    newLineAtOffset(TextSet.PAD_X, frame.height - TextSet.PAD_Y - mark.size * (TextSet.BASE + i * TextSet.LINE))
                    showText(line)
                    endText()
                }
            }
        }

        private fun signature(dict: COSDictionary, mark: Signature, shape: PageShape) {
            val frame = Frame(shape, mark.area, mark.turn)
            val area = rect(frame.corners(), mark.shape.line * frame.width)
            dict.setName(COSName.SUBTYPE, "Stamp")
            dict.setName(COSName.getPDFName("Name"), "FolioSignature")
            dict.setItem(COSName.RECT, rect(frame.corners()))
            own(dict, shape, mark.turn, mark.color)
            dict.setItem(
                Keys.SIGN,
                COSArray().also { list ->
                    list.add(COSFloat(mark.shape.ratio))
                    list.add(COSFloat(mark.shape.line))
                    mark.shape.strokes.forEach { line -> list.add(numbers(line.flatMap { listOf(it.x, it.y) })) }
                },
            )
            // The appearance is fitted into /Rect, so its box is that rectangle and the frame draws inside it
            appearance(dict, rect(frame.corners()), PDResources()) {
                transform(frame.matrix)
                stroke(mark.color)
                setLineWidth(mark.shape.line * frame.width)
                setLineCapStyle(1)
                setLineJoinStyle(1)
                mark.shape.strokes.forEach { line ->
                    path(line.map { Pt(it.x * frame.width, (1 - it.y) * frame.height) })
                    stroke()
                }
            }
        }

        private fun note(dict: COSDictionary, mark: Note, shape: PageShape, turn: Int) {
            val area = noteRect(mark.at, shape, turn)
            dict.setName(COSName.SUBTYPE, "Text")
            dict.setInt(COSName.F, 4 or 8 or 16)      // printed, never zoomed, never turned: what every reader does with a note
            dict.setName(COSName.getPDFName("Name"), "Comment")
            dict.setItem(COSName.RECT, area)
            dict.setString(COSName.CONTENTS, mark.text)
            dict.setItem(COSName.C, color(PIN_COLOR))
            // Drawn from zero: a box placed elsewhere is put in the wrong place by some readers when the page is turned
            appearance(dict, numbers(listOf(0f, 0f, PIN, PIN)), PDResources()) {
                val s = PIN / 20
                fill(PIN_COLOR)
                roundRect(1 * s, 1 * s, 18 * s, 18 * s, 6 * s)
                fill()
                stroke(PIN_INK)
                setLineWidth(1.4f * s)
                setLineCapStyle(1)
                for ((y, end) in listOf(13f to 15f, 10f to 15f, 7f to 11f)) {
                    moveTo(5 * s, y * s)
                    lineTo(end * s, y * s)
                    stroke()
                }
            }
        }

        private fun own(dict: COSDictionary, shape: PageShape, turn: Int, argb: Int) {
            dict.setInt(Keys.ANGLE, (shape.rotation + turn) % 360)
            dict.setItem(Keys.COLOR, color(argb))
        }

        private fun appearance(dict: COSDictionary, box: COSArray, resources: PDResources, draw: PDPageContentStream.() -> Unit) {
            val stream = PDAppearanceStream(document)
            stream.cosObject.setItem(COSName.BBOX, box)
            stream.resources = resources
            PDPageContentStream(document, stream).use(draw)
            dict.setItem(COSName.AP, COSDictionary().apply { setItem(COSName.N, stream.cosObject as COSBase) })
        }

        /** Fills the form: the values, and a picture of every place in our own font. */
        fun fields(values: Map<String, String>) {
            val catalog = document.documentCatalog.cosObject
            val form = document.documentCatalog.getAcroForm(null) ?: return
            var fontAdded = false
            for ((name, value) in values) {
                val field = form.getField(name) ?: continue
                val dict = field.cosObject
                val button = dict.inherited(COSName.FT)?.let { it == COSName.getPDFName("Btn") } == true
                if (button) {
                    dict.setName(COSName.V, value)
                } else {
                    dict.setString(COSName.V, value)
                    dict.removeItem(COSName.getPDFName("RV"))
                    dict.removeItem(COSName.getPDFName("I"))
                }
                changed.add(dict)
                for (widget in (field as? com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField)?.widgets.orEmpty()) {
                    val place = widget.cosObject
                    if (button) {
                        check(place, value)
                    } else {
                        if (!fontAdded) {
                            addFont(form.cosObject)
                            changed.add(form.cosObject)
                            changed.add(catalog)
                            fontAdded = true
                        }
                        val appearance = appearanceString(place) ?: form.defaultAppearance
                        val da = "/$FONT ${fontSize(appearance)} Tf ${colorOperators(appearance)}"
                        dict.setString(COSName.DA, da)
                        if (place !== dict && place.containsKey(COSName.DA)) place.setString(COSName.DA, da)
                        textField(place, dict, value, fontSize(appearance), colorOperators(appearance))
                    }
                    changed.add(place)
                }
            }
        }

        /** Puts our font where a reader that draws the fields itself looks for it. */
        private fun addFont(form: COSDictionary) {
            val old = form.getDictionaryObject(COSName.DR) as? COSDictionary
            val resources = if (old == null) COSDictionary() else COSDictionary(old)
            val oldFonts = resources.getDictionaryObject(COSName.FONT) as? COSDictionary
            val fonts = if (oldFonts == null) COSDictionary() else COSDictionary(oldFonts)
            fonts.setItem(COSName.getPDFName(FONT), letters.cosObject)
            fonts.isDirect = true
            resources.setItem(COSName.FONT, fonts)
            resources.isDirect = true
            form.setItem(COSName.DR, resources)
        }

        /** A check box or a radio button has its pictures; only which one shows changes. */
        private fun check(place: COSDictionary, value: String) {
            val normal = (place.getDictionaryObject(COSName.AP) as? COSDictionary)?.getDictionaryObject(COSName.N) as? COSDictionary
            if (normal == null || normal is com.tom_roush.pdfbox.cos.COSStream) {
                drawCheck(place)
                place.setName(COSName.AS, value)
                return
            }
            place.setName(COSName.AS, if (normal.containsKey(COSName.getPDFName(value))) value else "Off")
        }

        /** For a form that brought no pictures of its boxes. */
        private fun drawCheck(place: COSDictionary) {
            val (w, h) = size(place) ?: return
            fun picture(on: Boolean): COSBase {
                val stream = PDAppearanceStream(document)
                stream.cosObject.setItem(COSName.BBOX, numbers(listOf(0f, 0f, w, h)))
                stream.resources = PDResources()
                PDPageContentStream(document, stream).use {
                    if (!on) return@use
                    it.setStrokingColor(0f, 0f, 0f)
                    it.setLineWidth(minOf(w, h) * .12f)
                    it.moveTo(w * .2f, h * .52f)
                    it.lineTo(w * .42f, h * .28f)
                    it.lineTo(w * .82f, h * .76f)
                    it.stroke()
                }
                return stream.cosObject
            }
            val states = COSDictionary()
            states.setItem(COSName.getPDFName("Yes"), picture(true))
            states.setItem(COSName.getPDFName("Off"), picture(false))
            place.setItem(COSName.AP, COSDictionary().apply { setItem(COSName.N, states) })
        }

        private fun size(place: COSDictionary): Pair<Float, Float>? {
            val r = place.array(COSName.RECT)?.floats()?.takeIf { it.size == 4 } ?: return null
            return kotlin.math.abs(r[2] - r[0]) to kotlin.math.abs(r[3] - r[1])
        }

        private fun textField(place: COSDictionary, field: COSDictionary, value: String, size: Float, ink: String) {
            val (wide, tall) = size(place) ?: return
            val look = place.getDictionaryObject(COSName.MK) as? COSDictionary
            val rotation = (((look?.getInt(COSName.R, 0) ?: 0) % 360) + 360) % 360
            val w = if (rotation % 180 == 0) wide else tall
            val h = if (rotation % 180 == 0) tall else wide
            val flags = (field.inherited(COSName.FF) as? COSInteger)?.intValue() ?: 0
            val multiline = flags and (1 shl 12) != 0
            val comb = flags and (1 shl 24) != 0
            val cells = (field.inherited(COSName.getPDFName("MaxLen")) as? COSInteger)?.intValue() ?: 0
            val align = (field.inherited(COSName.Q) as? COSInteger)?.intValue() ?: 0
            var text = widths.clean(value)
            if (flags and (1 shl 13) != 0) text = "*".repeat(text.length)

            var points = size
            if (points <= 0) {
                points = if (multiline) 10f else minOf(h * .66f, 14f)
                while (!multiline && points > 4 && widths.of(text, points) > w - 4) points -= .5f
            }

            val stream = PDAppearanceStream(document)
            stream.cosObject.setItem(COSName.BBOX, numbers(listOf(0f, 0f, w, h)))
            val turn = when (rotation) {
                90 -> listOf(0f, 1f, -1f, 0f, 0f, 0f)
                180 -> listOf(-1f, 0f, 0f, -1f, 0f, 0f)
                270 -> listOf(0f, -1f, 1f, 0f, 0f, 0f)
                else -> null
            }
            turn?.let { stream.cosObject.setItem(COSName.MATRIX, numbers(it)) }
            val resources = PDResources()
            resources.put(COSName.getPDFName(FONT), letters)
            stream.resources = resources
            PDPageContentStream(document, stream).use { out ->
                look?.array(COSName.getPDFName("BG"))?.floats()?.let {
                    if (it.size == 3) {
                        out.setNonStrokingColor(it[0], it[1], it[2])
                        out.addRect(0f, 0f, w, h)
                        out.fill()
                    }
                }
                look?.array(COSName.getPDFName("BC"))?.floats()?.let {
                    if (it.size == 3) {
                        out.setStrokingColor(it[0], it[1], it[2])
                        out.addRect(.5f, .5f, w - 1, h - 1)
                        out.stroke()
                    }
                }
                @Suppress("DEPRECATION")
                out.appendRawCommands("/Tx BMC\nq\n1 1 ${w - 2} ${h - 2} re W n\n")
                fun show(line: String, x: Float, y: Float) {
                    out.beginText()
                    out.setFont(letters, points)
                    @Suppress("DEPRECATION")
                    out.appendRawCommands("$ink\n")
                    out.newLineAtOffset(x, y)
                    out.showText(line)
                    out.endText()
                }
                fun left(line: String) = when (align) {
                    1 -> (w - widths.of(line, points)) / 2
                    2 -> w - 2 - widths.of(line, points)
                    else -> 2f
                }
                if (multiline) {
                    widths.wrap(text, points, w - 4).forEachIndexed { i, line ->
                        if (line.isNotEmpty()) show(line, left(line), h - 2 - points * (.95f + i * 1.2f))
                    }
                } else {
                    val line = text.replace('\n', ' ')
                    val base = (h - points) / 2 + points * .24f
                    if (comb && cells > 0) {
                        val cell = w / cells
                        line.take(cells).forEachIndexed { i, c ->
                            show(c.toString(), cell * i + (cell - widths.of(c.toString(), points)) / 2, base)
                        }
                    } else if (line.isNotEmpty()) {
                        show(line, left(line), base)
                    }
                }
                @Suppress("DEPRECATION")
                out.appendRawCommands("Q\nEMC\n")
            }
            place.setItem(COSName.AP, COSDictionary().apply { setItem(COSName.N, stream.cosObject as COSBase) })
        }
    }

    private class Line(val corners: List<Pt>, val across: Pair<Pt, Pt>?, val thickness: Float)

    /** The axes of something that reads upright at [turn]: from its bottom left corner as seen, right and up. */
    private class Frame(private val shape: PageShape, area: Box, private val turn: Int) {
        private val seen = area.turned(shape.width, shape.height, turn)
        val width = seen.width
        val height = seen.height

        private fun file(x: Float, y: Float) = shape.toFile(Pt(x, y).unturned(shape.width, shape.height, turn))

        private val origin = file(seen.left, seen.bottom)
        private val right = file(seen.left + 1, seen.bottom)
        private val up = file(seen.left, seen.bottom - 1)

        val matrix = Matrix(right.x - origin.x, right.y - origin.y, up.x - origin.x, up.y - origin.y, origin.x, origin.y)

        fun corners() = listOf(file(seen.left, seen.top), file(seen.right, seen.bottom))
    }

    private companion object {
        const val FONT = "FolioOnest"
        const val PIN_COLOR = 0xFFFFB85C.toInt()
        const val PIN_INK = 0xFF2B1900.toInt()
        val DRAWN = setOf("Highlight", "Underline", "StrikeOut", "Squiggly", "Ink", "Text", "FreeText", "Stamp", "Square", "Circle", "Line", "Polygon", "PolyLine")
    }
}

private fun <T> identitySet(): MutableSet<T> = Collections.newSetFromMap(IdentityHashMap<T, Boolean>())

/** A value a field may take from its parents. */
private fun COSDictionary.inherited(name: COSName): COSBase? {
    var dict: COSDictionary? = this
    var depth = 0
    while (dict != null && depth++ < 32) {
        dict.getDictionaryObject(name)?.let { return it }
        dict = dict.getDictionaryObject(COSName.PARENT) as? COSDictionary
    }
    return null
}

private fun numbers(values: List<Float>) = COSArray().also { array -> values.forEach { array.add(COSFloat(it)) } }

private fun rect(points: List<Pt>, margin: Float = 0f) = numbers(
    listOf(points.minOf { it.x } - margin, points.minOf { it.y } - margin, points.maxOf { it.x } + margin, points.maxOf { it.y } + margin),
)

/**
 * A note's icon does not turn with the page: a reader hangs it, upright, from the top left corner of its rectangle. So
 * that corner is where the pin's top left will be seen, and the rectangle goes from it in the file's own directions.
 */
private fun noteRect(at: Pt, shape: PageShape, turn: Int): COSArray {
    val seen = at.turned(shape.width, shape.height, turn)
    val corner = shape.toFile(Pt(seen.x - PIN / 2, seen.y - PIN / 2).unturned(shape.width, shape.height, turn))
    return numbers(listOf(corner.x, corner.y - PIN, corner.x + PIN, corner.y))
}

private fun red(argb: Int) = (argb shr 16 and 0xFF) / 255f
private fun green(argb: Int) = (argb shr 8 and 0xFF) / 255f
private fun blue(argb: Int) = (argb and 0xFF) / 255f

private fun color(argb: Int) = numbers(listOf(red(argb), green(argb), blue(argb)))
private fun parts(argb: Int) = "${red(argb)} ${green(argb)} ${blue(argb)}"

private fun PDPageContentStream.fill(argb: Int) = setNonStrokingColor(red(argb), green(argb), blue(argb))
private fun PDPageContentStream.stroke(argb: Int) = setStrokingColor(red(argb), green(argb), blue(argb))

/** The colour part of a /DA string; black without one. */
private fun colorOperators(appearance: String?): String {
    val parts = appearance?.trim()?.split(Regex("\\s+")).orEmpty()
    for ((operator, count) in listOf("rg" to 3, "g" to 1, "k" to 4)) {
        val at = parts.indexOf(operator)
        if (at >= count && parts.subList(at - count, at).all { it.toFloatOrNull() != null }) {
            return parts.subList(at - count, at + 1).joinToString(" ")
        }
    }
    return "0 g"
}

/** A stroke through the points, rounded at the joints the same way the screen rounds it. */
private fun PDPageContentStream.path(line: List<Pt>) {
    var from = line.first()
    moveTo(from.x, from.y)
    if (line.size < 3) {
        val to = line.last()
        lineTo(to.x, to.y)
        return
    }
    // A quadratic curve through the middles of the segments, written as the cubic one PDF knows
    for (i in 1 until line.size - 1) {
        val control = line[i]
        val to = Pt((control.x + line[i + 1].x) / 2, (control.y + line[i + 1].y) / 2)
        curveTo(
            from.x + 2 * (control.x - from.x) / 3, from.y + 2 * (control.y - from.y) / 3,
            to.x + 2 * (control.x - to.x) / 3, to.y + 2 * (control.y - to.y) / 3, to.x, to.y,
        )
        from = to
    }
    lineTo(line.last().x, line.last().y)
}

private fun PDPageContentStream.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    val k = r * .4477f
    moveTo(x + r, y)
    lineTo(x + w - r, y)
    curveTo(x + w - k, y, x + w, y + k, x + w, y + r)
    lineTo(x + w, y + h - r)
    curveTo(x + w, y + h - k, x + w - k, y + h, x + w - r, y + h)
    lineTo(x + r, y + h)
    curveTo(x + k, y + h, x, y + h - k, x, y + h - r)
    lineTo(x, y + r)
    curveTo(x, y + k, x + k, y, x + r, y)
    closePath()
}
