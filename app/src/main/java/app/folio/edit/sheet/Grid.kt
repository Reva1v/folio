package app.folio.edit.sheet

import org.json.JSONObject
import kotlin.math.floor

/**
 * The rows or the columns of one sheet, as the engine describes them in «.uno:SheetGeometryData»: runs of equal size.
 * [last] is the last index of each run, [size] its size in twips, 0 for hidden and filtered ones.
 *
 * The engine paints cells at whole pixels: at the zoom of its tiles a row is `trunc(size × pixelsPerTwip)` pixels high,
 * and a place in the document is the sum of those, not of the twips (seen in LibreOffice 26.2.7: the cell A100000 moves
 * by 390 rows between two zooms). So every place here is asked for together with that factor, [scale].
 */
internal class Axis(private val last: IntArray, private val size: IntArray) {
    private val px = IntArray(last.size)

    /** The pixel a run begins at. */
    private val start = LongArray(last.size)
    private var ppt = 0.0

    val count: Int get() = if (last.isEmpty()) 0 else last[last.size - 1] + 1

    /** Pixels for a twip in the tiles of the engine; cheap when nothing changed. */
    fun scale(pixelsPerTwip: Double) {
        if (pixelsPerTwip == ppt) return
        ppt = pixelsPerTwip
        var at = 0L
        var first = 0
        for (run in last.indices) {
            start[run] = at
            val twips = size[run]
            px[run] = if (twips == 0) 0 else (twips * pixelsPerTwip).toInt().coerceAtLeast(1)
            at += px[run].toLong() * (last[run] - first + 1)
            first = last[run] + 1
        }
    }

    private fun runOf(index: Int): Int {
        var low = 0
        var high = last.size - 1
        while (low < high) {
            val middle = (low + high) ushr 1
            if (last[middle] < index) low = middle + 1 else high = middle
        }
        return low
    }

    private fun pixel(index: Int): Long {
        val run = runOf(index)
        val first = if (run == 0) 0 else last[run - 1] + 1
        return start[run] + px[run].toLong() * (index - first)
    }

    /** Where [index] begins, in twips of the zoomed document. */
    fun begin(index: Int): Double = if (ppt == 0.0 || last.isEmpty()) 0.0 else pixel(index.coerceIn(0, count - 1)) / ppt

    /** Where [index] ends. */
    fun end(index: Int): Double {
        if (ppt == 0.0 || last.isEmpty()) return 0.0
        val i = index.coerceIn(0, count - 1)
        return (pixel(i) + px[runOf(i)]) / ppt
    }

    /** The index at [twips] of the document's own size, not of the zoomed one. */
    fun indexOfSize(twips: Long): Int {
        var at = 0L
        var first = 0
        for (run in last.indices) {
            val long = size[run].toLong() * (last[run] - first + 1)
            if (at + long >= twips && size[run] > 0) return first + ((twips - at) / size[run]).toInt().coerceIn(0, last[run] - first)
            at += long
            first = last[run] + 1
        }
        return (count - 1).coerceAtLeast(0)
    }

    fun hidden(index: Int): Boolean = last.isNotEmpty() && size[runOf(index.coerceIn(0, count - 1))] == 0

    /** The size the sheet gives it, in twips. */
    fun twips(index: Int): Int = if (last.isEmpty()) 0 else size[runOf(index.coerceIn(0, count - 1))]

