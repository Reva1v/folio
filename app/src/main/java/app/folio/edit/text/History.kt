package app.folio.edit.text

import android.text.Editable

/** Undo and redo of a text: what each step took away and what it put, never a copy of the whole file. */
internal class History {
    private class Change(var at: Int, var removed: String, var added: String)

    /** [open]: typing that the next letter may still join. */
    private class Step(val changes: MutableList<Change>, var open: Boolean)

    private val done = ArrayDeque<Step>()
    private val undone = ArrayDeque<Step>()
    private var group: Step? = null

    val canUndo get() = done.isNotEmpty()
    val canRedo get() = undone.isNotEmpty()

    /** Everything recorded inside is one step. With [onto] it is added to the step before. */
    fun together(onto: Boolean = false, block: () -> Unit) {
        if (group != null) return block()
        val step = (if (onto) done.lastOrNull() else null) ?: Step(mutableListOf(), false)
        step.open = false
        group = step
        try {
            block()
        } finally {
            group = null
        }
    }

    fun record(at: Int, removed: String, added: String) {
        undone.clear()
        group?.let {
            if (it.changes.isEmpty()) done.addLast(it)
            it.changes.add(Change(at, removed, added))
            return
        }
        val last = done.lastOrNull()?.takeIf { it.open }?.changes?.single()
        if (last != null && removed.isEmpty() && last.removed.isEmpty() && added.length == 1 && added != "\n" &&
            at == last.at + last.added.length && !(last.added.last().isWhitespace() && !added[0].isWhitespace())
        ) {
            last.added += added
        } else if (last != null && added.isEmpty() && last.added.isEmpty() && removed.length == 1 && at + 1 == last.at) {
            last.at = at
            last.removed = removed + last.removed
        } else {
            done.addLast(Step(mutableListOf(Change(at, removed, added)), added.length <= 1 && removed.length <= 1))
            if (done.size > STEPS) done.removeFirst()
        }
    }

    /** Takes the last step back in [text]; where the cursor goes, or null when there is nothing to undo. */
    fun undo(text: Editable): Int? {
        val step = done.removeLastOrNull() ?: return null
        step.open = false
        var cursor = 0
        for (change in step.changes.asReversed()) {
            text.replace(change.at, change.at + change.added.length, change.removed)
            cursor = change.at + change.removed.length
        }
        undone.addLast(step)
        return cursor
    }

    fun redo(text: Editable): Int? {
        val step = undone.removeLastOrNull() ?: return null
        var cursor = 0
        for (change in step.changes) {
            text.replace(change.at, change.at + change.removed.length, change.added)
            cursor = change.at + change.added.length
        }
        done.addLast(step)
        return cursor
    }

    private companion object {
        const val STEPS = 500
    }
}
