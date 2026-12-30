package app.folio.exact.edit

import android.os.SystemClock

/**
 * The one thread that talks to LibreOffice. Input and commands go first, in the order they came: a letter typed after
 * «bold» must stay after it. Then tiles, those on the screen first, one at a time, so that a key never waits for more
 * than one tile. Saving goes last, but no tile delays it for longer than [PATIENCE_MILLIS].
 */
internal class EngineThread {
    /** [merge]: replaces the task before it when that one has the same value, for drags that come with every frame. */
    class Task(val merge: Any? = null, val run: () -> Unit)

    interface Tile {
        val visible: Boolean
        fun run()
    }

    private class Late(val since: Long, val run: () -> Unit)

    private val lock = Object()
    private val ordered = ArrayDeque<Task>()
    private val tiles = ArrayList<Tile>()
    private val late = ArrayDeque<Late>()

    init {
        // LibreOffice recurses deeply on complex documents: the default stack of a thread is too small.
        Thread(null, ::loop, "lok", 16L shl 20).start()
    }

    fun post(task: Task) = synchronized(lock) {
        if (task.merge != null && ordered.lastOrNull()?.merge == task.merge) ordered.removeLast()
        ordered.addLast(task)
        lock.notify()
    }

    fun post(run: () -> Unit) = post(Task(run = run))

    fun paint(tile: Tile) = synchronized(lock) {
        tiles.add(tile)
        lock.notify()
    }

    fun postLate(run: () -> Unit) = synchronized(lock) {
        late.addLast(Late(SystemClock.uptimeMillis(), run))
        lock.notify()
    }

    /** Takes back the tiles that have not been started. */
    fun removeTiles(which: (Tile) -> Boolean): List<Tile> = synchronized(lock) {
        val removed = tiles.filter(which)
        tiles.removeAll(removed.toSet())
        removed
    }

    private fun loop() {
        while (true) next()()
    }

    private fun next(): () -> Unit = synchronized(lock) {
        while (true) {
            ordered.removeFirstOrNull()?.let { return it.run }
            val waiting = late.firstOrNull()
            val patient = waiting == null || SystemClock.uptimeMillis() - waiting.since < PATIENCE_MILLIS
            if (tiles.isNotEmpty() && patient) {
                val tile = tiles.firstOrNull { it.visible } ?: tiles.first()
                tiles.remove(tile)
                return tile::run
            }
            if (waiting != null) {
                late.removeFirst()
                return waiting.run
            }
            lock.wait()
        }
        @Suppress("UNREACHABLE_CODE")
        error("never")
    }

    private companion object {
        const val PATIENCE_MILLIS = 1_000L
    }
}
