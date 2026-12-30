package app.folio.exact.edit

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process

/**
 * Holds the engine for editing in the `:edit` process. The app stays bound while documents are open and a little
 * longer; without it, or when the app is gone, the process ends and its memory is free.
 */
class EditService : Service() {

    override fun onCreate() {
        super.onCreate()
        main.removeCallbacks(exit)
    }

    override fun onBind(intent: Intent): IBinder =
        engine ?: EditEngine(applicationContext).also { engine = it }

    override fun onDestroy() {
        main.postDelayed(exit, EXIT_DELAY_MILLIS)
    }

    // The engine starts once in a process, whatever happens to the service.
    private companion object {
        const val EXIT_DELAY_MILLIS = 500L
        val main = Handler(Looper.getMainLooper())
        val exit = Runnable { Process.killProcess(Process.myPid()) }
        var engine: EditEngine? = null
    }
}
