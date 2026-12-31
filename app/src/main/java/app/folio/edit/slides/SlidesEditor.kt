package app.folio.edit.slides

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import app.folio.R
import app.folio.edit.EditHost
import app.folio.edit.office.ObjectTarget
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.OfficeEditor
import app.folio.edit.office.OfficeGestures
import app.folio.edit.office.OfficeTouch
import app.folio.edit.office.lostPicture
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** What a sheet from the bottom asks about. */
internal enum class SlideSheet { SLIDE, LAYOUT, SHAPE }

/** One slide on the screen with its objects, a strip of small slides and the speaker notes. */
internal class SlidesEditor(host: EditHost) : OfficeEditor(host) {
    var thumbs: SlideThumbs? = null
        private set
    var notes: SlideNotes? = null
        private set

    /** «Вид объекта» stands in the keyboard's place. */
    var panel by mutableStateOf(false)
        private set
    var sheet by mutableStateOf<SlideSheet?>(null)

    /** The night sheet of the viewer, for the small slides among the tools. */
    var night by mutableStateOf(false)

    /** The notes were asked for: in landscape their field is there only then. */
    var noting by mutableStateOf(false)

    private val context get() = host.context

    /** What is done to the slides and objects, one thing after another. */
    private val turn = Mutex()
    private var enteredAt = 0L
    private var steppedAt = 0L

    override fun onOpened(canvas: OfficeCanvasState) {
        val density = context.resources.displayMetrics.density
        thumbs = SlideThumbs(canvas, (THUMB_WIDTH * density).roundToInt())
        notes = SlideNotes(canvas, ::edited) { state.say(context.getString(R.string.slides_notes_none)) }
    }

    override fun onEvent(event: OfficeEvent) {
        when (event) {
            is OfficeEvent.Dirty -> thumbs?.changed(event.part)
            // Slides came, went or changed places: what is kept for a number may be another slide's now.
            is OfficeEvent.Parts -> canvas?.tiles?.dirty(-1, null)
            else -> Unit
        }
    }

    override fun onPartChanged(index: Int) {
        panel = false
        // Undo and redo go to the slide they change.
        if (SystemClock.uptimeMillis() - steppedAt < STEPPED_MILLIS) thumbs?.changed(index)
    }

    override fun gestures(canvas: OfficeCanvasState): OfficeGestures = SlideTouch(canvas)

    /**
     * The first tap chooses an object and the second types into it. The engine by itself opens a text at once when the
     * tap falls on its letters: that is taken back.
     */
    private inner class SlideTouch(canvas: OfficeCanvasState) : OfficeTouch(canvas) {
        private var choosing: Job? = null

        override fun tap(at: IntOffset, count: Int) {
            thumbs?.touchedAt = SystemClock.uptimeMillis()
            endNote()
            panel = false
            choosing?.cancel()
            val target = canvas.target
            val again = target != null && target.area.contains(at)
            when {
                // A second tap on the chosen object types into it, at the place of the tap.
                canvas.cursor == null && again && target.holdsText -> {
                    canvas.menu = false
                    typeInto(at)
                }
                else -> {
                    val fresh = canvas.cursor == null && !again
                    // A single tap would leave the highlight of the old selection behind: a key clears it.
                    if (canvas.cursor != null && count == 1 && !canvas.selection.isEmpty) canvas.key(OfficeKey.END)
                    super.tap(at, count)
                    if (fresh && count == 1) choosing = canvas.scope.launch { stayOutOfText() }
                }
            }
        }

        override fun hold(at: IntOffset) {
            choosing?.cancel()
            val fresh = canvas.cursor == null
            super.hold(at)
            if (fresh) choosing = canvas.scope.launch { stayOutOfText() }
        }

        private suspend fun stayOutOfText() {
            withTimeoutOrNull(CHOSEN_MILLIS) { snapshotFlow { canvas.cursor }.filterNotNull().first() } ?: return
            canvas.key(OfficeKey.ESCAPE)
        }
    }

    /** Opens the text of the chosen object, with the cursor at [at] or where the engine puts it. */
    fun typeInto(at: IntOffset?) {
        val open = canvas ?: return
        val now = SystemClock.uptimeMillis()
        open.input.commit()
        // Until the engine has said that the text is open, a second Enter would break the line.
        if (now - enteredAt > ENTER_MILLIS) {
            enteredAt = now
            open.session.key(OfficeKey.ENTER)
        }
        if (at != null) open.tap(at) else open.input.jumped()
        open.showKeyboard()
    }

