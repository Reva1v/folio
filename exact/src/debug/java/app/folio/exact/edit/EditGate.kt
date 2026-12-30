package app.folio.exact.edit

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.zip.ZipFile

/**
 * Measures editing on this phone: opening, a letter from the key to its painted tile, memory, saving, and five minutes
 * in the background. Every line goes to logcat (tag [TAG]) and to edit-gate.txt in the app's external folder; the last
 * line is «GATE: PASS», «GATE: FAIL» or «GATE: WAITING».
 */
internal object EditGate {
    const val TAG = "FolioGate"

    private const val REPORT = "edit-gate.txt"
    private const val WAITING = "GATE: WAITING"
    private const val TRIES = 20
    private const val LETTERS = 30
    private const val TILE = 512

    /** As on the owner's phone: a page as wide as the screen. */
    private const val SCREEN = 1080
    private const val MEDIAN_LIMIT = 150.0
    private const val AWAY_MILLIS = 300_000L
    private const val WORD = "съешьещёэтихмягкихфранцузскихбулок"
    private val MARKER = WORD.take(LETTERS)

    val report = MutableStateFlow("")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Mutex()
    private var started = false
    private var failed = false
    private var waiting: OfficeSession? = null
    private var leftAt = 0L
    private lateinit var folder: File
    private lateinit var results: File

    /** Turns true when the app should go to the background. */
    val away = MutableStateFlow(false)

    /** Runs once in the life of the process, whatever happens to the screen that asked for it. */
    fun start(context: Context, orderOnly: Boolean) {
        scope.launch { away.value = measure(context, orderOnly) }
    }

    private suspend fun measure(context: Context, orderOnly: Boolean): Boolean = gate.withLock {
        if (started) return@withLock false
        started = true
        results = checkNotNull(context.getExternalFilesDir(null))
        val before = File(results, REPORT).takeIf(File::exists)?.readText().orEmpty()
        if (before.trimEnd().lines().last().startsWith(WAITING)) {
            // A new process: Android ended the one that waited. Opening the screen after this measures anew.
            report.value = before
            fail("background: the app itself was ended while it waited")
            line("GATE: FAIL")
            return@withLock false
        }
        folder = File(context.noBackupFilesDir, "edit-gate")
        folder.deleteRecursively()
        folder.mkdirs()
        results.listFiles { file -> file.name.startsWith("edit-gate") }?.forEach(File::delete)
        line("phone=${Build.MODEL} android=${Build.VERSION.RELEASE} abi=${Build.SUPPORTED_ABIS.first()}")

        step("order") { order(context) }
        if (orderOnly) {
            line(if (failed) "GATE: FAIL" else "GATE: PASS")
            return@withLock false
        }
        step("docx") { word(context) }
        step("xlsx") { sheet(context) }
        step("pptx") { slides(context) }
        step("background") { leave(context) }
        if (waiting == null) {
            line("GATE: FAIL")
            return@withLock false
        }
        line("$WAITING (five minutes in the background, then open this screen again)")
        // Works only if Android does not freeze the app; opening the screen again does the same.
        scope.launch {
            delay(AWAY_MILLIS + 2_000)
            checkBackground()
        }
        true
    }

    suspend fun checkBackground() = gate.withLock {
        val session = waiting ?: return@withLock
        val away = SystemClock.elapsedRealtime() - leftAt
        if (away < AWAY_MILLIS) return@withLock
        waiting = null
        step("background") {
            if (session.died.isCompleted) error("the engine process is gone: ${session.died.await()}")
            val since = now()
            session.type("я")
            val saved = File(folder, "background.docx")
            session.save(saved, "docx")
            val text = textOf(saved)
            val missing = listOf(MARKER, MARKER + "я").filter { it !in text }
            check(missing.isEmpty()) { "not in the saved file: $missing" }
            line("background seconds=${away / 1000} alive=true type_and_save_ms=${ms(since)} ${memory(session.pid)}")
        }
        step("background order") { wordOrder(session, "background") }
        session.close()
        line(if (failed) "GATE: FAIL" else "GATE: PASS")
    }