    /** The visible row or column at [twips] of the zoomed document; the first or the last one beyond the ends. */
    fun at(twips: Double): Int {
        if (ppt == 0.0 || last.isEmpty()) return 0
        val pixel = floor(twips * ppt + SLACK).toLong().coerceAtLeast(0)
        var low = 0
        var high = last.size - 1
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (start[middle] <= pixel) low = middle else high = middle - 1
        }
        // Back over hidden runs, which begin where the next one does.
        while (low > 0 && px[low] == 0) low--
        val first = if (low == 0) 0 else last[low - 1] + 1
        if (px[low] == 0) return next(-1, 1)
        val index = first + ((pixel - start[low]) / px[low]).toInt()
        return index.coerceAtMost(last[low])
    }

    /** The visible one after [index] ([step] 1) or before it (-1); [index] itself when there is none. */
    fun next(index: Int, step: Int): Int {
        var i = index + step
        while (i in 0 until count) {
            if (!hidden(i)) return i
            val run = runOf(i)
            // Over the whole hidden run.
            i = if (step > 0) last[run] + 1 else if (run == 0) -1 else last[run - 1]
        }
        return index.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    /** Whether something is hidden just before [index]. */
    fun gapBefore(index: Int): Boolean = index > 0 && hidden(index - 1)

    companion object {
        /** A place computed back and forth must not fall a pixel short. */
        private const val SLACK = 1e-6

        val Empty = Axis(IntArray(0), IntArray(0))

        /**
         * [sizes] is «size:last …», [hidden] and [filtered] are «flag:last last …», the flag turning with every run:
         * «0:3 4 1048575» hides row 4 alone.
         */
        fun parse(sizes: String, hidden: String, filtered: String): Axis {
            val sizeEnds = ArrayList<Int>()
            val sizeValues = ArrayList<Int>()
            sizes.split(' ').forEach {
                val colon = it.indexOf(':')
                if (colon < 0) return@forEach
                sizeValues += it.substring(0, colon).toIntOrNull() ?: return@forEach
                sizeEnds += it.substring(colon + 1).toIntOrNull() ?: return@forEach
            }
            val gone = listOf(flags(hidden), flags(filtered))
            val last = IntList()
            val size = IntList()
            val cursor = IntArray(gone.size)
            var s = 0
            var from = 0
            while (s < sizeEnds.size) {
                var to = sizeEnds[s]
                var off = false
                gone.forEachIndexed { g, flags ->
                    while (cursor[g] < flags.ends.size && flags.ends[cursor[g]] < from) cursor[g]++
                    if (cursor[g] < flags.ends.size) {
                        to = minOf(to, flags.ends[cursor[g]])
                        if (flags.on(cursor[g])) off = true
                    }
                }
                val effective = if (off) 0 else sizeValues[s]
                if (last.count > 0 && size[last.count - 1] == effective) {
                    last[last.count - 1] = to
                } else {
                    last.add(to)
                    size.add(effective)
                }
                from = to + 1
                if (to >= sizeEnds[s]) s++
            }
            return Axis(last.toArray(), size.toArray())
        }

        private class Flags(val first: Boolean, val ends: IntArray) {
            fun on(run: Int) = first == (run % 2 == 0)
        }

        private fun flags(text: String): Flags {
            var first = false
            val ends = IntList()
            text.split(' ').forEach {
                if (it.isEmpty()) return@forEach
                val colon = it.indexOf(':')
                if (colon >= 0) first = it.substring(0, colon) == "1"
                ends.add(it.substring(colon + 1).toIntOrNull() ?: return@forEach)
            }
            return Flags(first, ends.toArray())
        }
    }
}

/** A growing array without boxing: a long sheet of uneven rows has a run for every one. */
internal class IntList {
    private var values = IntArray(16)
    var count = 0
        private set

    fun add(value: Int) {
        if (count == values.size) values = values.copyOf(count * 2)
        values[count++] = value
    }

    operator fun get(index: Int) = values[index]
    operator fun set(index: Int, value: Int) {
        values[index] = value
    }

    fun toArray() = values.copyOf(count)
}

/** The sizes of one sheet. */
internal class SheetGeometry(val columns: Axis, val rows: Axis) {
    companion object {
        const val QUESTION = ".uno:SheetGeometryData?columns=true&rows=true&sizes=true&hidden=true&filtered=true"

        /** Null for an answer that is not one. Call it off the main thread: a long sheet has a long one. */
        fun parse(json: String): SheetGeometry? = runCatching {
            val whole = JSONObject(json)
            fun axis(name: String): Axis {
                val it = whole.getJSONObject(name)
                return Axis.parse(it.getString("sizes"), it.optString("hidden"), it.optString("filtered"))
            }
            SheetGeometry(axis("columns"), axis("rows"))
        }.getOrNull()
    }
}

/** Columns and rows from 0, both ends included. */
internal data class Block(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val single get() = left == right && top == bottom

    fun has(column: Int, row: Int) = column in left..right && row in top..bottom

    /** «B2» or «B2:D6». */
    val address: String
        get() = if (single) Cells.name(left, top) else Cells.name(left, top) + ":" + Cells.name(right, bottom)

    companion object {
        fun of(a: Int, b: Int, c: Int, d: Int) = Block(minOf(a, c), minOf(b, d), maxOf(a, c), maxOf(b, d))

        /** «B2», «A1:C3»; null for anything else. */
        fun parse(address: String): Block? {
            val colon = address.indexOf(':')
            val from = Cells.parse(if (colon < 0) address else address.substring(0, colon)) ?: return null
            val to = if (colon < 0) from else Cells.parse(address.substring(colon + 1)) ?: return null
            return of(from.first, from.second, to.first, to.second)
        }
    }
}

internal object Cells {
    const val LAST_COLUMN = 16_383
    const val LAST_ROW = 1_048_575

    /** 0 is «A», 26 is «AA». */
    fun column(index: Int): String {
        var i = index
        val name = StringBuilder()
        while (i >= 0) {
            name.append('A' + i % 26)
            i = i / 26 - 1
        }
        return name.reverse().toString()
    }

    fun name(column: Int, row: Int) = column(column) + (row + 1)

    /** Column and row of «B2», «$B$2». */
    fun parse(address: String): Pair<Int, Int>? {
        var column = 0
        var i = 0
        val text = address.replace("$", "")
        while (i < text.length && text[i] in 'A'..'Z') column = column * 26 + (text[i++] - 'A' + 1)
        val row = text.substring(i).toIntOrNull() ?: return null
        if (column == 0 || row < 1) return null
        return column - 1 to row - 1
    }
}
