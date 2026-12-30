package app.folio.edit.office

/**
 * Which steps of the engine make one action of the user. A step is known by the moment the engine made it, and the lists
 * given here are the engine's own, the step it would take next first: the newest of those that can be undone, the oldest
 * of those that can be done again. So nothing has to be counted or predicted: a group stays right whatever is typed or
 * done after it, however often it is undone and done again.
 */
internal class UndoGroups {
    /** The steps of every action that took more than one, the newest first. */
    private val groups = ArrayList<List<String>>()

    /** [before] and [after] are the steps that could be undone around an action. Returns how many it made. */
    fun note(before: List<String>, after: List<String>): Int {
        val old = before.toHashSet()
        val made = after.takeWhile { it !in old }
        if (made.size > 1) groups.add(made)
        return made.size
    }

    /**
     * How many steps one undo takes when [steps] can be undone. Zero when the engine has already forgotten a part of
     * the action: half of it must not be taken back.
     */
    fun undo(steps: List<String>): Int {
        val top = steps.firstOrNull() ?: return 1
        val group = groups.firstOrNull { it.first() == top } ?: return 1
        return when {
            steps.size >= group.size -> if (steps.subList(0, group.size) == group) group.size else 1
            group.subList(0, steps.size) == steps -> 0
            else -> 1
        }
    }

    /** How many steps one redo takes when [steps] can be done again: the oldest step of a group comes first then. */
    fun redo(steps: List<String>): Int {
        val top = steps.firstOrNull() ?: return 1
        val group = groups.firstOrNull { it.last() == top } ?: return 1
        return if (steps.size >= group.size && steps.subList(0, group.size) == group.asReversed()) group.size else 1
    }
}