    // The documents

    private suspend fun word(context: Context) {
        val session = open(context, "text.docx")
        Watch(session).use { watch ->
            val pages = session.pages()
            val tile = twips(pages.first().width)
            session.zoom(TILE, tile)
            val page = pages[pages.size / 2]
            line("docx pages=${pages.size}")
            val at = IntOffset(page.left + page.width / 2, page.top + page.height / 2)
            screen(session, "docx", 0, tile, at)
            session.tap(at)
            val cursor = watch.cursor() ?: error("a tap gave no cursor")
            letters(session, watch, "docx", 0, tile, cursor)
            check(session.run(Uno("Undo"))) { "undo was not answered" }
            check(session.run(Uno("Redo"))) { "redo was not answered" }
        }
        saveAndReopen(context, session, "docx")
    }

    private suspend fun sheet(context: Context) {
        val session = open(context, "sheet.xlsx")
        Watch(session).use { watch ->
            val tile = twips(9000)
            session.zoom(TILE, tile)
            screen(session, "xlsx", 0, tile, IntOffset(tile, tile))
            go(session, "G4")
            val cell = watch.until<OfficeEvent.Cell> { it.address == "G4" } ?: error("no address of the cell")
            letters(session, watch, "xlsx", 0, tile, cell.area)
            session.key(OfficeKey.ENTER)

            // What the app does for a cell: the whole value at once.
            go(session, "B4")
            val at = watch.until<OfficeEvent.Cell> { it.address == "B4" } ?: error("no address of the cell")
            val times = List(10) {
                watch.forget()
                val since = now()
                enter(session, "${it + 1},5")
                watch.dirty(0) ?: error("a value changed no area")
                paint(session, 0, around(at.area, tile))
                ms(since)
            }
            line("xlsx value_to_tile_ms median=${median(times)} max=${times.max()}")
            enter(session, "=B5/0")
            go(session, "B4")
            val shown = watch.until<OfficeEvent.Shown> { it.text == "#DIV/0!" }
            check(shown != null) { "the displayed value of a cell did not come" }
        }
        saveAndReopen(context, session, "xlsx")
    }

    private suspend fun slides(context: Context) {
        val session = open(context, "slides.pptx")
        Watch(session).use { watch ->
            val size = session.size()
            val tile = twips(size.width)
            session.zoom(TILE, tile)
            session.setPart(1)
            screen(session, "pptx", 1, tile, IntOffset(size.width / 2, size.height / 2))
            // The title.
            val at = IntOffset(size.width / 2, size.height / 6)
            session.tap(at)
            watch.until<OfficeEvent.Object> { it.area != null } ?: error("a tap selected no object")
            session.tap(at, count = 2)
            val cursor = watch.until<OfficeEvent.Cursor> { it.visible && it.area != IntRect.Zero }
                ?: error("a second tap gave no cursor")
            letters(session, watch, "pptx", 1, tile, cursor.area)
            session.key(OfficeKey.ESCAPE)
        }
        saveAndReopen(context, session, "pptx")
    }

    private suspend fun leave(context: Context) {
        val session = open(context, "text.docx")
        Watch(session).use { watch ->
            val page = session.pages().first()
            paint(session, 0, page)
            session.tap(IntOffset(page.left + page.width / 2, page.top + page.height / 2))
            watch.cursor()
            session.compose(MARKER, done = true)
            check(session.run(Uno("Bold"))) { "the engine does not answer" }
        }
        waiting = session
        leftAt = SystemClock.elapsedRealtime()
    }

    // Order: whatever comes right before saving, or before something of another kind, must be in the file

    /** [steps] on an empty place must leave [expected]. No waiting between them: that is the point. */
    private class Case(val name: String, val expected: String, val steps: suspend OfficeSession.() -> Unit)

