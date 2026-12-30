package app.folio.edit.slides

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.OfficeException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The small pictures of the slides, kept by the slide's own mark (its hash), so that they go with it when it moves.
 * The engine paints them one at a time and only while nothing is typed, touched or flying: a picture never makes a
 * letter or a drag wait for more than itself. The old picture stays until the new one is there.
 */
internal class SlideThumbs(private val canvas: OfficeCanvasState, private val width: Int) {
    private val pictures = mutableStateMapOf<String, ImageBitmap>()
    private val old = HashSet<String>()

    /** On the screen now, in the order they appeared. */
    private val wanted = LinkedHashSet<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var changedAt = 0L

    /** The last touch of the slide, set by its gestures. */
    var touchedAt = 0L

    init {
        canvas.scope.launch {
            for (ignored in wake) work()
        }
    }

    fun picture(slide: String): ImageBitmap? = pictures[slide]

    fun want(slide: String) {
        if (wanted.add(slide)) wake.trySend(Unit)
    }

    fun unwant(slide: String) {
        wanted.remove(slide)
    }

    /** The engine changed the slide number [part]; a negative one: any of them. */
    fun changed(part: Int) {
        changedAt = SystemClock.uptimeMillis()
        if (part < 0) old.addAll(pictures.keys)
        else canvas.parts.getOrNull(part)?.let { old.add(it.hash) }
        wake.trySend(Unit)
    }

    private suspend fun work() {
        while (true) {
            // A slide without a picture first.
            val slide = nearest { it !in pictures } ?: nearest { it in old } ?: return
            val quiet = if (slide in pictures) STALE_QUIET else NEW_QUIET
            val left = maxOf(changedAt, touchedAt) + quiet - SystemClock.uptimeMillis()
            if (left > 0 || canvas.held || canvas.dragging || canvas.speed != 0f) {
                delay(left.coerceAtLeast(BUSY_WAIT))
                continue
            }
            paint(slide)
        }
    }

    /** The wanted slide closest to the one on the screen that [needs] a picture. */
    private fun nearest(needs: (String) -> Boolean): String? {
        val parts = canvas.parts
        val here = canvas.part
        return parts.indices.filter { parts[it].hash in wanted && needs(parts[it].hash) }
            .minByOrNull { abs(it - here) }?.let { parts[it].hash }
    }

    private suspend fun paint(slide: String) {
        val part = canvas.parts.indexOfFirst { it.hash == slide }
        val size = canvas.size
        if (part < 0 || size.width <= 0 || size.height <= 0) {
            wanted.remove(slide)
            return
        }
        old.remove(slide)
        val height = (width.toLong() * size.height / size.width.toDouble()).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            canvas.session.paint(part, IntRect(0, 0, size.width, size.height), bitmap)
            bitmap.prepareToDraw()
            pictures[slide] = bitmap.asImageBitmap()
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "a thumbnail was not painted", e)
            wanted.remove(slide)
        }
    }

    private companion object {
        const val NEW_QUIET = 150L
        const val STALE_QUIET = 800L
        const val BUSY_WAIT = 100L
    }
}
