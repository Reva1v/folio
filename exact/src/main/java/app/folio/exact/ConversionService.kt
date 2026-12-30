package app.folio.exact

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import app.folio.exact.ExactViewException.Reason
import java.io.File
import java.util.concurrent.Executors

/** Runs [Engine] in the `:exact` process, one document at a time. */
class ConversionService : Service() {

    private val requests = Messenger(Handler(Looper.getMainLooper()) { message ->
        when (message.what) {
            Protocol.CONVERT -> accept(message)
            // LibreOffice cannot be interrupted: ending the process is the only way to stop it.
            Protocol.CANCEL -> Process.killProcess(Process.myPid())
            Protocol.FINISH_IF_IDLE -> if (jobs == 0) idle.run()
        }
        true
    })

    private val idle = Runnable {
        stopSelf()
        main.postDelayed(exit, EXIT_DELAY_MILLIS)
    }

    override fun onCreate() {
        super.onCreate()
        main.removeCallbacks(exit)
        main.postDelayed(idle, IDLE_MILLIS)
    }

    override fun onBind(intent: Intent): IBinder = requests.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        main.removeCallbacks(idle)
        // Ends the process, so that the engine's memory is free again.
        main.postDelayed(exit, EXIT_DELAY_MILLIS)
    }

    private fun accept(message: Message) {
        val reply = message.replyTo ?: return
        val input = File(message.data.getString(Protocol.INPUT) ?: return)
        val output = File(message.data.getString(Protocol.OUTPUT) ?: return)
        // Ends before the request is taken, and the app sends it again to a new process.
        if (broken) {
            Process.killProcess(Process.myPid())
            return
        }
        main.removeCallbacks(idle)
        main.removeCallbacks(exit)
        jobs++
        // In case the app is gone and cannot end a conversion that never returns.
        main.postDelayed(stuck, STUCK_MILLIS)
        send(reply, Protocol.ACCEPTED, Process.myPid())

        worker.execute {
            var started = false
            var failure: ExactViewException? = null
            try {
                Engine.start(applicationContext)
                started = true
                send(reply, Protocol.STARTED)
                Engine.convert(input, output)
            } catch (error: ExactViewException) {
                failure = error
            } catch (error: OutOfMemoryError) {
                failure = ExactViewException(Reason.MEMORY, error.message)
            } catch (error: Throwable) {
                Log.e("Exact", "conversion failed", error)
                failure = ExactViewException(if (started) Reason.DAMAGED else Reason.UNAVAILABLE, error.toString())
            }
            main.post { finish(reply, failure) }
        }
    }

    private fun finish(reply: Messenger, failure: ExactViewException?) {
        main.removeCallbacks(stuck)
        val result = Bundle()
        if (failure != null) {
            result.putString(Protocol.REASON, failure.reason.name)
            result.putString(Protocol.DETAIL, failure.message)
        }
        send(reply, Protocol.DONE, data = result)
        jobs--
        // A start or an allocation that failed leaves the engine in an unknown state: the next document gets a new one.
        broken = failure?.reason == Reason.MEMORY || failure?.reason == Reason.UNAVAILABLE
        if (broken) main.postDelayed(exit, EXIT_DELAY_MILLIS)
        else if (jobs == 0) main.postDelayed(idle, IDLE_MILLIS)
    }

    private fun send(to: Messenger, what: Int, argument: Int = 0, data: Bundle? = null) {
        val message = Message.obtain(null, what, argument, 0)
        if (data != null) message.data = data
        try {
            to.send(message)
        } catch (error: RemoteException) {
            Log.w("Exact", "the app is gone", error)
        }
    }

    // Shared by the instances of the service: the engine lives as long as the process.
    private companion object {
        const val IDLE_MILLIS = 60_000L
        const val STUCK_MILLIS = 150_000L
        const val EXIT_DELAY_MILLIS = 500L

        val main = Handler(Looper.getMainLooper())
        val exit = Runnable { Process.killProcess(Process.myPid()) }
        val stuck = Runnable { Process.killProcess(Process.myPid()) }

        // LibreOffice recurses deeply on complex documents: the default stack of a thread is too small.
        val worker = Executors.newSingleThreadExecutor { Thread(null, it, "lok", 16L shl 20) }

        var jobs = 0
        var broken = false
    }
}
