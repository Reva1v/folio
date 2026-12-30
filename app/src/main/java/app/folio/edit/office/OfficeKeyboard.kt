package app.folio.edit.office

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputModifierNode
import androidx.compose.ui.platform.establishTextInputSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Takes the keyboard for [canvas] while [on]: what is typed goes to the engine. */
@Composable
fun Modifier.officeKeyboard(canvas: OfficeCanvasState, on: Boolean): Modifier {
    val focus = remember(canvas) { FocusRequester() }
    val asked = canvas.keyboardAsked
    LaunchedEffect(canvas, on, asked) {
        if (on) focus.requestFocus()
    }
    return focusRequester(focus).then(KeyboardElement(canvas.input, on, asked)).focusable()
}

private data class KeyboardElement(val input: OfficeInput, val on: Boolean, val asked: Int) :
    ModifierNodeElement<KeyboardNode>() {
    override fun create() = KeyboardNode(input, on, asked)
    override fun update(node: KeyboardNode) = node.update(input, on, asked)
}

private class KeyboardNode(private var input: OfficeInput, private var on: Boolean, private var asked: Int) :
    Modifier.Node(), PlatformTextInputModifierNode, FocusEventModifierNode, KeyInputModifierNode,
    CompositionLocalConsumerModifierNode {
    private var focused = false
    private var session: Job? = null

    fun update(input: OfficeInput, on: Boolean, asked: Int) {
        val again = asked != this.asked
        val changed = on != this.on || input !== this.input
        this.input = input
        this.on = on
        this.asked = asked
        if (changed) restart() else if (again && session != null) show()
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (focused == focusState.isFocused) return
        focused = focusState.isFocused
        restart()
    }

    override fun onDetach() {
        session = null
        focused = false
    }

    private fun restart() {
        val wanted = on && focused
        if (session != null && !wanted) keyboard()?.hide()
        session?.cancel()
        session = null
        if (!wanted || !isAttached) return
        val input = input
        session = coroutineScope.launch {
            establishTextInputSession {
                val field = view
                input.attach(field)
                try {
                    launch { show() }
                    startInputMethod(PlatformTextInputMethodRequest { info -> input.connect(field, info) })
                } finally {
                    input.detach(field)
                }
            }
        }
    }

    private fun keyboard() = if (isAttached) currentValueOf(LocalSoftwareKeyboardController) else null

    /** The keyboard comes only to a field it is connected to, which takes a frame or two. */
    private fun show() {
        coroutineScope.launch {
            repeat(2) { withFrameNanos { } }
            keyboard()?.show()
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = on && input.press(event.nativeKeyEvent)

    override fun onPreKeyEvent(event: KeyEvent): Boolean = false
}
