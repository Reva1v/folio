package app.folio.edit.office

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.util.LongSparseArray
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import app.folio.exact.edit.OfficeSession
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What the screen shows of one part: its corner [x], [y] in pixels of the zoomed document, and how many pixels stand
 * for a twip. Filled by the canvas state and read by the tiles, so that neither allocates for a frame.
 */
internal class Viewed {
    var x = 0f
    var y = 0f
    var zoom = 1f
    var width = 0
    var height = 0
    var part = 0
    /** How many twips a sharp tile covers: the zoom of the end of the last gesture. */
    var level = 0
    /** The document in twips; nothing beyond it is painted. */
    var left = 0
    var top = 0
    var right = 0
    var bottom = 0
    /** Which way the last movement went, to paint ahead. */
    var down = true
    /** Too fast to be read: only the coarse pictures are worth painting. */
    var fast = false
    var pinching = false
    /** A spreadsheet's frozen columns and rows, in twips from the start of the sheet: painted wherever the screen is. */
    var keptWidth = 0
    var keptHeight = 0
}

/**
 * The pictures of the document. Sharp tiles of [SHARP] pixels at the zoom of the end of a gesture, and coarse ones of
 * [COARSE] pixels that cover four of them, which are sixteen times cheaper and stand in while the sharp ones are
 * painted. The old picture of a place stays until the new one is ready. Used from the main thread.
 *
 * [previews] is off for spreadsheets: the engine lays cells out for the zoom they are painted at, and a second zoom
 * could move them under the finger.
 */
