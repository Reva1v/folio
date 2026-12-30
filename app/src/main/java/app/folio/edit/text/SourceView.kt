package app.folio.edit.text

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.EditText
import android.widget.OverScroller
import app.folio.R
import kotlin.math.abs

/**
 * The platform's text field. Its layout of an editable text (DynamicLayout) lays out again only the paragraphs that
 * changed, so a key costs the same in a file of two lines and of two megabytes. Added here: flings, undo by our
 * history, plain-text paste, and the cursor kept above the keyboard.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
internal class SourceView(context: Context, private val onUndo: () -> Unit, private val onRedo: () -> Unit) : EditText(context, null, 0, R.style.EditTextSource) {
    /** The selection moved or the text scrolled: null while the constructor of the parent runs. */
    var onMoved: (() -> Unit)? = null

    private val scroller = OverScroller(context)
    private var held = false
    private var caught = false
    private var downSelection = 0 to 0

    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                held = true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                // A finger that drags a selection scrolls too, but must not throw the page
                if (held || abs(velocityY) < abs(velocityX) || downSelection != selectionStart to selectionEnd) return false
                val end = (layout?.height ?: return false) + totalPaddingTop + totalPaddingBottom - height
                if (end <= 0) return false
                scroller.fling(0, scrollY, 0, -velocityY.toInt(), 0, 0, 0, end)
                postInvalidateOnAnimation()
                return true
            }
        },
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            held = false
            caught = !scroller.isFinished
            scroller.forceFinished(true)
            downSelection = selectionStart to selectionEnd
        }
        // The touch that stops a flying page is not a tap on the text
        val handled = if (caught && event.actionMasked == MotionEvent.ACTION_UP) {
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.onTouchEvent(cancel).also { cancel.recycle() }
        } else {
            super.onTouchEvent(event)
        }
        gestures.onTouchEvent(event)
        return handled
    }

    override fun computeScroll() {
        super.computeScroll()
        if (scroller.computeScrollOffset()) {
            scrollTo(scrollX, scroller.currY)
            postInvalidateOnAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The keyboard came up: the line being typed stays in sight
        if (h < oldh && isFocused) post { bringPointIntoView(selectionEnd) }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        onMoved?.invoke()
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        onMoved?.invoke()
    }

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        android.R.id.undo -> true.also { onUndo() }
        android.R.id.redo -> true.also { onRedo() }
        // Styles of another app have no place in a plain file
        android.R.id.paste -> super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        else -> super.onTextContextMenuItem(id)
    }

    /** With its own undo off, the parent no longer answers the keys of a hardware keyboard. */
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean = when {
        !event.isCtrlPressed -> super.onKeyShortcut(keyCode, event)
        keyCode == KeyEvent.KEYCODE_Y || keyCode == KeyEvent.KEYCODE_Z && event.isShiftPressed -> true.also { onRedo() }
        keyCode == KeyEvent.KEYCODE_Z -> true.also { onUndo() }
        else -> super.onKeyShortcut(keyCode, event)
    }

    /** Where the selection is on screen, in pixels of this view; null before the first layout. */
    fun selectionArea(): Rect? {
        val laid = layout ?: return null
        val from = minOf(selectionStart, selectionEnd)
        val to = maxOf(selectionStart, selectionEnd)
        if (from < 0 || to > laid.text.length) return null
        val shift = totalPaddingTop - scrollY
        val top = (laid.getLineTop(laid.getLineForOffset(from)) + shift).coerceIn(0, height)
        val bottom = (laid.getLineBottom(laid.getLineForOffset(to)) + shift).coerceIn(0, height)
        return Rect(0, top, width, bottom)
    }
}
