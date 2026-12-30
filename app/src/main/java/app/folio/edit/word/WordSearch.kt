package app.folio.edit.word

import android.content.Context
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.EditorState
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import app.folio.ui.EditSizes
import app.folio.ui.EditTokens
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Tone
import app.folio.ui.Type
import app.folio.ui.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/**
 * Find and replace over one document. One find at a time is selected in the engine, so that «Заменить» takes it. The
 * search runs again after every change of the document, also undo.
 *
 * The engine takes a «find all» as one piece, which holds up keys, pictures and saving: 27 000 places of two letters
 * took 27 s on the PC. So the finds are first gone through one by one (7 ms each there), and only when there are no
 * more than [MOST_MARKED] of them all are asked for at once and marked. With more, one is marked at a time and the
 * field says «больше 100».
 */
internal class WordSearch(
    private val canvas: OfficeCanvasState, private val editor: EditorState, private val context: Context,
) {
    val query = TextFieldState()
    val replacement = TextFieldState()

    /** The marked finds with their boxes in twips: all of them in the order of the text, or only the one shown. */
    var finds by mutableStateOf(emptyList<List<IntRect>>())
        private set
    var current by mutableIntStateOf(0)
        private set

    /** There are more finds than this; 0 when [finds] holds all of them. */
    private var more by mutableIntStateOf(0)

    /** The finds are being gone through. */
    private var counting by mutableStateOf(false)

    /** «Заменить все» is on its way. */
    var replacing by mutableStateOf(false)
        private set

    /** What [finds] are the finds of. */
    private var searched by mutableStateOf("")

    /** The revision of the document for which the number of the finds is known; -1 while it is not. */
    private var revision = -1L

    /** The finds met while counting: «вверх» and «вниз» go among them meanwhile. */
    private val met = ArrayList<List<IntRect>>()

    /** Where the search started. */
    private var home: IntRect? = null

    private val answers = Channel<String>(Channel.UNLIMITED)
    private var listening = false
    private val turn = Mutex()

    private val watching = canvas.scope.launch {
        snapshotFlow { query.text.toString() to editor.revision }.collectLatest { (text, _) ->
            // While a word is being typed, not every letter is searched for.
            if (text != searched) delay(TYPING_MILLIS)
            turn.withLock { search(text) }
        }
    }

    fun close() {
        watching.cancel()
        finds = emptyList()
        canvas.scope.launch {
            turn.withLock {
                rest()
                finds = emptyList()
            }
        }
    }

    /** Puts [text] into the field before anything was typed. */
    fun start(text: String) {
        if (query.text.isEmpty()) query.setTextAndPlaceCursorAtEnd(text)
    }

    /** The count as the field shows it: «2 из 4», «больше 100», «нет». */
    val count: String
        get() = when {
            replacing -> context.getString(R.string.word_find_replacing)
            counting -> context.getString(R.string.word_find_counting)
            searched.isEmpty() -> ""
            finds.isEmpty() -> context.getString(R.string.word_find_none)
            more > 0 -> context.getString(R.string.word_find_more, more)
            else -> context.getString(R.string.word_find_count, current + 1, finds.size)
        }

    fun step(by: Int) {
        if (counting) {
            val to = met.getOrNull(met.indexOf(finds.firstOrNull()) + by) ?: return
            finds = listOf(to)
            canvas.scope.launch { reveal() }
            return
        }
        canvas.scope.launch {
            turn.withLock {
                if (finds.isEmpty()) return@withLock
                if (more > 0) {
                    // From where the cursor is, also when a touch has moved it.
                    val next = ask(searched, FIND, backward = by < 0)?.firstOrNull()
                    if (next.isNullOrEmpty()) return@withLock
                    finds = listOf(next)
                    reveal()
                } else {
                    current = Math.floorMod(current + by, finds.size)
                    select()
                }
            }
        }
    }

    fun replace() {
        canvas.scope.launch {
            turn.withLock {
                // A count that was stopped half way knows nothing: the search for the new word comes next.
                if (counting) return@withLock
                val known = revision == editor.revision
                // The cursor may have been moved by a touch since. Never another place than the shown one is replaced.
                if (!select()) return@withLock
                val text = searched
                val with = replacement.text.toString()
                // What was put in may hold what is looked for: «кот» to «коты» must go on, not grow for ever.
                var again = 0
                var from = with.indexOf(text, ignoreCase = true)
                while (from >= 0) {
                    again++
                    from = with.indexOf(text, from + text.length, ignoreCase = true)
                }
                if (more == 0) current += again
                if (change(command(text, REPLACE, with))) {
                    // What is known of the number still holds, but for the one that went.
                    if (known) revision = editor.revision
                    if (more > 0) more--
                    editor.say(context.getString(R.string.word_replaced, 1), undo = true)
                }
            }
        }
    }

    fun replaceAll() {
        if (replacing || finds.isEmpty()) return
        // At once: a count that is still going is waited for.
        replacing = true
        canvas.scope.launch {
            try {
                turn.withLock {
                    val count = finds.size
                    if (count == 0 || counting) return@withLock
                    val many = more > 0
                    // One step of the engine's undo.
                    if (!change(command(searched, REPLACE_ALL, replacement.text.toString()), LONG_MILLIS)) return@withLock
                    // With tens of thousands of places the engine keeps no undo at all.
                    val back = !many || undoable()
                    val said = when {
                        !many -> context.getString(R.string.word_replaced, count)
                        back -> context.getString(R.string.word_replaced_all)
                        else -> context.getString(R.string.word_replaced_for_good)
                    }
                    editor.say(said, undo = back)
                }
            } finally {
                replacing = false
            }
        }
    }

    /** Brings the chosen find out from under the bars and the keyboard. */
    suspend fun reveal() {
        val boxes = finds.getOrNull(current) ?: return
        canvas.reveal(boxes.first())
    }

    private suspend fun search(text: String) {
        if (text.isEmpty()) {
            rest()
            finds = emptyList()
            searched = text
            current = 0
            more = 0
            return
        }
        val now = editor.revision
        // A word that is still being typed is found from where its beginning was, not after it.
        if (!counting) {
            home = finds.getOrNull(current)?.firstOrNull() ?: canvas.selection.areas.firstOrNull() ?: canvas.cursor
        }
        // Since the last search nothing but perhaps one replacement of ours: what it learnt about the number holds.
        val known = now == revision && searched.isNotEmpty() && text.startsWith(searched, ignoreCase = true)
        val done = when {
            // A longer word is found in no more places than its beginning.
            known && more == 0 -> markAll(text, from = null)
            known && text == searched && more > MOST_MARKED / 2 -> showNext(text)
            else -> walk(text)
        }
        if (done) {
            revision = now
        } else {
            // No answer: rather no number than a wrong one.
            rest()
            finds = emptyList()
            searched = ""
            more = 0
            revision = -1L
        }
    }

    /** Goes through the finds one by one: the engine is never busy for more than one, and a new letter stops it. */
    private suspend fun walk(text: String): Boolean {
        counting = true
        canvas.unmarked = true
        // Until this ends nothing is known: a «find all» for a longer word must not follow a walk that was stopped.
        revision = -1L
        met.clear()
        if (!run(Uno("GoToStartOfDoc"), LONG_MILLIS)) return false
        var from = home?.let { IntOffset(it.left, it.center.y) }
        val places = HashSet<IntOffset>()
        var taken = 0
        while (taken <= MOST_MARKED) {
            var found = ask(text, FIND, from = from) ?: return false
            // From a point the engine does not go round to the start.
            if (found.isEmpty() && from != null) found = ask(text, FIND) ?: return false
            from = null
            val boxes = found.firstOrNull() ?: break
            taken++
            // A find that is nowhere to be seen still counts towards the limit.
            if (boxes.isEmpty()) continue
            if (!places.add(boxes.first().topLeft)) break
            met.add(boxes)
            if (met.size == 1) {
                finds = listOf(boxes)
                current = 0
                searched = text
                reveal()
            }
        }
        val shown = if (met.isEmpty()) null else finds.firstOrNull()
        searched = text
        // Still «counting» to the end: stopped here, nothing may be replaced on what is half known.
        when {
            shown == null -> {
                finds = emptyList()
                current = 0
                more = 0
            }
            taken > MOST_MARKED -> {
                finds = listOf(shown)
                current = 0
                more = MOST_MARKED
                select()
            }
            else -> if (!markAll(text, from = shown.first())) return false
        }
        counting = false
        canvas.unmarked = false
        return true
    }

    /** Few enough to ask for at once. [from] is the find to show, null to stay where it was. */
    private suspend fun markAll(text: String, from: IntRect?): Boolean {
        val anchor = from ?: home
        val found = ask(text, FIND_ALL, limit = LONG_MILLIS)?.filter { it.isNotEmpty() } ?: return false
        val at = if (from == null && text == searched) current else from(found, anchor)
        finds = found
        more = 0
        searched = text
        current = if (at in found.indices) at else 0
        select()
        return true
    }

    /** After one of very many was replaced: the engine stands on the next, one step back and forth tells where. */
    private suspend fun showNext(text: String): Boolean {
        ask(text, FIND, backward = true) ?: return false
        val next = ask(text, FIND) ?: return false
        finds = next.take(1).filter { it.isNotEmpty() }
        current = 0
        if (finds.isEmpty()) more = 0
        reveal()
        return true
    }

    /** A count that was stopped half way has left the engine's cursor anywhere: it goes back to the first find met. */
    private suspend fun rest() {
        if (counting) {
            counting = false
            met.firstOrNull()?.first()?.let {
                // No answer is waited for: after closing the search nobody passes it on.
                run(Uno("GoToStartOfDoc"), LONG_MILLIS)
                run(command(searched, FIND, from = IntOffset(it.left, it.center.y)))
            }
        }
        canvas.unmarked = false
    }

    /** The first find at or after [place]; the first of all when there is none. */
    private fun from(found: List<List<IntRect>>, place: IntRect?): Int {
        if (place == null) return 0
        return found.indexOfFirst {
            val box = it.first()
            box.top >= place.bottom || box.bottom > place.top && box.left >= place.left
        }.coerceAtLeast(0)
    }

    /** Selects the current find in the engine and brings it out. False when the engine is not on it. */
    private suspend fun select(): Boolean {
        val box = finds.getOrNull(current)?.firstOrNull() ?: return false
        val there = goTo(searched, box)
        reveal()
        return there
    }

    private suspend fun goTo(text: String, box: IntRect): Boolean {
        // With something selected the engine passes the start point over and goes to the next find.
        if (!run(Uno("GoToStartOfDoc"), LONG_MILLIS)) return false
        val found = ask(text, FIND, from = IntOffset(box.left, box.center.y))?.firstOrNull()
        if (found.isNullOrEmpty()) return false
        if (found.first().topLeft == box.topLeft) return true
        // The document is not as it was: what is selected now is shown, so that it is what «Заменить» takes next.
        if (current in finds.indices) finds = finds.toMutableList().also { it[current] = found }
        return false
    }

    /** One search of the engine: the boxes of each find, no finds when there is none, null without an answer. */
    private suspend fun ask(
        text: String, what: Long, backward: Boolean = false, from: IntOffset? = null, limit: Long = STEP_MILLIS,
    ): List<List<IntRect>>? {
        while (answers.tryReceive().isSuccess) {}
        listening = true
        try {
            if (!run(command(text, what, from = from, backward = backward), limit)) return null
            return withTimeoutOrNull(ANSWER_MILLIS) {
                var found: List<List<IntRect>>? = null
                while (found == null) {
                    val json = answers.receive()
                    found = withContext(Dispatchers.Default) { parse(json, text, all = what == FIND_ALL) }
                }
                found
            }
        } finally {
            listening = false
        }
    }

    /** The engine's answer to a search: where it found what was asked for. */
    fun found(json: String) {
        if (listening) answers.trySend(json)
    }

    /** Null when [json] answers something else. */
    private fun parse(json: String, text: String, all: Boolean): List<List<IntRect>>? = try {
        val result = JSONObject(json)
        val list = result.getJSONArray("searchResultSelection")
        when {
            result.optString("searchString") != text -> null
            // The answer to selecting one find may still be on its way.
            list.length() > 0 && (result.optString("highlightAll") == "true") != all -> null
            else -> List(list.length()) { boxes(list.getJSONObject(it).getString("rectangles")) }
        }
    } catch (_: JSONException) {
        emptyList()
    }

    /** «x, y, width, height; …» */
    private fun boxes(text: String): List<IntRect> = text.split(';').mapNotNull { one ->
        val values = one.split(',').mapNotNull { it.trim().toIntOrNull() }
        if (values.size < 4) null else IntRect(values[0], values[1], values[0] + values[2], values[1] + values[3])
    }

    /** A command that changes the document and may keep the engine long. False when it did not answer. */
    private suspend fun change(command: Uno, limit: Long = STEP_MILLIS): Boolean {
        // Before it as well: «Готово» must ask about saving while the engine is still at it.
        canvas.onEdited()
        val done = run(command, limit)
        canvas.onEdited()
        return done
    }

    private suspend fun run(command: Uno, limit: Long = STEP_MILLIS): Boolean {
        canvas.input.jumped()
        return try {
            canvas.session.run(command, limit)
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "${command.name} failed", e)
            false
        }
    }

    private suspend fun undoable(): Boolean = try {
        val told = canvas.session.ask(".uno:Undo")
        told != null && (JSONObject(told).optJSONArray("actions")?.length() ?: 0) > 0
    } catch (e: OfficeException) {
        Log.w("FolioEdit", "no list of undo", e)
        false
    } catch (e: JSONException) {
        Log.w("FolioEdit", "the list of undo is something else", e)
        false
    }

    private fun command(
        text: String, what: Long, with: String = "", from: IntOffset? = null, backward: Boolean = false,
    ): Uno {
        val args = buildMap {
            put("SearchItem.SearchString", UnoArg.text(text))
            put("SearchItem.ReplaceString", UnoArg.text(with))
            put("SearchItem.Backward", UnoArg.flag(backward))
            put("SearchItem.Command", UnoArg.number(what))
            if (from != null) {
                put("SearchItem.SearchStartPointX", UnoArg.number(from.x.toLong()))
                put("SearchItem.SearchStartPointY", UnoArg.number(from.y.toLong()))
            }
        }
        return Uno("ExecuteSearch", args)
    }

    /** Colours the finds over the document. Nothing is made anew here: it runs for every frame. */
    fun DrawScope.draw(night: Boolean) {
        val found = finds
        val zoom = canvas.zoom
        val offset = canvas.offset
        val blend = if (night) BlendMode.Screen else BlendMode.Multiply
        for (i in found.indices) {
            val colour = when {
                i == current -> if (night) currentNight else EditTokens.foundCurrent
                else -> if (night) otherNight else EditTokens.found
            }
            val boxes = found[i]
            for (j in boxes.indices) {
                val box = boxes[j]
                val top = box.top * zoom - offset.y
                if (top > size.height || box.bottom * zoom - offset.y < 0) continue
                drawRect(
                    colour, Offset(box.left * zoom - offset.x, top), Size(box.width * zoom, box.height * zoom),
                    blendMode = blend,
                )
            }
        }
    }

    private companion object {
        /** SvxSearchCmd. */
        const val FIND = 0L
        const val FIND_ALL = 1L
        const val REPLACE = 2L
        const val REPLACE_ALL = 3L

        /** Up to this many finds are marked all at once; a «find all» of them takes under 0,1 s on the PC. */
        const val MOST_MARKED = 100

        const val TYPING_MILLIS = 250L
        const val ANSWER_MILLIS = 3_000L
        const val STEP_MILLIS = 10_000L
        const val LONG_MILLIS = 300_000L
        val otherNight = Color(0xFF4A3A18)
        val currentNight = Color(0xFF8A5A10)
    }
}

