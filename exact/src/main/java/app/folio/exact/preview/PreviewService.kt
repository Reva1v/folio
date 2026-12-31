package app.folio.exact.preview

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import app.folio.exact.Payload
import app.folio.exact.edit.SnapshotEngine
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Draws previews in the `:preview` process, one file at a time. The process is ended when the app needs the phone for
 * something else, when a file takes too long, and shortly after the last picture.
 */
class PreviewService : Service() {

    private val requests = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == PreviewProtocol.DRAW) accept(message)
        true
    })

    override fun onCreate() {
        super.onCreate()
        main.removeCallbacks(exit)
    }

    override fun onBind(intent: Intent): IBinder {
        main.removeCallbacks(exit)
        return requests.binder
    }

    override fun onDestroy() {
        // Ends the process, so that the engine's memory is free again.
        main.postDelayed(exit, EXIT_DELAY_MILLIS)
    }

    private fun accept(message: Message) {
        val reply = message.replyTo ?: return
        val input = File(message.data.getString(PreviewProtocol.INPUT) ?: return)
        val output = File(message.data.getString(PreviewProtocol.OUTPUT) ?: return)
        val noEngine = message.data.getBoolean(PreviewProtocol.NO_ENGINE)
        main.removeCallbacks(exit)
        send(reply, PreviewProtocol.ACCEPTED, Process.myPid())
        // Nothing here can be interrupted: a file that takes too long ends the process.
        limit(FILE_MILLIS)
        worker.execute {
            val result = try {
                if (draw(input, output, reply, noEngine)) PreviewProtocol.DRAWN else PreviewProtocol.NEVER
            } catch (error: Unavailable) {
                Log.w(TAG, "the engine cannot start", error.cause)
                PreviewProtocol.UNAVAILABLE
            } catch (error: IOException) {
                Log.w(TAG, "no preview", error)
                val full = (error.cause as? ErrnoException)?.errno == OsConstants.ENOSPC
                if (full) PreviewProtocol.UNAVAILABLE else PreviewProtocol.NEVER
            } catch (error: Throwable) {
                Log.w(TAG, "no preview", error)
                PreviewProtocol.NEVER
            }
            main.post {
                main.removeCallbacks(exit)
                send(reply, PreviewProtocol.DONE, result)
                // A failed start leaves the engine in an unknown state.
                if (result == PreviewProtocol.UNAVAILABLE) main.postDelayed(exit, EXIT_DELAY_MILLIS)
                // In case the app is gone without unbinding.
                else limit(IDLE_MILLIS)
            }
        }
    }

    private fun limit(millis: Long) {
        main.removeCallbacks(exit)
        main.postDelayed(exit, millis)
    }

    /** False when the file gives no picture. */
    private fun draw(input: File, output: File, reply: Messenger, noEngine: Boolean): Boolean {
        val picture = when (Sources.kind(input)) {
            Sources.Kind.REFUSED -> null
            Sources.Kind.BOOK -> XlsxReader.read(input)?.let { GridPainter.paint(it, Locale.getDefault()) }
            Sources.Kind.TEXT -> CsvReader.read(input)?.let { GridPainter.paint(it, Locale.getDefault()) }
            Sources.Kind.PAGE, Sources.Kind.OTHER_BOOK -> {
                if (noEngine) throw Unavailable(IOException("the engine does not start"))
                office(input, reply)
            }
        } ?: return false
        output.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return true
    }

    private class Unavailable(cause: Throwable) : Exception(cause)

    private fun office(input: File, reply: Messenger): Bitmap? {
        val engine = engine ?: SnapshotEngine(applicationContext).also { engine = it }
        if (!engine.started) {
            main.post {
                send(reply, PreviewProtocol.STARTING)
                limit(START_MILLIS)
            }
            try {
                if (Payload.read(applicationContext) == null) throw IOException("no engine in this build")
                engine.start()
            } catch (error: Throwable) {
                throw Unavailable(error)
            }
            main.post {
                send(reply, PreviewProtocol.READY)
                limit(FILE_MILLIS)
            }
        }
        // A copy: the engine puts a lock file beside what it opens.
        val folder = File(cacheDir, PreviewProtocol.COPIES).apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val name = UUID.randomUUID().toString()
        val copy = File(folder, "$name.${input.extension.lowercase()}")
        val book = File(folder, "$name-book.xlsx")
        try {
            input.copyTo(copy)
            val page = engine.draw(copy, book, PreviewProtocol.WIDTH)
            if (page != null) return page.takeUnless(::empty)
            if (!book.isFile || book.length() == 0L) return null
            return XlsxReader.read(book)?.let { GridPainter.paint(it, Locale.getDefault()) }
        } finally {
            folder.listFiles()?.forEach { it.delete() }
        }
    }

    /** An empty document says less than the card of its format. */
    private fun empty(page: Bitmap): Boolean {
        val row = IntArray(page.width)
        var ink = 0
        for (y in 0 until page.height) {
            page.getPixels(row, 0, page.width, 0, y, page.width, 1)
            ink += row.count { Color.red(it) < 240 || Color.green(it) < 240 || Color.blue(it) < 240 }
            if (ink > 20) return false
        }
        return true
    }

    private fun send(to: Messenger, what: Int, argument: Int = 0) {
        try {
            to.send(Message.obtain(null, what, argument, 0))
        } catch (error: RemoteException) {
            Log.w(TAG, "the app is gone", error)
        }
    }

    // Shared by the instances of the service: the engine lives as long as the process.
    private companion object {
        const val TAG = "FolioPreview"
        const val FILE_MILLIS = 30_000L

        /** The first start after an install also unpacks the engine's data and lists the phone's fonts. */
        const val START_MILLIS = 90_000L
        const val IDLE_MILLIS = 20_000L
        const val EXIT_DELAY_MILLIS = 200L

        val main = Handler(Looper.getMainLooper())
        val exit = Runnable { Process.killProcess(Process.myPid()) }
        var engine: SnapshotEngine? = null

        // LibreOffice recurses deeply on complex documents: the default stack of a thread is too small. Less than the
        // usual priority, so that the library scrolls first; the engine's own threads take it over.
        val worker = Executors.newSingleThreadExecutor { work ->
            Thread(
                null,
                {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 5 * Process.THREAD_PRIORITY_LESS_FAVORABLE)
                    work.run()
                },
                "preview", 16L shl 20,
            )
        }
    }
}