    // Notes

    /** The field of the notes took the keyboard. */
    fun startNote() {
        val open = canvas ?: return
        noting = true
        panel = false
        open.menu = false
        leaveObject(open)
        val slide = open.parts.getOrNull(open.part)?.hash ?: return
        act { notes?.show(slide) }
    }

    fun noteLeft() {
        noting = false
        act { notes?.commit() }
    }

    /** Takes the keyboard from the notes, if they have it. */
    fun endNote() {
        val field = notes ?: return
        if (field.focused) field.leave()
        noting = false
    }

    override suspend fun flush() {
        notes?.commit()
    }

    override fun stepped() {
        val open = canvas ?: return
        steppedAt = SystemClock.uptimeMillis()
        thumbs?.changed(open.part)
        open.scope.launch { notes?.forget() }
    }

    // Panel

    fun openPanel() {
        panel = true
        canvas?.hideKeyboard()
    }

    fun closePanel() {
        panel = false
        val open = canvas ?: return
        if (open.cursor != null) open.showKeyboard()
    }

    override fun back(): Boolean = when {
        sheet != null -> {
            sheet = null
            true
        }
        panel -> {
            closePanel()
            true
        }
        notes?.focused == true -> {
            endNote()
            true
        }
        else -> super.back()
    }

    // Slides

    private fun act(what: suspend (OfficeCanvasState) -> Unit) {
        val open = canvas ?: return
        open.scope.launch {
            turn.withLock {
                try {
                    what(open)
                } catch (e: OfficeException) {
                    Log.w("FolioEdit", "the engine did not do it", e)
                }
            }
        }
    }

    private fun leaveObject(open: OfficeCanvasState) {
        // Out of the text, then off the object.
        if (open.cursor != null) {
            open.key(OfficeKey.ESCAPE)
            open.key(OfficeKey.ESCAPE)
        } else if (open.target != null) {
            open.key(OfficeKey.ESCAPE)
        }
        open.hideKeyboard()
    }

    /** Out of the notes, of the text and of the object, before something is done to the slides. */
    private suspend fun leaveAll(open: OfficeCanvasState) {
        endNote()
        notes?.commit()
        panel = false
        open.menu = false
        leaveObject(open)
    }

    fun showSlide(index: Int) = act { open ->
        if (index !in open.parts.indices || index == open.part) return@act
        leaveAll(open)
        open.showPart(index)
    }

    fun addSlide(layout: Int) = act { open ->
        // What was typed goes in first: it is not a part of the new slide, and undo must not take both.
        leaveAll(open)
        val at = open.part
        whole {
            open.run(Uno("InsertPage"))
            open.run(Uno("AssignLayout", mapOf("WhatLayout" to UnoArg.number(layout.toLong()))))
            open.showPart(at + 1)
        }
    }

    fun duplicateSlide() = act { open ->
        leaveAll(open)
        val at = open.part
        open.run(Uno("DuplicatePage"))
        open.showPart(at + 1)
    }

    fun deleteSlide() = act { open ->
        val count = open.parts.size
        if (count <= 1) {
            state.say(context.getString(R.string.slides_only_one))
            return@act
        }
        leaveAll(open)
        val at = open.part
        open.run(Uno("DeletePage"))
        open.showPart(min(at, count - 2))
        open.tiles.dirty(-1, null)
        state.say(context.getString(R.string.slides_deleted, at + 1), undo = true)
    }

    fun moveSlide(from: Int, to: Int) = act { open ->
        if (from == to || from !in open.parts.indices || to !in open.parts.indices) return@act
        leaveAll(open)
        // The engine moves the current slide in any case.
        open.showPart(from)
        open.session.moveParts(listOf(from), if (to > from) to + 1 else to)
        open.onEdited()
        open.showPart(to)
        open.tiles.dirty(-1, null)
        state.say(context.getString(R.string.slides_moved, from + 1, to + 1), undo = true)
    }

    // Objects

    fun command(name: String) = act { it.run(Uno(name)) }