private const val SETTLED_MILLIS = 120L

@Composable
internal fun FindBar(search: WordSearch, canvas: OfficeCanvasState, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(search) {
        focus.requestFocus()
        keyboard?.show()
    }
    // The bar and the keyboard grow over the document after the first find was shown.
    LaunchedEffect(search) {
        snapshotFlow { canvas.roomBottom }.collectLatest {
            // Once, when the keyboard has arrived, and not for every frame of its way.
            delay(SETTLED_MILLIS)
            search.reveal()
        }
    }

    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(8.dp)) {
        val any = search.finds.isNotEmpty()
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(
                search.query, Icons.Search, stringResource(R.string.word_find_hint),
                Modifier.weight(1f).focusRequester(focus), ImeAction.Search,
            ) { search.step(1) }
            if (search.replacing) CircularProgressIndicator(Modifier.size(16.dp), Folio.accentText, 2.dp)
            Text(
                search.count, Modifier.widthIn(min = 48.dp), Folio.textDim, style = Type.small,
                textAlign = TextAlign.Center, maxLines = 1,
            )
            IconButton(Icons.Up, stringResource(R.string.word_find_previous), Modifier.width(44.dp)) { search.step(-1) }
            IconButton(Icons.Down, stringResource(R.string.word_find_next), Modifier.width(44.dp)) { search.step(1) }
        }
        Row(
            Modifier.padding(top = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            SearchField(
                search.replacement, Icons.Edit, stringResource(R.string.word_replace_hint), Modifier.weight(1f),
                ImeAction.Done,
            ) {}
            IconButton(Icons.Close, stringResource(R.string.word_find_close), onClick = onClose)
        }
        Row(Modifier.padding(top = 8.dp).alpha(if (any && !search.replacing) 1f else .5f), Arrangement.spacedBy(8.dp)) {
            MainButton(stringResource(R.string.word_replace), Modifier.weight(1f).height(EditSizes.touch), Tone.PLAIN) {
                search.replace()
            }
            MainButton(stringResource(R.string.word_replace_all), Modifier.weight(1f).height(EditSizes.touch)) {
                search.replaceAll()
            }
        }
    }
}

@Composable
private fun SearchField(
    value: TextFieldState, icon: ImageVector, label: String, modifier: Modifier, action: ImeAction, onAction: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(15.dp)
    BasicTextField(
        value,
        modifier.height(EditSizes.touch).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
        textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp),
        lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(Folio.accentText),
        keyboardOptions = KeyboardOptions(imeAction = action), onKeyboardAction = { onAction() },
        decorator = { field ->
            Row(
                Modifier.fillMaxSize().clip(shape).background(Folio.surface)
                    .border(1.5.dp, if (focused) Folio.accentText else Folio.line, shape).padding(horizontal = 14.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Icon(icon, null, Modifier.size(20.dp), Folio.textDim)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.text.isEmpty()) Text(label, color = Folio.textDim, fontSize = 16.sp, maxLines = 1)
                    field()
                }
            }
        },
    )
}
