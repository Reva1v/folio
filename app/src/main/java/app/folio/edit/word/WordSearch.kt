package app.folio.edit.word

import android.content.Context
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject

/**
 * Find and replace over one document. The places of all finds come from a «find all»; one of them at a time is selected
 * in the engine, so that «Заменить» takes it. The search runs again after every change of the document, also undo.
 */
internal class WordSearch(
    private val canvas: OfficeCanvasState, private val editor: EditorState, private val context: Context,
) {
    val query = TextFieldState()
    val replacement = TextFieldState()

    /** Every find with its boxes in twips, in the order of the text. */
    var finds by mutableStateOf(emptyList<List<IntRect>>())
        private set
    var current by mutableIntStateOf(0)
        private set

    /** What [finds] are the finds of. */
    private var searched by mutableStateOf("")
    private var asked = ""
    private var answer: CompletableDeferred<List<List<IntRect>>>? = null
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
    }

    /** Puts [text] into the field before anything was typed. */
    fun start(text: String) {
        if (query.text.isEmpty()) query.setTextAndPlaceCursorAtEnd(text)
    }

    /** The count as the field shows it: «2 из 4», «нет». */
    val count: String
        get() = when {
            searched.isEmpty() -> ""
            finds.isEmpty() -> context.getString(R.string.word_find_none)
            else -> context.getString(R.string.word_find_count, current + 1, finds.size)
        }

    fun step(by: Int) {
        canvas.scope.launch {
            turn.withLock {
                if (finds.isEmpty()) return@withLock
                current = Math.floorMod(current + by, finds.size)
                select()
            }
        }
    }

    fun replace() {
        canvas.scope.launch {
            turn.withLock {
                if (finds.isEmpty()) return@withLock
                // The cursor may have been moved by a touch since.
                select()
                val text = searched
                val with = replacement.text.toString()
                // What was put in may hold what is looked for: «кот» to «коты» must go on, not grow for ever.
                var again = 0
                var from = with.indexOf(text, ignoreCase = true)
                while (from >= 0) {
                    again++
                    from = with.indexOf(text, from + text.length, ignoreCase = true)
                }
                current += again
                if (canvas.run(command(text, REPLACE, with))) {
                    editor.say(context.getString(R.string.word_replaced, 1), undo = true)
                }
            }
        }
    }

    fun replaceAll() {
        canvas.scope.launch {
            turn.withLock {
                val count = finds.size
                if (count == 0) return@withLock
                // One step of the engine's undo.
                if (canvas.run(command(searched, REPLACE_ALL, replacement.text.toString()))) {
                    editor.say(context.getString(R.string.word_replaced, count), undo = true)
                }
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
            finds = emptyList()
            searched = text
            current = 0
            return
        }
        // A word that is still being typed is found from where its beginning was, not after it.
        val anchor = finds.getOrNull(current)?.firstOrNull() ?: canvas.cursor
        val waiting = CompletableDeferred<List<List<IntRect>>>()
        asked = text
        answer = waiting
        val found = if (canvas.run(command(text, FIND_ALL))) withTimeoutOrNull(ANSWER_MILLIS) { waiting.await() } else null
        answer = null
        if (found == null) return
        // A new word starts from the cursor, the same one stays where it was.
        val at = if (text != searched) from(found, anchor) else current
        finds = found
        searched = text
        current = if (at in found.indices) at else 0
        select()
    }

    /** The first find at or after [place]; the first of all when there is none. */
    private fun from(found: List<List<IntRect>>, place: IntRect?): Int {
        if (place == null) return 0
        return found.indexOfFirst {
            val box = it.first()
            box.top >= place.bottom || box.bottom > place.top && box.left >= place.left
        }.coerceAtLeast(0)
    }

    /** Selects the current find: the next one from where it starts. */
    private suspend fun select() {
        val box = finds.getOrNull(current)?.firstOrNull() ?: return
        canvas.run(command(searched, FIND, from = IntOffset(box.left, box.center.y)))
        reveal()
    }

    /** The engine's answer to a search: where it found what was asked for. */
    fun found(json: String) {
        val waiting = answer ?: return
        try {
            val result = JSONObject(json)
            if (result.optString("searchString") != asked) return
            val list = result.getJSONArray("searchResultSelection")
            // The answer to selecting one find may still be on its way: only that to «find all» counts, and «nothing».
            if (list.length() > 0 && result.optString("highlightAll") != "true") return
            waiting.complete(
                List(list.length()) { boxes(list.getJSONObject(it).getString("rectangles")) }.filter { it.isNotEmpty() },
            )
        } catch (_: JSONException) {
            waiting.complete(emptyList())
        }
    }

    /** «x, y, width, height; …» */
    private fun boxes(text: String): List<IntRect> = text.split(';').mapNotNull { one ->
        val values = one.split(',').mapNotNull { it.trim().toIntOrNull() }
        if (values.size < 4) null else IntRect(values[0], values[1], values[0] + values[2], values[1] + values[3])
    }

    private fun command(text: String, what: Long, with: String = "", from: IntOffset? = null): Uno {
        val args = buildMap {
            put("SearchItem.SearchString", UnoArg.text(text))
            put("SearchItem.ReplaceString", UnoArg.text(with))
            put("SearchItem.Backward", UnoArg.flag(false))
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

        const val TYPING_MILLIS = 250L
        const val ANSWER_MILLIS = 3_000L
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
        Row(Modifier.padding(top = 8.dp).alpha(if (any) 1f else .5f), Arrangement.spacedBy(8.dp)) {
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