    /** [name] is «Color», «FillColor» or «XLineColor»; [rgb] -1 for none. */
    fun colour(name: String, rgb: Int) = act { it.run(Uno(name, mapOf(name to UnoArg.number(rgb.toLong())))) }

    fun copyObject() = act { open ->
        val from = open.target ?: return@act
        if (open.cursor != null) return@act
        // One undo takes the copy away whole: unmoved it would lie hidden on its original.
        whole {
            open.run(Uno("Copy"))
            // The copy comes to the same place, where it cannot be told from the original.
            open.run(Uno("Paste"))
            transform(open, "TransformPosX" to from.area.left + COPY_SHIFT, "TransformPosY" to from.area.top + COPY_SHIFT)
        }
    }

    fun deleteObject() = act { open ->
        if (open.cursor != null || open.target == null) return@act
        panel = false
        open.run(Uno("Delete"))
        state.say(context.getString(R.string.slides_object_deleted), undo = true)
    }

    fun insertText() = act { open ->
        leaveAll(open)
        open.run(Uno("Text?CreateDirectly:bool=true"))
        open.showKeyboard()
    }

    fun insertShape(name: String) = act { open ->
        leaveAll(open)
        open.run(
            if (name.startsWith("Line")) Uno(name) else Uno(name, mapOf("CreateDirectly" to UnoArg.flag(true))),
        )
        // The tool stays in the engine's hand, and the next touch would draw a second, tiny shape.
        open.run(Uno("SelectObject"))
    }

    fun insertPicture() {
        val open = canvas ?: return
        // Not the canvas's scope: it is cancelled when the engine dies under the picker, and nothing would be said.
        host.scope.launch {
            val picked = host.pickImage() ?: return@launch
            val picture = uprightPicture(picked)
            if (open.lostPicture(context)) return@launch
            if (picture == null) {
                state.say(context.getString(R.string.slides_no_picture))
                return@launch
            }
            act {
                leaveAll(it)
                whole {
                    it.run(Uno("InsertGraphic", mapOf("FileName" to UnoArg.text(Uri.fromFile(picture).toString()))))
                    makeRoomAround(it)
                }
            }
        }
    }

    /** The engine puts a large picture over the whole slide: it is made smaller, in the middle, proportions kept. */
    private suspend fun makeRoomAround(open: OfficeCanvasState) {
        val placed = withTimeoutOrNull(PLACED_MILLIS) { snapshotFlow { open.target }.filterNotNull().first() } ?: return
        val width = placed.area.width
        val height = placed.area.height
        if (width <= 0 || height <= 0) return
        val slide = open.size
        val shrink = min(slide.width * .6f / width, slide.height * .7f / height)
        if (shrink >= 1f) return
        val toWidth = (width * shrink).roundToInt()
        val toHeight = (height * shrink).roundToInt()
        transform(
            open, "TransformPosX" to (slide.width - toWidth) / 2, "TransformPosY" to (slide.height - toHeight) / 2,
            "TransformWidth" to toWidth, "TransformHeight" to toHeight,
        )
    }

    private suspend fun transform(open: OfficeCanvasState, vararg values: Pair<String, Int>) {
        open.run(Uno("TransformDialog", values.associate { it.first to UnoArg.number(it.second.toLong()) }))
    }

    // The screen

    @Composable
    override fun Surface(
        canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, touches: OfficeGestures, modifier: Modifier,
    ) {
        SideEffect { this.night = night }
        SlideScreen(this, canvas, room, night, touches, modifier)
    }

    @Composable
    override fun Tools() {
        val open = canvas ?: return
        SlideDock(this, open)
    }

    companion object {
        /** Of a small slide in the strip, in dp. */
        const val THUMB_WIDTH = 112

        /** How far a copy stands from its original, in twips. */
        private const val COPY_SHIFT = 600
        private const val ENTER_MILLIS = 700L

        /** By this time the engine has said that the tap opened a text. */
        private const val CHOSEN_MILLIS = 300L
        private const val PLACED_MILLIS = 1_500L
        private const val STEPPED_MILLIS = 2_000L
    }
}

/** A picture, a chart, a line and a group have no text of their own to open. */
internal val ObjectTarget.holdsText: Boolean
    get() = type != ObjectTarget.GRAPHIC && type != ObjectTarget.OLE && type != LINE && type != GROUP

internal const val GROUP = 1
internal const val LINE = 2