internal class OfficeTiles(
    private val session: OfficeSession, private val scope: CoroutineScope, private val previews: Boolean,
    private val drawn: () -> Unit,
) {
    private class Tile(
        val part: Int, val coarse: Boolean, val twips: Int, val col: Int, val row: Int, var bitmap: Bitmap,
    ) {
        var image: ImageBitmap = bitmap.asImageBitmap()
        var stale = false
        var used = 0L
    }

    private class Painting(val part: Int, val coarse: Boolean, val twips: Int, val col: Int, val row: Int) {
        var job: Job? = null
        /** The place changed after the picture was asked for. */
        var stale = false
    }

    private class Retired(val bitmap: Bitmap, val at: Long)

    private val tiles = LongSparseArray<Tile>()
    private val painting = LongSparseArray<Painting>()
    private val failed = HashSet<Long>()
    private val spare = ArrayDeque<Retired>()
    private val spareCoarse = ArrayDeque<Retired>()
    private var bytes = 0L
    private var pass = 0L
    private var viewed: Viewed? = null
    private var closed = false

    /** Asks for what the screen lacks. Cheap: a walk over the tiles of one screen. */
    fun update(view: Viewed) {
        viewed = view
        if (closed || view.width <= 0 || view.level <= 0 || view.right <= view.left || view.bottom <= view.top) return
        pass++
        cancelIrrelevant(view)
        val level = view.level
        val c0 = column(view, level, 0f)
        val c1 = column(view, level, view.width.toFloat())
        val r0 = row(view, level, 0f)
        val r1 = row(view, level, view.height.toFloat())

        if (!view.fast && (view.keptWidth > 0 || view.keptHeight > 0)) keep(view, level, c0, c1, r0, r1)

        // What is seen and out of date: the letter that was just typed.
        for (row in r0..r1) for (col in c0..c1) {
            val tile = tiles[key(view.part, false, level, col, row)] ?: continue
            tile.used = pass
            if (tile.stale && !view.fast) ask(view, false, level, col, row, MOST + URGENT)
        }
        // Coarse pictures where there is nothing at all.
        var lacking = false
        for (row in r0..r1) for (col in c0..c1) {
            if (tiles[key(view.part, false, level, col, row)] != null) continue
            lacking = true
            if (!previews) continue
            val coarse = tiles[key(view.part, true, level * 2, col shr 1, row shr 1)]
            if (coarse != null) coarse.used = pass
            if (coarse == null || coarse.stale) ask(view, true, level * 2, col shr 1, row shr 1, MOST)
        }
        if (view.fast && previews) {
            // A screen ahead, coarse.
            val rows = r1 - r0 + 1
            val ahead = if (view.down) r1 + 1..r1 + rows else r0 - rows until r0
            for (row in ahead) for (col in c0..c1) {
                if (inside(view, level, col, row) && tiles[key(view.part, true, level * 2, col shr 1, row shr 1)] == null) {
                    ask(view, true, level * 2, col shr 1, row shr 1, MOST)
                }
            }
            return
        }
        // Between the fingers the old pictures are stretched.
        if (view.pinching) return
        if (lacking) {
            for (row in r0..r1) for (col in c0..c1) {
                if (tiles[key(view.part, false, level, col, row)] == null) ask(view, false, level, col, row, MOST)
            }
            return
        }
        // One row and column around, the side that is moved to first.
        val first = if (view.down) r1 + 1 else r0 - 1
        val second = if (view.down) r0 - 1 else r1 + 1
        for (col in c0..c1) around(view, level, col, first)
        for (col in c0..c1) around(view, level, col, second)
        for (row in r0..r1) {
            around(view, level, c0 - 1, row)
            around(view, level, c1 + 1, row)
        }
    }

    /** The frozen rows above the screen's columns, the frozen columns beside its rows, and their corner. */
    private fun keep(view: Viewed, level: Int, c0: Int, c1: Int, r0: Int, r1: Int) {
        val columns = if (view.keptWidth > 0) (view.keptWidth - 1) / level else -1
        val rows = if (view.keptHeight > 0) (view.keptHeight - 1) / level else -1
        for (row in 0..rows) {
            for (col in c0..c1) around(view, level, col, row)
            for (col in 0..columns) around(view, level, col, row)
        }
        for (col in 0..columns) for (row in r0..r1) around(view, level, col, row)
    }

    private fun around(view: Viewed, level: Int, col: Int, row: Int) {
        if (!inside(view, level, col, row)) return
        val tile = tiles[key(view.part, false, level, col, row)]
        if (tile != null) tile.used = pass
        if (tile == null || tile.stale) ask(view, false, level, col, row, AHEAD)
    }

    private fun column(view: Viewed, level: Int, at: Float): Int {
        val twips = ((view.x + at) / view.zoom.toDouble()).coerceIn(view.left.toDouble(), view.right - 1.0)
        return floor(twips / level).toInt().coerceAtLeast(0)
    }

    private fun row(view: Viewed, level: Int, at: Float): Int {
        val twips = ((view.y + at) / view.zoom.toDouble()).coerceIn(view.top.toDouble(), view.bottom - 1.0)
        return floor(twips / level).toInt().coerceAtLeast(0)
    }

    private fun inside(view: Viewed, level: Int, col: Int, row: Int) = col >= 0 && row >= 0 &&
        col.toLong() * level < view.right && (col + 1L) * level > view.left &&
        row.toLong() * level < view.bottom && (row + 1L) * level > view.top

    private fun ask(view: Viewed, coarse: Boolean, twips: Int, col: Int, row: Int, most: Int) {
        if (painting.size() >= most) return
        val key = key(view.part, coarse, twips, col, row)
        if (painting[key] != null || key in failed) return
        val asked = Painting(view.part, coarse, twips, col, row)
        painting.put(key, asked)
        val bitmap = take(coarse)
        // Undispatched: the requests reach the engine in this order.
        asked.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var painted = false
            try {
                val area = IntRect(col * twips, row * twips, (col + 1) * twips, (row + 1) * twips)
                session.paint(asked.part, area, bitmap)
                bitmap.prepareToDraw()
                painted = true
                store(key, asked, bitmap)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FolioEdit", "a tile was not painted", e)
                failed += key
            } finally {
                if (painting[key] === asked) painting.remove(key)
                // Nothing is written into it after a cancelled or failed request.
                if (!painted) give(bitmap)
                if (painted) viewed?.let(::update)
            }
        }
    }

    private fun cancelIrrelevant(view: Viewed) {
        val span = view.height / view.zoom.toDouble()
        val top = view.y / view.zoom.toDouble()
        for (i in painting.size() - 1 downTo 0) {
            val it = painting.valueAt(i)
            val size = it.twips.toLong()
            val relevant = it.part == view.part && it.twips == (if (it.coarse) view.level * 2 else view.level) &&
                ((it.row + 1) * size > top - span && it.row * size < top + 2 * span || it.row * size < view.keptHeight)
            if (relevant) continue
            painting.removeAt(i)
            it.job?.cancel()
        }
    }

    private fun store(key: Long, asked: Painting, bitmap: Bitmap) {
        if (closed) return
        val old = tiles[key]
        if (old != null) {
            give(old.bitmap)
            old.bitmap = bitmap
            old.image = bitmap.asImageBitmap()
            old.stale = asked.stale
            old.used = pass
        } else {
            val tile = Tile(asked.part, asked.coarse, asked.twips, asked.col, asked.row, bitmap)
            tile.stale = asked.stale
            tile.used = pass
            tiles.put(key, tile)
            bytes += bitmap.allocationByteCount
            trim()
        }
        drawn()
    }

    /** Forgets the pictures that were not wanted for the longest time, never those of this screen. */
    private fun trim() {
        while (bytes > LIMIT) {
            var oldest = -1
            var used = pass
            for (i in 0 until tiles.size()) {
                if (tiles.valueAt(i).used < used) {
                    used = tiles.valueAt(i).used
                    oldest = i
                }
            }
            if (oldest < 0) return
            val tile = tiles.valueAt(oldest)
            bytes -= tile.bitmap.allocationByteCount
            give(tile.bitmap)
            tiles.removeAt(oldest)
        }
    }

    /** A bitmap that left the screen a moment ago may still be on its way to the GPU: it rests before it is used again. */
    private fun take(coarse: Boolean): Bitmap {
        val from = if (coarse) spareCoarse else spare
        val first = from.firstOrNull()
        if (first != null && SystemClock.uptimeMillis() - first.at > REST_MILLIS) return from.removeFirst().bitmap
        val side = if (coarse) COARSE else SHARP
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    }

    private fun give(bitmap: Bitmap) {
        val to = if (bitmap.width == COARSE) spareCoarse else spare
        if (!closed && to.size < SPARE) to.addLast(Retired(bitmap, SystemClock.uptimeMillis()))
    }

    /** The engine changed [area] of [part]; null: all of it, a negative part: every part. */
    fun dirty(part: Int, area: IntRect?) {
        failed.clear()
        for (i in 0 until tiles.size()) {
            val tile = tiles.valueAt(i)
            if (part >= 0 && tile.part != part) continue
            if (area == null || touches(area, tile.twips, tile.col, tile.row)) tile.stale = true
        }
        for (i in 0 until painting.size()) {
            val it = painting.valueAt(i)
            if (part >= 0 && it.part != part) continue
            if (area == null || touches(area, it.twips, it.col, it.row)) it.stale = true
        }
        viewed?.let(::update)
    }

    private fun touches(area: IntRect, twips: Int, col: Int, row: Int): Boolean {
        val left = col.toLong() * twips
        val top = row.toLong() * twips
        return area.left <= left + twips && area.right >= left && area.top <= top + twips && area.bottom >= top
    }

    /**
     * Draws the tiles of the part of [view] that meet the box from [fromX], [fromY] to [toX], [toY] (pixels of the
     * surface). First what stands in: coarse pictures, then sharp ones of other zooms, then those of this zoom.
     */
    fun draw(scope: DrawScope, view: Viewed, fromX: Float, fromY: Float, toX: Float, toY: Float, filter: ColorFilter?) {
        if (view.level <= 0 || view.right <= view.left || view.bottom <= view.top || toX <= fromX || toY <= fromY) return
        var whole = true
        val c0 = column(view, view.level, fromX)
        val c1 = column(view, view.level, toX - 1)
        val r0 = row(view, view.level, fromY)
        val r1 = row(view, view.level, toY - 1)
        for (row in r0..r1) for (col in c0..c1) {
            if (tiles[key(view.part, false, view.level, col, row)] == null) whole = false
        }
        for (step in (if (whole) 2 else 0)..2) {
            for (i in 0 until tiles.size()) {
                val tile = tiles.valueAt(i)
                if (tile.part != view.part) continue
                val kind = if (tile.coarse) 0 else if (tile.twips != view.level) 1 else 2
                if (kind != step) continue
                // In doubles: far down a long document a float loses whole pixels.
                val zoom = view.zoom.toDouble()
                val left = (tile.col.toDouble() * tile.twips * zoom - view.x).roundToInt()
                val top = (tile.row.toDouble() * tile.twips * zoom - view.y).roundToInt()
                val right = ((tile.col + 1.0) * tile.twips * zoom - view.x).roundToInt()
                val bottom = ((tile.row + 1.0) * tile.twips * zoom - view.y).roundToInt()
                if (right <= fromX || left >= toX || bottom <= fromY || top >= toY) continue
                scope.drawImage(
                    tile.image, IntOffset.Zero, IntSize(tile.image.width, tile.image.height), IntOffset(left, top),
                    IntSize(right - left, bottom - top), colorFilter = filter,
                )
            }
        }
    }

    fun close() {
        closed = true
        for (i in painting.size() - 1 downTo 0) {
            val job = painting.valueAt(i).job
            painting.removeAt(i)
            job?.cancel()
        }
        tiles.clear()
        spare.clear()
        spareCoarse.clear()
        bytes = 0
    }

    private fun key(part: Int, coarse: Boolean, twips: Int, col: Int, row: Int): Long =
        ((part.toLong() and 0x7FF) shl 53) or ((if (coarse) 1L else 0L) shl 52) or
            ((twips.toLong() and 0xFFFFF) shl 32) or ((col.toLong() and 0x3FFF) shl 18) or (row.toLong() and 0x3FFFF)

    companion object {
        const val SHARP = 512
        const val COARSE = 256
        private const val LIMIT = 96L shl 20

        /** Requests on their way: enough that the engine is never idle, few enough that a new need is soon served. */
        private const val MOST = 4
        private const val URGENT = 3
        private const val AHEAD = 2
        private const val SPARE = 8
        private const val REST_MILLIS = 48L
    }
}