    private val cases = listOf(
        Case("type", "абв") { type("абв") },
        Case("compose", "абв") { compose("абв", done = true) },
        Case("composing", "абв") { compose("абв", done = false) },
        Case("paste", "абв") { paste("абв") },
        Case("type, compose", "абвг") { type("аб"); compose("вг", done = true) },
        Case("compose, type", "абвг") { compose("аб", done = true); type("вг") },
        Case("type, paste", "абвг") { type("аб"); paste("вг") },
        Case("paste, type", "абвг") { paste("аб"); type("вг") },
        Case("type, deleteAround", "аб") { type("абв"); deleteAround(1, 0) },
        Case("type, deleteAround, type", "абг") { type("абв"); deleteAround(1, 0); type("г") },
        Case("compose, deleteAround", "аб") { compose("абв", done = true); deleteAround(1, 0) },
        Case("type, BACKSPACE, type", "абг") { type("абв"); key(OfficeKey.BACKSPACE); type("г") },
        Case("type, LEFT, type", "авб") { type("аб"); key(OfficeKey.LEFT); type("в") },
        Case("type, ENTER, type", "аб\nвг") { type("аб"); key(OfficeKey.ENTER); type("вг") },
        Case("type, Bold, type", "абв") { type("аб"); run(Uno("Bold")); type("в"); run(Uno("Bold")) },
        Case("type, select, Delete", "аб") { type("абв"); key(OfficeKey.LEFT, shift = true); run(Uno("Delete")) },
        Case("paste, Undo", "") { paste("абв"); run(Uno("Undo")) },
        Case("type, tap, type", "абв") {
            type("аб")
            tap(IntOffset(4_000, 4_000))
            run(Uno("GoToEndOfDoc"))
            type("в")
        },
    )

    private suspend fun OfficeSession.paste(text: String) =
        check(paste(OfficeSession.TEXT, text.toByteArray())) { "paste was refused" }

    private suspend fun order(context: Context) {
        val session = open(context, "text.docx")
        wordOrder(session, "docx")
        session.close()

        val book = open(context, "sheet.xlsx")
        tokens(book, "xlsx", "type, ENTER") { token ->
            go(book, "G4")
            book.type(token)
            book.key(OfficeKey.ENTER)
        }
        tokens(book, "xlsx", "EnterString") { token ->
            go(book, "G5")
            enter(book, token)
        }
        book.close()

        val slides = open(context, "slides.pptx")
        Watch(slides).use { watch ->
            val size = slides.size()
            val at = IntOffset(size.width / 2, size.height / 6)
            slides.setPart(1)
            paint(slides, 1, IntRect(0, 0, size.width, size.height))
            slides.tap(at)
            watch.until<OfficeEvent.Object> { it.area != null } ?: error("a tap selected no object")
            slides.tap(at, count = 2)
            watch.until<OfficeEvent.Cursor> { it.visible && it.area != IntRect.Zero } ?: error("no cursor")
        }
        tokens(slides, "pptx", "type") { slides.type(it) }
        tokens(slides, "pptx", "compose") { slides.compose(it, done = true) }
        slides.close()
    }

    /** All [cases] at the end of a Word document, each [TRIES] times, and what the saved text ends with. */
    private suspend fun wordOrder(session: OfficeSession, name: String) {
        val saved = File(folder, "order.docx")
        for ((number, case) in cases.withIndex()) {
            var lost = 0
            var example = ""
            repeat(TRIES) { attempt ->
                session.run(Uno("GoToEndOfDoc"))
                session.key(OfficeKey.ENTER)
                val start = "№$number-$attempt:"
                session.compose(start, done = true)
                case.steps(session)
                session.save(saved, "docx")
                val end = paragraphsOf(saved).trimEnd().takeLast(60)
                // The engine may make the first letter a capital.
                if (!end.endsWith(start + case.expected, ignoreCase = true)) {
                    lost++
                    example = "expected «$start${case.expected}», saved «…${end.takeLast(24)}»"
                }
                if (case.name == "composing") session.compose(case.expected, done = true)
            }
            result("$name order «${case.name}, save»", lost, example)
        }
    }

