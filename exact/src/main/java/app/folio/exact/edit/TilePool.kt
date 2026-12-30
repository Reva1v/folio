package app.folio.exact.edit

import android.graphics.Bitmap
import android.os.SharedMemory
import kotlinx.coroutines.sync.Semaphore
import java.nio.ByteBuffer

/** Memory shared with the engine process, one piece for every tile being painted. */
internal class TilePool {
    /** Mapped here for as long as it lives; the engine maps it for the time of painting. */
    class Buffer(val size: Int) {
        val memory: SharedMemory = SharedMemory.create("folio-tile", size)
        private val pixels: ByteBuffer = memory.mapReadOnly()

        fun copyTo(target: Bitmap) = target.copyPixelsFromBuffer(pixels.duplicate())

        fun close() {
            SharedMemory.unmap(pixels)
            memory.close()
        }
    }

    private val free = ArrayDeque<Buffer>()
    private val permits = Semaphore(LIMIT)
    private var closed = false

    /** Waits when [LIMIT] tiles are on their way. */
    suspend fun take(size: Int): Buffer {
        permits.acquire()
        try {
            if (size > TILE) return Buffer(size)
            return synchronized(free) { free.removeLastOrNull() } ?: Buffer(TILE)
        } catch (error: Throwable) {
            permits.release()
            throw error
        }
    }

    fun give(buffer: Buffer) {
        val kept = synchronized(free) {
            (!closed && buffer.size == TILE && free.size < KEPT).also { if (it) free.addLast(buffer) }
        }
        if (!kept) buffer.close()
        permits.release()
    }

    fun close() = synchronized(free) {
        closed = true
        free.forEach(Buffer::close)
        free.clear()
    }

    private companion object {
        /** 512 × 512 pixels, 1 MB. */
        const val TILE = 512 * 512 * 4

        /** Enough for a screen, so that the engine can see which tiles are on it. */
        const val LIMIT = 24
        const val KEPT = 6
    }
}
