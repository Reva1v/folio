package app.folio.exact

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Bundle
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
import app.folio.exact.ExactViewException.Reason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Converts Office documents to PDF with LibreOffice, on the phone, in a process of its own. */
class ExactView(context: Context) {
    private val app = context.applicationContext
    private val cache = PdfCache(File(app.cacheDir, "exact"))

    /**
     * The PDF of [source], from the cache when the same content was converted before. [name] gives the format by its
     * extension. Cancelling the coroutine stops the engine.
     *
     * @throws ExactViewException
     */
    suspend fun toPdf(source: Uri, name: String, size: Long): File = withContext(Dispatchers.IO) {
        val payload = Payload.read(app) ?: throw ExactViewException(Reason.UNAVAILABLE, "no engine in this build")
        cache.removeLeftovers()
        val extension = name.substringAfterLast('.', "").lowercase()
            .takeIf { it.length <= 5 && it.all(Char::isLetterOrDigit) }.orEmpty()
        val input = cache.newWorkFile(extension)
        try {
            val content = copy(source, input)
            requireReadable(input, extension)
            val key = hash("${payload.version}\n$name\n$size\n$content".toByteArray())
            cache.find(key) ?: engine.withLock {
                cache.find(key) ?: run {
                    val output = cache.newWorkFile("pdf")
                    try {
                        convert(input, output)
                        cache.store(key, output)
                    } finally {
                        output.delete()
                    }
                }
            }
        } finally {
            input.delete()
        }
    }

    /** Copies [source] for the engine and returns the hash of its content. */
    private suspend fun copy(source: Uri, target: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val stream = app.contentResolver.openInputStream(source)
                ?: throw ExactViewException(Reason.DAMAGED, "the file cannot be opened")
            stream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
        } catch (error: IOException) {
            val full = (error.cause as? ErrnoException)?.errno == OsConstants.ENOSPC
            throw ExactViewException(if (full) Reason.MEMORY else Reason.DAMAGED, error.message, error)
        } catch (error: SecurityException) {
            throw ExactViewException(Reason.DAMAGED, "no access to the file", error)
        }
        return digest.digest().toHexString()
    }

    private fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHexString().take(32)

    private suspend fun convert(input: File, output: File) {
        val finished = withTimeoutOrNull(LIMIT_MILLIS) {
            var outcome = run(input, output)
            // The engine process may have been on its way out when the request came: once more, with a new one.
            if (outcome is Outcome.Died && outcome.pid == 0) outcome = run(input, output)
            when (outcome) {
                is Outcome.Done -> outcome.failure?.let { throw it }
                is Outcome.Died -> throw ExactViewException(reasonOfDeath(outcome), "the engine process died")
            }
            true
        }
        if (finished == null) throw ExactViewException(Reason.TIMEOUT)
    }

    private sealed interface Outcome {
        class Done(val failure: ExactViewException?) : Outcome

        /** [pid] is 0 when the process died before it took the request. */
        class Died(val pid: Int, val started: Boolean) : Outcome
    }

    /** One request to the engine process. Cancelling ends that process. */
    private suspend fun run(input: File, output: File): Outcome = suspendCancellableCoroutine { continuation ->
        val main = Handler(Looper.getMainLooper())
        val intent = Intent(app, ConversionService::class.java)
        val closed = AtomicBoolean()
        var engineMessenger: Messenger? = null
        var pid = 0
        var started = false
        var connection: ServiceConnection? = null

        fun close(): Boolean {
            if (!closed.compareAndSet(false, true)) return false
            connection?.let { runCatching { app.unbindService(it) } }
            return true
        }

        fun finish(outcome: Outcome) {
            if (close()) continuation.resume(outcome)
        }

        val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
            when (message.what) {
                Protocol.ACCEPTED -> pid = message.arg1
                Protocol.STARTED -> started = true
                Protocol.DONE -> {
                    val reason = message.data.getString(Protocol.REASON)
                    val failure = reason?.let {
                        ExactViewException(Reason.valueOf(it), message.data.getString(Protocol.DETAIL))
                    }
                    finish(Outcome.Done(failure))
                }
            }
            true
        })

        connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (closed.get()) return
                try {
                    binder.linkToDeath({ main.post { finish(Outcome.Died(pid, started)) } }, 0)
                    val request = Message.obtain(null, Protocol.CONVERT)
                    request.data = Bundle().apply {
                        putString(Protocol.INPUT, input.path)
                        putString(Protocol.OUTPUT, output.path)
                    }
                    request.replyTo = replies
                    engineMessenger = Messenger(binder).also { it.send(request) }
                } catch (error: RemoteException) {
                    Log.w("Exact", "the engine died at once", error)
                    finish(Outcome.Died(pid, started))
                }
            }

            override fun onServiceDisconnected(name: ComponentName) = finish(Outcome.Died(pid, started))

            override fun onBindingDied(name: ComponentName) = finish(Outcome.Died(pid, started))

            override fun onNullBinding(name: ComponentName) =
                finish(Outcome.Done(ExactViewException(Reason.UNAVAILABLE, "the engine service did not bind")))
        }

        continuation.invokeOnCancellation {
            main.post {
                if (closed.get()) return@post
                runCatching { engineMessenger?.send(Message.obtain(null, Protocol.CANCEL)) }
                close()
                if (pid != 0) Process.killProcess(pid)
            }
        }

        main.post {
            if (closed.get() || !continuation.isActive) return@post
            // Started, not only bound, so that the engine stays warm for a minute after the answer.
            runCatching { app.startService(intent) }
            val bound = app.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            if (!bound) finish(Outcome.Done(ExactViewException(Reason.UNAVAILABLE, "the engine service did not bind")))
        }
    }

    /** Why Android says the engine process is gone. */
    private suspend fun reasonOfDeath(death: Outcome.Died): Reason {
        val fallback = if (death.started) Reason.DAMAGED else Reason.UNAVAILABLE
        if (death.pid == 0) return fallback
        val activities = app.getSystemService(ActivityManager::class.java)
        // The record appears a moment after the process is gone.
        repeat(20) {
            val exit = activities.getHistoricalProcessExitReasons(app.packageName, death.pid, 1).firstOrNull()
            if (exit != null) {
                Log.w("Exact", "engine process ended: $exit")
                val memory = exit.reason == ApplicationExitInfo.REASON_LOW_MEMORY ||
                    exit.reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE ||
                    // Phones whose low memory killer does not report itself.
                    exit.reason == ApplicationExitInfo.REASON_SIGNALED && exit.status == OsConstants.SIGKILL ||
                    exit.description?.contains("OutOfMemory") == true
                return if (memory) Reason.MEMORY else fallback
            }
            delay(100)
        }
        return fallback
    }

    private companion object {
        const val LIMIT_MILLIS = 120_000L

        /** One engine process, so one conversion at a time across the app. */
        val engine = Mutex()
    }
}
