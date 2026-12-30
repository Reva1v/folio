package app.folio.edit

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import java.io.File

/** One open file being edited. Created for one opening, used from the main thread. */
interface Editor {
    val state: EditorState

    /** Opens a private copy of the file. The editor may write to [work] and beside it, never anywhere else. */
    suspend fun open(work: File)

    /** Writes the whole document in [work]'s format to [target], a new file. Throws [EditException]. Editing goes on meanwhile. */
    suspend fun write(target: File)

    fun undo()
    fun redo()

    /** What is still being typed goes into the document: before «Готово», a copy, undo and redo. */
    fun commit() {}

    /** Back was pressed: closes a panel, a selection, a mode. False when there is nothing left to close. */
    fun back(): Boolean = false

    /** Entries of the menu above the common ones («Сохранить копию», «Тёмный лист», «Свойства файла»). */
    fun menu(): List<EditMenuItem> = emptyList()

    /** The document, under the bars. [room] is what the bars and the keyboard cover. */
    @Composable fun Document(room: PaddingValues, night: Boolean, modifier: Modifier)

    /** What stands at the bottom: tools, and a panel in the keyboard's place. */
    @Composable fun Tools()

    suspend fun close()
}

/** Observable, written by the editor, read by the shell. */
class EditorState {
    var loading by mutableStateOf(true)
    var info by mutableStateOf("")                 // «DOCX · 2,4 МБ»
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    /** Grows with every change, also with undo. The shell compares it with the saved and drafted ones. */
    var revision by mutableLongStateOf(0)
    var failure by mutableStateOf<EditFailure?>(null)
    /** What [say] asked to show. The shell sets it back to null when the message has gone. */
    var message by mutableStateOf<EditMessage?>(null)
    /** How many actions run or wait that must not be interrupted: the shell takes no touches meanwhile. */
    var busy by mutableIntStateOf(0)

    /**
     * «Страница 3 удалена» with «Отменить», which calls undo(). Said after the change it names: the next change takes
     * the message away, undo would no longer take back what it says.
     */
    fun say(text: String, undo: Boolean = false) {
        message = EditMessage(text, undo, revision)
    }
}

/**
 * A new object for every call, so that the same words said twice are shown twice. [revision] is of the document as it
 * was told about.
 */
class EditMessage(val text: String, val undo: Boolean, val revision: Long)

class EditMenuItem(val icon: ImageVector, val title: Int, val danger: Boolean = false, val run: () -> Unit)

enum class EditFailure { ENGINE_DIED, MEMORY, DAMAGED, PASSWORD, UNAVAILABLE }

class EditException(val failure: EditFailure, cause: Throwable? = null) : Exception(cause)