    private suspend fun tokens(session: OfficeSession, format: String, name: String, put: suspend (String) -> Unit) {
        val saved = File(folder, "order.$format")
        var lost = 0
        var example = ""
        repeat(TRIES) { attempt ->
            val token = "ж${attempt}щ"
            put(token)
            session.save(saved, format)
            if (!textOf(saved).contains(token, ignoreCase = true)) {
                lost++
                example = "«$token» is not in the saved file"
            }
        }
        result("$format order «$name, save»", lost, example)
    }

    private fun result(name: String, lost: Int, example: String) {
        line("$name wrong=$lost of $TRIES")
        if (lost > 0) fail("$name: $example")
    }

    // Measuring

    private suspend fun open(context: Context, name: String): OfficeSession {
        val file = File(folder, name)
        context.assets.open("edit-gate/$name").use { source -> file.outputStream().use(source::copyTo) }
        val since = now()
        val session = OfficeSession.open(context, file, "ru-RU")
        line("${file.extension} open_ms=${ms(since)} kb=${file.length() / 1024} ${memory(session.pid)}")
        return session
    }

    /** All the tiles of a screen at once, as the canvas asks for them. One picture is kept to look at the colours. */
    private suspend fun screen(session: OfficeSession, name: String, part: Int, tile: Int, middle: IntOffset) {
        val left = ((middle.x - tile) / tile).coerceAtLeast(0)
        val top = ((middle.y - 2 * tile) / tile).coerceAtLeast(0)
        val areas = List(15) { square(left + it % 3, top + it / 3, tile) }
        session.visible(IntRect(areas.first().left, areas.first().top, areas.last().right, areas.last().bottom))
        val since = now()
        val tiles = coroutineScope { areas.map { async { paint(session, part, it) } }.awaitAll() }
        line("$name screen_of_15_tiles_ms=${ms(since)}")
        val single = List(5) {
            val start = now()
            paint(session, part, areas[it])
            ms(start)
        }
        line("$name one_tile_ms median=${median(single)}")
        val picture = tiles.first { it.getPixel(TILE / 2, TILE / 2) != 0 || it === tiles.last() }
        File(results, "edit-gate-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** From the key to the painted tile with the cursor, with a pause between letters, as a person types. */
    private suspend fun letters(
        session: OfficeSession, watch: Watch, name: String, part: Int, tile: Int, cursor: IntRect,
    ) {
        val all = ArrayList<Double>()
        val engine = ArrayList<Double>()
        var lost = 0
        var same = 0
        var place = cursor
        var before = paint(session, part, around(place, tile))
        for (letter in MARKER) {
            delay(120)
            watch.forget()
            val since = now()
            session.compose(letter.toString(), done = true)
            if (watch.dirty(part) == null) {
                lost++
                continue
            }
            engine += ms(since)
            val after = paint(session, part, around(place, tile))
            all += ms(since)
            if (after.sameAs(before)) same++
            before = after
            watch.lastCursor?.let { place = it }
        }
        check(all.isNotEmpty()) { "no letter changed anything" }
        val median = median(all)
        line(
            "$name key_to_tile_ms median=$median p95=${percentile(all, 95)} max=${all.max()} letters=${all.size} " +
                "lost=$lost unchanged_tiles=$same key_to_dirty_ms median=${median(engine)}",
        )
        if (median > MEDIAN_LIMIT) fail("$name: median $median ms is over $MEDIAN_LIMIT")
        if (lost > 0) fail("$name: $lost letters were not reported as changes")
    }

    private suspend fun saveAndReopen(context: Context, session: OfficeSession, format: String) {
        val saved = File(folder, "saved.$format")
        val since = now()
        session.save(saved, format)
        line("$format save_ms=${ms(since)} kb=${saved.length() / 1024} ${memory(session.pid)}")
        check(MARKER in textOf(saved)) { "the typed letters are not in the saved file" }
        session.close()
        val again = now()
        val reopened = OfficeSession.open(context, saved, "ru-RU")
        line("$format reopen_ms=${ms(again)} parts=${reopened.parts().size}")
        reopened.close()
    }

    private suspend fun go(session: OfficeSession, cell: String) =
        check(session.run(Uno("GoToCell", mapOf("ToPoint" to UnoArg.text(cell))))) { "GoToCell was not answered" }

    private suspend fun enter(session: OfficeSession, value: String) =
        check(session.run(Uno("EnterString", mapOf("StringName" to UnoArg.text(value))))) { "EnterString was not answered" }

    private suspend fun paint(session: OfficeSession, part: Int, area: IntRect): Bitmap =
        Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888).also { session.paint(part, area, it) }

    private fun twips(width: Int) = width * TILE / SCREEN
    private fun square(column: Int, row: Int, tile: Int) =
        IntRect(column * tile, row * tile, (column + 1) * tile, (row + 1) * tile)
    private fun around(place: IntRect, tile: Int) = square(place.right / tile, place.top / tile, tile)

    /** Follows the events of a document. */
    private class Watch(session: OfficeSession) : AutoCloseable {
        private val events = Channel<OfficeEvent>(Channel.UNLIMITED)
        @Volatile var lastCursor: IntRect? = null
        private val job = scope.launch {
            session.events.collect {
                if (it is OfficeEvent.Cursor) lastCursor = it.area
                events.send(it)
            }
        }

        fun forget() {
            while (events.tryReceive().isSuccess) continue
        }

        suspend inline fun <reified T : OfficeEvent> until(crossinline fits: (T) -> Boolean): T? = withTimeoutOrNull(5_000) {
            var found: T? = null
            while (found == null) found = (events.receive() as? T)?.takeIf { fits(it) }
            found
        }

        suspend fun dirty(part: Int) = until<OfficeEvent.Dirty> { it.part == part || it.part < 0 }
        suspend fun cursor() = until<OfficeEvent.Cursor> { it.area != IntRect.Zero }?.area
        override fun close() = job.cancel()
    }

    /** The text of a Word document, a line for every paragraph. */
    private fun paragraphsOf(file: File): String = ZipFile(file).use { zip ->
        zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
            .replace("</w:p>", "\n").replace(Regex("<[^>]*>"), "")
    }

    /** The text of all parts of a document without its tags. */
    private fun textOf(file: File): String = ZipFile(file).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith(".xml") }.joinToString(" ") { entry ->
            zip.getInputStream(entry).bufferedReader().readText().replace(Regex("<[^>]*>"), "")
        }
    }

    /** `dumpsys meminfo` says more; PSS needs a debuggable app. */
    private fun memory(pid: Int): String {
        fun megabytes(file: String, field: String) = try {
            File("/proc/$pid/$file").useLines { lines -> lines.firstOrNull { it.startsWith(field) } }
                ?.filter(Char::isDigit)?.toLongOrNull()?.div(1024)
        } catch (_: java.io.IOException) {
            null
        }
        return "engine_rss_mb=${megabytes("status", "VmRSS:") ?: "?"} engine_pss_mb=${megabytes("smaps_rollup", "Pss:") ?: "?"}"
    }

    // Reporting

    private suspend fun step(name: String, run: suspend () -> Unit) {
        try {
            run()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.e(TAG, name, error)
            fail("$name: $error")
        }
    }

    private fun fail(text: String) {
        failed = true
        line("FAILED $text")
    }

    private fun line(text: String) {
        Log.i(TAG, text)
        report.value += text + "\n"
        File(results, REPORT).writeText(report.value)
    }

    private fun now() = System.nanoTime()
    private fun ms(since: Long) = Math.round((System.nanoTime() - since) / 100_000.0) / 10.0
    private fun median(values: List<Double>) = percentile(values, 50)
    private fun percentile(values: List<Double>, percent: Int): Double =
        values.sorted()[(values.size * percent / 100).coerceAtMost(values.size - 1)]
}
