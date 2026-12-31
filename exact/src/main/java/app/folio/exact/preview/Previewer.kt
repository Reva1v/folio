package app.folio.exact.preview

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Draws pictures of the beginnings of Office files, in the process `:preview`. Only while [allowed]: the app allows it
 * when the library is in front and calls [pause] when something else needs the phone.
 */
class Previewer private constructor(private val app: Context) {

    enum class Outcome {
        DRAWN,

        /** The file gives no picture and is not to be tried again until it changes. */
        NEVER,

        /** Stopped by [pause], or not started because of it: to be asked again when [allowed]. */
        INTERRUPTED,

        /** The engine or the storage cannot be used now. */
        UNAVAILABLE,
    }

    private sealed interface Reply {
        class Done(val result: Int) : Reply
        class Died(val accepted: Boolean, val starting: Boolean) : Reply
        data object Stopped : Reply
    }

    /** One bond with the process. Used on the main thread only. */
    private inner class Link : ServiceConnection {
        val connected = CompletableDeferred<Messenger?>()
        var answer = CompletableDeferred<Reply>()
        var pid = 0
        var accepted = false
        var starting = false
        var dead = false

        val replies = Messenger(Handler(Looper.getMainLooper()) { message ->
            when (message.what) {
                PreviewProtocol.ACCEPTED -> {
                    accepted = true
                    pid = message.arg1
                }
                PreviewProtocol.STARTING -> starting = true
                PreviewProtocol.READY -> starting = false
                PreviewProtocol.DONE -> answer.complete(Reply.Done(message.arg1))
            }
            true
        })

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            try {
                binder.linkToDeath({ main.post(::died) }, 0)
                connected.complete(Messenger(binder))
            } catch (error: RemoteException) {
                Log.w(TAG, "the process died at once", error)
                died()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) = died()
        override fun onBindingDied(name: ComponentName) = died()
        override fun onNullBinding(name: ComponentName) = died()

        fun died() {
            answer.complete(Reply.Died(accepted, starting))
            connected.complete(null)
            // Otherwise Android would start the process again.
            drop()
        }

        fun drop() {
            if (dead) return
            dead = true
            if (link === this) link = null
            try {
                app.unbindService(this)
            } catch (_: IllegalArgumentException) {
                // Already done.
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val turn = Mutex()
    private var link: Link? = null
    private var stops = 0

    /** The engine did not start this many times: it is not started again while the app lives. */
    private var engineFailures = 0
    private val farewell = Runnable { link?.drop() }

    /** A JPEG of the beginning of [source] is written to [target]. [source] is only read. */
    suspend fun draw(source: File, target: File): Outcome = turn.withLock {
        withContext(Dispatchers.Main.immediate) {
            // Asked here, on the thread that [pause] comes on, so that nothing is started after it.
            if (!allowed.value) return@withContext Outcome.INTERRUPTED
            if (Sources.tooBig(source)) return@withContext Outcome.NEVER
            main.removeCallbacks(farewell)
            val before = stops
            var reply = ask(source, target)
            // The process may have been on its way out when the request came: once more, with a new one.
            if (reply is Reply.Died && !reply.accepted && before == stops) reply = ask(source, target)
            main.postDelayed(farewell, IDLE_MILLIS)
            when {
                reply is Reply.Done && reply.result == PreviewProtocol.DRAWN -> Outcome.DRAWN
                before != stops || reply == Reply.Stopped -> Outcome.INTERRUPTED
                reply is Reply.Done && reply.result == PreviewProtocol.NEVER -> Outcome.NEVER
                // It died of this file, unless it did not even get to it.
                reply is Reply.Died && reply.accepted && !reply.starting -> Outcome.NEVER
                else -> {
                    if (reply is Reply.Done || reply is Reply.Died && reply.starting) engineFailures++
                    Outcome.UNAVAILABLE
                }
            }
        }
    }

    private suspend fun ask(source: File, target: File): Reply {
        val before = stops
        val current = link?.takeUnless { it.dead } ?: Link().also { fresh ->
            if (!app.bindService(Intent(app, PreviewService::class.java), fresh, Context.BIND_AUTO_CREATE)) {
                fresh.drop()
                return Reply.Died(accepted = false, starting = false)
            }
            link = fresh
        }
        current.answer = CompletableDeferred()
        current.accepted = false
        val service = withTimeoutOrNull(CONNECT_MILLIS) { current.connected.await() }
        if (before != stops) return Reply.Stopped
        if (service == null) {
            current.drop()
            return Reply.Died(accepted = false, starting = false)
        }
        val request = Message.obtain(null, PreviewProtocol.DRAW)
        request.data = Bundle().apply {
            putString(PreviewProtocol.INPUT, source.path)
            putString(PreviewProtocol.OUTPUT, target.path)
            putBoolean(PreviewProtocol.NO_ENGINE, engineFailures >= ENGINE_TRIES)
        }
        request.replyTo = current.replies
        try {
            service.send(request)
        } catch (error: RemoteException) {
            Log.w(TAG, "the process is gone", error)
            current.drop()
            return Reply.Died(accepted = false, starting = false)
        }
        // The process limits itself; this is for one that no longer can.
        return withTimeoutOrNull(ANSWER_MILLIS) { current.answer.await() } ?: run {
            end(current)
            Reply.Died(current.accepted, current.starting)
        }
    }

    /** Ends the drawing and the process at once, so that its memory and the processor are free. */
    private fun stop() {
        stops++
        main.removeCallbacks(farewell)
        val current = link ?: return
        current.answer.complete(Reply.Stopped)
        current.connected.complete(null)
        end(current)
    }

    private fun end(current: Link) {
        current.drop()
        // Unknown before the first answer: then it is found by its name.
        val pid = current.pid.takeIf { it != 0 } ?: app.getSystemService(ActivityManager::class.java)
            .runningAppProcesses.orEmpty().firstOrNull { it.processName == "${app.packageName}:preview" }?.pid
        if (pid != null) Process.killProcess(pid)
        // The copy of a document it was drawing does not stay behind.
        File(app.cacheDir, PreviewProtocol.COPIES).listFiles()?.forEach(File::delete)
    }

    companion object {
        private const val TAG = "FolioPreview"
        private const val CONNECT_MILLIS = 10_000L
        private const val ANSWER_MILLIS = 150_000L
        private const val IDLE_MILLIS = 4_000L
        private const val ENGINE_TRIES = 2

        @Volatile private var instance: Previewer? = null

        fun of(context: Context): Previewer = instance ?: synchronized(this) {
            instance ?: Previewer(context.applicationContext).also { instance = it }
        }

        private val front = MutableStateFlow(false)
        val allowed: StateFlow<Boolean> = front

        /** From the main thread, as [pause]. */
        fun allow() {
            front.value = true
        }

        fun pause() {
            front.value = false
            instance?.stop()
        }
    }
}
